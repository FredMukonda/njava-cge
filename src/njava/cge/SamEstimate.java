package njava.cge;

import njava.Out;
import java.util.*;

/**
 * Estimates a balanced social accounting matrix from numbers that do not fit together.
 *
 * <pre>
 * Sam s = rough.estimate().
 *     keep("row", "c_*").                 // imports stay as they are
 *     total("lab", 450).                  // known total of an account
 *     sum("lab cap", "a_*", 980, 2).      // GDP at factor cost, give or take 2%
 *     trust("a_*", "c_*", 5).             // these cells move five times less easily
 *     solve();
 * </pre>
 *
 * The method is minimum cross entropy (Golan, Judge and Robinson 1994): the result is as close as possible to the first
 * numbers, keeps zeros and signs, and meets every condition. squares() uses least squares (Stone, Champernowne and Meade 1942).
 */
public final class SamEstimate {
    private final Sam s;
    private final boolean[][] fixed;
    private final double[][] w;
    private final List<Cond> conds = new ArrayList<>();
    private boolean squares;
    private record Cond(String name, int[][] cells, double[] coef, double value, double error) {}

    SamEstimate(Sam s) {
        this.s = s;
        int n = s.n.length;
        fixed = new boolean[n][n];
        w = new double[n][n];
        for (double[] r : w) Arrays.fill(r, 1);
    }

    /** These cells stay as they are. */
    public SamEstimate keep(String rows, String columns) { for (int i : s.pick(rows)) for (int j : s.pick(columns)) { if (Double.isNaN(s.v[i][j])) throw new IllegalArgumentException("The payment of " + s.n[j] + " to " + s.n[i] + " is unknown, so it cannot be kept."); fixed[i][j] = true; } return this; }
    /** Everything these accounts receive and pay stays as it is. */
    public SamEstimate keep(String accounts) { return keep(accounts, "*").keep("*", accounts); }
    /** The account receives and pays this much. */
    public SamEstimate total(String account, double value) { return total(account, value, 0); }
    /** The same, known only up to an error in %. */
    public SamEstimate total(String account, double value, double errorPercent) { return cond("total of " + account, s.pick(account), all(), value, errorPercent); }
    /** One payment has this value. */
    public SamEstimate cell(String row, String column, double value) { return sum(row, column, value, 0); }
    /** What some accounts receive from others adds up to this value: sum("lab cap", "a_*", 980). */
    public SamEstimate sum(String rows, String columns, double value) { return sum(rows, columns, value, 0); }
    /** The same, known only up to an error in %. */
    public SamEstimate sum(String rows, String columns, double value, double errorPercent) { return cond(columns + " to " + rows, s.pick(rows), s.pick(columns), value, errorPercent); }
    /** These cells are trusted more (above 1) or less (below 1) than the others. */
    public SamEstimate trust(String rows, String columns, double times) { if (!(times > 0)) throw new IllegalArgumentException("Trust is a number above 0."); for (int i : s.pick(rows)) for (int j : s.pick(columns)) w[i][j] *= times; return this; }
    /** Uses least squares instead of cross entropy. Cells may then change their sign. */
    public SamEstimate squares() { squares = true; return this; }

    private int[] all() { int[] a = new int[s.n.length]; for (int i = 0; i < a.length; i++) a[i] = i; return a; }
    private SamEstimate cond(String name, int[] rows, int[] cols, double value, double err) {
        if (err < 0 || Double.isNaN(value)) throw new IllegalArgumentException("The condition on " + name + " needs a value, and an error of 0% or more.");
        List<int[]> l = new ArrayList<>();
        for (int i : rows) for (int j : cols) l.add(new int[]{i, j});
        double[] c = new double[l.size()];
        Arrays.fill(c, 1);
        conds.add(new Cond(name, l.toArray(new int[0][]), c, value, err));
        return this;
    }

    /** Finds the matrix. */
    public Sam solve() {
        int n = s.n.length, m = n + conds.size();
        double[][] x0 = Sam.copy(s.v);
        double mean = 0;
        int cnt = 0;
        for (double[] r : x0) for (double z : r) if (!Double.isNaN(z) && z != 0) { mean += Math.abs(z); cnt++; }
        mean = cnt == 0 ? 1 : mean / cnt;
        int guessed = guess(x0);
        List<int[]> cell = new ArrayList<>();
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) if (!fixed[i][j] && x0[i][j] != 0) cell.add(new int[]{i, j});
        int k = cell.size();
        int[][] id = new int[n][n];
        for (int[] r : id) Arrays.fill(r, -1);
        for (int c = 0; c < k; c++) id[cell.get(c)[0]][cell.get(c)[1]] = c;
        // conditions: A x = b + error
        List<List<double[]>> of = new ArrayList<>();       // per cell: condition, coefficient
        for (int c = 0; c < k; c++) of.add(new ArrayList<>());
        double[] b = new double[m], var = new double[m];
        String[] name = new String[m];
        for (int i = 0; i < n; i++) {
            name[i] = "the balance of " + s.n[i];
            for (int j = 0; j < n; j++) if (i != j) {
                if (id[i][j] >= 0) of.get(id[i][j]).add(new double[]{i, 1}); else b[i] -= x0[i][j];
                if (id[j][i] >= 0) of.get(id[j][i]).add(new double[]{i, -1}); else b[i] += x0[j][i];
            }
        }
        for (int q = 0; q < conds.size(); q++) {
            Cond c = conds.get(q);
            int r = n + q;
            name[r] = c.name;
            b[r] = c.value;
            for (int e = 0; e < c.cells.length; e++) { int i = c.cells[e][0], j = c.cells[e][1]; if (id[i][j] >= 0) of.get(id[i][j]).add(new double[]{r, c.coef[e]}); else b[r] -= c.coef[e] * x0[i][j]; }
            // a cell of average size counts as uncertain by about 10%
            var[r] = Math.pow(c.error / 100 * c.value, 2) * 100 / mean;
        }
        double[] a0 = new double[k], sg = new double[k], ww = new double[k];
        for (int c = 0; c < k; c++) { double z = x0[cell.get(c)[0]][cell.get(c)[1]]; a0[c] = Math.abs(z); sg[c] = Math.signum(z); ww[c] = w[cell.get(c)[0]][cell.get(c)[1]]; }
        double[] l = new double[m], x = new double[k];
        double tol = 1e-11 * Math.max(mean, 1e-300), gap = value(l, of, a0, sg, ww, x, b, var), dual = dual(l, a0, x, sg, ww, b, var, of);
        double[] f = residual(l, of, x, b, var);
        for (int it = 0; it < 300 && norm(f) > tol; it++) {
            double[][] h = new double[m][m];
            for (int c = 0; c < k; c++) { double d = (squares ? a0[c] : Math.abs(x[c])) / ww[c]; for (double[] p : of.get(c)) for (double[] q : of.get(c)) h[(int) p[0]][(int) q[0]] += d * p[1] * q[1]; }
            double tr = 0;
            for (int i = 0; i < m; i++) { h[i][i] += var[i]; tr = Math.max(tr, h[i][i]); }
            for (int i = 0; i < m; i++) h[i][i] += 1e-13 * tr + (h[i][i] == 0 ? tr : 0);
            double[] rhs = new double[m];
            for (int i = 0; i < m; i++) rhs[i] = -f[i];
            double[] d = Linear.small(h, rhs);
            double t = 1, slope = 0;
            for (int i = 0; i < m; i++) slope += f[i] * d[i];
            double[] y = new double[m];
            boolean ok = false;
            for (int cut = 0; cut < 50; cut++, t /= 2) {
                for (int i = 0; i < m; i++) y[i] = l[i] + t * d[i];
                value(y, of, a0, sg, ww, x, b, var);
                double z = dual(y, a0, x, sg, ww, b, var, of);
                double[] g = residual(y, of, x, b, var);
                if (z <= dual + 1e-4 * t * slope || norm(g) < 0.9 * norm(f)) { ok = true; dual = z; f = g; l = y.clone(); break; }
            }
            if (!ok) { value(l, of, a0, sg, ww, x, b, var); break; }
        }
        if (!(norm(f) < 1e-6 * mean * Math.sqrt(n))) {
            int worst = 0;
            for (int i = 1; i < m; i++) if (Math.abs(f[i]) > Math.abs(f[worst])) worst = i;
            throw new IllegalStateException("No matrix meets all the conditions with these zeros, signs and fixed cells. The largest gap (" + Out.f(f[worst], 3) + ") is in " + name[worst] + ".");
        }
        double[][] r = Sam.copy(x0);
        for (int c = 0; c < k; c++) r[cell.get(c)[0]][cell.get(c)[1]] = x[c];
        Sam z = new Sam(s.n, r);
        return z.told((squares ? "least squares" : "cross entropy") + (conds.isEmpty() ? "" : ", " + conds.size() + (conds.size() == 1 ? " condition" : " conditions")) + (guessed > 0 ? ", " + guessed + " unknown payments estimated" : ""));
    }

    private double value(double[] l, List<List<double[]>> of, double[] a0, double[] sg, double[] ww, double[] x, double[] b, double[] var) {
        for (int c = 0; c < x.length; c++) { double u = 0; for (double[] p : of.get(c)) u += p[1] * l[(int) p[0]]; x[c] = squares ? sg[c] * a0[c] + a0[c] * u / ww[c] : sg[c] * a0[c] * Math.exp(Math.min(200, sg[c] * u / ww[c])); }
        return 0;
    }
    private double dual(double[] l, double[] a0, double[] x, double[] sg, double[] ww, double[] b, double[] var, List<List<double[]>> of) {
        double d = 0;
        for (int c = 0; c < x.length; c++) { double u = 0; for (double[] p : of.get(c)) u += p[1] * l[(int) p[0]]; d += squares ? sg[c] * a0[c] * u + a0[c] * u * u / (2 * ww[c]) : ww[c] * (Math.abs(x[c]) - a0[c]); }
        for (int i = 0; i < b.length; i++) d += -b[i] * l[i] + var[i] * l[i] * l[i] / 2;
        return d;
    }
    private static double[] residual(double[] l, List<List<double[]>> of, double[] x, double[] b, double[] var) {
        double[] f = new double[b.length];
        for (int i = 0; i < f.length; i++) f[i] = -b[i] + var[i] * l[i];
        for (int c = 0; c < x.length; c++) for (double[] p : of.get(c)) f[(int) p[0]] += p[1] * x[c];
        return f;
    }
    private static double norm(double[] f) { double s = 0; for (double z : f) s += z * z; return Math.sqrt(s); }

    /** Gives unknown cells a first value from what is missing in their rows and columns. They are then trusted least. */
    private int guess(double[][] x) {
        int n = x.length, k = 0;
        double[] in = new double[n], out = new double[n];
        int[] ui = new int[n], uj = new int[n];
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) if (Double.isNaN(x[i][j])) { ui[i]++; uj[j]++; k++; } else { in[i] += x[i][j]; out[j] += x[i][j]; }
        if (k == 0) return 0;
        double all = 0;
        for (double z : in) all += z;
        for (Cond c : conds) {     // totals that are known help
            Set<Integer> rows = new HashSet<>();
            for (int[] e : c.cells) rows.add(e[0]);
            if (rows.size() == 1 && c.cells.length == n) { int i = rows.iterator().next(); if (ui[i] > 0) in[i] = Math.min(in[i], c.value); out[i] = uj[i] > 0 ? Math.min(out[i], c.value) : out[i]; needs(i, c.value); }
        }
        double typical = all / Math.max(1, n * n - k);
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) if (Double.isNaN(x[i][j])) {
            double r = missing(i, out[i], in[i]) / Math.max(1, ui[i]), c = missing(j, in[j], out[j]) / Math.max(1, uj[j]);
            x[i][j] = r > 0 && c > 0 ? Math.sqrt(r * c) : r > 0 ? r : c > 0 ? c : typical / 10;
            w[i][j] *= 0.001;
        }
        return k;
    }
    private final Map<Integer, Double> known = new HashMap<>();
    private void needs(int i, double v) { known.put(i, v); }
    private double missing(int i, double other, double have) { return known.getOrDefault(i, other) - have; }
}
