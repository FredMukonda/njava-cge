package njava.cge;

import njava.*;
import njava.cge.State.*;
import org.knowm.xchart.*;
import tech.tablesaw.api.*;

import java.awt.Color;
import java.util.*;

/** The solutions of a model year by year. */
public final class CgePath {
    private final CgeModel model;
    private final List<Integer> years;
    private final List<CgeResult> r;
    CgePath(CgeModel m, List<Integer> y, List<CgeResult> r) { model = m; years = y; this.r = r; }

    @Override public String toString() { return "years " + years.get(0) + " to " + years.get(years.size() - 1); }

    public double[] years() { return years.stream().mapToDouble(d -> d).toArray(); }
    /** The solution of one year. */
    public CgeResult year(int y) { int i = years.indexOf(y); if (i < 0) throw new IllegalArgumentException("The years are " + years.get(0) + " to " + years.get(years.size() - 1) + "."); return r.get(i); }
    /** Values of a variable, a result or an expression in every year. */
    public double[] get(String expression) { return r.stream().mapToDouble(x -> x.get(expression)).toArray(); }
    /** Yearly growth in %, one value less than there are years. */
    public double[] growth(String expression) { double[] v = get(expression), g = new double[v.length - 1]; for (int i = 0; i < g.length; i++) g[i] = 100 * (v[i + 1] / v[i] - 1); return g; }

    /** One row per year and one column per result. A name with an index gives one column per element. */
    public Table table(String results) {
        Table t = Table.create(model.title(), DoubleColumn.create("year", years()));
        for (String e : names(results)) t.addColumns(DoubleColumn.create(e.replace("'", ""), get(e)));
        return t;
    }
    private List<String> names(String s) {
        List<String> l = new ArrayList<>();
        for (String e : CgeResult.split(s)) {
            Sym y = r.get(0).base.syms.get(e);
            if (y == null || y.dom.length == 0) l.add(e);
            else for (int k = 0; k < y.size(); k++) if (y.on == null || y.on[k]) l.add(y.name + "('" + String.join("','", y.key(k)) + "')");
        }
        return l;
    }
    /** Prints the table. */
    public void show(String results) {
        List<String> n = names(results);
        String[] h = new String[n.size() + 1];
        h[0] = "year";
        for (int j = 0; j < n.size(); j++) h[j + 1] = n.get(j).replace("'", "");
        print(h, n.stream().map(this::get).toList(), "year by year", false);
    }
    private void print(String[] h, List<double[]> v, String what, boolean pct) {
        String[][] x = new String[years.size()][h.length];
        boolean[] right = new boolean[h.length];
        for (int j = 1; j < h.length; j++) right[j] = true;
        for (int i = 0; i < x.length; i++) { x[i][0] = String.valueOf(years.get(i)); for (int j = 1; j < h.length; j++) x[i][j] = pct ? CgeResult.f(v.get(j - 1)[i], 2) : CgeResult.num(v.get(j - 1)[i]); }
        Out.print(Out.title(model.title() + ": " + what) + "\n" + Out.block(h, x, right, 1));
    }
    /** Prints how far this path lies from another one, in %. */
    public void against(CgePath other, String results) {
        List<String> n = names(results);
        String[] h = new String[n.size() + 1];
        h[0] = "year";
        List<double[]> v = new ArrayList<>();
        for (int j = 0; j < n.size(); j++) { h[j + 1] = n.get(j).replace("'", ""); double[] a = get(n.get(j)), b = other.get(n.get(j)), c = new double[a.length]; for (int i = 0; i < c.length; i++) c[i] = i < b.length ? b[i] == 0 ? Double.NaN : 100 * (a[i] / b[i] - 1) : Double.NaN; v.add(c); }
        print(h, v, "difference from the other path, %", true);
    }
    /** Draws results over the years, all in one chart. */
    public void plot(String results) {
        List<String> n = names(results);
        draw(n.size() == 1 ? label(n.get(0)) : model.title(), n.size() == 1 ? "" : "value", n.stream().map(s -> s.replace("'", "")).toArray(String[]::new), n.stream().map(this::get).toArray(double[][]::new));
    }
    /** Draws one result of this path and of others. The names are separated by commas, this path first. */
    public void plot(String result, String names, CgePath... others) {
        String[] n = names.split("\\s*,\\s*");
        if (n.length != others.length + 1) throw new IllegalArgumentException("Give one name per path, this one first.");
        double[][] v = new double[n.length][];
        v[0] = get(result);
        for (int i = 0; i < others.length; i++) v[i + 1] = others[i].get(result);
        draw(label(result), "", n, v);
    }
    private String label(String e) { Sym y = r.get(0).base.syms.get(e.split("\\(")[0]); return y == null || y.label.isEmpty() ? e : y.label.substring(0, 1).toUpperCase() + y.label.substring(1); }
    private static final Color[] COLORS = {new Color(0, 102, 204), new Color(230, 120, 20), new Color(40, 140, 70), new Color(170, 40, 90), new Color(110, 80, 170), new Color(90, 90, 90)};
    private void draw(String title, String y, String[] n, double[][] v) {
        XYChart c = Plot.small(title, "", y);
        c.getStyler().setLegendVisible(n.length > 1);
        c.getStyler().setXAxisDecimalPattern("0");
        for (int i = 0; i < n.length; i++) Plot.ser(c, n[i], years(), v[i], COLORS[i % COLORS.length], false);
        Plot.show(c);
    }
}
