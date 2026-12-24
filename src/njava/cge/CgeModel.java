package njava.cge;

import njava.Out;
import njava.cge.Lang.*;
import njava.cge.State.*;
import tech.tablesaw.api.*;

import java.nio.file.*;
import java.util.*;
import java.util.stream.*;

/**
 * A computable general equilibrium model written as readable text: sets, parameters, variables and equations.
 *
 * <pre>
 * CgeModel m = CgeLibrary.model("textbook");        // a ready-made model with its data
 * CgeModel m = CgeModel.of(text, sam);              // your own equations and your own social accounting matrix
 * m.check();                                        // square? repeats the data? no money illusion?
 * CgeResult r = m.run("tm = 0");                    // change something and solve again
 * r.summary();
 * </pre>
 *
 * A model never changes: with(), closure() and scenario() return a new one.
 */
public final class CgeModel {
    private final String text;
    private final List<Stmt> program;
    private final Sam given;
    private final List<String> overrides;
    final List<String> changes;
    private final Map<String, Stmt> closures = new LinkedHashMap<>();
    private final List<Stmt> equations = new ArrayList<>();
    private final List<Stmt> fixes = new ArrayList<>();
    private final List<String> notes = new ArrayList<>();
    private String title = "CGE model", numeraire;
    State state;                // values of this scenario
    private Root root;          // shared by all scenarios of one model
    String closureName = "";

    /** The base year of a model: found once, shared by its scenarios. */
    private static final class Root { State state; double error; String where = ""; boolean ready; }

    // ------------------------------------------------------------------ making a model

    /** A model from its text. The text holds its own numbers or its own social accounting matrix. */
    public static CgeModel of(String text) { return new CgeModel(text, null, List.of(), List.of()); }
    /** A model from its text and a social accounting matrix. */
    public static CgeModel of(String text, Sam sam) { return new CgeModel(text, sam, List.of(), List.of()); }
    /** The same, with sets and parameters of your own: "a = farm industry; sigma = 1.5". */
    public static CgeModel of(String text, Sam sam, String with) { return new CgeModel(text, sam, with == null || with.isBlank() ? List.of() : List.of(with), List.of()); }
    /** A model from a text file that holds its own data. */
    public static CgeModel read(String file) { return read(file, null); }
    /** A model from a text file, with a matrix. */
    public static CgeModel read(String file, Sam sam) {
        try { return of(Files.readString(Path.of(file)), sam); } catch (java.io.IOException e) { throw new IllegalArgumentException("The file " + file + " could not be read: " + e.getMessage()); }
    }

    private CgeModel(String text, Sam sam, List<String> overrides, List<String> changes) {
        this.text = text;
        this.given = sam;
        this.overrides = overrides;
        this.program = merge(Lang.model(text));
        this.changes = new ArrayList<>();
        build();
        for (String c : changes) apply(c);
    }

    private CgeModel(CgeModel m) {
        text = m.text; program = m.program; given = m.given; overrides = m.overrides;
        changes = new ArrayList<>(m.changes);
        closures.putAll(m.closures); equations.addAll(m.equations); fixes.addAll(m.fixes); notes.addAll(m.notes);
        title = m.title; numeraire = m.numeraire; closureName = m.closureName;
        root = m.root;
        state = (m.changes.isEmpty() && root.ready ? root.state : m.state).copy();
    }

    /** The same model calibrated again with other sets, elasticities or shares: with("sigma = 4; sigma('MLK') = 3"). */
    public CgeModel with(String values) {
        List<String> o = new ArrayList<>(overrides);
        o.add(values);
        return new CgeModel(text, given, o, changes);
    }

    /**
     * This model with more statements. A set, parameter, variable, equation, result or closure with a name that exists already takes
     * the place of the old one, and "drop name" removes an equation.
     */
    public CgeModel extend(String more) { return new CgeModel(text + "\n" + more, given, overrides, changes); }

    private static List<Stmt> merge(List<Stmt> l) {
        List<Stmt> out = new ArrayList<>();
        for (Stmt s : l) {
            if (s.kind == Kind.DROP) {
                for (String n : s.text.split("[\\s,]+")) if (!out.removeIf(o -> o.kind == Kind.EQ && o.name.equals(n))) throw s.error("There is no equation " + n + " to drop.");
                continue;
            }
            int at = -1;
            for (int i = 0; i < out.size(); i++) if (s.name != null && out.get(i).kind == s.kind && out.get(i).name.equals(s.name) || s.kind == out.get(i).kind && (s.kind == Kind.TITLE || s.kind == Kind.SAM || s.kind == Kind.NUMERAIRE)) at = i;
            if (at >= 0) out.set(at, s); else out.add(s);
        }
        return out;
    }

    private void build() {
        state = new State();
        state.sam = given;
        Map<String, List<Stmt>> over = new LinkedHashMap<>();
        for (String o : overrides) for (Stmt s : Lang.changes(o)) {
            if (s.kind != Kind.ASSIGN) throw s.error("with() takes values only. Use scenario() or closure() for the rest.");
            over.computeIfAbsent(s.name, k -> new ArrayList<>()).add(s);
        }
        Set<String> used = new HashSet<>();
        for (Stmt s : program) {
            switch (s.kind) {
                case TITLE -> title = s.text;
                case NOTE -> notes.add(s.text);
                case SAM -> { if (given == null) state.sam = Sam.parse(s.text); }
                case SET -> makeSet(s, over, used);
                case PAR, VAR, OUT -> {
                    Sym y = symbol(s);
                    if (s.kind == Kind.OUT) { y.expr = s.right; y.cond = s.cond; break; }
                    fill(y, s);
                    if (over.containsKey(s.name)) { used.add(s.name); for (Stmt o : over.get(s.name)) { if (s.kind == Kind.VAR) throw o.error(s.name + " is a variable. Only sets and parameters can be given before calibration."); assign(o); } }
                }
                case EQ -> { equations.add(s); }
                case FIX, FREE -> { hold(s); }
                case NUMERAIRE -> { numeraire = s.text; Stmt f = new Stmt(); f.kind = Kind.FIX; f.text = s.text; f.source = s.source; f.line = s.line; hold(f); }
                case CLOSURE -> closures.put(s.name, s);
                default -> throw s.error("Not allowed here.");
            }
        }
        for (String k : over.keySet()) if (!used.contains(k)) {
            Stmt o = over.get(k).get(0);
            String c = State.near(k, Stream.concat(state.sets.keySet().stream(), state.syms.keySet().stream()).toList());
            throw o.error("The model has no set or parameter called " + k + (c == null ? "." : ". Did you mean " + c + "?"));
        }
        root = new Root();
        root.state = state;
        state = state.copy();
    }

    private void makeSet(Stmt s, Map<String, List<Stmt>> over, Set<String> used) {
        SetDef d = new SetDef();
        d.name = s.names.get(0);
        d.label = s.label;
        String data = s.data;
        for (String n : s.names) if (over.containsKey(n)) { used.add(n); data = over.get(n).get(over.get(n).size() - 1).data; }
        if (data != null) for (String e : data.replace(",", " ").trim().split("\\s+")) {
            if (e.isEmpty()) continue;
            if (e.startsWith("{") && e.endsWith("}")) { state.set(e.substring(1, e.length() - 1), s).el.forEach(d::add); continue; }     // all elements of another set
            if (e.contains("*") && state.sam != null) { for (int i : state.sam.pick(e)) d.add(state.sam.n[i]); continue; }       // accounts of the matrix by pattern
            if ((e.startsWith("\"") || e.startsWith("'")) && e.length() > 1) e = e.substring(1, e.length() - 1);
            if (e.matches("\\d+\\.\\.\\d+")) { String[] p = e.split("\\.\\."); for (int i = Integer.parseInt(p[0]); i <= Integer.parseInt(p[1]); i++) d.add(String.valueOf(i)); }
            else d.add(e);
        }
        if (s.args.size() > 1) throw s.error("A set belongs to one larger set.");
        if (s.args.size() == 1) {
            SetDef up = state.set(s.args.get(0).text(), s);
            if (data == null) { Env env = new Env(); state.each(new String[]{s.args.get(0).text()}, env, s, () -> { if (state.truth(s.cond, env, null, s)) d.add(env.get(s.args.get(0).text())); }); }
            else for (String e : d.el) if (!up.pos.containsKey(e)) throw s.error("\"" + e + "\" of the set " + d.name + " is not in the set " + up.name + ".");
        } else if (data == null) throw s.error("A set made by a condition belongs to a larger set: set traded(i) = exports(i) > 0");
        for (String n : s.names) { if (state.syms.containsKey(n)) throw s.error("The name " + n + " is used twice."); state.sets.put(n, d); }
    }

    private Sym symbol(Stmt s) {
        if (state.syms.containsKey(s.name) || state.sets.containsKey(s.name) || Lang.FUNCTIONS.contains(s.name) || s.name.equals("sum") || s.name.equals("prod")) throw s.error("The name " + s.name + " is used twice.");
        Sym y = new Sym();
        y.name = s.name;
        y.label = s.label;
        y.kind = s.kind;
        y.dom = s.args.stream().map(Arg::text).toArray(String[]::new);
        y.sets = Arrays.stream(y.dom).map(d -> state.set(d, s)).toArray(SetDef[]::new);
        int n = 1;
        for (SetDef d : y.sets) n *= d.el.size();
        y.v = new double[n];
        if (s.kind == Kind.VAR) { y.on = new boolean[n]; y.fixed = new boolean[n]; }
        state.syms.put(s.name, y);
        return y;
    }

    private void fill(Sym y, Stmt s) {
        if (s.data != null) {       // name(i): a 1, b 2
            for (String p : s.data.split("[,\\n]+")) {
                p = p.strip();
                if (p.isEmpty()) continue;
                int c = Math.max(p.lastIndexOf(' '), p.lastIndexOf('\t'));
                if (y.sets.length == 0 || c < 0) throw s.error("Values look like this: par x(i): bread 5, milk 3");
                double v;
                try { v = Double.parseDouble(p.substring(c + 1)); } catch (NumberFormatException e) { throw s.error("Not a number: " + p.substring(c + 1)); }
                String[] k = y.sets.length == 1 ? new String[]{p.substring(0, c).strip()} : p.substring(0, c).strip().split("\\s*\\.\\s*");
                y.v[state.index(y, Arrays.stream(k).map(e -> new Arg(e, true)).toList(), new Env(), s)] = v;
            }
            return;
        }
        Env env = new Env();
        int[] k = {0};
        state.each(y.dom, env, s, () -> {
            int i = k[0]++;
            if (s.cond != null && !state.truth(s.cond, env, null, s)) return;
            double v = state.value(s.right, env, null, s);
            if (Double.isNaN(v) || Double.isInfinite(v)) throw s.error("The value of " + y.element(i) + " is not a number.");
            y.v[i] = v;
            if (y.on != null) y.on[i] = true;
        });
    }

    /** Sets values: name(i,'x') = expression. */
    private void assign(Stmt s) {
        if (state.sets.containsKey(s.name)) throw s.error("Sets are chosen before calibration: use with(\"" + s.source + "\").");
        Sym y = state.sym(s.name, s);
        if (y.kind == Kind.OUT) throw s.error(s.name + " is a result. It cannot be set.");
        String data = s.data;
        int f = Lang.word(data, "if");
        Expr cond = f < 0 ? null : Lang.expression(data.substring(f + 2), s), right = Lang.expression(f < 0 ? data : data.substring(0, f), s);
        double[] v = y.v.clone();
        over(y, s.args, s, (env, i) -> {
            if (cond != null && !state.truth(cond, env, null, s)) return;
            if (y.kind == Kind.VAR && y.on[i] && !y.fixed[i]) throw s.error(y.element(i) + " is found by the model. Change a parameter or a fixed variable, or hold it with fix.");
            v[i] = state.value(right, env, null, s);
            if (Double.isNaN(v[i]) || Double.isInfinite(v[i])) throw s.error("The new value of " + y.element(i) + " is not a number.");
        });
        System.arraycopy(v, 0, y.v, 0, v.length);
    }

    private interface Cell { void at(Env env, int k); }

    /** Goes over the elements named by the arguments: an index name stands for all its elements. */
    private void over(Sym y, List<Arg> args, Stmt s, Cell c) {
        List<Arg> a = args.isEmpty() ? Arrays.stream(y.dom).map(d -> new Arg(d, false)).toList() : args;
        if (a.size() != y.dom.length) throw s.error(y.name + " has " + y.dom.length + " index(es).");
        String[] ix = a.stream().filter(x -> !x.quoted() && state.sets.containsKey(x.text())).map(Arg::text).distinct().toArray(String[]::new);
        Env env = new Env();
        state.each(ix, env, s, () -> {
            List<String> added = new ArrayList<>();
            for (int d = 0; d < a.size(); d++) if (env.get(y.dom[d]) == null) { env.put(y.dom[d], state.element(a.get(d), env)); added.add(y.dom[d]); }
            c.at(env, state.index(y, a, env, s));
            for (String k : added) env.m.remove(k);
        });
    }

    private static List<String> items(String t) {
        List<String> l = new ArrayList<>();
        int from = 0;
        for (int i = Lang.top(t, ",", 0); i >= 0; i = Lang.top(t, ",", from)) { l.add(t.substring(from, i).strip()); from = i + 1; }
        l.add(t.substring(from).strip());
        l.removeIf(String::isEmpty);
        return l;
    }

    /** fix X(i), Y = 3 and free Z. */
    private void hold(Stmt s) {
        for (String item : items(s.text)) {
            int f = Lang.word(item, "if");
            Expr cond = f < 0 ? null : Lang.expression(item.substring(f + 2), s);
            String it = f < 0 ? item : item.substring(0, f);
            int e = Lang.top(it, "=", 0);
            Expr val = e < 0 ? null : Lang.expression(it.substring(e + 1), s);
            if (!(Lang.expression(e < 0 ? it : it.substring(0, e), s) instanceof Ref r)) throw s.error("After fix and free come names of variables.");
            Sym y = state.sym(r.name(), s);
            if (y.kind != Kind.VAR) throw s.error(y.name + " is not a variable, so it is always fixed.");
            over(y, r.args(), s, (env, i) -> {
                if (cond != null && !state.truth(cond, env, null, s)) return;
                y.fixed[i] = s.kind == Kind.FIX;
                if (val != null) { if (!y.fixed[i]) throw s.error("Only a fixed variable can be given a value."); y.v[i] = state.value(val, env, null, s); }
            });
        }
    }

    // ------------------------------------------------------------------ scenarios

    /** This model with changes, not yet solved: "tm = 0; FS('LAB') = 1.1*FS('LAB'); free GSAV; fix GADJ". */
    public CgeModel scenario(String changes) { if (!root.ready && !changes.isBlank()) ready(); CgeModel m = new CgeModel(this); m.apply(changes); return m; }

    private void apply(String c) {
        if (c.isBlank()) return;
        for (Stmt s : Lang.changes(c)) {
            if (s.kind == Kind.ASSIGN) assign(s);
            else if (s.kind == Kind.CLOSURE) for (String n : (s.name + " " + s.label).trim().split("[\\s,]+")) close(n, s);
            else if (s.kind == Kind.FIX || s.kind == Kind.FREE) hold(s);
            else throw s.error("Sets are chosen before calibration, with with().");
        }
        changes.add(c.strip().replaceAll("\\s+", " "));
    }

    /** Another way to close the model, by the names closures() lists. Several names go in one text. */
    public CgeModel closure(String names) {
        ready();
        CgeModel m = new CgeModel(this);
        for (String n : names.trim().split("[\\s,;]+")) { m.close(n, null); m.changes.add("closure " + n); }
        return m;
    }
    private void close(String n, Stmt at) {
        Stmt s = closures.get(n);
        if (s == null) throw new IllegalArgumentException("There is no closure called " + n + ". " + (closures.isEmpty() ? "Use scenario(\"free ...; fix ...\")." : "There are: " + String.join(", ", closures.keySet()) + "."));
        if (s.text != null) for (Stmt c : Lang.changes(s.text)) { if (c.kind == Kind.ASSIGN) assign(c); else hold(c); }
        closureName = closureName.isEmpty() ? n : closureName + ", " + n;
    }

    // ------------------------------------------------------------------ the system of equations

    private record Unknown(Sym s, int k) {}
    private static final class System1 { Solver solver; List<Unknown> unknowns; double[] x; }

    /** Writes the equations out for the values in st. */
    private System1 system(State st, boolean square) {
        List<Unknown> u = new ArrayList<>();
        for (Sym y : st.syms.values()) if (y.kind == Kind.VAR) {
            y.at = new int[y.size()];
            for (int k = 0; k < y.size(); k++) { y.at[k] = -1; if (y.on[k] && !y.fixed[k]) { y.at[k] = u.size(); u.add(new Unknown(y, k)); } }
        }
        int n = u.size();
        double[] x = new double[n];
        for (int i = 0; i < n; i++) x[i] = u.get(i).s.v[u.get(i).k];
        st.positive.clear();
        List<Solver.Row> rows = new ArrayList<>();
        for (Stmt e : equations) {
            String[] ix = e.args.stream().map(Arg::text).toArray(String[]::new);
            Env env = new Env();
            st.each(ix, env, e, () -> {
                if (e.cond != null && !st.truth(e.cond, env, null, e)) return;
                Solver.Row r = new Solver.Row();
                r.name = e.name + (ix.length == 0 ? "" : "(" + Arrays.stream(ix).map(env::get).collect(Collectors.joining(",")) + ")");
                Node.Adder d = new Node.Adder();
                double sign = e.rel.equals("<=") ? -1 : 1;
                d.add(st.node(e.left, env, true, null, e), sign);
                d.add(st.node(e.right, env, true, null, e), -sign);
                r.node = d.done();
                if (e.with != null) {
                    Sym y = st.sym(e.with.name(), e);
                    int k = st.index(y, e.with.args(), env, e);
                    if (y.kind != Kind.VAR || y.at[k] < 0) throw e.error(y.element(k) + " is not free, so nothing can keep the inequality.");
                    r.pair = y.at[k];
                    r.low = st.value(e.low, env, null, e);
                    r.node.ev(x);
                    double m = 0;
                    if (r.node instanceof Node.Sum s) { m = Math.abs(s.c); for (int i = 0; i < s.k.length; i++) m = Math.max(m, Math.abs(s.w[i] * s.k[i].v)); }
                    r.scale = m > 0 ? m : 1;
                }
                if (r.node instanceof Node.Const && r.pair < 0) {
                    if (Math.abs(r.node.v) < 1e-9) return;       // 0 = 0: nothing to solve
                    if (!square) return;
                    throw e.error("The equation " + r.name + " has no variable left and does not hold (" + Out.f(r.node.v, 6) + " instead of 0).");
                }
                rows.add(r);
            });
        }
        String[] names = u.stream().map(v -> v.s.element(v.k)).toArray(String[]::new);
        if (square && rows.size() != n) throw new IllegalArgumentException(unequal(rows, names));
        boolean[] pos = new boolean[n];
        for (int i : st.positive) pos[i] = true;
        System1 s = new System1();
        s.solver = new Solver(rows.toArray(new Solver.Row[0]), names, pos);
        s.unknowns = u;
        s.x = x;
        return s;
    }

    /** Says which variables or equations are left over when they are paired off. */
    private static String unequal(List<Solver.Row> rows, String[] names) {
        int n = names.length, m = rows.size();
        int[] of = new int[n];
        Arrays.fill(of, -1);
        int[][] uses = new int[m][];
        Node.Grad g = new Node.Grad(n);
        double[] one = new double[n];
        Arrays.fill(one, 1);
        for (int i = 0; i < m; i++) { rows.get(i).node.ev(one); g.clear(); rows.get(i).node.back(1, g); uses[i] = Arrays.copyOf(g.at, g.n); }
        List<String> lost = new ArrayList<>();
        for (int i = 0; i < m; i++) if (!pair(i, uses, of, new boolean[n])) lost.add(rows.get(i).name);
        List<String> free = new ArrayList<>();
        for (int j = 0; j < n; j++) if (of[j] < 0) free.add(names[j]);
        return "The model has " + n + " free variables and " + m + " equations. They must be equally many."
                + (free.isEmpty() ? "" : "\n  No equation is left for: " + State.shorten(free) + ". Fix something or add an equation.")
                + (lost.isEmpty() ? "" : "\n  No variable is left for: " + State.shorten(lost) + ". Free a variable or drop an equation.");
    }
    private static boolean pair(int i, int[][] uses, int[] of, boolean[] seen) {
        for (int j : uses[i]) if (!seen[j]) { seen[j] = true; if (of[j] < 0 || pair(of[j], uses, of, seen)) { of[j] = i; return true; } }
        return false;
    }

    private static void store(System1 s, double[] x) { for (int i = 0; i < x.length; i++) { Unknown u = s.unknowns.get(i); u.s.v[u.k] = x[i]; } }

    /** Makes sure the base values solve the model. */
    private synchronized Root ready() {
        synchronized (root) {
            if (root.ready) return root;
            System1 s = system(root.state, true);
            root.error = s.solver.error(s.x);
            if (!(root.error < 1e-7)) {
                root.where = Double.isNaN(root.error) || s.solver.rows.length == 0 ? "" : s.solver.rows[s.solver.worstRow].name;
                double[] x = s.x.clone();
                if (!s.solver.solve(x, 200)) throw new IllegalStateException("The starting values do not solve the model" + (root.where.isEmpty() ? "" : " (largest error in " + root.where + ")") + ", and no solution was found from there: " + s.solver.trouble + ".");
                store(s, x);
                // values of the scenario that were copied before the base was known
            } else if (root.error > 1e-13) { double[] x = s.x.clone(); if (s.solver.solve(x, 20)) store(s, x); }
            root.ready = true;
        }
        return root;
    }
    State base() { return ready().state; }

    /** Changes something and solves the model: run("tm = 0"). */
    public CgeResult run(String changes) { return scenario(changes).solve(); }

    /** Solves the model as it stands. */
    public CgeResult solve() { return new CgeResult(this, solve(base(), state), base(), "Newton"); }

    /** Finds the solution for the values in to, starting from the solved values in from. */
    State solve(State from, State to) {
        State now = to.copy();
        for (Sym y : now.syms.values()) if (y.kind == Kind.VAR) for (int k = 0; k < y.size(); k++) if (!y.fixed[k]) y.v[k] = from.syms.get(y.name).v[k];
        System1 s = system(now, true);
        double[] x0 = s.x.clone(), x = s.x.clone();
        if (s.solver.solve(x, 40)) { store(s, x); return now; }
        String why = s.solver.trouble;
        // the whole change at once was too much: go there step by step
        double done = 0, h = 0.25;
        x = x0;
        while (done < 1) {
            double next = Math.min(1, done + h);
            State mid = between(from, to, next);
            System1 q = system(mid, true);
            double[] y = x.clone();
            if (q.solver.solve(y, 25)) { x = y; done = next; h *= 1.7; if (done >= 1) { store(q, x); return mid; } }
            else { why = q.solver.trouble; h /= 2; if (h < 1.0 / 2048) break; }
        }
        // parameters that switch equations on have no way in between: start from the new equations and wear down their errors
        x = x0;
        s = system(now, true);
        s.solver.errors(x0);
        double gone = 0;
        h = 0.1;
        while (gone < 1) {
            double next = Math.min(1, gone + h);
            double[] y = x.clone();
            s.solver.part(1 - next);
            if (s.solver.solve(y, 25)) { x = y; gone = next; h *= 1.7; if (gone >= 1) { store(s, x); return now; } }
            else { h /= 2; if (h < 1.0 / 2048) break; }
        }
        throw new IllegalStateException("No solution was found" + (done > 0 ? " beyond " + Out.f(100 * done, 1) + "% of the change" : "") + ": " + why + ". The change may be more than this economy can absorb, or the closure may not fit it.");
    }

    private static State between(State a, State b, double t) {
        State m = b.copy();
        for (Sym y : m.syms.values()) if (y.v != null && y.kind != Kind.OUT) { double[] f = a.syms.get(y.name).v; for (int k = 0; k < y.size(); k++) if (y.kind == Kind.PAR || y.fixed[k]) y.v[k] = t == 1 ? y.v[k] : f[k] + t * (y.v[k] - f[k]); }
        return m;
    }

    /**
     * Solves by linear approximation, as Johansen (1960) and the MONASH and GTAP models do. One step gives Johansen's
     * first-order answer. More steps (Euler's method) come closer to the exact solution of run().
     */
    public CgeResult linear(String changes, int steps) {
        if (steps < 1) throw new IllegalArgumentException("The number of steps is at least 1.");
        CgeModel m = scenario(changes);
        State from = base(), to = m.state;
        double[] x = null;
        System1 s = null;
        for (int i = 0; i < steps; i++) {
            double t = (double) i / steps, h = 1e-5;
            s = system(between(from, to, t), true);
            if (x == null) { x = new double[s.x.length]; for (int j = 0; j < x.length; j++) x[j] = from.syms.get(s.unknowns.get(j).s.name).v[s.unknowns.get(j).k]; }
            double[] up = system(between(from, to, t + h), true).solver.raw(x), down = system(between(from, to, t - h), true).solver.raw(x), df = new double[x.length];
            for (int j = 0; j < df.length; j++) df[j] = (up[j] - down[j]) / (2 * h);
            double[] d = s.solver.slope(x, df);
            for (int j = 0; j < x.length; j++) x[j] += d[j] / steps;
        }
        State end = to.copy();
        System1 last = system(end, true);
        store(last, x);
        return new CgeResult(m, end, from, steps == 1 ? "linear, 1 step (Johansen)" : "linear, " + steps + " steps (Euler)");
    }

    // ------------------------------------------------------------------ years, searches and sensitivity

    /**
     * Solves year by year. After each year the updates in yearly are made with that year's results, for example
     * "K(i) = (1-dep)*K(i) + I(i); LS = 1.02*LS". A parameter called t, if the model has one, counts the years from 0.
     */
    public CgePath path(int from, int to, String yearly) { return path(from, to, yearly, ""); }
    /** The same with changes in given years, one per line: "2025: tm = 0". */
    public CgePath path(int from, int to, String yearly, String when) {
        Map<Integer, String> at = new HashMap<>();
        for (String l : when.split("\\R")) if (!l.isBlank()) {
            String[] p = l.split(":", 2);
            if (p.length < 2 || !p[0].strip().matches("\\d+")) throw new IllegalArgumentException("A change in a given year looks like this: 2025: tm = 0");
            at.merge(Integer.parseInt(p[0].strip()), p[1].strip(), (a, b) -> a + "; " + b);
        }
        List<CgeResult> r = new ArrayList<>();
        List<Integer> years = new ArrayList<>();
        CgeModel m = new CgeModel(this);
        State prev = base();
        for (int y = from; y <= to; y++) {
            if (m.state.syms.containsKey("t") && m.state.syms.get("t").kind == Kind.PAR) m.state.syms.get("t").v[0] = y - from;
            if (at.containsKey(y)) m.apply(at.get(y));
            State s;
            try { s = m.solve(prev, m.state); } catch (IllegalStateException e) { throw new IllegalStateException("Year " + y + ": " + e.getMessage(), e); }
            r.add(new CgeResult(m, s, base(), "Newton"));
            years.add(y);
            if (y == to) break;
            CgeModel n = new CgeModel(m);
            n.state = s.copy();
            for (Stmt u : Lang.changes(yearly)) { if (u.kind != Kind.ASSIGN) throw u.error("Yearly updates look like this: K(i) = 0.95*K(i) + I(i)"); n.assign(u); }
            prev = s;
            m = n;
        }
        return new CgePath(this, years, r);
    }

    /** One number of the solution after changes. */
    private double quick(String changes, String what) { return run(changes).get(what); }

    private static List<String> controls(String c) { List<String> l = items(c.replace(';', ',')); if (l.isEmpty()) throw new IllegalArgumentException("Name at least one parameter to choose."); return l; }
    private static String put(List<String> c, double[] v) { StringBuilder b = new StringBuilder(); for (int i = 0; i < v.length; i++) b.append(i == 0 ? "" : "; ").append(c.get(i)).append(" = ").append(Math.abs(v[i]) < 1e-9 ? "0" : new java.math.BigDecimal(v[i]).round(new java.math.MathContext(12)).stripTrailingZeros().toPlainString()); return b.toString(); }

    /** Finds the values of parameters, between low and high, that make a result as large as possible: optimise("tm('MLK')", 0, 1, "EV"). */
    public CgeResult optimise(String parameters, double low, double high, String result) {
        List<String> c = controls(parameters);
        java.util.function.ToDoubleFunction<double[]> f = v -> { try { double z = quick(put(c, v), result); return Double.isNaN(z) ? Double.NEGATIVE_INFINITY : z; } catch (IllegalStateException e) { return Double.NEGATIVE_INFINITY; } };
        return run(put(c, Search.max(f, c.size(), low, high)));
    }

    /** Finds the value of a parameter, between low and high, that brings a result to a goal: target("tq", 0, 1, "YG", 120). */
    public CgeResult target(String parameter, double low, double high, String result, double goal) {
        List<String> c = List.of(parameter);
        double x = Search.root(v -> quick(put(c, new double[]{v}), result) - goal, low, high, result, goal);
        return run(put(c, new double[]{x}));
    }

    /** A game: each player picks one parameter to make its own result as large as possible, given the others (Nash equilibrium). */
    public CgeResult nash(double low, double high, String... parameterThenResult) {
        if (parameterThenResult.length < 4 || parameterThenResult.length % 2 != 0) throw new IllegalArgumentException("nash(0, 1, \"tariff('A')\", \"EV('A')\", \"tariff('B')\", \"EV('B')\")");
        int n = parameterThenResult.length / 2;
        List<String> c = new ArrayList<>();
        for (int i = 0; i < n; i++) c.add(parameterThenResult[2 * i]);
        double[] v = new double[n];
        Arrays.fill(v, Math.max(low, Math.min(high, 0)));
        for (int round = 0; round < 60; round++) {
            double move = 0;
            for (int i = 0; i < n; i++) {
                int p = i;
                double[] w = v.clone();
                double best = Search.max(z -> { w[p] = z[0]; try { return quick(put(c, w), parameterThenResult[2 * p + 1]); } catch (IllegalStateException e) { return Double.NEGATIVE_INFINITY; } }, 1, low, high)[0];
                move = Math.max(move, Math.abs(best - v[i]));
                v[i] = best;
            }
            if (move < 1e-6 * (high - low)) break;
        }
        return run(put(c, v));
    }

    /** Results of the same changes for several values of an elasticity or another parameter used in calibration. */
    public Table sensitivity(String changes, String results, String parameter, double... values) {
        List<String> out = items(results);
        double[][] r = new double[out.size()][values.length];
        IntStream.range(0, values.length).parallel().forEach(i -> { CgeResult q = with(parameter + " = " + values[i]).run(changes); for (int k = 0; k < out.size(); k++) r[k][i] = q.effect(out.get(k)); });
        Table t = Table.create("sensitivity", DoubleColumn.create(parameter, values));
        for (int k = 0; k < out.size(); k++) t.addColumns(DoubleColumn.create(out.get(k), r[k]));
        return t;
    }

    /**
     * Draws the listed elasticities at random (log-normal around their values, spread in %), solves each time, and returns
     * one row per draw. The same seed gives the same draws. CgeResult.spread prints means and intervals.
     */
    public Table draws(String changes, String results, String parameters, double spread, int n, long seed) {
        List<String> out = items(results), ps = items(parameters);
        double sd = Math.sqrt(Math.log(1 + spread * spread / 1e4));
        Random g = new Random(seed);
        double[][] z = new double[n][ps.size()];
        for (double[] a : z) for (int k = 0; k < a.length; k++) a[k] = Math.exp(sd * g.nextGaussian() - sd * sd / 2);
        double[][] r = new double[out.size()][n];
        IntStream.range(0, n).parallel().forEach(i -> {
            StringBuilder b = new StringBuilder();
            for (int k = 0; k < ps.size(); k++) b.append(ps.get(k)).append(" = ").append(z[i][k]).append("*").append(ps.get(k)).append("; ");
            try { CgeResult q = with(b.toString()).run(changes); for (int k = 0; k < out.size(); k++) r[k][i] = q.effect(out.get(k)); }
            catch (IllegalStateException e) { for (double[] a : r) a[i] = Double.NaN; }
        });
        Table t = Table.create("draws");
        for (int k = 0; k < ps.size(); k++) { int kk = k; t.addColumns(DoubleColumn.create(ps.get(k) + " factor", Arrays.stream(z).mapToDouble(a -> a[kk]).toArray())); }
        for (int k = 0; k < out.size(); k++) t.addColumns(DoubleColumn.create(out.get(k), r[k]));
        return t;
    }

    // ------------------------------------------------------------------ looking at the model

    /** The text of the model. */
    public String text() { return text; }
    public String title() { return title; }
    /** The social accounting matrix behind the model. */
    public Sam sam() { return state.sam; }
    /** The value of anything in the base year: value("QF('LAB','BRD')"). */
    public double value(String expression) { return CgeResult.eval(base(), base(), expression); }

    /** Prints what the model is made of. */
    public void describe() {
        State s = base();
        System1 q = system(s, true);
        StringBuilder o = new StringBuilder(Out.title(title)).append('\n').append(Out.kv("equations", String.valueOf(q.solver.n), "blocks", String.valueOf(equations.size())));
        if (numeraire != null) o.append('\n').append(Out.kv("numeraire", numeraire));
        o.append('\n').append(Out.section("Sets")).append('\n');
        List<String[]> r = new ArrayList<>();
        Map<SetDef, List<String>> names = new LinkedHashMap<>();
        s.sets.forEach((k, d) -> names.computeIfAbsent(d, z -> new ArrayList<>()).add(k));
        names.forEach((d, l) -> r.add(new String[]{String.join(", ", l), d.label, d.el.isEmpty() ? "(empty)" : cut(State.shorten(d.el), 42)}));
        o.append(Out.block(new String[]{"set", "", "elements"}, r.toArray(new String[0][]), new boolean[]{false, false, false}, 1)).append('\n');
        for (Kind k : new Kind[]{Kind.VAR, Kind.PAR, Kind.OUT}) {
            List<String[]> l = new ArrayList<>();
            for (Sym y : s.syms.values()) if (y.kind == k) {
                String held = "";
                if (k == Kind.VAR) { int f = 0, on = 0; for (int i = 0; i < y.size(); i++) if (y.on[i]) { on++; if (y.fixed[i]) f++; } held = on == 0 ? "not used" : f == on ? "fixed" : f > 0 ? "part fixed" : ""; }
                l.add(new String[]{y.name + (y.dom.length == 0 ? "" : "(" + String.join(",", y.dom) + ")"), cut(y.label, 46), held});
            }
            if (!l.isEmpty()) o.append(Out.section(k == Kind.VAR ? "Variables" : k == Kind.PAR ? "Parameters" : "Results")).append('\n').append(Out.block(new String[]{"name", "", ""}, l.toArray(new String[0][]), new boolean[]{false, false, false}, 2)).append('\n');
        }
        if (!closures.isEmpty()) o.append(Out.section("Closures")).append('\n').append(Out.block(new String[]{"name", ""}, closures.values().stream().map(c -> new String[]{c.name, cut(c.label, 60)}).toArray(String[][]::new), new boolean[]{false, false}, 2)).append('\n');
        for (String n : notes) o.append(Out.reading(n)).append('\n');
        Out.print(o.toString().stripTrailing());
    }
    static String cut(String s, int n) { return s.length() <= n ? s : s.substring(0, n - 2).strip() + ".."; }

    /** Prints the equations as they are written. */
    public void equations() {
        StringBuilder o = new StringBuilder(Out.title(title + ": equations")).append('\n').append('\n');
        for (Stmt e : equations) o.append(e.source.strip().replaceFirst("^eq\\s+", "")).append('\n');
        System.out.println(Out.fit(Out.title(title + ": equations")));
        System.out.println(o.substring(o.indexOf("\n") + 1).stripTrailing());
    }

    /** Prints the closures by name. */
    public void closures() {
        if (closures.isEmpty()) { System.out.println("This model has no named closures. Use scenario(\"free ...; fix ...\")."); return; }
        List<String[]> rows = new ArrayList<>();
        for (Stmt c : closures.values()) {
            rows.add(new String[]{c.name, c.label});
            if (c.text != null) for (String l : c.text.strip().split("[;\\n]")) if (!l.isBlank()) rows.add(new String[]{"", "  " + cut(l.strip().replaceAll("\\s+", " "), 80)});
        }
        Out.print(Out.title(title + ": closures") + "\n" + Out.block(new String[]{"name", "what it does"}, rows.toArray(String[][]::new), new boolean[]{false, false}, 2));
    }

    /** What the checks found. */
    public record Check(int equations, double baseError, boolean repeatsData, String homogeneity, boolean ok) {}

    /** Runs the standard checks without printing. */
    public Check test() {
        Root r = ready();
        System1 q = system(r.state, true);
        String h = "";
        boolean ok = true;
        if (numeraire != null && !numeraire.contains(",")) {
            CgeResult d = new CgeModel(this).run(numeraire + " = 2*" + numeraire);
            State b = base();
            StringBuilder bad = new StringBuilder();
            double tol = 1e-6, all = 0;
            for (Sym y : b.syms.values()) if (y.kind == Kind.VAR) for (double z : y.v) all = Math.max(all, Math.abs(z));
            for (Sym y : b.syms.values()) if (y.kind == Kind.VAR) {
                double[] v = d.state.syms.get(y.name).v;
                boolean same = true, twice = true;
                double m = 0;
                for (double z : y.v) m = Math.max(m, Math.abs(z));
                m = Math.max(Math.max(m, 1e-3), 1e-3 * all * (m < 1e-9 * all ? 1 : 0));
                for (int k = 0; k < v.length; k++) { if (Math.abs(v[k] - y.v[k]) > tol * m) same = false; if (Math.abs(v[k] - 2 * y.v[k]) > tol * m) twice = false; }
                if (!same && !twice) bad.append(' ').append(y.name);
            }
            ok = bad.isEmpty();
            h = ok ? "holds" : "fails for" + bad;
        }
        return new Check(q.solver.n, r.error, r.error < 1e-7, h, ok);
    }

    /** Checks the model: as many equations as variables, base values that solve it, and no money illusion. Prints and returns whether all is well. */
    public boolean check() {
        Check c = test();
        StringBuilder o = new StringBuilder(Out.title(title + ": checks")).append('\n').append(Out.kv("equations", c.equations + ", as many as free variables")).append('\n')
                .append(Out.kv("base year", c.repeatsData ? "repeats the data, largest error " + String.format(Locale.ROOT, "%.0e", c.baseError) : "solved from the starting values")).append('\n');
        if (!c.homogeneity.isEmpty()) o.append(Out.kv("doubled prices", c.ok ? "prices double, no quantity changes" : c.homogeneity)).append('\n');
        if (!c.repeatsData) o.append(Out.reading("The starting values were not an equilibrium" + (root.where.isEmpty() ? "" : " (largest error in " + root.where + ")") + ", so the model was solved for its own base year. With data from a social accounting matrix this points to a mistake in the calibration.")).append('\n');
        if (!c.ok) o.append(Out.reading("Doubling the numeraire should leave quantities alone. Something in nominal terms is fixed: look at " + c.homogeneity.substring(10).strip() + "."));
        else o.append(Out.reading("The model passes."));
        if (state.sam != null && !state.sam.balanced()) o.append('\n').append(Out.reading("The social accounting matrix does not balance. Use sam.check() and sam.balance() first."));
        Out.print(o);
        return c.ok && c.repeatsData;
    }

    @Override public String toString() { return title + (changes.isEmpty() ? "" : " with " + String.join("; ", changes)); }
}
