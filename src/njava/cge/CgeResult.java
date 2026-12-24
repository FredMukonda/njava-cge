package njava.cge;

import njava.*;
import njava.cge.Lang.*;
import njava.cge.State.*;
import tech.tablesaw.api.*;

import java.util.*;
import java.util.stream.*;

/** The solution of a CGE model after a change, next to the base year. */
public final class CgeResult {
    final CgeModel model;
    final State state, base;
    private final String method;

    CgeResult(CgeModel m, State s, State b, String method) { model = m; state = s; base = b; this.method = method; }

    private static Stmt at(String e) { Stmt s = new Stmt(); s.source = e; return s; }
    static double eval(State s, State b, String e) { Stmt st = at(e); return s.shown(Lang.expression(e, st), new Env(), b, st); }

    /** The new value of a variable, a parameter, a result or any expression: get("X('MLK')"), get("sum(i, X(i))"). */
    public double get(String expression) { return eval(state, base, expression); }
    /** The value in the base year. */
    public double base(String expression) { return eval(base, base, expression); }
    /** The change in %. */
    public double change(String expression) { double a = base(expression), b = get(expression); return a == 0 ? b == 0 ? 0 : Double.NaN : 100 * (b / a - 1); }
    /** The change in %, or the value itself where the base is zero (as for welfare gains). */
    public double effect(String expression) { return zero(base(expression)) ? get(expression) : change(expression); }
    private static boolean zero(double v) { return Math.abs(v) < 1e-9; }

    /** What was changed. */
    public String changes() { return model.changes.isEmpty() ? "nothing" : String.join("; ", model.changes); }
    /** The scenario behind this solution. */
    public CgeModel model() { return model; }
    /** The largest error left in any equation is below 1e-9 when a run succeeds; linear solutions are approximations. */
    public String method() { return method; }

    private Sym sym(String n) { Stmt s = at(n); return base.sym(n.strip(), s); }

    private double value(State s, Sym y, int k) {
        if (y.kind != Kind.OUT) return s.syms.get(y.name).v[k];
        Env env = new Env();
        String[] key = y.key(k);
        for (int d = 0; d < key.length; d++) env.put(y.dom[d], key[d]);
        Stmt st = at(y.name);
        if (y.cond != null && !base.truth(y.cond, env, base, st)) return Double.NaN;
        return s.shown(y.expr, env, base, st);
    }
    private boolean used(Sym y, int k) { return y.on == null || y.on[k]; }

    /** One row per element, with the base value, the new value and the change in %. */
    public Table table(String name) {
        Sym y = sym(name);
        List<String[]> key = new ArrayList<>();
        List<double[]> v = new ArrayList<>();
        for (int k = 0; k < y.size(); k++) {
            if (!used(y, k)) continue;
            double a = value(base, y, k), b = value(state, y, k);
            if (Double.isNaN(a) && Double.isNaN(b)) continue;
            key.add(y.key(k));
            v.add(new double[]{a, b, zero(a) ? zero(b) ? 0 : Double.NaN : 100 * (b / a - 1)});
        }
        Table t = Table.create(y.label.isEmpty() ? y.name : y.label);
        Set<String> seen = new HashSet<>();
        for (int d = 0; d < y.dom.length; d++) { int dd = d; String c = y.dom[d]; while (!seen.add(c)) c += "2"; t.addColumns(StringColumn.create(c, key.stream().map(x -> x[dd]).toList())); }
        String[] h = {"base", "new", "change"};
        for (int j = 0; j < 3; j++) { int jj = j; t.addColumns(DoubleColumn.create(h[j], v.stream().mapToDouble(x -> x[jj]).toArray())); }
        return t;
    }

    static String f(double v, int d) { if (Double.isNaN(v)) return ""; return Out.f(Math.abs(v) < 0.5 * Math.pow(10, -d) ? 0 : v, d); }
    static String num(double v) { double a = Math.abs(v); return f(v, a >= 1e5 ? 0 : a >= 1000 ? 1 : 3); }

    private StringBuilder head(String t) {
        StringBuilder o = new StringBuilder(Out.title(model.title() + (t.isEmpty() ? "" : ": " + t))).append('\n').append(Out.kv("change", changes()));
        if (!model.closureName.isEmpty()) o.append('\n').append(Out.kv("closure", model.closureName));
        if (!method.equals("Newton")) o.append('\n').append(Out.kv("solution", method));
        return o.append('\n');
    }

    /** Prints the results the model reports: single numbers first, then those by good, factor or household. */
    public void summary() {
        StringBuilder o = head("");
        List<String[]> r = new ArrayList<>();
        Map<String, List<Sym>> by = new LinkedHashMap<>();
        for (Sym y : base.syms.values()) if (y.kind == Kind.OUT) {
            if (y.dom.length == 0) { double a = value(base, y, 0), b = value(state, y, 0); if (zero(a) && zero(b) && !model.changes.isEmpty()) continue; r.add(new String[]{y.name, CgeModel.cut(y.label, 38), num(a), num(b), zero(a) ? "" : f(100 * (b / a - 1), 2)}); }
            else by.computeIfAbsent(String.join(",", y.dom), k -> new ArrayList<>()).add(y);
        }
        if (!r.isEmpty()) o.append(Out.section("Economy")).append('\n').append(Out.block(new String[]{"", "", "base", "new", "change %"}, r.toArray(new String[0][]), new boolean[]{false, false, true, true, true}, 2)).append('\n');
        for (List<Sym> l : by.values()) if (l.get(0).size() > 0) {
            if (l.get(0).dom.length == 1) o.append(wide(l)); else for (Sym y : l) o.append(matrix(y));
        }
        Out.print(o.toString().stripTrailing());
    }

    /** Prints chosen variables or results side by side, changes in %: show("QX QE QM PQ"). */
    public void show(String names) {
        StringBuilder o = head("");
        Map<String, List<Sym>> by = new LinkedHashMap<>();
        for (String n : names.trim().split("[\\s,]+")) { Sym y = sym(n); by.computeIfAbsent(y.dom.length > 1 ? n : Arrays.stream(y.sets).map(s -> s.name).collect(Collectors.joining()), k -> new ArrayList<>()).add(y); }
        for (List<Sym> l : by.values()) {
            Sym y = l.get(0);
            if (y.dom.length == 0) o.append(Out.section("Values")).append('\n').append(Out.block(new String[]{"", "", "base", "new", "change %"}, l.stream().map(z -> { double a = value(base, z, 0), b = value(state, z, 0); return new String[]{z.name, CgeModel.cut(z.label, 38), num(a), num(b), zero(a) ? "" : f(100 * (b / a - 1), 2)}; }).toArray(String[][]::new), new boolean[]{false, false, true, true, true}, 2)).append('\n');
            else if (y.dom.length == 1) o.append(wide(l));
            else o.append(matrix(y));
        }
        Out.print(o.toString().stripTrailing());
    }

    /** Results that start at zero, or below it, are shown as values, because a change in % says little about them. */
    private boolean asValue(Sym y) {
        boolean any = false;
        for (int k = 0; k < y.size(); k++) if (used(y, k)) { double a = value(base, y, k); if (Double.isNaN(a) || zero(a)) continue; if (a < 0) return true; any = true; }
        return !any;
    }

    /** Several columns for one set. Results with a zero base are shown as values. */
    private String wide(List<Sym> l) {
        StringBuilder o = new StringBuilder();
        SetDef set = l.get(0).sets[0];
        for (int from = 0; from < l.size(); from += 5) {
            List<Sym> p = l.subList(from, Math.min(l.size(), from + 5));
            boolean[] level = new boolean[p.size()];
            for (int j = 0; j < level.length; j++) level[j] = asValue(p.get(j));
            String[] h = new String[p.size() + 1];
            boolean[] right = new boolean[h.length];
            h[0] = l.get(0).dom[0];
            for (int j = 0; j < p.size(); j++) { h[j + 1] = p.get(j).name + (level[j] ? "" : " %"); right[j + 1] = true; }
            List<String[]> r = new ArrayList<>();
            for (int k = 0; k < set.el.size(); k++) {
                String[] x = new String[h.length];
                x[0] = set.el.get(k);
                boolean any = false;
                for (int j = 0; j < p.size(); j++) {
                    double a = value(base, p.get(j), k), b = value(state, p.get(j), k);
                    x[j + 1] = !used(p.get(j), k) ? "" : level[j] ? num(b) : zero(a) ? zero(b) ? "" : "new" : f(100 * (b / a - 1), 2);
                    any |= !x[j + 1].isEmpty();
                }
                if (any) r.add(x);
            }
            if (r.isEmpty()) continue;
            o.append(Out.section(set.label.isEmpty() ? "By " + set.name : "By " + set.label)).append('\n').append(Out.block(h, r.toArray(new String[0][]), right, 1)).append('\n');
            String key = p.stream().filter(y -> !y.label.isEmpty() && !y.label.equalsIgnoreCase(y.name)).map(y -> y.name + " " + y.label).collect(Collectors.joining(", "));
            if (!key.isEmpty()) o.append(Out.reading(key + ".")).append('\n');
        }
        return o.toString();
    }

    private String matrix(Sym y) {
        int last = y.dom.length - 1, n = y.sets[last].el.size();
        if (n == 0 || y.size() == 0) return "";
        boolean level = asValue(y);
        StringBuilder o = new StringBuilder(Out.section((y.label.isEmpty() ? y.name : y.label) + (level ? "" : ", change in %"))).append('\n');
        boolean turn = n > 7;
        int m = y.size() / n, rows = turn ? n : m, cols = turn ? m : n;
        for (int from = 0; from < cols; from += 7) {
            int c = Math.min(7, cols - from);
            String[] h = new String[c + 1];
            boolean[] right = new boolean[c + 1];
            h[0] = turn ? y.dom[last] : String.join(",", Arrays.copyOf(y.dom, last));
            for (int j = 0; j < c; j++) { String[] key = y.key(turn ? (from + j) * n : from + j); h[j + 1] = turn ? String.join(",", Arrays.copyOf(key, last)) : key[last]; right[j + 1] = true; }
            List<String[]> r = new ArrayList<>();
            for (int i = 0; i < rows; i++) {
                String[] x = new String[c + 1];
                String[] key = y.key(turn ? i : i * n);
                x[0] = turn ? key[last] : String.join(",", Arrays.copyOf(key, last));
                boolean any = false;
                for (int j = 0; j < c; j++) {
                    int k = turn ? (from + j) * n + i : i * n + from + j;
                    double a = value(base, y, k), b = value(state, y, k);
                    x[j + 1] = !used(y, k) || Double.isNaN(a) ? "" : level ? num(b) : zero(a) ? zero(b) ? "" : "new" : f(100 * (b / a - 1), 2);
                    any |= !x[j + 1].isEmpty();
                }
                if (any) r.add(x);
            }
            o.append(Out.block(h, r.toArray(new String[0][]), right, 1)).append('\n');
        }
        return o.toString();
    }

    /** Prints base and new values of one variable, element by element. Several names ("GDP CO2") give a table of the new values. */
    public void levels(String name) {
        if (name.trim().split("[\\s,]+").length > 1) { several(name); return; }
        Table t = table(name);
        int k = t.columnCount() - 3;
        String[][] r = new String[t.rowCount()][k + 3];
        String[] h = t.columnNames().toArray(new String[0]);
        h[k + 2] = "change %";
        boolean[] right = new boolean[k + 3];
        for (int j = k; j < k + 3; j++) right[j] = true;
        for (int i = 0; i < r.length; i++) { for (int j = 0; j < k; j++) r[i][j] = t.stringColumn(j).get(i); for (int j = 0; j < 3; j++) { double v = t.doubleColumn(k + j).get(i) == null ? Double.NaN : t.doubleColumn(k + j).getDouble(i); r[i][k + j] = j == 2 ? f(v, 2) : num(v); } }
        Sym y = sym(name);
        Out.print(head(y.name + (y.label.isEmpty() ? "" : ", " + y.label)).append(Out.block(h, r, right, k)));
    }

    private void several(String names) {
        StringBuilder o = head("");
        Map<String, List<Sym>> by = new LinkedHashMap<>();
        for (String n : names.trim().split("[\\s,]+")) { Sym y = sym(n); if (y.dom.length > 1) throw new IllegalArgumentException(n + " has more than one index. Use levels(\"" + n + "\") for it alone."); by.computeIfAbsent(y.dom.length == 0 ? "" : y.sets[0].name, k -> new ArrayList<>()).add(y); }
        for (List<Sym> l : by.values()) {
            Sym first = l.get(0);
            if (first.dom.length == 0) { o.append(Out.block(new String[]{"", "", "value"}, l.stream().map(y -> new String[]{y.name, CgeModel.cut(y.label, 60), num(value(state, y, 0))}).toArray(String[][]::new), new boolean[]{false, false, true}, 2)).append('\n'); continue; }
            String[] h = new String[l.size() + 1];
            boolean[] right = new boolean[h.length];
            h[0] = first.dom[0];
            for (int j = 0; j < l.size(); j++) { h[j + 1] = l.get(j).name; right[j + 1] = true; }
            List<String[]> rows = new ArrayList<>();
            for (int k = 0; k < first.size(); k++) {
                String[] c = new String[h.length];
                c[0] = first.sets[0].el.get(k);
                for (int j = 0; j < l.size(); j++) c[j + 1] = used(l.get(j), k) ? num(value(state, l.get(j), k)) : "";
                rows.add(c);
            }
            o.append(Out.block(h, rows.toArray(String[][]::new), right, 1)).append('\n');
            o.append(Out.reading(l.stream().filter(y -> !y.label.isEmpty()).map(y -> y.name + " " + y.label).collect(Collectors.joining(", ")) + ".")).append('\n');
        }
        Out.print(o.toString().stripTrailing());
    }

    /** Prints chosen results of several scenarios next to each other. Changes are in %, or values where the base is zero. */
    public static void compare(String results, String names, CgeResult... r) {
        String[] n = names.split("\\s*,\\s*");
        if (n.length != r.length) throw new IllegalArgumentException("Give one name per scenario, separated by commas: \"tariff cut, quota\".");
        List<String> e = split(results);
        String[] h = new String[r.length + 1];
        boolean[] right = new boolean[h.length];
        h[0] = "";
        for (int j = 0; j < r.length; j++) { h[j + 1] = n[j]; right[j + 1] = true; }
        List<String[]> rows = new ArrayList<>();
        StringBuilder key = new StringBuilder();
        for (String x : e) {
            Sym y = r[0].base.syms.get(x);
            int size = y == null ? 1 : y.size();
            if (y != null && !y.label.isEmpty()) key.append(key.isEmpty() ? "" : ", ").append(y.name).append(' ').append(y.label);
            for (int k = 0; k < size; k++) {
                String q = y == null || y.dom.length == 0 ? x : y.name + "(" + Arrays.stream(y.key(k)).map(z -> "'" + z + "'").collect(Collectors.joining(",")) + ")";
                if (y != null && !r[0].used(y, k)) continue;
                String[] row = new String[h.length];
                boolean level = Arrays.stream(r).allMatch(z -> zero(z.base(q)));
                row[0] = q.replace("'", "") + (level ? "" : " %");
                for (int j = 0; j < r.length; j++) row[j + 1] = level ? num(r[j].get(q)) : f(r[j].change(q), 2);
                rows.add(row);
            }
        }
        Out.print(Out.title("Scenarios compared") + "\n" + Out.block(h, rows.toArray(new String[0][]), right, 1) + (key.isEmpty() ? "" : "\n" + Out.reading(key + ".")));
    }

    /** Splits names at blanks and commas that are not inside brackets. */
    static List<String> split(String s) {
        List<String> l = new ArrayList<>();
        int d = 0;
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c == '(') d++;
            if (c == ')') d--;
            if (d == 0 && (Character.isWhitespace(c) || c == ',')) { if (!b.isEmpty()) l.add(b.toString()); b.setLength(0); } else b.append(c);
        }
        if (!b.isEmpty()) l.add(b.toString());
        return l;
    }

    /** Prints mean, spread and a 95% interval for each result of CgeModel.draws. */
    public static void spread(Table draws) {
        List<String[]> r = new ArrayList<>();
        int lost = 0;
        for (String c : draws.columnNames()) if (!c.endsWith(" factor")) {
            double[] all = Data.col(draws, c), v = Arrays.stream(all).filter(x -> !Double.isNaN(x)).sorted().toArray();
            lost = Math.max(lost, all.length - v.length);
            if (v.length == 0) continue;
            double m = Arrays.stream(v).average().orElse(0), s = Math.sqrt(Arrays.stream(v).map(x -> (x - m) * (x - m)).sum() / Math.max(1, v.length - 1));
            r.add(new String[]{c, f(m, 3), f(s, 3), f(q(v, .025), 3), f(q(v, .975), 3), f(100.0 * Arrays.stream(v).filter(x -> x > 0).count() / v.length, 0)});
        }
        Out.print(Out.title("Sensitivity to the elasticities") + "\n" + Out.kv("draws", String.valueOf(draws.rowCount())) + "\n" + Out.block(new String[]{"result", "mean", "st. dev.", "2.5%", "97.5%", "above 0, %"}, r.toArray(new String[0][]), new boolean[]{false, true, true, true, true, true}, 1) + (lost > 0 ? "\n" + Out.reading(lost + " draws had no solution and are left out.") : ""));
    }
    private static double q(double[] v, double p) { double h = p * (v.length - 1); int i = (int) h; return i + 1 < v.length ? v[i] + (h - i) * (v[i + 1] - v[i]) : v[i]; }

    /** Draws the changes of a variable or result as bars. */
    public void plot(String name) {
        Sym y = sym(name);
        List<String> l = new ArrayList<>();
        List<Double> v = new ArrayList<>();
        boolean level = asValue(y);
        for (int k = 0; k < y.size(); k++) if (used(y, k)) { double a = value(base, y, k), b = value(state, y, k), c = level ? b : zero(a) ? Double.NaN : 100 * (b / a - 1); if (Double.isNaN(c)) continue; l.add(String.join(" ", y.key(k))); v.add(c); }
        String label = y.label.isEmpty() ? y.name : y.label;
        Charts.bars(label.substring(0, 1).toUpperCase() + label.substring(1), level ? "value" : "change, %", l.toArray(new String[0]), v.stream().mapToDouble(d -> d).toArray(), 30);
    }

    @Override public String toString() { return model.title() + " after " + changes(); }
}
