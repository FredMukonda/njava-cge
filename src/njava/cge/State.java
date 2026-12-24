package njava.cge;

import njava.cge.Lang.*;
import java.util.*;

/** The numbers behind a model: sets, parameters and variables, and how expressions are read. */
final class State {
    static final class SetDef {
        String name, label = "";
        final List<String> el = new ArrayList<>();
        final Map<String, Integer> pos = new HashMap<>();
        void add(String e) { if (pos.putIfAbsent(e, el.size()) == null) el.add(e); }
    }

    /** A parameter, a variable or a reported result. */
    static final class Sym {
        String name, label = "";
        Kind kind;
        String[] dom;           // index names
        SetDef[] sets;
        double[] v;
        boolean[] on, fixed;    // variables only
        int[] at;               // position among the unknowns, or -1
        boolean[] positive;
        Expr expr, cond;        // reported results only
        int size() { return v.length; }
        String element(int k) { return name + where(k); }
        String[] key(int k) { String[] r = new String[sets.length]; for (int d = sets.length - 1; d >= 0; d--) { int n = sets[d].el.size(); r[d] = sets[d].el.get(k % n); k /= n; } return r; }
        String where(int k) { return sets.length == 0 ? "" : "(" + String.join(",", key(k)) + ")"; }
    }

    final Map<String, SetDef> sets = new LinkedHashMap<>();
    final Map<String, Sym> syms = new LinkedHashMap<>();
    Sam sam;

    State copy() {
        State s = new State();
        s.sets.putAll(sets);
        s.sam = sam;
        for (Sym a : syms.values()) {
            Sym b = new Sym();
            b.name = a.name; b.label = a.label; b.kind = a.kind; b.dom = a.dom; b.sets = a.sets; b.expr = a.expr; b.cond = a.cond;
            b.on = a.on; b.positive = a.positive;
            b.v = a.v == null ? null : a.v.clone();
            b.fixed = a.fixed == null ? null : a.fixed.clone();
            s.syms.put(b.name, b);
        }
        return s;
    }

    /** Index names and the elements they stand for now. */
    static final class Env {
        final Map<String, String> m = new HashMap<>();
        String get(String k) { return m.get(k); }
        String put(String k, String v) { return m.put(k, v); }
        void back(String k, String old) { if (old == null) m.remove(k); else m.put(k, old); }
        @Override public String toString() { return m.isEmpty() ? "" : " (at " + new TreeMap<>(m).toString().replaceAll("[{}]", "") + ")"; }
    }

    Sym sym(String n, Stmt st) {
        Sym s = syms.get(n);
        if (s == null) {
            if (sets.containsKey(n)) throw st.error("\"" + n + "\" is a set, not a value.");
            String close = near(n, syms.keySet());
            throw st.error("There is no parameter or variable called " + n + (close == null ? "." : ". Did you mean " + close + "?"));
        }
        return s;
    }

    static String near(String n, Collection<String> of) {
        String best = null;
        int d = 3;
        for (String c : of) { if (c.equalsIgnoreCase(n)) return c; int k = distance(n.toLowerCase(), c.toLowerCase()); if (k < d && k < Math.max(n.length(), 2)) { d = k; best = c; } }
        return best;
    }
    private static int distance(String a, String b) {
        int[] p = new int[b.length() + 1];
        for (int j = 0; j < p.length; j++) p[j] = j;
        for (int i = 1; i <= a.length(); i++) { int d = p[0]; p[0] = i; for (int j = 1; j < p.length; j++) { int t = p[j]; p[j] = Math.min(Math.min(p[j], p[j - 1]) + 1, d + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1)); d = t; } }
        return p[b.length()];
    }

    SetDef set(String n, Stmt st) { SetDef s = sets.get(n); if (s == null) { String c = near(n, sets.keySet()); throw st.error("There is no set called " + n + (c == null ? "." : ". Did you mean " + c + "?")); } return s; }

    /** Position of an element of a symbol. */
    int index(Sym s, List<Arg> args, Env env, Stmt st) {
        int k = 0;
        if (args.isEmpty() && s.sets.length > 0) {
            for (int d = 0; d < s.sets.length; d++) {
                String e = env.get(s.dom[d]);
                if (e == null) throw st.error(s.name + " needs an index: " + s.name + "(" + String.join(",", s.dom) + ").");
                k = k * s.sets[d].el.size() + at(s, d, e, st);
            }
            return k;
        }
        if (args.size() != s.sets.length) throw st.error(s.name + " has " + (s.sets.length == 0 ? "no index." : s.sets.length + (s.sets.length == 1 ? " index: " : " indexes: ") + s.name + "(" + String.join(",", s.dom) + ")."));
        for (int d = 0; d < s.sets.length; d++) k = k * s.sets[d].el.size() + at(s, d, element(args.get(d), env), st);
        return k;
    }
    private static int at(Sym s, int d, String e, Stmt st) {
        Integer p = s.sets[d].pos.get(e);
        if (p == null) throw st.error("\"" + e + "\" is not in the set " + s.sets[d].name + " that " + s.name + " runs over. The set has: " + shorten(s.sets[d].el) + ".");
        return p;
    }
    static String shorten(List<String> l) { return l.size() <= 14 ? String.join(" ", l) : String.join(" ", l.subList(0, 12)) + " ... (" + l.size() + ")"; }
    String element(Arg a, Env env) { if (a.quoted()) return a.text(); String e = env.get(a.text()); return e == null ? a.text() : e; }

    /** Runs something for every combination of the elements of some sets. */
    void each(String[] ix, Env env, Stmt st, Runnable r) { each(ix, 0, env, st, r); }
    private void each(String[] ix, int d, Env env, Stmt st, Runnable r) {
        if (d == ix.length) { r.run(); return; }
        SetDef s = set(ix[d], st);
        String old = env.get(ix[d]);
        for (String e : s.el) { env.put(ix[d], e); each(ix, d + 1, env, st, r); }
        env.back(ix[d], old);
    }

    // ------------------------------------------------------------------ reading expressions

    /** Writes an expression out for the current elements. If unknowns is false, variables count as their present values. */
    Node node(Expr e, Env env, boolean unknowns, State base, Stmt st) {
        if (e instanceof Num n) return new Node.Const(n.v());
        if (e instanceof Ref r) {
            if (r.name().equals("\"")) throw st.error("The element \"" + r.args().get(0).text() + "\" stands where a number should be.");
            if (r.name().equals("sam") && !r.args().isEmpty()) {
                if (sam == null) throw st.error("This model needs a social accounting matrix. Give one to CgeModel.of(text, sam).");
                if (r.args().size() != 2) throw st.error("sam needs the account that receives and the account that pays: sam(row, column).");
                return new Node.Const(sam.get(element(r.args().get(0), env), element(r.args().get(1), env)));
            }
            if (r.args().isEmpty() && env.get(r.name()) != null && !syms.containsKey(r.name())) throw st.error("The index " + r.name() + " stands where a number should be.");
            Sym s = sym(r.name(), st);
            if (s.kind == Kind.OUT) { return node(s, index(s, r.args(), env, st), base, st); }
            int k = index(s, r.args(), env, st);
            if (unknowns && s.kind == Kind.VAR && s.at[k] >= 0) return new Node.Var(s.at[k]);
            return new Node.Const(s.v[k]);
        }
        if (e instanceof Neg n) return Node.mul(new Node.Const(-1), node(n.a(), env, unknowns, base, st));
        if (e instanceof Agg a) {
            Node[] prod = {new Node.Const(1)};
            Node.Adder sum = new Node.Adder();
            each(a.index().toArray(new String[0]), env, st, () -> {
                if (a.cond() != null && !truth(a.cond(), env, base, st)) return;
                Node b = node(a.body(), env, unknowns, base, st);
                if (a.product()) prod[0] = Node.mul(prod[0], b); else sum.add(b, 1);
            });
            return a.product() ? prod[0] : sum.done();
        }
        if (e instanceof Call c) {
            if (c.fn().equals("base")) {
                if (base == null) throw st.error("base() works in results (out), not in equations.");
                return base.node(c.args().get(0), env, false, base, st);
            }
            int want = c.fn().equals("min") || c.fn().equals("max") ? 2 : 1;
            if (c.args().size() != want) throw st.error(c.fn() + " takes " + want + (want == 1 ? " value." : " values."));
            Node a = node(c.args().get(0), env, unknowns, base, st), b = want == 2 ? node(c.args().get(1), env, unknowns, base, st) : null;
            if (Node.isConst(a) && (b == null || Node.isConst(b))) return new Node.Const(Node.apply(c.fn(), a.v, b == null ? 0 : b.v));
            if ((c.fn().equals("log") || c.fn().equals("sqrt")) && a instanceof Node.Var v) positive.add(v.i);
            return new Node.Fn(c.fn(), a, b);
        }
        Bin b = (Bin) e;
        switch (b.op()) {
            case "+", "-" -> { Node.Adder s = new Node.Adder(); s.add(node(b.a(), env, unknowns, base, st), 1); s.add(node(b.b(), env, unknowns, base, st), b.op().equals("+") ? 1 : -1); return s.done(); }
            case "*" -> {
                Node x = node(b.a(), env, unknowns, base, st);
                if (Node.isConst(x, 0)) return x;                       // zero shares switch off what follows
                return Node.mul(x, node(b.b(), env, unknowns, base, st));
            }
            case "/" -> {
                Node x = node(b.a(), env, unknowns, base, st), y = node(b.b(), env, unknowns, base, st);
                if (Node.isConst(y)) { if (y.v == 0) throw st.error("Division by zero" + env + ". Add a condition with if, so that the zero cases are left out."); return Node.mul(x, new Node.Const(1 / y.v)); }
                if (Node.isConst(x, 0)) return x;
                return new Node.Div(x, y);
            }
            case "^" -> {
                Node x = node(b.a(), env, unknowns, base, st), y = node(b.b(), env, unknowns, base, st);
                if (Node.isConst(x) && Node.isConst(y)) return new Node.Const(Math.pow(x.v, y.v));
                if (Node.isConst(y)) {
                    if (y.v == 0) return new Node.Const(1);
                    if (y.v == 1) return x;
                    if (x instanceof Node.Var v && (y.v != Math.rint(y.v) || y.v < 0)) positive.add(v.i);
                    return new Node.Pow(x, y.v);
                }
                if (x instanceof Node.Var v) positive.add(v.i);
                return new Node.Fn("^", x, y);
            }
            default -> { return new Node.Const(truth(b, env, base, st) ? 1 : 0); }
        }
    }

    /** Unknowns that are raised to a power or in a logarithm, and so stay above zero. */
    final Set<Integer> positive = new HashSet<>();

    private Node node(Sym s, int k, State base, Stmt st) {
        Env env = new Env();
        String[] key = s.key(k);
        for (int d = 0; d < key.length; d++) env.put(s.dom[d], key[d]);
        if (s.cond != null && !truth(s.cond, env, base, st)) return new Node.Const(Double.NaN);
        return node(s.expr, env, false, base, st);
    }

    double value(Expr e, Env env, State base, Stmt st) { return node(e, env, false, base, st).ev(null); }

    /** A value for reports: what is left of large numbers that cancel out counts as zero. */
    double shown(Expr e, Env env, State base, Stmt st) { Node n = node(e, env, false, base, st); return Math.abs(n.v) < 1e-9 * Node.size(n) ? 0 : n.v; }

    boolean truth(Expr e, Env env, State base, Stmt st) {
        if (e instanceof Bin b) {
            switch (b.op()) {
                case "and": return truth(b.a(), env, base, st) && truth(b.b(), env, base, st);
                case "or": return truth(b.a(), env, base, st) || truth(b.b(), env, base, st);
                case "in": {
                    String x = name(b.a(), env);
                    if (x == null || !(b.b() instanceof Ref r)) throw st.error("\"in\" compares an index with a set, for example: i in traded");
                    return set(r.name(), st).pos.containsKey(x);
                }
                case "==", "!=": {
                    String x = name(b.a(), env), y = name(b.b(), env);
                    if (x != null || y != null) {
                        if (x == null && b.a() instanceof Ref r && r.args().isEmpty()) x = word(r.name(), st);
                        if (y == null && b.b() instanceof Ref r && r.args().isEmpty()) y = word(r.name(), st);
                        return Objects.equals(x, y) == b.op().equals("==");
                    }
                }
                default: break;
            }
            if (Set.of("==", "!=", ">", "<", ">=", "<=").contains(b.op())) {
                double x = value(b.a(), env, base, st), y = value(b.b(), env, base, st);
                return switch (b.op()) { case "==" -> x == y; case "!=" -> x != y; case ">" -> x > y; case "<" -> x < y; case ">=" -> x >= y; default -> x <= y; };
            }
        }
        return value(e, env, base, st) != 0;
    }
    private String word(String n, Stmt st) {
        if (sets.values().stream().anyMatch(d -> d.pos.containsKey(n))) return n;
        if (sets.containsKey(n)) throw st.error("To compare an index with a set write \"in\": i in " + n);
        throw st.error("No set has an element " + n + ".");
    }
    /** The element an expression stands for, or null if it is a number. */
    private String name(Expr e, Env env) {
        if (!(e instanceof Ref r)) return null;
        if (r.name().equals("\"")) return r.args().get(0).text();
        return r.args().isEmpty() && !syms.containsKey(r.name()) ? env.get(r.name()) : null;
    }
}
