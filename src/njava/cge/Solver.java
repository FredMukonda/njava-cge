package njava.cge;

import java.util.*;

/** Newton's method with exact derivatives for a square system of equations, some of which may be inequalities paired with a variable. */
final class Solver {
    /** One equation, written out. If pair is at least zero, node is at least zero and the variable at least low, and one of the two holds exactly. */
    static final class Row { Node node; int pair = -1; double low; String name; double scale = 1; }

    final Row[] rows;
    final int n;
    final String[] unknown;
    final boolean[] positive;
    double worst;
    int iterations, worstRow;
    String trouble = "";

    Solver(Row[] rows, String[] unknown, boolean[] positive) { this.rows = rows; this.n = unknown.length; this.unknown = unknown; this.positive = positive; }

    private double[] f, scale;
    /** Equations are solved up to this part of their first errors (Newton homotopy): one at the starting values, zero at the solution. */
    private double[] first;
    private double part;
    void errors(double[] x) { first = null; first = values(x); part = 1; }
    void part(double p) { part = p; }
    private int[][] col;
    private double[][] val;

    /** Values and derivatives at x. */
    private void jacobian(double[] x, Node.Grad g) {
        f = new double[n];
        col = new int[n][];
        val = new double[n][];
        for (int i = 0; i < n; i++) {
            Row r = rows[i];
            double a = r.node.ev(x);
            g.clear();
            r.node.back(1, g);
            if (r.pair < 0) f[i] = a;
            else {      // Fischer-Burmeister function: zero exactly where the pair of conditions holds
                double b = x[r.pair] - r.low, s = r.scale, u = a / s, h = Math.sqrt(u * u + b * b);
                f[i] = u + b - h;
                double du = h > 1e-12 ? 1 - u / h : 1 - Math.sqrt(0.5), db = h > 1e-12 ? 1 - b / h : 1 - Math.sqrt(0.5);
                for (int k = 0; k < g.n; k++) g.d[g.at[k]] *= du / s;
                g.add(r.pair, Math.max(db, 1e-12));
            }
            col[i] = Arrays.copyOf(g.at, g.n);
            val[i] = new double[g.n];
            for (int k = 0; k < g.n; k++) val[i][k] = g.d[g.at[k]];
            if (first != null) f[i] -= part * first[i];
        }
        g.clear();
    }

    private double[] values(double[] x) {
        double[] v = new double[n];
        for (int i = 0; i < n; i++) {
            Row r = rows[i];
            double a = r.node.ev(x);
            if (r.pair >= 0) { double b = x[r.pair] - r.low, u = a / r.scale; a = u + b - Math.sqrt(u * u + b * b); }
            v[i] = first == null ? a : a - part * first[i];
        }
        return v;
    }

    private static double unit(double x) { double a = Math.abs(x); return a > 1e-6 ? a : 1; }

    private double size(double[] v) {
        double s = 0;
        worst = 0;
        for (int i = 0; i < n; i++) { double a = v[i] / scale[i]; if (Double.isNaN(a) || Double.isInfinite(a)) { worst = Double.NaN; worstRow = i; return Double.NaN; } s += a * a; if (Math.abs(a) > worst) { worst = Math.abs(a); worstRow = i; } }
        return Math.sqrt(s);
    }

    private void scales(double[] x) {
        scale = new double[n];
        for (int i = 0; i < n; i++) { double m = 0; for (int k = 0; k < col[i].length; k++) m = Math.max(m, Math.abs(val[i][k]) * unit(x[col[i][k]])); scale[i] = m > 0 && !Double.isNaN(m) ? m : 1; }
    }

    /** Newton step at x for the right-hand side -f (or another one). */
    private double[] step(double[] x, double[] rhs) {
        int[][] c = new int[n][];
        double[][] v = new double[n][];
        double[] b = new double[n];
        for (int i = 0; i < n; i++) {
            c[i] = col[i].clone();
            v[i] = new double[c[i].length];
            for (int k = 0; k < c[i].length; k++) v[i][k] = val[i][k] * unit(x[c[i][k]]) / scale[i];
            b[i] = rhs[i] / scale[i];
        }
        double[] d = Linear.solve(c, v, b);
        for (int j = 0; j < n; j++) d[j] *= unit(x[j]);
        return d;
    }

    /** Largest relative error of the equations at x. */
    double error(double[] x) { Node.Grad g = new Node.Grad(n); jacobian(x, g); scales(x); size(f); return worst; }

    /** Improves x until every equation holds. Returns false if it cannot. */
    boolean solve(double[] x, int most) {
        Node.Grad g = new Node.Grad(n);
        trouble = "";
        double last = Double.POSITIVE_INFINITY;
        int stuck = 0;
        for (iterations = 0; iterations < most; iterations++) {
            jacobian(x, g);
            scales(x);
            double s0 = size(f);
            if (Double.isNaN(s0)) { trouble = "the equation " + rows[worstRow].name + " cannot be computed"; return false; }
            if (worst < 1e-12) return true;
            if (worst < 1e-9 && worst > 0.3 * last) return true;        // as exact as the arithmetic allows
            last = worst;
            double[] rhs = new double[n], d;
            for (int i = 0; i < n; i++) rhs[i] = -f[i];
            try { d = step(x, rhs); } catch (Linear.Singular e) {
                if (worst < 1e-9) return true;
                trouble = e.row >= 0 ? "the equation " + rows[e.row].name + " no longer depends on anything" : e.column >= 0 ? "nothing determines " + unknown[e.column] : "the equations do not determine every variable";
                return false;
            }
            double t = 1;
            for (int j = 0; j < n; j++) if (positive[j] && x[j] > 0 && d[j] < -0.9 * x[j]) t = Math.min(t, 0.9 * x[j] / -d[j]);
            double[] y = new double[n];
            boolean ok = false;
            for (int cut = 0; cut < 30; cut++, t /= 2) {
                for (int j = 0; j < n; j++) y[j] = x[j] + t * d[j];
                double s1 = size(values(y));
                if (s1 < (1 - 1e-4 * t) * s0 || s1 < 1e-13) { ok = true; break; }
            }
            if (!ok) {
                size(f);
                if (worst < 1e-9) return true;
                if (++stuck > 2) { trouble = "the largest error stays in the equation " + rows[worstRow].name; return false; }
                t = 1e-3;
                for (int j = 0; j < n; j++) y[j] = x[j] + t * d[j];
            }
            System.arraycopy(y, 0, x, 0, n);
        }
        trouble = "the largest error stays in the equation " + rows[worstRow].name;
        return error(x) < 1e-9;
    }

    /** The direction in which x moves when the right-hand sides change at the rate df. */
    double[] slope(double[] x, double[] df) {
        jacobian(x, new Node.Grad(n));
        scales(x);
        double[] rhs = new double[n];
        for (int i = 0; i < n; i++) rhs[i] = -df[i];
        return step(x, rhs);
    }
    double[] raw(double[] x) { return values(x); }
}
