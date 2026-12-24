package njava.cge;

import java.util.*;

/**
 * Builds a social accounting matrix from the numbers a statistical office publishes: an input-output or use table, value added,
 * trade, taxes and final demand by sector, and payments between institutions.
 *
 * <pre>
 * Sam s = Sam.build("farm industry services").
 *     inputs("farm",     10, 25,  5).            // farm goods used by farms, industry, services
 *     inputs("industry", 12, 80, 30).
 *     inputs("services",  8, 40, 45).
 *     factor("labour", 45, 60, 110).
 *     factor("capital", 25, 55, 60).
 *     imports(8, 70, 15).tariffs(1, 9, 0).exports(20, 45, 10).
 *     consumption("rural", 40, 60, 50).consumption("urban", 25, 90, 110).
 *     government(0, 5, 60).investment(2, 60, 10).
 *     income("labour", "rural 40, urban 60").
 *     pay("gov", "urban", 25).                   // income tax
 *     make();
 * </pre>
 *
 * Every sector becomes an activity a_farm and a good c_farm. Savings follow from the other numbers. If uses and supply of a good
 * differ, check() says so and estimate() makes them fit.
 */
public final class SamBuilder {
    private final String[] s;
    private final Map<String, Map<String, Double>> cells = new LinkedHashMap<>();     // receives, pays
    private final List<String> factors = new ArrayList<>(), households = new ArrayList<>(), others = new ArrayList<>();
    private final Map<String, Map<String, Double>> shares = new LinkedHashMap<>();
    private double[][] make;

    SamBuilder(String[] sectors) { s = sectors; if (new HashSet<>(Arrays.asList(s)).size() < s.length) throw new IllegalArgumentException("A sector is there twice."); }

    private SamBuilder put(String to, String from, double v) { if (v != 0 || Double.isNaN(v)) cells.computeIfAbsent(to, k -> new LinkedHashMap<>()).merge(from, v, Double::sum); return this; }
    private double[] full(double[] v, String what) { if (v.length != s.length) throw new IllegalArgumentException(what + " needs " + s.length + " numbers, one for each of " + String.join(", ", s) + "."); return v; }
    private void known(String sector) { if (!Arrays.asList(s).contains(sector)) throw new IllegalArgumentException("There is no sector " + sector + ". The sectors are " + String.join(", ", s) + "."); }

    /** Goods of one sector used up by all sectors: one row of the input-output (use) table. */
    public SamBuilder inputs(String good, double... bySector) { known(good); full(bySector, "The use of " + good); for (int j = 0; j < s.length; j++) put("c_" + good, "a_" + s[j], bySector[j]); return this; }
    /** The whole use table: rows are goods, columns sectors. */
    public SamBuilder inputs(double[][] table) { if (table.length != s.length) throw new IllegalArgumentException("The table needs " + s.length + " rows."); for (int i = 0; i < s.length; i++) inputs(s[i], table[i]); return this; }
    /** Payments to a factor by sector: wages, profits, land rent. */
    public SamBuilder factor(String name, double... bySector) { if (!factors.contains(name)) factors.add(name); full(bySector, name); for (int j = 0; j < s.length; j++) put(name, "a_" + s[j], bySector[j]); return this; }
    /** What each activity (row) makes of each good (column), if sectors make more than their own good. */
    public SamBuilder makes(double[][] table) { make = table; return this; }
    /** Taxes on production by sector. */
    public SamBuilder productionTax(double... v) { full(v, "The production tax"); for (int j = 0; j < s.length; j++) put("tax_prod", "a_" + s[j], v[j]); return this; }
    /** Taxes on the sale of goods, such as VAT and excises. */
    public SamBuilder salesTax(double... v) { return goods("tax_sales", v, "The sales tax"); }
    /** Import duties by good. */
    public SamBuilder tariffs(double... v) { return goods("tax_imp", v, "The tariffs"); }
    /** Export taxes by good. */
    public SamBuilder exportTax(double... v) { return goods("tax_exp", v, "The export tax"); }
    /** Imports by good, before duties. */
    public SamBuilder imports(double... v) { return goods("row", v, "Imports"); }
    private SamBuilder goods(String to, double[] v, String what) { full(v, what); for (int j = 0; j < s.length; j++) put(to, "c_" + s[j], v[j]); return this; }
    /** Trade and transport margins on goods, earned by one sector: margins("services", 5, 20, 0). */
    public SamBuilder margins(String sector, double... v) { known(sector); double t = Arrays.stream(v).sum(); goods("margins", v, "The margins"); return put("c_" + sector, "margins", t); }
    /** Exports by good. */
    public SamBuilder exports(double... v) { return use("row", v, "Exports"); }
    /** Spending of a household group by good. */
    public SamBuilder consumption(String household, double... v) { if (!households.contains(household)) households.add(household); return use(household, v, "The consumption of " + household); }
    /** Government consumption by good. */
    public SamBuilder government(double... v) { return use("gov", v, "Government consumption"); }
    /** Investment by good, with changes in stocks. */
    public SamBuilder investment(double... v) { return use("s_i", v, "Investment"); }
    private SamBuilder use(String who, double[] v, String what) { full(v, what); for (int j = 0; j < s.length; j++) put("c_" + s[j], who, v[j]); return this; }
    /** Who earns a factor's income: income("labour", "rural 40, urban 60"). The numbers are shares or amounts. */
    public SamBuilder income(String factor, String whoGets) { shares.put(factor, Sam.pairs(whoGets)); return this; }
    /** Any other payment, such as a tax on income, a transfer or a remittance: pay("gov", "urban", 25) is money from urban to gov. */
    public SamBuilder pay(String to, String from, double amount) { return put(to, from, amount); }

    /** The matrix. Savings close the accounts of households, government, companies and the rest of the world. */
    public Sam make() {
        if (factors.isEmpty()) throw new IllegalArgumentException("Give at least one factor: factor(\"labour\", ...).");
        if (households.isEmpty()) throw new IllegalArgumentException("Give the spending of at least one household: consumption(\"households\", ...).");
        LinkedHashSet<String> n = new LinkedHashSet<>();
        for (String x : s) n.add("a_" + x);
        for (String x : s) n.add("c_" + x);
        if (cells.containsKey("margins")) n.add("margins");
        n.addAll(factors);
        n.addAll(households);
        shares.values().forEach(m -> m.keySet().forEach(k -> { if (!k.equals("gov") && !k.equals("row")) n.add(k); }));
        cells.forEach((to, m) -> { if (!Set.of("gov", "s_i", "row").contains(to) && !to.startsWith("tax_")) n.add(to); m.keySet().forEach(k -> { if (!Set.of("gov", "s_i", "row").contains(k) && !k.startsWith("tax_")) n.add(k); }); });
        n.add("gov");
        cells.keySet().stream().filter(k -> k.startsWith("tax_")).forEach(n::add);
        n.add("s_i");
        n.add("row");
        Sam x = Sam.blank(String.join(" ", n));
        cells.forEach((to, m) -> m.forEach((from, v) -> x.v[x.at(to)][x.at(from)] += v));
        // output: all that an activity pays
        for (int j = 0; j < s.length; j++) {
            double cost = x.payments("a_" + s[j]);
            if (make == null) x.v[x.at("a_" + s[j])][x.at("c_" + s[j])] = cost;
            else for (int i = 0; i < s.length; i++) x.v[x.at("a_" + s[j])][x.at("c_" + s[i])] = make[j][i];
        }
        for (String t : n) if (t.startsWith("tax_")) x.v[x.at("gov")][x.at(t)] += x.receipts(t) - x.payments(t);
        double spent = 0;
        for (String h : households) spent += x.payments(h);
        for (String f : factors) {
            double y = x.receipts(f) - x.payments(f), t = 0;
            Map<String, Double> m = shares.get(f);
            if (m == null) { m = new LinkedHashMap<>(); for (String h : households) m.put(h, x.payments(h) / spent); }     // like their spending
            for (double z : m.values()) t += z;
            for (Map.Entry<String, Double> e : m.entrySet()) x.v[x.at(e.getKey())][x.at(f)] += y * e.getValue() / t;
        }
        // savings close every institution
        Set<String> skip = new HashSet<>(factors);
        skip.addAll(List.of("s_i", "margins"));
        for (String a : n) if (!a.startsWith("a_") && !a.startsWith("c_") && !a.startsWith("tax_") && !skip.contains(a)) x.v[x.at("s_i")][x.at(a)] += round(x.receipts(a) - x.payments(a));
        return x.told("sector data; savings follow from the other numbers");
    }
    private static double round(double v) { return Math.abs(v) < 1e-9 ? 0 : v; }

    private static final List<String> KEYS = List.of("consumption", "government", "investment", "exports", "imports", "wages", "intermediate", "production tax", "sales tax", "tariffs", "export tax", "income tax", "transfers", "remittances", "profits abroad", "aid");

    static Sam macro(String values) {
        Map<String, Double> m = Sam.pairs(values.replace("indirect taxes", "sales tax").replace("indirect tax ", "sales tax "));
        for (String k : m.keySet()) if (!KEYS.contains(k)) throw new IllegalArgumentException("Not known: " + k + ". There are: " + String.join(", ", KEYS) + ".");
        for (String k : List.of("consumption", "government", "investment", "exports", "imports", "wages")) if (!m.containsKey(k)) throw new IllegalArgumentException("The value of " + k + " is missing.");
        java.util.function.ToDoubleFunction<String> g = k -> m.getOrDefault(k, 0.0);
        double gdp = g.applyAsDouble("consumption") + g.applyAsDouble("government") + g.applyAsDouble("investment") + g.applyAsDouble("exports") - g.applyAsDouble("imports");
        double va = gdp - g.applyAsDouble("production tax") - g.applyAsDouble("sales tax") - g.applyAsDouble("tariffs") - g.applyAsDouble("export tax"), cap = va - g.applyAsDouble("wages");
        if (cap < 0) throw new IllegalArgumentException("Wages are larger than value added, which is " + CgeResult.num(va) + ".");
        Sam x = Sam.blank("act com lab cap hhd gov " + (m.containsKey("production tax") ? "tax_prod " : "") + (m.containsKey("sales tax") ? "tax_sales " : "") + (m.containsKey("tariffs") ? "tax_imp " : "") + (m.containsKey("export tax") ? "tax_exp " : "") + (m.containsKey("income tax") ? "tax_inc " : "") + "s_i row");
        double[][] v = x.v;
        cell(x, "com", "act", g.applyAsDouble("intermediate"));
        cell(x, "lab", "act", g.applyAsDouble("wages"));
        cell(x, "cap", "act", cap);
        String[][] tax = {{"production tax", "tax_prod", "act"}, {"sales tax", "tax_sales", "com"}, {"tariffs", "tax_imp", "com"}, {"export tax", "tax_exp", "com"}, {"income tax", "tax_inc", "hhd"}};
        for (String[] t : tax) if (m.containsKey(t[0])) { cell(x, t[1], t[2], m.get(t[0])); cell(x, "gov", t[1], m.get(t[0])); }
        cell(x, "act", "com", x.payments("act"));
        cell(x, "row", "com", g.applyAsDouble("imports"));
        cell(x, "com", "hhd", g.applyAsDouble("consumption"));
        cell(x, "com", "gov", g.applyAsDouble("government"));
        cell(x, "com", "s_i", g.applyAsDouble("investment"));
        cell(x, "com", "row", g.applyAsDouble("exports"));
        cell(x, "row", "cap", g.applyAsDouble("profits abroad"));
        cell(x, "hhd", "lab", g.applyAsDouble("wages"));
        cell(x, "hhd", "cap", cap - g.applyAsDouble("profits abroad"));
        cell(x, "hhd", "gov", g.applyAsDouble("transfers"));
        cell(x, "hhd", "row", g.applyAsDouble("remittances"));
        cell(x, "gov", "row", g.applyAsDouble("aid"));
        for (String a : new String[]{"hhd", "gov", "row"}) cell(x, "s_i", a, round(x.receipts(a) - x.payments(a)));
        return x.told("national accounts; profits and savings follow from the other numbers");
    }
    private static void cell(Sam x, String to, String from, double v) { if (v != 0) x.v[x.at(to)][x.at(from)] = v; }
}
