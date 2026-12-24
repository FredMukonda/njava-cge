package njava.cge;

import java.util.*;

/** Solves sparse linear systems by elimination that looks for pivots with few entries (Markowitz), and goes dense at the end. */
final class Linear {
    private Linear() {}

    /** The system has no unique solution. row or column says where. */
    static final class Singular extends RuntimeException {
        final int row, column;
        Singular(int row, int column) { super("singular"); this.row = row; this.column = column; }
    }

    /** Solves A x = b. Row i has the columns col[i] with the values val[i]. The arrays are used up. */
    static double[] solve(int[][] col, double[][] val, double[] b) {
        int n = b.length;
        int[] len = new int[n], cc = new int[n];
        int[][] cr = new int[n][8];         // rows that hold a column (may list rows that no longer do)
        int[] cn = new int[n];
        for (int i = 0; i < n; i++) {
            len[i] = col[i].length;
            for (int c : col[i]) { cc[c]++; if (cn[c] == cr[c].length) cr[c] = Arrays.copyOf(cr[c], 2 * cn[c]); cr[c][cn[c]++] = i; }
        }
        boolean[] rowDone = new boolean[n], colDone = new boolean[n];
        int[] pr = new int[n], pc = new int[n];
        double[] pv = new double[n];
        double[] work = new double[n];
        int[] mark = new int[n];
        Arrays.fill(mark, -1);
        int stamp = 0, step = 0;
        long nnz = 0;
        for (int i = 0; i < n; i++) nnz += len[i];
        for (; step < n; step++) {
            int m = n - step;
            if (m > 2 && nnz > 0.35 * m * (double) m) break;
            // candidates: the rows with fewest entries
            int bestR = -1, bestK = -1;
            long best = Long.MAX_VALUE;
            int min = Integer.MAX_VALUE;
            for (int i = 0; i < n; i++) if (!rowDone[i] && len[i] < min) min = len[i];
            if (min == 0) { for (int i = 0; i < n; i++) if (!rowDone[i] && len[i] == 0) throw new Singular(i, -1); }
            int tried = 0;
            for (int want = min; want <= min + 2 && tried < 8 && best > (long) (want - 1) * (want - 1); want++)
                for (int i = 0; i < n && tried < 8; i++) {
                    if (rowDone[i] || len[i] != want) continue;
                    tried++;
                    double mx = 0;
                    for (int k = 0; k < len[i]; k++) mx = Math.max(mx, Math.abs(val[i][k]));
                    if (mx < 1e-13) { if (min == want) throw new Singular(i, -1); continue; }
                    for (int k = 0; k < len[i]; k++) if (Math.abs(val[i][k]) >= 0.05 * mx) {
                        long f = (long) (len[i] - 1) * (cc[col[i][k]] - 1);
                        if (f < best) { best = f; bestR = i; bestK = k; }
                    }
                }
            if (bestR < 0) throw new Singular(-1, -1);
            int r = bestR, c = col[r][bestK];
            double p = val[r][bestK];
            rowDone[r] = true;
            colDone[c] = true;
            pr[step] = r;
            pc[step] = c;
            pv[step] = p;
            nnz -= len[r];
            for (int k = 0; k < len[r]; k++) cc[col[r][k]]--;
            for (int q = 0; q < cn[c]; q++) {
                int i = cr[c][q];
                if (rowDone[i]) continue;
                int at = -1;
                for (int k = 0; k < len[i]; k++) if (col[i][k] == c) { at = k; break; }
                if (at < 0) continue;
                double f = val[i][at] / p;
                // drop the entry, then row i minus f times row r
                len[i]--;
                col[i][at] = col[i][len[i]];
                val[i][at] = val[i][len[i]];
                nnz--;
                b[i] -= f * b[r];
                stamp++;
                for (int k = 0; k < len[r]; k++) { int j = col[r][k]; if (j != c) { mark[j] = stamp; work[j] = -f * val[r][k]; } }
                for (int k = 0; k < len[i]; k++) { int j = col[i][k]; if (mark[j] == stamp) { val[i][k] += work[j]; mark[j] = 0; } }
                for (int k = 0; k < len[r]; k++) {
                    int j = col[r][k];
                    if (j == c || mark[j] != stamp || work[j] == 0) continue;
                    if (len[i] == col[i].length) { int s = Math.max(8, 2 * len[i]); col[i] = Arrays.copyOf(col[i], s); val[i] = Arrays.copyOf(val[i], s); }
                    col[i][len[i]] = j;
                    val[i][len[i]++] = work[j];
                    nnz++;
                    cc[j]++;
                    if (cn[j] == cr[j].length) cr[j] = Arrays.copyOf(cr[j], 2 * cn[j]);
                    cr[j][cn[j]++] = i;
                }
            }
            cn[c] = 0;
        }
        double[] x = new double[n];
        int m = n - step;
        if (m > 0) {
            int[] rows = new int[m], cols = new int[m], pos = new int[n];
            for (int i = 0, k = 0; i < n; i++) if (!rowDone[i]) rows[k++] = i;
            for (int j = 0, k = 0; j < n; j++) if (!colDone[j]) { pos[j] = k; cols[k++] = j; }
            double[][] a = new double[m][m + 1];
            for (int i = 0; i < m; i++) { int r = rows[i]; for (int k = 0; k < len[r]; k++) a[i][pos[col[r][k]]] += val[r][k]; a[i][m] = b[r]; }
            dense(a, rows, cols);
            for (int i = 0; i < m; i++) x[cols[i]] = a[i][m];
        }
        for (int s = step - 1; s >= 0; s--) {
            int r = pr[s];
            double t = b[r];
            for (int k = 0; k < len[r]; k++) if (col[r][k] != pc[s]) t -= val[r][k] * x[col[r][k]];
            x[pc[s]] = t / pv[s];
        }
        return x;
    }

    /** Dense elimination with row pivoting. The solution replaces the last column. */
    static void dense(double[][] a, int[] rows, int[] cols) {
        int n = a.length;
        for (int k = 0; k < n; k++) {
            int p = k;
            for (int i = k + 1; i < n; i++) if (Math.abs(a[i][k]) > Math.abs(a[p][k])) p = i;
            if (!(Math.abs(a[p][k]) > 1e-13)) throw new Singular(-1, cols == null ? k : cols[k]);
            double[] t = a[k]; a[k] = a[p]; a[p] = t;
            double[] ak = a[k];
            for (int i = k + 1; i < n; i++) {
                double[] ai = a[i];
                double f = ai[k] / ak[k];
                if (f != 0) for (int j = k + 1; j <= n; j++) ai[j] -= f * ak[j];
            }
        }
        for (int k = n - 1; k >= 0; k--) { double s = a[k][n]; for (int j = k + 1; j < n; j++) s -= a[k][j] * a[j][n]; a[k][n] = s / a[k][k]; }
    }

    /** Solves a small dense system. */
    static double[] small(double[][] m, double[] b) {
        int n = b.length;
        double[][] a = new double[n][];
        for (int i = 0; i < n; i++) { a[i] = Arrays.copyOf(m[i], n + 1); a[i][n] = b[i]; }
        dense(a, null, null);
        double[] x = new double[n];
        for (int i = 0; i < n; i++) x[i] = a[i][n];
        return x;
    }
}
