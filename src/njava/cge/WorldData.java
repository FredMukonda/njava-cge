package njava.cge;

import njava.wdi.WDI;
import tech.tablesaw.api.*;

import java.util.*;

/** The data of the model "climate": regions of the world made from country data of the World Bank. */
final class WorldData {
    private WorldData() {}

    static final String[] GOODS = {"farm", "heavy", "other", "power", "coal", "oilgas"};
    private static final int FARM = 0, HEAVY = 1, OTHER = 2, POWER = 3, COAL = 4, OIL = 5, N = 6;
    static final String EUROPE = "AUT BEL BGR HRV CYP CZE DNK EST FIN FRA DEU GRC HUN IRL ITA LVA LTU LUX MLT NLD POL PRT ROU SVK SVN ESP SWE";
    private static final Map<String, String> GROUPS = Map.of(
            "EUU", EUROPE,
            "EUROPE", EUROPE + " GBR NOR CHE ISL",
            "SADC", "AGO BWA COM COD SWZ LSO MDG MWI MUS MOZ NAM SYC ZAF TZA ZMB ZWE",
            "OPEC", "DZA COG GNQ GAB IRN IRQ KWT LBY NGA SAU ARE VEN");

    /** Our assumptions: tonnes of CO2 per 1,000 dollars of fuel, the price of a kWh, inputs per unit of output, factor shares. */
    private static final double COALTON = 20, OILTON = 5, KWH = 0.09;
    private static final double[][] INPUT = {   // farm, heavy, other goods per unit of output of each sector
            {0.12, 0.07, 0.22}, {0.01, 0.30, 0.18}, {0, 0, 0.36}, {0, 0, 0.10}, {0, 0.05, 0.12}, {0, 0.05, 0.12}};
    private static final double[][] SHARE = {   // labour, capital, land or deposits in value added
            {0.55, 0.25, 0.20}, {0.45, 0.55, 0}, {0.60, 0.40, 0}, {0.20, 0.80, 0}, {0.35, 0.40, 0.25}, {0.12, 0.34, 0.54}};

    private static final String[][] REGIONS = {{"Sub-Saharan", "SSF"}, {"South Asia", "SAS"}, {"East Asia", "EAS"}, {"Europe", "ECS"}, {"Latin America", "LCN"}, {"Middle East", "MEA"}, {"North America", "NAC"}};

    /** Latitude and longitude of the capitals, from the country list of the World Bank. */
    private static Map<String, String[]> places() {
        Map<String, String[]> m = new HashMap<>();
        for (String l : CgeLibrary.file("places.txt").split("\\R")) { String[] w = l.split(" "); if (w.length == 3) m.put(w[0], w); }
        return m;
    }

    private static Map<String, Map<String, Double>> data;
    private static double get(String iso, String v, double other) { Double d = data.getOrDefault(iso, Map.of()).get(v); return d == null ? other : d; }

    /** "zambia = ZMB; africa = SSF; rest = WLD": a country belongs to the first region that names it. */
    static synchronized String text(String regions, int year) {
        Table info = WDI.countries();
        Map<String, String[]> all = new LinkedHashMap<>();
        Map<String, String[]> place = places();
        for (Row r : info) {
            String reg = r.getString("region"), c = "", inc = String.valueOf(r.getString("income"));
            for (String[] k : REGIONS) if (reg.startsWith(k[0])) c = k[1];
            if (c.isEmpty()) continue;
            String[] xy = place.getOrDefault(r.getString("iso3"), new String[]{"", "", ""});
            all.put(r.getString("iso3"), new String[]{c, inc.startsWith("Low income") ? "LIC" : inc.startsWith("Lower") ? "LMC" : inc.startsWith("Upper") ? "UMC" : inc.startsWith("High") ? "HIC" : "", xy[1], xy[2]});
        }
        LinkedHashMap<String, Integer> index = new LinkedHashMap<>();
        Map<String, Integer> of = new HashMap<>();
        for (String part : regions.split("[;\\n]")) {
            if (part.isBlank()) continue;
            String[] kv = part.split("=");
            if (kv.length != 2 || !kv[0].strip().matches("[A-Za-z][A-Za-z0-9_]*")) throw new IllegalArgumentException("Name the regions like this: \"zambia = ZMB; africa = SSF; rest = WLD\".");
            int k = index.size();
            if (index.put(kv[0].strip(), k) != null) throw new IllegalArgumentException("Two regions are called " + kv[0].strip() + ".");
            for (String c : kv[1].strip().toUpperCase().split("[\\s,]+")) {
                List<String> m = new ArrayList<>();
                if (GROUPS.containsKey(c)) m.addAll(List.of(GROUPS.get(c).split(" ")));
                else if (all.containsKey(c)) m.add(c);
                else all.forEach((iso, x) -> { if (c.equals("WLD") || x[0].equals(c) || x[1].equals(c)) m.add(iso); });
                if (m.isEmpty()) throw new IllegalArgumentException("Unknown country or group " + c + ". Use ISO codes (ZMB), World Bank regions (SSF, SAS, EAS, ECS, LCN, MEA, NAC), income groups (LIC, LMC, UMC, HIC), EUU, EUROPE, SADC, OPEC or WLD.");
                for (String x : m) of.putIfAbsent(x, k);
            }
        }
        if (index.size() < 2) throw new IllegalArgumentException("The model needs two regions or more. WLD stands for all countries that are not named before.");
        if (of.size() < all.size()) { int k = index.computeIfAbsent("rest", x -> index.size()); for (String x : all.keySet()) of.putIfAbsent(x, k); }
        load(year);

        List<String> iso = new ArrayList<>();
        for (String c : all.keySet()) if (get(c, "gdp", 0) > 0) iso.add(c);
        int n = iso.size(), R = index.size();
        double kwh = 0, kg = 0;
        for (String c : iso) if (!Double.isNaN(get(c, "kwh", Double.NaN))) { kwh += get(c, "kwh", 0) * get(c, "pop", 0); kg += get(c, "gdp", 0); }
        double[][][] io = new double[N][N][n], fac = new double[3][N][n], eco = new double[2][N][n];
        double[][] x = new double[N][n], ex = new double[N][n], im = new double[N][n], home = new double[N][n], ehome = new double[2][n];
        double[] inv = new double[n], proc = new double[n], gas = new double[n], gdp = new double[n], pop = new double[n];
        double[] use2 = new double[2];          // use of coal and of oil and gas in the world
        for (int c = 0; c < n; c++) {
            String s = iso.get(c);
            double g = gdp[c] = get(s, "gdp", 0) / 1e9;
            pop[c] = get(s, "pop", 0) / 1e6;
            // emissions by user and fuel
            double cs = get(s, "ecoal", 30) / 100, gs = get(s, "egas", 25) / 100, os = get(s, "eoil", 5) / 100, w = cs + 0.42 * gs + 0.72 * os;
            double pc = w > 0 ? cs / w : 0.5, ic = 0.15 + 0.75 * cs, bc = 0.25 * cs;
            double pi = get(s, "co2pi", 0), ci = get(s, "co2ic", 0), tr = get(s, "co2tr", 0), bu = get(s, "co2bu", 0), fe = get(s, "co2fe", 0);
            eco[0][POWER][c] = pi * pc; eco[1][POWER][c] = pi * (1 - pc);
            eco[0][HEAVY][c] = 0.75 * ci * ic; eco[1][HEAVY][c] = 0.75 * ci * (1 - ic) + fe;
            eco[0][OTHER][c] = 0.25 * ci * ic + 0.3 * bu * bc; eco[1][OTHER][c] = 0.25 * ci * (1 - ic) + 0.3 * bu * (1 - bc) + 0.56 * tr;
            eco[1][FARM][c] = 0.04 * tr;
            ehome[0][c] = 0.7 * bu * bc; ehome[1][c] = 0.7 * bu * (1 - bc) + 0.4 * tr;
            proc[c] = get(s, "co2ip", 0);
            gas[c] = get(s, "ch4", 0) + get(s, "n2o", 0);
            double[] use = new double[2];
            for (int u = 0; u < 2; u++) {
                double t = u == 0 ? COALTON : OILTON;
                for (int j = 0; j < N; j++) use[u] += io[COAL + u][j][c] = eco[u][j][c] / t;
                use[u] += home[COAL + u][c] = ehome[u][c] / t;
            }
            // electricity
            double e = get(s, "kwh", 0.7 * kwh / kg * get(s, "gdp", 0) / Math.max(1, get(s, "pop", 1))) * get(s, "pop", 0) * KWH / 1e9;
            x[POWER][c] = e = Math.max(e, (io[COAL][POWER][c] + io[OIL][POWER][c]) / 0.6);
            io[POWER][HEAVY][c] = 0.30 * e; io[POWER][OTHER][c] = 0.40 * e; io[POWER][FARM][c] = 0.02 * e; home[POWER][c] = 0.28 * e;
            // trade in fuels: a country without deposits only re-exports
            double mx = get(s, "xg", 0) / 1e9, mm = get(s, "mg", 0) / 1e9, fx = mx * get(s, "xfuel", 0) / 100, fm = mm * get(s, "mfuel", 12) / 100;
            double rc = get(s, "rcoal", 0), ro = get(s, "roil", 0) + get(s, "rgas", 0);
            if (rc + ro < 0.05) { fm = Math.max(0, fm - fx); fx = 0; }
            x[COAL][c] = rc / 100 * g; ex[OIL][c] = fx; im[OIL][c] = fm; x[OIL][c] = use[1];
            home[OTHER][c] = use[0];
            use2[0] += use[0]; use2[1] += use[1];
        }
        // coal: output in line with the rents of coal, trade is the difference with use. For two countries the rents mislead.
        double rents = 0;
        for (double v : x[COAL]) rents += v;
        for (int c = 0; c < n; c++) {
            double use = home[OTHER][c], net = iso.get(c).equals("IND") ? -0.2 * use : iso.get(c).equals("USA") ? 0.15 * use : x[COAL][c] * use2[0] / rents - use;
            home[OTHER][c] = 0;
            ex[COAL][c] = Math.max(0, Math.min(net, 0.3 * gdp[c])); im[COAL][c] = Math.min(0.98 * use, Math.max(0, -net));
            ex[OIL][c] = Math.min(Math.max(0, ex[OIL][c] - ex[COAL][c]), 0.5 * gdp[c]); im[OIL][c] = Math.min(0.95 * x[OIL][c], Math.max(0, im[OIL][c] - im[COAL][c]));
        }
        for (int u = COAL; u <= OIL; u++) level(ex[u], im[u]);
        for (int c = 0; c < n; c++) {
            String s = iso.get(c);
            double g = gdp[c];
            for (int u = COAL; u <= OIL; u++) {
                double use = home[u][c];
                for (int j = 0; j < N; j++) use += io[u][j][c];
                x[u][c] = use - im[u][c] + ex[u][c];
            }
            // heavy goods: 30% of manufacturing, and more where exports of metals and chemicals ask for it, as in mining countries
            double xh = get(s, "xg", 0) / 1e9 * (get(s, "xmet", 4) + 0.25 * get(s, "xman", 50)) / 100, eh = io[POWER][HEAVY][c] + io[COAL][HEAVY][c] + io[OIL][HEAVY][c];
            double agr = get(s, "agr", 8) / 100 * g, hv = Math.max(0.30 * get(s, "man", 10) / 100 * g, Math.min(0.3 * g, xh / 0.7 * (1 - INPUT[HEAVY][0] - INPUT[HEAVY][1] - INPUT[HEAVY][2]) - eh));
            double[] va = new double[N];
            va[FARM] = agr; va[HEAVY] = hv;
            va[POWER] = x[POWER][c] * (1 - INPUT[POWER][2]) - io[COAL][POWER][c] - io[OIL][POWER][c];
            for (int u = COAL; u <= OIL; u++) va[u] = x[u][c] * (1 - INPUT[u][1] - INPUT[u][2]);
            va[OTHER] = Math.max(0.15 * g, g - agr - hv - va[POWER] - va[COAL] - va[OIL]);
            for (int j = 0; j <= HEAVY; j++) x[j][c] = (va[j] + io[POWER][j][c] + io[COAL][j][c] + io[OIL][j][c]) / (1 - INPUT[j][0] - INPUT[j][1] - INPUT[j][2]);
            gdp[c] = 0;
            for (int j = 0; j < N; j++) { gdp[c] += va[j]; for (int f = 0; f < 3; f++) fac[f][j][c] = SHARE[j][f] * va[j]; if (j != OTHER) for (int i = 0; i < 3; i++) io[i][j][c] = INPUT[j][i] * x[j][c]; }
            inv[c] = Math.min(45, Math.max(8, get(s, "inv", 24))) / 100 * gdp[c];
            // trade in goods and services
            double mx = get(s, "xg", 0) / 1e9, mm = get(s, "mg", 0) / 1e9, sx = Math.max(0, get(s, "x", 1.2e9 * mx) / 1e9 - mx), sm = Math.max(0, get(s, "m", 1.2e9 * mm) / 1e9 - mm);
            double[] a = {mx * (0.35 * get(s, "xfood", 15) + get(s, "xraw", 1.5)) / 100, mx * (get(s, "xmet", 4) + 0.25 * get(s, "xman", 50)) / 100};
            double[] b = {mm * (0.35 * get(s, "mfood", 14) + get(s, "mraw", 1.5)) / 100, mm * (get(s, "mmet", 4) + 0.25 * get(s, "mman", 65)) / 100};
            for (int i = 0; i < 2; i++) { ex[i][c] = Math.min(a[i], (i == HEAVY ? 0.7 : 0.5) * x[i][c]); im[i][c] = b[i]; }
            ex[OTHER][c] = Math.max(0, mx * (1 - get(s, "xfuel", 0) / 100) - a[0] - a[1]) + sx;
            im[OTHER][c] = Math.max(0, mm * (1 - get(s, "mfuel", 12) / 100) - b[0] - b[1]) + sm;
        }
        level(ex[FARM], im[FARM]);
        level(ex[HEAVY], im[HEAVY]);
        // other industries take half of the farm goods and 70% of the heavy goods that are left
        double[] left = {0.5, 0.7};
        for (int c = 0; c < n; c++) {
            for (int i = 0; i < 2; i++) { double q = x[i][c] + im[i][c] - ex[i][c]; for (int j = 0; j < N; j++) if (j != OTHER) q -= io[i][j][c]; io[i][OTHER][c] = left[i] * Math.max(0, q); }
            double va = 0;
            for (int f = 0; f < 3; f++) va += fac[f][OTHER][c];
            for (int i = 0; i < N; i++) if (i != OTHER) va += io[i][OTHER][c];
            x[OTHER][c] = va / (1 - INPUT[OTHER][2]);
            io[OTHER][OTHER][c] = INPUT[OTHER][2] * x[OTHER][c];
            ex[OTHER][c] = Math.min(ex[OTHER][c], 0.6 * x[OTHER][c]);
        }
        level(ex[OTHER], im[OTHER]);

        // trade between countries: less with distance, and in line with every country's exports and imports
        double[][] w = new double[n][n];
        for (int a = 0; a < n; a++) for (int b = 0; b < n; b++) if (a != b) w[a][b] = 1 / Math.max(200, distance(all.get(iso.get(a)), all.get(iso.get(b))));
        int[] g = new int[n];
        for (int c = 0; c < n; c++) g[c] = of.get(iso.get(c));
        double[][][] flow = new double[N][R][R];
        for (int i = 0; i < N; i++) {
            double[][] t = new double[n][];
            for (int a = 0; a < n; a++) t[a] = w[a].clone();
            if (i != POWER) for (int it = 0; it < 200; it++) {
                for (int a = 0; a < n; a++) { double z = 0; for (int b = 0; b < n; b++) z += t[a][b]; double k = z > 0 ? ex[i][a] / z : 0; for (int b = 0; b < n; b++) t[a][b] *= k; }
                for (int b = 0; b < n; b++) { double z = 0; for (int a = 0; a < n; a++) z += t[a][b]; double k = z > 0 ? im[i][b] / z : 0; for (int a = 0; a < n; a++) t[a][b] *= k; }
            }
            for (int a = 0; a < n; a++) {
                double out = 0;
                if (i != POWER) for (int b = 0; b < n; b++) { out += t[a][b]; flow[i][g[a]][g[b]] += t[a][b]; }
                flow[i][g[a]][g[a]] += x[i][a] - out;
            }
        }

        // regions
        double[][][] rio = new double[N][N][R], rfac = new double[3][N][R], reco = new double[2][N][R];
        double[][] rx = new double[N][R], rh = new double[N][R], reh = new double[2][R];
        double[] rinv = new double[R], rp = new double[R], rg = new double[R], rpop = new double[R];
        for (int c = 0; c < n; c++) {
            int r = g[c];
            for (int i = 0; i < N; i++) for (int j = 0; j < N; j++) rio[i][j][r] += io[i][j][c];
            for (int j = 0; j < N; j++) { rx[j][r] += x[j][c]; rh[j][r] += home[j][c]; for (int f = 0; f < 3; f++) rfac[f][j][r] += fac[f][j][c]; for (int u = 0; u < 2; u++) reco[u][j][r] += eco[u][j][c]; }
            for (int u = 0; u < 2; u++) reh[u][r] += ehome[u][c];
            rinv[r] += inv[c]; rp[r] += proc[c]; rg[r] += gas[c]; rpop[r] += pop[c];
        }
        double least = Double.MAX_VALUE;
        for (int r = 0; r < R; r++) { double y = 0; for (int j = 0; j < N; j++) for (int f = 0; f < 3; f++) y += rfac[f][j][r]; least = Math.min(least, y); }
        ten = Math.pow(10, Math.max(2, Math.min(7, 5 - Math.floor(Math.log10(Math.max(least, 1e-3))))));
        StringBuilder s = new StringBuilder("set r, s, o regions: " + String.join(" ", index.keySet()) + "\n" + SETS + "set anchor region whose budget is checked: " + index.keySet().iterator().next() + "\n");
        List<String> name = new ArrayList<>(index.keySet());
        s.append("par IO0(i,j,r) inputs in the base year:"); int at = s.length();
        for (int r = 0; r < R; r++) for (int j = 0; j < N; j++) for (int i = 0; i < N; i++) put(s, GOODS[i] + "." + GOODS[j] + "." + name.get(r), rio[i][j][r]); close(s, at);
        // consumption is what is left of supply; the last good closes the accounts to the last digit
        StringBuilder cons = new StringBuilder(), iv = new StringBuilder();
        for (int r = 0; r < R; r++) {
            double spent = 0;
            for (int i = 0; i < 3; i++) {
                double q = 0;
                for (int a = 0; a < R; a++) q += round(flow[i][a][r]);
                for (int j = 0; j < N; j++) q -= round(rio[i][j][r]);
                double ii = i == OTHER ? round(Math.min(rinv[r], 0.7 * q)) : 0;
                if (ii > 0) put(iv, name.get(r), ii);
                if (q - ii <= 0) throw new IllegalStateException("The data of " + name.get(r) + " leave no " + GOODS[i] + " goods for consumers. Join the region with others.");
                put(cons, GOODS[i] + "." + name.get(r), q - ii);
            }
            for (int i = POWER; i < N; i++) {
                double q = 0;
                for (int a = 0; a < R; a++) q += round(flow[i][a][r]);
                for (int j = 0; j < N; j++) q -= round(rio[i][j][r]);
                if (q < 0.5 / ten) { flow[i][r][r] = round(flow[i][r][r]) - q; q = 0; }       // rounding
                put(cons, GOODS[i] + "." + name.get(r), q);
            }
        }
        s.append("par C0(i,r) consumption in the base year:"); at = s.length(); s.append(cons); close(s, at);
        s.append("par I0(r) investment in the base year:"); at = s.length(); s.append(iv); close(s, at);
        s.append("par X0(i,s,r) sales by s to r in the base year:"); at = s.length();
        for (int i = 0; i < N; i++) for (int a = 0; a < R; a++) for (int b = 0; b < R; b++) put(s, GOODS[i] + "." + name.get(a) + "." + name.get(b), flow[i][a][b]); close(s, at);
        s.append("par share0(f,j,r) factor shares in value added in the base year:"); at = s.length();
        String[] fn = {"labour", "capital", "resource"};
        for (int r = 0; r < R; r++) for (int j = 0; j < N; j++) for (int f = 0; f < 3; f++) put(s, fn[f] + "." + GOODS[j] + "." + name.get(r), SHARE[j][f]); close(s, at);
        s.append("par ECO0(u,j,r) CO2 from fuel in the base year:"); at = s.length();
        for (int r = 0; r < R; r++) for (int j = 0; j < N; j++) for (int u = 0; u < 2; u++) put(s, GOODS[COAL + u] + "." + GOODS[j] + "." + name.get(r), reco[u][j][r]); close(s, at);
        s.append("par ECH0(u,r) CO2 from fuel used at home in the base year:"); at = s.length();
        for (int r = 0; r < R; r++) for (int u = 0; u < 2; u++) put(s, GOODS[COAL + u] + "." + name.get(r), reh[u][r]); close(s, at);
        s.append("par EPR0(r) CO2 from industrial processes in the base year:"); at = s.length(); for (int r = 0; r < R; r++) put(s, name.get(r), rp[r]); close(s, at);
        s.append("par EFA0(r) methane and nitrous oxide from farms in the base year:"); at = s.length(); for (int r = 0; r < R; r++) put(s, name.get(r), rg[r]); close(s, at);
        s.append("par POP(r) people in millions:"); at = s.length(); for (int r = 0; r < R; r++) put(s, name.get(r), rpop[r]); close(s, at);
        return s.toString();
    }

    private static final String SETS = "set i, j goods: farm heavy other power coal oilgas\nset u(i) fuels: coal oilgas\nset f factors: labour capital resource\n";

    private static double ten = 100;       // figures are rounded to 1/ten, finer for small countries
    private static double round(double v) { return Math.abs(v) < 0.5 / ten ? 0 : Math.round(v * ten) / ten; }
    private static void put(StringBuilder s, String key, double v) { v = round(v); if (v != 0) s.append(s.length() - s.lastIndexOf("\n") > 130 ? "\n   " : " ").append(key).append(' ').append(v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v)).append(','); }
    private static void close(StringBuilder s, int at) { if (s.charAt(s.length() - 1) == ',') s.setLength(s.length() - 1); s.append('\n'); }

    /** Scales exports so that the world sells as much as it buys. */
    private static void level(double[] ex, double[] im) {
        double a = 0, b = 0;
        for (int c = 0; c < ex.length; c++) { a += ex[c]; b += im[c]; }
        if (a > b) for (int c = 0; c < ex.length; c++) ex[c] *= b / a;
        else for (int c = 0; c < im.length; c++) im[c] *= a / b;
    }
    private static double distance(String[] a, String[] b) {
        try {
            double p = Math.toRadians(Double.parseDouble(a[2])), q = Math.toRadians(Double.parseDouble(b[2])), l = Math.toRadians(Double.parseDouble(a[3]) - Double.parseDouble(b[3]));
            return 6371 * Math.acos(Math.max(-1, Math.min(1, Math.sin(p) * Math.sin(q) + Math.cos(p) * Math.cos(q) * Math.cos(l))));
        } catch (RuntimeException e) { return 8000; }
    }

    private static final String SERIES = "gdp=NY.GDP.MKTP.CD pop=SP.POP.TOTL agr=NV.AGR.TOTL.ZS man=NV.IND.MANF.ZS inv=NE.GDI.TOTL.ZS x=NE.EXP.GNFS.CD m=NE.IMP.GNFS.CD xg=TX.VAL.MRCH.CD.WT mg=TM.VAL.MRCH.CD.WT "
            + "xfood=TX.VAL.FOOD.ZS.UN mfood=TM.VAL.FOOD.ZS.UN xraw=TX.VAL.AGRI.ZS.UN mraw=TM.VAL.AGRI.ZS.UN xmet=TX.VAL.MMTL.ZS.UN mmet=TM.VAL.MMTL.ZS.UN xman=TX.VAL.MANF.ZS.UN mman=TM.VAL.MANF.ZS.UN xfuel=TX.VAL.FUEL.ZS.UN mfuel=TM.VAL.FUEL.ZS.UN "
            + "co2pi=EN.GHG.CO2.PI.MT.CE.AR5 co2ic=EN.GHG.CO2.IC.MT.CE.AR5 co2ip=EN.GHG.CO2.IP.MT.CE.AR5 co2tr=EN.GHG.CO2.TR.MT.CE.AR5 co2bu=EN.GHG.CO2.BU.MT.CE.AR5 co2fe=EN.GHG.CO2.FE.MT.CE.AR5 ch4=EN.GHG.CH4.AG.MT.CE.AR5 n2o=EN.GHG.N2O.AG.MT.CE.AR5 "
            + "ecoal=EG.ELC.COAL.ZS egas=EG.ELC.NGAS.ZS eoil=EG.ELC.PETR.ZS kwh=EG.USE.ELEC.KH.PC rcoal=NY.GDP.COAL.RT.ZS roil=NY.GDP.PETR.RT.ZS rgas=NY.GDP.NGAS.RT.ZS";

    /** The latest value of every series in the seven years up to the base year. */
    private static void load(int year) {
        System.out.println("Reading 33 series for all countries from the World Bank ...");
        Table t;
        WDI.quiet(true);
        try { t = WDI.get("all", SERIES, year - 6, year); } finally { WDI.quiet(false); }
        data = new HashMap<>();
        for (String v : SERIES.split(" ")) {
            String c = v.substring(0, v.indexOf('='));
            for (int i = 0; i < t.rowCount(); i++) {
                if (t.column(c).isMissing(i)) continue;
                data.computeIfAbsent(t.stringColumn("iso3").get(i), k -> new HashMap<>());
                Map<String, Double> m = data.get(t.stringColumn("iso3").get(i));
                double y = ((NumericColumn<?>) t.column("year")).getDouble(i);
                if (y >= m.getOrDefault("@" + c, 0.0)) { m.put("@" + c, y); m.put(c, ((NumericColumn<?>) t.column(c)).getDouble(i)); }
            }
        }
        if (data.values().stream().noneMatch(m -> m.containsKey("gdp"))) throw new IllegalStateException("The World Bank sent no data for " + year + ".");
    }
}
