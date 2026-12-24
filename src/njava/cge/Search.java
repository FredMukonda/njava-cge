package njava.cge;

import java.util.*;
import java.util.function.*;

/** Small searches: the largest value of a function and the point where it is zero. */
final class Search {
    private Search() {}

    static double[] max(ToDoubleFunction<double[]> f, int n, double lo, double hi) {
        if (n == 1) {
            // a coarse grid first, so that a second hill is not missed, then golden section
            int m = 12;
            double[] v = new double[m + 1];
            java.util.stream.IntStream.rangeClosed(0, m).parallel().forEach(i -> v[i] = f.applyAsDouble(new double[]{lo + (hi - lo) * i / m}));
            int b = 0;
            for (int i = 1; i <= m; i++) if (v[i] > v[b]) b = i;
            if (v[b] == Double.NEGATIVE_INFINITY) throw new IllegalStateException("The model has no solution for any value between " + lo + " and " + hi + ".");
            double a = lo + (hi - lo) * Math.max(0, b - 1) / m, c = lo + (hi - lo) * Math.min(m, b + 1) / m, g = (Math.sqrt(5) - 1) / 2;
            double x1 = c - g * (c - a), x2 = a + g * (c - a), f1 = f.applyAsDouble(new double[]{x1}), f2 = f.applyAsDouble(new double[]{x2});
            while (c - a > 1e-8 * (hi - lo)) {
                if (f1 >= f2) { c = x2; x2 = x1; f2 = f1; x1 = c - g * (c - a); f1 = f.applyAsDouble(new double[]{x1}); }
                else { a = x1; x1 = x2; f1 = f2; x2 = a + g * (c - a); f2 = f.applyAsDouble(new double[]{x2}); }
            }
            double x = (a + c) / 2;
            return new double[]{v[b] >= f.applyAsDouble(new double[]{x}) ? lo + (hi - lo) * b / m : x};
        }
        // Nelder-Mead, restarted once, within the limits
        ToDoubleFunction<double[]> h = x -> { double[] y = x.clone(); for (int i = 0; i < n; i++) y[i] = Math.max(lo, Math.min(hi, y[i])); return f.applyAsDouble(y); };
        double[] best = new double[n];
        Arrays.fill(best, lo + 0.25 * (hi - lo));
        for (int pass = 0; pass < 3; pass++) {
            double[][] p = new double[n + 1][];
            double[] v = new double[n + 1];
            for (int i = 0; i <= n; i++) { p[i] = best.clone(); if (i > 0) p[i][i - 1] += (hi - lo) * (pass == 0 ? 0.2 : 0.03); v[i] = h.applyAsDouble(p[i]); }
            for (int it = 0; it < 400 * n; it++) {
                Integer[] o = new Integer[n + 1];
                for (int i = 0; i <= n; i++) o[i] = i;
                double[] vv = v;
                Arrays.sort(o, Comparator.comparingDouble(i -> -vv[i]));
                double[][] q = new double[n + 1][];
                double[] w = new double[n + 1];
                for (int i = 0; i <= n; i++) { q[i] = p[o[i]]; w[i] = v[o[i]]; }
                p = q; v = w;
                double size = 0;
                for (int i = 1; i <= n; i++) for (int j = 0; j < n; j++) size = Math.max(size, Math.abs(p[i][j] - p[0][j]));
                if (size < 1e-7 * (hi - lo)) break;
                double[] c = new double[n];
                for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) c[j] += p[i][j] / n;
                double[] r = mix(c, p[n], -1);
                double fr = h.applyAsDouble(r);
                if (fr > v[0]) { double[] e = mix(c, p[n], -2); double fe = h.applyAsDouble(e); if (fe > fr) { p[n] = e; v[n] = fe; } else { p[n] = r; v[n] = fr; } }
                else if (fr > v[n - 1]) { p[n] = r; v[n] = fr; }
                else {
                    double[] k = mix(c, p[n], 0.5);
                    double fk = h.applyAsDouble(k);
                    if (fk > v[n]) { p[n] = k; v[n] = fk; }
                    else for (int i = 1; i <= n; i++) { p[i] = mix(p[0], p[i], 0.5); v[i] = h.applyAsDouble(p[i]); }
                }
            }
            int b = 0;
            for (int i = 1; i <= n; i++) if (v[i] > v[b]) b = i;
            best = p[b].clone();
            for (int j = 0; j < n; j++) best[j] = Math.max(lo, Math.min(hi, best[j]));
        }
        return best;
    }
    private static double[] mix(double[] a, double[] b, double t) { double[] r = new double[a.length]; for (int i = 0; i < r.length; i++) r[i] = a[i] + t * (b[i] - a[i]); return r; }

    static double root(DoubleUnaryOperator f, double lo, double hi, String what, double goal) {
        double a = lo, b = hi, fa = f.applyAsDouble(a), fb = f.applyAsDouble(b);
        if (fa == 0) return a;
        if (fb == 0) return b;
        if (fa * fb > 0) throw new IllegalArgumentException(what + " goes from " + (fa + goal) + " to " + (fb + goal) + " between " + lo + " and " + hi + " and does not pass " + goal + ". Give wider limits.");
        for (int i = 0; i < 200 && Math.abs(b - a) > 1e-13 * Math.max(1, Math.abs(a)); i++) {
            double x = i % 3 == 2 ? (a + b) / 2 : b - fb * (b - a) / (fb - fa);
            if (!(x > Math.min(a, b) && x < Math.max(a, b))) x = (a + b) / 2;
            double fx = f.applyAsDouble(x);
            if (Math.abs(fx) < 1e-11 * Math.max(1, Math.abs(goal))) return x;
            if (fx * fa < 0) { b = x; fb = fx; } else { a = x; fa = fx; }
        }
        return (a + b) / 2;
    }
}
