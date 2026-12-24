package njava.cge;

import java.util.*;

/** One equation or value written out for given elements, with exact derivatives (reverse mode). */
abstract class Node {
    double v;
    abstract double ev(double[] x);
    /** Adds a times the derivative to g and notes which entries were used. */
    abstract void back(double a, Grad g);

    static final class Grad {
        final double[] d;
        int[] at = new int[64];
        final boolean[] seen;
        int n;
        Grad(int size) { d = new double[size]; seen = new boolean[size]; }
        void add(int i, double a) { if (!seen[i]) { seen[i] = true; if (n == at.length) at = Arrays.copyOf(at, 2 * n); at[n++] = i; } d[i] += a; }
        void clear() { for (int k = 0; k < n; k++) { d[at[k]] = 0; seen[at[k]] = false; } n = 0; }
    }

    static final class Const extends Node {
        final double size;      // the largest number that went into it, to tell rounding errors from small numbers
        Const(double c) { this(c, Math.abs(c)); }
        Const(double c, double size) { v = c; this.size = size; }
        double ev(double[] x) { return v; }
        void back(double a, Grad g) {}
    }
    static final class Var extends Node {
        final int i;
        Var(int i) { this.i = i; }
        double ev(double[] x) { return v = x[i]; }
        void back(double a, Grad g) { g.add(i, a); }
    }
    static final class Sum extends Node {
        final Node[] k;
        final double[] w;
        final double c;
        Sum(Node[] k, double[] w, double c) { this.k = k; this.w = w; this.c = c; }
        double ev(double[] x) { double s = c; for (int i = 0; i < k.length; i++) s += w[i] * k[i].ev(x); return v = s; }
        void back(double a, Grad g) { for (int i = 0; i < k.length; i++) k[i].back(a * w[i], g); }
    }
    static final class Mul extends Node {
        final Node a, b;
        Mul(Node a, Node b) { this.a = a; this.b = b; }
        double ev(double[] x) { return v = a.ev(x) * b.ev(x); }
        void back(double s, Grad g) { a.back(s * b.v, g); b.back(s * a.v, g); }
    }
    static final class Div extends Node {
        final Node a, b;
        Div(Node a, Node b) { this.a = a; this.b = b; }
        double ev(double[] x) { return v = a.ev(x) / b.ev(x); }
        void back(double s, Grad g) { a.back(s / b.v, g); b.back(-s * v / b.v, g); }
    }
    static final class Pow extends Node {
        final Node a;
        final double p;
        Pow(Node a, double p) { this.a = a; this.p = p; }
        double ev(double[] x) { return v = Math.pow(a.ev(x), p); }
        void back(double s, Grad g) { a.back(s * p * Math.pow(a.v, p - 1), g); }
    }
    static final class Fn extends Node {
        final String f;
        final Node a, b;
        Fn(String f, Node a, Node b) { this.f = f; this.a = a; this.b = b; }
        double ev(double[] x) { return v = apply(f, a.ev(x), b == null ? 0 : b.ev(x)); }
        void back(double s, Grad g) {
            switch (f) {
                case "exp" -> a.back(s * v, g);
                case "log" -> a.back(s / a.v, g);
                case "sqrt" -> a.back(s / (2 * v), g);
                case "abs" -> a.back(a.v < 0 ? -s : s, g);
                case "min" -> (a.v <= b.v ? a : b).back(s, g);
                case "max" -> (a.v >= b.v ? a : b).back(s, g);
                case "^" -> { a.back(s * b.v * Math.pow(a.v, b.v - 1), g); b.back(s * v * Math.log(a.v), g); }
                default -> throw new IllegalStateException(f);
            }
        }
    }

    static double apply(String f, double a, double b) {
        return switch (f) {
            case "exp" -> Math.exp(a);
            case "log" -> Math.log(a);
            case "sqrt" -> Math.sqrt(a);
            case "abs" -> Math.abs(a);
            case "min" -> Math.min(a, b);
            case "max" -> Math.max(a, b);
            case "^" -> Math.pow(a, b);
            default -> throw new IllegalArgumentException("There is no function " + f + ".");
        };
    }

    static double size(Node n) { return n instanceof Const c ? c.size : Math.abs(n.v); }
    static boolean isConst(Node n) { return n instanceof Const; }
    static boolean isConst(Node n, double v) { return n instanceof Const && n.v == v; }

    /** Collects sums, so that a long sum is one node. */
    static final class Adder {
        final List<Node> k = new ArrayList<>();
        final List<Double> w = new ArrayList<>();
        double c, size;
        void add(Node n, double s) {
            if (n instanceof Const k) { c += s * n.v; size = Math.max(size, Math.abs(s) * k.size); }
            else if (n instanceof Sum u) { c += s * u.c; for (int i = 0; i < u.k.length; i++) { k.add(u.k[i]); w.add(s * u.w[i]); } }
            else { k.add(n); w.add(s); }
        }
        Node done() {
            if (k.isEmpty()) return new Const(c, size);
            if (k.size() == 1 && c == 0 && w.get(0) == 1) return k.get(0);
            return new Sum(k.toArray(new Node[0]), w.stream().mapToDouble(d -> d).toArray(), c);
        }
    }

    static Node mul(Node a, Node b) {
        if (isConst(a, 0) || isConst(b, 0)) return new Const(0);
        if (a instanceof Const && b instanceof Const) return new Const(a.v * b.v, Math.max(size(a) * Math.abs(b.v), Math.abs(a.v) * size(b)));
        if (a instanceof Const) { Adder s = new Adder(); s.add(b, a.v); return s.done(); }
        if (b instanceof Const) { Adder s = new Adder(); s.add(a, b.v); return s.done(); }
        return new Mul(a, b);
    }
}
