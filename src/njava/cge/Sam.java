package njava.cge;

import njava.Out;
import tech.tablesaw.api.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.stream.*;

/**
 * A social accounting matrix: rows receive, columns pay, and every account's receipts equal its payments.
 *
 * <pre>
 * Sam s = Sam.read("sam.csv");                                  // from a file (.csv or .xlsx)
 * Sam s = Sam.parse("      farm shop\nfarm  0 5\nshop  5 0");   // typed in, ? for unknown cells
 * Sam s = Sam.build("farm industry services"). ... .make();     // from input-output tables and national accounts
 * Sam s = Sam.macro("consumption 60, government 15, ...");      // from national accounts alone
 * s.check();  s.complete();  s.balance();  s.estimate(). ... .solve();
 * </pre>
 *
 * A matrix never changes: every method returns a new one.
 */
public final class Sam {
    final String[] n;
    final double[][] v;         // NaN stands for unknown
    private final Map<String, Integer> pos = new LinkedHashMap<>();
    /** What was done to the matrix, for print(). */
    private String story = "";

    Sam(String[] names, double[][] values) {
        n = names; v = values;
        for (int i = 0; i < n.length; i++) if (pos.put(n[i], i) != null) throw new IllegalArgumentException("The account " + n[i] + " is there twice.");
    }

    // ------------------------------------------------------------------ making one

    /** An empty matrix with these accounts, to be filled with set() and add(). */
    public static Sam blank(String accounts) { String[] a = words(accounts); return new Sam(a, new double[a.length][a.length]); }

    /** From names and rows of numbers. */
    public static Sam of(String accounts, double[]... rows) {
        String[] a = words(accounts);
        if (rows.length != a.length) throw new IllegalArgumentException(a.length + " accounts need " + a.length + " rows, not " + rows.length + ".");
        for (int i = 0; i < a.length; i++) if (rows[i].length != a.length) throw new IllegalArgumentException("The row of " + a[i] + " has " + rows[i].length + " numbers instead of " + a.length + ".");
        return new Sam(a, copy(rows));
    }

    /** From a table whose first column names the accounts. */
    public static Sam of(Table t) {
        List<String[]> r = new ArrayList<>();
        r.add(t.columnNames().toArray(new String[0]));
        for (int i = 0; i < t.rowCount(); i++) { String[] x = new String[t.columnCount()]; for (int j = 0; j < x.length; j++) x[j] = t.column(j).isMissing(i) ? "" : t.get(i, j).toString(); r.add(x); }
        return grid(r, "the table");
    }

    /** From text: the first line names the accounts that pay, every other line an account and its receipts. "." is zero and "?" is unknown. */
    public static Sam parse(String text) {
        List<String[]> r = new ArrayList<>();
        for (String l : text.split("\\R")) if (!l.isBlank()) r.add(l.trim().split("\\s*[,\\t|]\\s*|\\s+"));
        if (r.isEmpty()) throw new IllegalArgumentException("The text is empty.");
        if (r.size() > 1 && r.get(0).length == r.get(1).length - 1) { String[] h = new String[r.get(0).length + 1]; h[0] = ""; System.arraycopy(r.get(0), 0, h, 1, h.length - 1); r.set(0, h); }
        for (int i = 1; i < r.size(); i++) if (r.get(i).length != r.get(0).length) throw new IllegalArgumentException("The row of " + r.get(i)[0] + " has " + (r.get(i).length - 1) + " numbers, the first line has " + (r.get(0).length - 1) + " accounts.");
        return grid(r, "the text");
    }

    /** The file itself or, for a bare name, the first file with that name in the working folder or in Documents and the folders below. */
    private static Path find(String file) {
        Path p = Path.of(file);
        if (Files.exists(p)) return p;
        if (p.getParent() == null) for (Path d : List.of(Path.of("").toAbsolutePath(), Path.of(System.getProperty("user.home"), "Documents"), Path.of(System.getProperty("user.home"), "OneDrive", "Documents"))) {
            Path[] hit = {null};
            try {
                if (Files.isDirectory(d)) Files.walkFileTree(d, EnumSet.noneOf(FileVisitOption.class), 6, new SimpleFileVisitor<>() {
                    @Override public FileVisitResult visitFile(Path f, java.nio.file.attribute.BasicFileAttributes a) { if (f.getFileName().toString().equalsIgnoreCase(file) && a.isRegularFile()) { hit[0] = f; return FileVisitResult.TERMINATE; } return FileVisitResult.CONTINUE; }
                    @Override public FileVisitResult visitFileFailed(Path f, IOException e) { return FileVisitResult.CONTINUE; }
                });
            } catch (IOException e) { continue; }
            if (hit[0] != null) { System.out.println("Reading " + hit[0]); return hit[0]; }
        }
        throw new IllegalArgumentException("There is no file " + file + (p.getParent() == null ? " in this folder, in Documents or in the folders below." : "."));
    }

    /** From a .csv or .xlsx file: accounts in the first row and in the first column. For a bare file name, Documents and its folders are searched. */
    public static Sam read(String file) { return read(file, null); }
    /** From one sheet of an Excel file. */
    public static Sam read(String name, String sheet) {
        String file = name;
        Path p = find(file);
        file = p.toString();
        List<String[]> r = new ArrayList<>();
        try {
            if (file.toLowerCase().matches(".*\\.xls[xm]?")) {
                try (org.apache.poi.ss.usermodel.Workbook w = org.apache.poi.ss.usermodel.WorkbookFactory.create(p.toFile(), null, true)) {
                    org.apache.poi.ss.usermodel.Sheet s = sheet == null ? w.getSheetAt(0) : w.getSheet(sheet);
                    if (s == null) { List<String> l = new ArrayList<>(); w.sheetIterator().forEachRemaining(x -> l.add(x.getSheetName())); throw new IllegalArgumentException("There is no sheet " + sheet + ". The file has: " + String.join(", ", l) + "."); }
                    int width = 0;
                    for (org.apache.poi.ss.usermodel.Row q : s) width = Math.max(width, q.getLastCellNum());
                    for (int i = 0; i <= s.getLastRowNum(); i++) {
                        String[] x = new String[width];
                        for (int j = 0; j < width; j++) x[j] = cell(s.getRow(i) == null ? null : s.getRow(i).getCell(j));
                        r.add(x);
                    }
                }
            } else {
                List<String> l = Files.readAllLines(p, java.nio.charset.StandardCharsets.ISO_8859_1);
                char sep = l.isEmpty() ? ',' : l.get(0).chars().filter(c -> c == ';').count() > l.get(0).chars().filter(c -> c == ',').count() ? ';' : l.get(0).indexOf('\t') >= 0 ? '\t' : ',';
                for (String q : l) if (!q.isBlank()) r.add(csv(q.replace("\u00ef\u00bb\u00bf", ""), sep));
            }
        } catch (IOException e) { throw new IllegalArgumentException("The file " + file + " could not be read: " + e.getMessage()); }
        return grid(r, file);
    }
    private static String cell(org.apache.poi.ss.usermodel.Cell c) {
        if (c == null) return "";
        org.apache.poi.ss.usermodel.CellType t = c.getCellType() == org.apache.poi.ss.usermodel.CellType.FORMULA ? c.getCachedFormulaResultType() : c.getCellType();
        return switch (t) { case NUMERIC -> String.valueOf(c.getNumericCellValue()); case STRING -> c.getStringCellValue().strip(); default -> ""; };
    }
    private static String[] csv(String l, char sep) {
        List<String> r = new ArrayList<>();
        StringBuilder b = new StringBuilder();
        boolean q = false;
        for (char c : l.toCharArray()) { if (c == '"') q = !q; else if (c == sep && !q) { r.add(b.toString().strip()); b.setLength(0); } else b.append(c); }
        r.add(b.toString().strip());
        return r.toArray(new String[0]);
    }

    /** Finds the matrix in a grid of cells: the header row is the first whose names come back in the column on its left. */
    private static Sam grid(List<String[]> r, String what) {
        for (int h = 0; h < Math.min(r.size(), 30); h++) for (int c0 = 0; c0 < Math.min(r.get(h).length, 6); c0++) {
            Map<String, Integer> row = new HashMap<>();
            for (int i = h + 1; i < r.size(); i++) if (c0 < r.get(i).length && r.get(i)[c0] != null && !r.get(i)[c0].isBlank()) row.putIfAbsent(r.get(i)[c0].strip().toLowerCase(), i);
            List<String> names = new ArrayList<>();
            List<Integer> cs = new ArrayList<>(), rs = new ArrayList<>();
            List<String> lost = new ArrayList<>();
            for (int c = c0 + 1; c < r.get(h).length; c++) {
                String a = r.get(h)[c] == null ? "" : r.get(h)[c].strip();
                if (a.isEmpty()) continue;
                Integer i = row.get(a.toLowerCase());
                if (a.toLowerCase().matches("tot(al)?s?|sum|difference|diff|check")) continue;
                if (i == null) { lost.add(a); continue; }
                names.add(a); cs.add(c); rs.add(i);
            }
            if (names.size() < 2 || names.size() < lost.size()) continue;
            if (!lost.isEmpty()) throw new IllegalArgumentException("These accounts have a column but no row in " + what + ": " + String.join(", ", lost) + ".");
            for (String k : row.keySet()) if (!k.matches("tot(al)?s?|sum|difference|diff|check") && names.stream().noneMatch(x -> x.equalsIgnoreCase(k)) && row.get(k) < Collections.max(rs)) throw new IllegalArgumentException("The account " + r.get(row.get(k))[c0].strip() + " has a row but no column in " + what + ".");
            double[][] v = new double[names.size()][names.size()];
            for (int i = 0; i < v.length; i++) for (int j = 0; j < v.length; j++) { String[] q = r.get(rs.get(i)); v[i][j] = number(cs.get(j) < q.length ? q[cs.get(j)] : "", names.get(i), names.get(j)); }
            return new Sam(names.toArray(new String[0]), v);
        }
        throw new IllegalArgumentException("No social accounting matrix was found in " + what + ". The accounts must stand in one row and, with the same names, in the column on its left.");
    }
    private static double number(String s, String row, String col) {
        s = s == null ? "" : s.strip();
        if (s.isEmpty() || s.equals(".") || s.equals("-")) return 0;
        if (s.equals("?") || s.equalsIgnoreCase("NA")) return Double.NaN;
        try { return Double.parseDouble(s.replace(" ", "").replaceAll(",(?=\\d{3}(\\D|$))", "")); } catch (NumberFormatException e) { throw new IllegalArgumentException("The payment of " + col + " to " + row + " is not a number: " + s); }
    }

    /** Starts a matrix from input-output tables, factor payments, trade, taxes and spending by sector. */
    public static SamBuilder build(String sectors) { return new SamBuilder(words(sectors)); }

    /**
     * A small matrix of the whole economy from national accounts, for example
     * macro("consumption 60, government 15, investment 25, exports 30, imports 32, wages 45, sales tax 6, tariffs 2, income tax 9").
     * Profits and the savings of households, government and the rest of the world follow from the accounts.
     */
    public static Sam macro(String values) { return SamBuilder.macro(values); }

    /** A small matrix of a country from the World Bank's World Development Indicators (needs the internet and the package wdi). */
    public static Sam country(String iso3, int year) { return SamData.country(iso3, year, 0.5); }
    /** The same with your own share of wages in value added (0.5 when not given). */
    public static Sam country(String iso3, int year, double wageShare) { return SamData.country(iso3, year, wageShare); }

    // ------------------------------------------------------------------ cells

    static String[] words(String s) { return Arrays.stream(s.trim().split("[\\s,;]+")).map(w -> w.length() > 1 && (w.charAt(0) == '\'' || w.charAt(0) == '"') ? w.substring(1, w.length() - 1) : w).filter(w -> !w.isEmpty()).toArray(String[]::new); }
    static double[][] copy(double[][] a) { return Arrays.stream(a).map(double[]::clone).toArray(double[][]::new); }
    int at(String a) {
        Integer i = pos.get(a);
        if (i == null) { String c = State.near(a, pos.keySet()); throw new IllegalArgumentException("The matrix has no account " + a + (c == null ? ". It has: " + State.shorten(Arrays.asList(n)) + "." : ". Did you mean " + c + "?")); }
        return i;
    }
    /** Accounts by name. "a_*" stands for every account whose name starts with a_, and * for all. */
    int[] pick(String names) {
        List<Integer> l = new ArrayList<>();
        for (String w : words(names)) {
            if (!w.contains("*")) { l.add(at(w)); continue; }
            String re = w.replace(".", "\\.").replace("*", ".*");
            int k = l.size();
            for (int i = 0; i < n.length; i++) if (n[i].matches(re) && !l.contains(i)) l.add(i);
            if (l.size() == k) throw new IllegalArgumentException("No account fits " + w + ".");
        }
        return l.stream().mapToInt(i -> i).toArray();
    }

    /** Names of the accounts. */
    public List<String> accounts() { return List.of(n); }
    /** Whether there is an account with this name. */
    public boolean has(String account) { return pos.containsKey(account); }
    /** What the row accounts receive from the column accounts. Several names add up: get("lab cap", "a_*"). */
    public double get(String rows, String columns) { double s = 0; for (int i : pick(rows)) for (int j : pick(columns)) s += v[i][j]; return s; }
    /** What an account receives in all. */
    public double receipts(String account) { return Arrays.stream(v[at(account)]).sum(); }
    /** What an account pays in all. */
    public double payments(String account) { int j = at(account); double s = 0; for (double[] r : v) s += r[j]; return s; }
    /** The numbers, rows receive and columns pay. */
    public double[][] values() { return copy(v); }

    Sam told(String what) { story = what; return this; }
    private Sam as(double[][] w, String what) { Sam s = new Sam(n, w); s.story = story.isEmpty() ? what : what.isEmpty() ? story : story + "; " + what; return s; }
    /** One cell with another value: what row receives from column. Double.NaN marks it as unknown. */
    public Sam set(String row, String column, double value) { double[][] w = copy(v); w[at(row)][at(column)] = value; return as(w, ""); }
    /** One cell with something added. */
    public Sam add(String row, String column, double value) { double[][] w = copy(v); w[at(row)][at(column)] += value; return as(w, ""); }
    /** One column, all its cells named: column("farm", "labour 40, capital 25"). */
    public Sam column(String account, String cells) { double[][] w = copy(v); int j = at(account); pairs(cells).forEach((k, x) -> w[at(k)][j] = x); return as(w, ""); }
    /** One row, all its cells named: row("labour", "farm 40, industry 60"). */
    public Sam row(String account, String cells) { double[][] w = copy(v); int i = at(account); pairs(cells).forEach((k, x) -> w[i][at(k)] = x); return as(w, ""); }
    static Map<String, Double> pairs(String t) {
        Map<String, Double> m = new LinkedHashMap<>();
        for (String p : t.split("[,;\\n]+")) {
            p = p.strip();
            if (p.isEmpty()) continue;
            int c = Math.max(p.lastIndexOf(' '), p.lastIndexOf('='));
            if (c < 0) throw new IllegalArgumentException("Write names and numbers like this: farm 40, industry 60. Not understood: " + p);
            String s = p.substring(c + 1).strip();
            try { if (m.put(p.substring(0, c).replace("=", "").strip(), s.equals("?") ? Double.NaN : Double.parseDouble(s)) != null) throw new IllegalArgumentException("Given twice: " + p); } catch (NumberFormatException e) { throw new IllegalArgumentException("Not a number: " + s + " in " + p); }
        }
        return m;
    }
    /** All values times a number, for example 0.001 to go from millions to billions. */
    public Sam scale(double by) { double[][] w = copy(v); for (double[] r : w) for (int j = 0; j < r.length; j++) r[j] *= by; return as(w, ""); }
    /** Other names: rename("CAP=capital, LAB=labour"). */
    public Sam rename(String pairs) {
        String[] m = n.clone();
        for (String p : pairs.split("[,;\\n]+")) if (!p.isBlank()) { String[] q = p.split("="); if (q.length != 2) throw new IllegalArgumentException("Write old=new, old=new."); m[at(q[0].strip())] = q[1].strip(); }
        return new Sam(m, copy(v));
    }
    /** Accounts in another order. Accounts that are left out must be empty. */
    public Sam order(String accounts) {
        int[] p = pick(accounts);
        Set<Integer> in = new HashSet<>();
        for (int i : p) in.add(i);
        for (int i = 0; i < n.length; i++) if (!in.contains(i)) for (int j = 0; j < n.length; j++) if (v[i][j] != 0 || v[j][i] != 0) throw new IllegalArgumentException("The account " + n[i] + " is not empty. Add it to another one with aggregate() first.");
        return new Sam(Arrays.stream(p).mapToObj(i -> n[i]).toArray(String[]::new), Arrays.stream(p).mapToObj(i -> Arrays.stream(p).mapToDouble(j -> v[i][j]).toArray()).toArray(double[][]::new));
    }
    /** Without the accounts that have neither receipts nor payments. */
    public Sam dropEmpty() { return order(IntStream.range(0, n.length).filter(i -> { for (int j = 0; j < n.length; j++) if (v[i][j] != 0 || v[j][i] != 0) return true; return false; }).mapToObj(i -> n[i]).collect(Collectors.joining(" "))); }

    /**
     * Adds accounts up: aggregate("food = maize wheat; hh = hh1 hh2"). Names may use *: "food = c_ma* c_wh*".
     * Accounts not mentioned stay as they are.
     */
    public Sam aggregate(String groups) {
        String[] to = n.clone();
        boolean[] done = new boolean[n.length];
        for (String g : groups.split("[;\\n]+")) if (!g.isBlank()) {
            String[] q = g.split("=", 2);
            if (q.length != 2) throw new IllegalArgumentException("Write new = old old; new = old. Not understood: " + g.strip());
            for (int i : pick(q[1])) { if (done[i]) throw new IllegalArgumentException("The account " + n[i] + " is in two groups."); done[i] = true; to[i] = q[0].strip(); }
        }
        List<String> l = new ArrayList<>(new LinkedHashSet<>(Arrays.asList(to)));
        double[][] w = new double[l.size()][l.size()];
        for (int i = 0; i < n.length; i++) for (int j = 0; j < n.length; j++) w[l.indexOf(to[i])][l.indexOf(to[j])] += v[i][j];
        return new Sam(l.toArray(new String[0]), w);
    }

    /** Divides one account into several by fixed shares: split("hhd", "rural 0.3, urban 0.7"). Rows and columns are split alike. */
    public Sam split(String account, String shares) {
        int k = at(account);
        Map<String, Double> m = pairs(shares);
        double t = m.values().stream().mapToDouble(d -> d).sum();
        List<String> l = new ArrayList<>();
        List<Integer> from = new ArrayList<>();
        List<Double> s = new ArrayList<>();
        for (int i = 0; i < n.length; i++) if (i == k) m.forEach((a, x) -> { l.add(a); from.add(k); s.add(x / t); }); else { l.add(n[i]); from.add(i); s.add(1.0); }
        double[][] w = new double[l.size()][l.size()];
        for (int i = 0; i < w.length; i++) for (int j = 0; j < w.length; j++) w[i][j] = v[from.get(i)][from.get(j)] * s.get(i) * s.get(j);
        return new Sam(l.toArray(new String[0]), w);
    }

    /**
     * Divides the activity account act and the commodity account com of a macro matrix into sectors, in proportion:
     * sectors("farm 20, industry 35, services 45"). The accounts become a_farm, c_farm and so on, and each activity makes its own good.
     * Put better numbers in with set() and add(), then let estimate() make them fit.
     */
    public Sam sectors(String shares) {
        Map<String, Double> m = pairs(shares);
        double t = m.values().stream().mapToDouble(d -> d).sum();
        Sam x = split("act", m.entrySet().stream().map(e -> "a_" + e.getKey() + " " + e.getValue()).collect(Collectors.joining(","))).split("com", m.entrySet().stream().map(e -> "c_" + e.getKey() + " " + e.getValue()).collect(Collectors.joining(",")));
        double out = get("act", "com");
        for (String i : m.keySet()) for (String j : m.keySet()) x.v[x.at("a_" + i)][x.at("c_" + j)] = i.equals(j) ? out * m.get(i) / t : 0;
        return x;
    }

    /** Moves negative payments to the other side of the matrix as positive ones, so that a subsidy becomes a payment by the government. */
    public Sam clean() {
        double[][] w = copy(v);
        for (int i = 0; i < n.length; i++) for (int j = 0; j < n.length; j++) if (v[i][j] < 0 && i != j) { w[i][j] -= v[i][j]; w[j][i] -= v[i][j]; }
        return as(w, "negative payments moved");
    }

    // ------------------------------------------------------------------ is it balanced?

    /** Receipts minus payments of every account. */
    public double[] gaps() { double[] g = new double[n.length]; for (int i = 0; i < n.length; i++) for (int j = 0; j < n.length; j++) { g[i] += v[i][j]; g[j] -= v[i][j]; } return g; }
    double total() { double s = 0; for (double[] r : v) for (double x : r) s += Double.isNaN(x) ? 0 : Math.abs(x); return s; }
    /** Whether receipts equal payments everywhere, up to a millionth of the average account. */
    public boolean balanced() { double t = 1e-6 * total() / n.length; for (double g : gaps()) if (!(Math.abs(g) <= t)) return false; return true; }

    /** Prints what is unbalanced, unknown, negative or empty. Returns whether the matrix is ready for a model. */
    public boolean check() {
        double[] g = gaps();
        List<String[]> r = new ArrayList<>();
        List<String> unknown = new ArrayList<>(), neg = new ArrayList<>(), empty = new ArrayList<>();
        double t = 1e-6 * total() / n.length;
        for (int i = 0; i < n.length; i++) {
            double in = 0, out = 0;
            boolean any = false;
            for (int j = 0; j < n.length; j++) {
                if (Double.isNaN(v[i][j])) unknown.add(n[j] + " to " + n[i]);
                if (v[i][j] < 0) neg.add(n[j] + " to " + n[i] + " (" + CgeResult.num(v[i][j]) + ")");
                in += v[i][j]; out += v[j][i];
                any |= v[i][j] != 0 || v[j][i] != 0;
            }
            if (!any) empty.add(n[i]);
            if (Math.abs(g[i]) > t) r.add(new String[]{n[i], CgeResult.num(in), CgeResult.num(out), CgeResult.num(g[i]), CgeResult.f(100 * g[i] / Math.max(Math.abs(in), Math.abs(out)), 2)});
        }
        StringBuilder o = new StringBuilder(Out.title("Social accounting matrix: check")).append('\n').append(Out.kv("accounts", String.valueOf(n.length), "payments", CgeResult.num(total()))).append('\n');
        if (!r.isEmpty()) o.append(Out.section("Accounts that do not balance")).append('\n').append(Out.block(new String[]{"account", "receipts", "payments", "gap", "gap %"}, r.toArray(new String[0][]), new boolean[]{false, true, true, true, true}, 1)).append('\n');
        if (!unknown.isEmpty()) o.append(Out.reading(unknown.size() + " payments are unknown: " + State.shorten(unknown.stream().map(s -> s + ",").toList()).replaceAll(",$", "") + ". complete() finds those that follow from the rest, estimate() the others.")).append('\n');
        if (!neg.isEmpty()) o.append(Out.reading("Negative payments: " + String.join(", ", neg.subList(0, Math.min(8, neg.size()))) + (neg.size() > 8 ? " ..." : "") + ".")).append('\n');
        if (!empty.isEmpty()) o.append(Out.reading("Empty accounts: " + String.join(" ", empty) + ".")).append('\n');
        boolean ok = r.isEmpty() && unknown.isEmpty();
        o.append(Out.reading(ok ? "Every account receives as much as it pays." : r.isEmpty() ? "The rest balances." : "balance() or estimate() closes the gaps."));
        Out.print(o);
        return ok;
    }

    // ------------------------------------------------------------------ filling and balancing

    /** Fills the unknown cells that follow from the others, because every account must balance. The rest stays unknown. */
    public Sam complete() {
        List<int[]> u = new ArrayList<>();
        for (int i = 0; i < n.length; i++) for (int j = 0; j < n.length; j++) if (Double.isNaN(v[i][j])) u.add(new int[]{i, j});
        if (u.isEmpty()) return this;
        int m = u.size();
        double[][] a = new double[n.length][m + 1];
        for (int i = 0; i < n.length; i++) for (int j = 0; j < n.length; j++) if (!Double.isNaN(v[i][j])) { a[i][m] -= v[i][j]; a[j][m] += v[i][j]; }
        for (int k = 0; k < m; k++) { int[] c = u.get(k); if (c[0] != c[1]) { a[c[0]][k] += 1; a[c[1]][k] -= 1; } }
        int row = 0;
        int[] lead = new int[n.length];
        for (int c = 0; c < m && row < n.length; c++) {
            int p = row;
            for (int i = row; i < n.length; i++) if (Math.abs(a[i][c]) > Math.abs(a[p][c])) p = i;
            if (Math.abs(a[p][c]) < 1e-9) continue;
            double[] t = a[row]; a[row] = a[p]; a[p] = t;
            double d = a[row][c];
            for (int j = 0; j <= m; j++) a[row][j] /= d;
            for (int i = 0; i < n.length; i++) if (i != row && a[i][c] != 0) { double f = a[i][c]; for (int j = 0; j <= m; j++) a[i][j] -= f * a[row][j]; }
            lead[row++] = c;
        }
        double[][] w = copy(v);
        int found = 0;
        for (int i = 0; i < row; i++) {
            boolean alone = true;
            for (int j = 0; j < m; j++) if (j != lead[i] && Math.abs(a[i][j]) > 1e-9) alone = false;
            if (alone) { int[] c = u.get(lead[i]); w[c[0]][c[1]] = Math.abs(a[i][m]) < 1e-9 ? 0 : a[i][m]; found++; }
        }
        return as(w, found + " of " + m + " unknown payments found from the balances");
    }

    /** Closes all gaps and changes the cells as little as possible in the sense of cross entropy. Zeros and signs stay. */
    public Sam balance() { return estimate().solve(); }
    /** Bi-proportional balancing (RAS): every account ends at the average of its receipts and payments. */
    public Sam ras() { double[] t = new double[n.length]; for (int i = 0; i < n.length; i++) t[i] = (receipts(n[i]) + payments(n[i])) / 2; return ras(t); }
    /** RAS with a given total for every account, in the order of accounts(). */
    public Sam ras(double... totals) {
        if (totals.length != n.length) throw new IllegalArgumentException("RAS needs one total for each of the " + n.length + " accounts.");
        SamEstimate e = estimate();
        for (int i = 0; i < n.length; i++) e.total(n[i], totals[i]);
        return e.solve();
    }
    /** Starts an estimation: known totals, cells to keep, how far each number is trusted. */
    public SamEstimate estimate() { return new SamEstimate(this); }

    // ------------------------------------------------------------------ reading it

    /** Each payment as a share of what its account pays. */
    public double[][] shares() { double[][] a = new double[n.length][n.length]; for (int j = 0; j < n.length; j++) { double p = payments(n[j]); if (p != 0) for (int i = 0; i < n.length; i++) a[i][j] = v[i][j] / p; } return a; }

    /** Prints the matrix, with totals. */
    public void print() { print(null); }
    /** Prints a part of the matrix: print("a_*") shows the columns of the activities. */
    public void print(String columns) {
        int[] c = columns == null ? IntStream.range(0, n.length).toArray() : pick(columns);
        double big = 0;
        for (double[] r : v) for (double x : r) if (!Double.isNaN(x)) big = Math.max(big, Math.abs(x));
        boolean whole = true;
        for (double[] r : v) for (double x : r) if (!Double.isNaN(x) && Math.abs(x - Math.rint(x)) > 1e-9) whole = false;
        int dec = whole ? 0 : big >= 10000 ? 0 : big >= 100 ? 1 : 2;
        StringBuilder o = new StringBuilder(Out.title("Social accounting matrix" + (columns == null ? "" : " (part)")));
        if (!story.isEmpty()) o.append('\n').append(Out.kv("made by", story));
        int per = 8;
        for (int from = 0; from < c.length + 1; from += per) {
            int k = Math.min(per, c.length + 1 - from);
            String[] h = new String[k + 1];
            boolean[] right = new boolean[k + 1];
            h[0] = "receives";
            for (int j = 0; j < k; j++) { h[j + 1] = from + j == c.length ? "total" : n[c[from + j]]; right[j + 1] = true; }
            List<String[]> r = new ArrayList<>();
            for (int i = 0; i <= n.length; i++) {
                String[] x = new String[k + 1];
                x[0] = i == n.length ? "total" : n[i];
                boolean any = i == n.length;
                for (int j = 0; j < k; j++) {
                    double z;
                    if (from + j == c.length) { if (i == n.length) { x[j + 1] = ""; continue; } z = receipts(n[i]); } else z = i == n.length ? payments(n[c[from + j]]) : v[i][c[from + j]];
                    x[j + 1] = Double.isNaN(z) ? "?" : z == 0 ? "" : CgeResult.f(z, dec);
                    any |= !x[j + 1].isEmpty();
                }
                if (any) r.add(x);
            }
            o.append('\n').append(from == 0 ? "" : "\n").append(Out.block(h, r.toArray(new String[0][]), right, 1));
        }
        Out.print(o);
    }

    /** The matrix as a table: the first column names the accounts that receive. */
    public Table table() {
        Table t = Table.create("SAM", StringColumn.create("account", n));
        for (int j = 0; j < n.length; j++) { int jj = j; t.addColumns(DoubleColumn.create(n[j].equals("account") ? "account_" : n[j], Arrays.stream(v).mapToDouble(r -> r[jj]).toArray())); }
        return t;
    }

    /** Writes a .csv or .xlsx file. */
    public void save(String file) {
        Path p = Path.of(file).toAbsolutePath();
        try {
            if (p.getParent() != null) Files.createDirectories(p.getParent());
            if (file.toLowerCase().endsWith(".xlsx")) {
                try (org.apache.poi.xssf.usermodel.XSSFWorkbook w = new org.apache.poi.xssf.usermodel.XSSFWorkbook(); OutputStream out = Files.newOutputStream(p)) {
                    org.apache.poi.ss.usermodel.Sheet s = w.createSheet("SAM");
                    org.apache.poi.ss.usermodel.Row h = s.createRow(0);
                    for (int j = 0; j < n.length; j++) h.createCell(j + 1).setCellValue(n[j]);
                    h.createCell(n.length + 1).setCellValue("total");
                    for (int i = 0; i < n.length; i++) { org.apache.poi.ss.usermodel.Row r = s.createRow(i + 1); r.createCell(0).setCellValue(n[i]); for (int j = 0; j < n.length; j++) if (v[i][j] != 0) { if (Double.isNaN(v[i][j])) r.createCell(j + 1).setCellValue("?"); else r.createCell(j + 1).setCellValue(v[i][j]); } r.createCell(n.length + 1).setCellFormula("SUM(B" + (i + 2) + ":" + org.apache.poi.ss.util.CellReference.convertNumToColString(n.length) + (i + 2) + ")"); }
                    org.apache.poi.ss.usermodel.Row t = s.createRow(n.length + 1);
                    t.createCell(0).setCellValue("total");
                    for (int j = 0; j < n.length; j++) { String c = org.apache.poi.ss.util.CellReference.convertNumToColString(j + 1); t.createCell(j + 1).setCellFormula("SUM(" + c + "2:" + c + (n.length + 1) + ")"); }
                    w.getCreationHelper().createFormulaEvaluator().evaluateAll();
                    s.createFreezePane(1, 1);
                    w.write(out);
                }
            } else {
                StringBuilder b = new StringBuilder("account");
                for (String a : n) b.append(',').append(a);
                for (int i = 0; i < n.length; i++) { b.append('\n').append(n[i]); for (double x : v[i]) b.append(',').append(Double.isNaN(x) ? "?" : x == Math.rint(x) && Math.abs(x) < 1e15 ? String.valueOf((long) x) : String.valueOf(x)); }
                Files.writeString(p, b.append('\n').toString());
            }
        } catch (IOException e) { throw new IllegalArgumentException("The file " + p + " could not be written: " + e.getMessage()); }
        System.out.println("Saved: " + p);
    }

    // ------------------------------------------------------------------ multipliers

    /** The accounts whose spending follows their income: all but the exogenous ones (usually government, savings and the rest of the world). */
    private int[] inner(String exogenous) { Set<Integer> x = new HashSet<>(); for (int i : pick(exogenous)) x.add(i); return IntStream.range(0, n.length).filter(i -> !x.contains(i)).toArray(); }
    private double[][] inverse(int[] in, double[][] a) {
        int m = in.length;
        double[][] b = new double[m][m];
        for (int j = 0; j < m; j++) {
            double[][] c = new double[m][m];
            for (int i = 0; i < m; i++) for (int k = 0; k < m; k++) c[i][k] = (i == k ? 1 : 0) - a[in[i]][in[k]];
            double[] e = new double[m];
            e[j] = 1;
            double[] x;
            try { x = Linear.small(c, e); } catch (Linear.Singular s) { throw new IllegalArgumentException("The multipliers do not exist: no income leaks out to the exogenous accounts."); }
            for (int i = 0; i < m; i++) b[i][j] = x[i];
        }
        return b;
    }

    /**
     * Multipliers with fixed prices: by how much the income of each row account rises when the column account receives 1 more
     * from outside. The exogenous accounts, such as "gov s-i row", do not respond.
     */
    public Sam multipliers(String exogenous) { int[] in = inner(exogenous); return new Sam(Arrays.stream(in).mapToObj(i -> n[i]).toArray(String[]::new), inverse(in, shares())); }

    /** Multipliers when some accounts cannot produce more, for example "a_farm" in the short run: their demand is then met from abroad or squeezed. */
    public Sam multipliers(String exogenous, String cannotGrow) {
        int[] in = inner(exogenous);
        double[][] a = shares();
        for (int i : pick(cannotGrow)) Arrays.fill(a[i], 0);
        return new Sam(Arrays.stream(in).mapToObj(i -> n[i]).toArray(String[]::new), inverse(in, a));
    }

    /**
     * The strongest routes by which income goes from one account to another (structural path analysis): the accounts on the way,
     * the direct influence, its amplification by circuits, and the share of the whole multiplier.
     */
    public Table paths(String from, String to, String exogenous, int most) {
        int[] in = inner(exogenous);
        double[][] a = shares(), m = inverse(in, a);
        Map<Integer, Integer> at = new HashMap<>();
        for (int i = 0; i < in.length; i++) at.put(in[i], i);
        int f = at(from), t = at(to);
        if (!at.containsKey(f) || !at.containsKey(t)) throw new IllegalArgumentException("Both accounts must respond to income, so neither can be exogenous.");
        double global = m[at.get(t)][at.get(f)];
        List<Object[]> r = new ArrayList<>();
        double det = det(in, a, Set.of());
        walk(f, t, a, in, new ArrayList<>(List.of(f)), 1, global, det, r);
        r.sort(Comparator.comparingDouble(x -> -(double) x[2]));
        if (r.size() > most) r = r.subList(0, most);
        List<Object[]> q = r;
        return Table.create("paths from " + from + " to " + to, StringColumn.create("path", q.stream().map(x -> (String) x[0]).toList()), DoubleColumn.create("direct", q.stream().mapToDouble(x -> (double) x[1]).toArray()),
                DoubleColumn.create("amplified", q.stream().mapToDouble(x -> (double) x[2] / (double) x[1]).toArray()), DoubleColumn.create("total", q.stream().mapToDouble(x -> (double) x[2]).toArray()), DoubleColumn.create("share_%", q.stream().mapToDouble(x -> 100 * (double) x[2] / global).toArray()));
    }
    private void walk(int at, int to, double[][] a, int[] in, List<Integer> path, double influence, double global, double det, List<Object[]> r) {
        if (at == to && path.size() > 1) { double amp = det(in, a, new HashSet<>(path)) / det; r.add(new Object[]{path.stream().map(i -> n[i]).collect(Collectors.joining(" > ")), influence, influence * amp}); return; }
        if (path.size() > 9) return;
        for (int j : in) if (a[j][at] > 0 && !path.contains(j) && influence * a[j][at] > 1e-5 * global) { path.add(j); walk(j, to, a, in, path, influence * a[j][at], global, det, r); path.remove(path.size() - 1); }
    }
    private static double det(int[] in, double[][] a, Set<Integer> without) {
        int[] k = Arrays.stream(in).filter(i -> !without.contains(i)).toArray();
        double[][] c = new double[k.length][k.length];
        for (int i = 0; i < k.length; i++) for (int j = 0; j < k.length; j++) c[i][j] = (i == j ? 1 : 0) - a[k[i]][k[j]];
        double d = 1;
        for (int p = 0; p < k.length; p++) {
            int q = p;
            for (int i = p + 1; i < k.length; i++) if (Math.abs(c[i][p]) > Math.abs(c[q][p])) q = i;
            if (c[q][p] == 0) return 0;
            if (q != p) { double[] t = c[p]; c[p] = c[q]; c[q] = t; d = -d; }
            d *= c[p][p];
            for (int i = p + 1; i < k.length; i++) { double f = c[i][p] / c[p][p]; for (int j = p; j < k.length; j++) c[i][j] -= f * c[p][j]; }
        }
        return d;
    }

    /** How far two matrices with the same accounts lie apart: the largest and the average change of a payment, in %. */
    public void compare(Sam other) {
        List<String[]> r = new ArrayList<>();
        double s = 0, w = 0;
        List<Object[]> l = new ArrayList<>();
        for (int i = 0; i < n.length; i++) for (int j = 0; j < n.length; j++) {
            double a = v[i][j], b = other.v[other.at(n[i])][other.at(n[j])];
            if (Double.isNaN(a) || Double.isNaN(b)) continue;
            s += Math.abs(b - a); w += Math.abs(a);
            if (Math.abs(b - a) > 1e-9) l.add(new Object[]{n[j] + " to " + n[i], a, b});
        }
        l.sort(Comparator.comparingDouble(x -> -Math.abs((double) x[2] - (double) x[1])));
        for (Object[] x : l.subList(0, Math.min(15, l.size()))) r.add(new String[]{(String) x[0], CgeResult.num((double) x[1]), CgeResult.num((double) x[2]), CgeResult.num((double) x[2] - (double) x[1]), (double) x[1] == 0 ? "" : CgeResult.f(100 * ((double) x[2] / (double) x[1] - 1), 1)});
        Out.print(Out.title("Two matrices compared") + "\n" + Out.kv("changed cells", String.valueOf(l.size()), "average change", CgeResult.f(w == 0 ? 0 : 100 * s / w, 2) + "%") + "\n" + Out.section("Largest changes") + "\n" + Out.block(new String[]{"payment", "first", "second", "change", "%"}, r.toArray(new String[0][]), new boolean[]{false, true, true, true, true}, 1));
    }

    @Override public String toString() { return "SAM with " + n.length + " accounts (" + State.shorten(Arrays.asList(n)) + "), " + (balanced() ? "balanced" : "not balanced"); }
}
