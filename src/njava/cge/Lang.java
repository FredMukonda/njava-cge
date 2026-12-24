package njava.cge;

import java.util.*;

/** The model language: statements and expressions. */
final class Lang {
    private Lang() {}

    interface Expr {}
    record Num(double v) implements Expr {}
    /** A name, with or without arguments. An argument in quotes is always an element. */
    record Ref(String name, List<Arg> args) implements Expr {}
    record Arg(String text, boolean quoted) {}
    record Bin(String op, Expr a, Expr b) implements Expr {}
    record Neg(Expr a) implements Expr {}
    record Call(String fn, List<Expr> args) implements Expr {}
    record Agg(boolean product, List<String> index, Expr cond, Expr body) implements Expr {}

    enum Kind { SET, PAR, VAR, EQ, OUT, FIX, FREE, CLOSURE, NUMERAIRE, DROP, TITLE, NOTE, SAM, ASSIGN }

    /** One statement of a model or of a scenario. */
    static final class Stmt {
        Kind kind;
        int line;
        String source = "";             // as written
        String name, label = "", text = "", rel = "=";
        List<Arg> args = List.of();
        List<String> names = List.of(); // names of a set and its aliases
        Expr cond, left, right, low;
        String data;                    // text after ":" for sets and parameters
        Ref with;                       // the variable that goes with an inequality

        IllegalArgumentException error(String why) {
            return new IllegalArgumentException(why + (line > 0 ? "\n  line " + line + ": " : "\n  in: ") + source.strip().lines().findFirst().orElse(""));
        }
    }

    static final Set<String> KEYS = Set.of("set", "par", "var", "eq", "out", "fix", "free", "closure", "numeraire", "drop", "title", "note", "sam");
    static final Set<String> FUNCTIONS = Set.of("exp", "log", "sqrt", "abs", "min", "max", "base", "sam");

    /** Splits a text into statements. A model statement starts with a keyword at the start of a line and runs until the next one. */
    static List<Stmt> model(String text) {
        List<Stmt> out = new ArrayList<>();
        String[] lines = text.split("\\R", -1);
        StringBuilder cur = null;
        int start = 0;
        for (int i = 0; i < lines.length; i++) {
            String l = strip(lines[i]);
            String first = l.strip().split("[\\s(]+", 2)[0];
            if (first.equals("sam") && l.strip().equals("sam")) {
                if (cur != null) { out.add(parse(cur.toString(), start)); cur = null; }
                StringBuilder s = new StringBuilder();
                int j = i + 1;
                for (; j < lines.length && !strip(lines[j]).strip().equals("end"); j++) s.append(strip(lines[j])).append('\n');
                if (j == lines.length) throw new IllegalArgumentException("The sam block that starts in line " + (i + 1) + " has no line that says end.");
                Stmt st = new Stmt();
                st.kind = Kind.SAM; st.line = i + 1; st.text = s.toString(); st.source = "sam";
                out.add(st);
                i = j;
                continue;
            }
            if (KEYS.contains(first) && !l.isEmpty() && !l.strip().matches("\\w+\\s*=.*")) {
                if (cur != null) out.add(parse(cur.toString(), start));
                cur = new StringBuilder(l);
                start = i + 1;
            } else if (cur != null) cur.append('\n').append(l);
            else if (!l.isBlank()) throw new IllegalArgumentException("Line " + (i + 1) + " does not start with one of the words " + String.join(", ", new TreeSet<>(KEYS)) + ":\n  " + l.strip());
        }
        if (cur != null) out.add(parse(cur.toString(), start));
        return out;
    }

    private static String strip(String l) {
        int k = l.indexOf('#');
        int c = l.indexOf("//");
        if (c >= 0 && (k < 0 || c < k)) k = c;
        return k < 0 ? l : l.substring(0, k);
    }

    /** The statements of a scenario: "tm = 0; free GSAV; fix GADJ". */
    static List<Stmt> changes(String text) {
        List<Stmt> out = new ArrayList<>();
        for (String s : text.split("[;\\r\\n]+")) {
            s = strip(s).strip();
            if (s.isEmpty()) continue;
            String first = s.split("\\s+", 2)[0];
            if (first.equals("fix") || first.equals("free") || first.equals("closure") || first.equals("set")) { out.add(parse(s, 0)); continue; }
            int e = top(s, "=", 0);
            if (e < 0) throw new IllegalArgumentException("A change looks like tm = 0 or FS('labour') = 1.1*FS('labour'), or it starts with fix, free or closure:\n  " + s);
            Stmt st = new Stmt();
            st.kind = Kind.ASSIGN; st.source = s;
            head(st, s.substring(0, e));
            st.data = s.substring(e + 1).strip();       // a set takes this as a list, everything else as an expression
            out.add(st);
        }
        return out;
    }

    private static Stmt parse(String s, int line) {
        Stmt st = new Stmt();
        st.line = line;
        st.source = s;
        s = s.strip();
        while (s.endsWith(";")) s = s.substring(0, s.length() - 1).strip();
        String[] p = s.split("\\s+", 2);
        String body = p.length > 1 ? p[1].strip() : "";
        st.kind = Kind.valueOf(p[0].toUpperCase(Locale.ROOT));
        switch (st.kind) {
            case TITLE, NOTE -> st.text = body.replaceAll("\\s+", " ");
            case NUMERAIRE, FIX, FREE, DROP -> st.text = body;
            case CLOSURE -> {
                int c = top(body, ":", 0);
                String h = (c < 0 ? body : body.substring(0, c)).strip();
                String[] w = h.split("\\s+", 2);
                st.name = w[0];
                st.label = w.length > 1 ? w[1].replaceAll("\\s+", " ") : "";
                st.text = c < 0 ? null : body.substring(c + 1).strip();
            }
            case SET -> {
                int c = first(top(body, ":", 0), top(body, "=", 0));
                if (c < 0) throw st.error("A set needs its elements, for example: set i goods: bread milk");
                String h = body.substring(0, c);
                List<String> names = new ArrayList<>();
                int k = h.indexOf(',');
                String restOfHead = h;
                if (k >= 0) {      // set i, j goods: ...
                    String[] parts = h.split("\\s*,\\s*");
                    for (int i = 0; i < parts.length - 1; i++) names.add(parts[i].strip());
                    restOfHead = parts[parts.length - 1];
                }
                head(st, restOfHead);
                names.add(st.name);
                st.names = names;
                String tail = body.substring(c + 1).strip();
                if (body.charAt(c) == ':') st.data = tail; else st.cond = expression(tail, st);
            }
            case PAR, VAR, OUT -> {
                int e = top(body, "=", 0), c = top(body, ":", 0);
                if (st.kind == Kind.PAR && c >= 0 && e < 0) { head(st, body.substring(0, c)); st.data = body.substring(c + 1).strip(); break; }
                if (e < 0) throw st.error("This statement needs a value after =.");
                head(st, body.substring(0, e));
                String t = body.substring(e + 1);
                int f = word(t, "if");
                if (f >= 0) { st.cond = expression(t.substring(f + 2), st); t = t.substring(0, f); }
                st.right = expression(t, st);
            }
            case EQ -> {
                int c = top(body, ":", 0);
                if (c < 0) throw st.error("An equation looks like this: eq name(i): left side = right side");
                String h = body.substring(0, c), t = body.substring(c + 1);
                int f = word(h, "if");
                if (f >= 0) { st.cond = expression(h.substring(f + 2), st); h = h.substring(0, f); }
                head(st, h);
                int w = word(t, "with");
                if (w >= 0) {
                    String q = t.substring(w + 4).strip();
                    int a = word(q, "above");
                    st.low = a < 0 ? new Num(0) : expression(q.substring(a + 5), st);
                    if (!(expression(a < 0 ? q : q.substring(0, a), st) instanceof Ref r)) throw st.error("After with comes the name of a variable.");
                    st.with = r;
                    t = t.substring(0, w);
                }
                int e = -1;
                for (String r : new String[]{">=", "<=", "="}) { e = top(t, r, 0); if (e >= 0) { st.rel = r; break; } }
                if (e < 0) throw st.error("The equation has no = sign.");
                st.left = expression(t.substring(0, e), st);
                st.right = expression(t.substring(e + st.rel.length()), st);
                if (st.rel.equals("=") != (st.with == null)) throw st.error("An inequality needs the variable that goes with it, for example: cap >= emissions with price. An equation with = has none.");
            }
            default -> throw st.error("Not understood");
        }
        return st;
    }

    private static int first(int a, int b) { return a < 0 ? b : b < 0 ? a : Math.min(a, b); }

    /** Reads "name(i,j) label". */
    private static void head(Stmt st, String h) {
        h = h.strip();
        int k = 0;
        while (k < h.length() && (Character.isLetterOrDigit(h.charAt(k)) || h.charAt(k) == '_')) k++;
        if (k == 0) throw st.error("A name was expected.");
        st.name = h.substring(0, k);
        String r = h.substring(k);
        if (r.startsWith("(")) {
            int c = r.indexOf(')');
            if (c < 0) throw st.error("A closing bracket is missing.");
            List<Arg> a = new ArrayList<>();
            for (String x : r.substring(1, c).split(",")) { x = x.strip(); boolean q = x.length() > 1 && (x.charAt(0) == '"' || x.charAt(0) == '\''); a.add(new Arg(q ? x.substring(1, x.length() - 1) : x, q)); }
            st.args = a;
            r = r.substring(c + 1);
        }
        st.label = r.strip().replaceAll("\\s+", " ");
    }

    /** Position of a symbol outside brackets and quotes, or -1. A single = is not found inside ==, >=, <= or !=. */
    static int top(String s, String sym, int from) {
        int d = 0;
        char q = 0;
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (q != 0) { if (c == q) q = 0; continue; }
            if (c == '"' || c == '\'' && (i == 0 || !name(s.charAt(i - 1)))) { q = c; continue; }      // the ' in activity's is no quote
            if (c == '(') d++;
            if (c == ')') d--;
            if (d == 0 && s.startsWith(sym, i)) {
                if (sym.equals("=") && (i + 1 < s.length() && s.charAt(i + 1) == '=' || i > 0 && "=<>!".indexOf(s.charAt(i - 1)) >= 0)) continue;
                return i;
            }
        }
        return -1;
    }

    /** Position of a whole word outside brackets, or -1. */
    static int word(String s, String w) {
        for (int i = top(s, w, 0); i >= 0; i = top(s, w, i + 1)) {
            boolean l = i == 0 || !name(s.charAt(i - 1)), r = i + w.length() >= s.length() || !name(s.charAt(i + w.length()));
            int before = 0;
            for (int k = 0; k < i; k++) { if (s.charAt(k) == '(') before++; if (s.charAt(k) == ')') before--; }
            if (l && r && before == 0) return i;
        }
        return -1;
    }

    private static boolean name(char c) { return Character.isLetterOrDigit(c) || c == '_'; }

    // ------------------------------------------------------------------ expressions

    static Expr expression(String s, Stmt st) {
        P p = new P(s, st);
        Expr e = p.or();
        p.skip();
        if (p.i < s.length()) throw st.error("Not understood: \"" + s.substring(p.i).strip().lines().findFirst().orElse("") + "\"");
        return e;
    }

    private static final class P {
        final String s;
        final Stmt st;
        int i;
        P(String s, Stmt st) { this.s = s; this.st = st; }

        void skip() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }
        boolean take(String t) {
            skip();
            if (!s.startsWith(t, i)) return false;
            if (name(t.charAt(0)) && i + t.length() < s.length() && name(s.charAt(i + t.length()))) return false;
            i += t.length();
            return true;
        }
        void need(String t) { if (!take(t)) throw st.error("\"" + t + "\" is missing before \"" + s.substring(Math.min(i, s.length())).strip().lines().findFirst().orElse("the end") + "\"."); }

        Expr or() { Expr a = and(); while (take("or")) a = new Bin("or", a, and()); return a; }
        Expr and() { Expr a = compare(); while (take("and")) a = new Bin("and", a, compare()); return a; }
        Expr compare() {
            Expr a = sum();
            for (String op : new String[]{">=", "<=", "==", "!=", ">", "<", "in"}) if (take(op)) return new Bin(op, a, sum());
            return a;
        }
        Expr sum() {
            Expr a = term();
            while (true) { if (take("+")) a = new Bin("+", a, term()); else if (take("-")) a = new Bin("-", a, term()); else return a; }
        }
        Expr term() {
            Expr a = unary();
            while (true) { skip(); if (s.startsWith("**", i)) return a; if (take("*")) a = new Bin("*", a, unary()); else if (take("/")) a = new Bin("/", a, unary()); else return a; }
        }
        Expr unary() { if (take("-")) return new Neg(unary()); if (take("+")) return unary(); if (take("not")) return new Bin("==", unary(), new Num(0)); return power(); }
        Expr power() {
            Expr a = atom();
            if (take("^") || take("**")) { Expr b = take("-") ? new Neg(power()) : power(); return new Bin("^", a, b); }
            return a;
        }
        Expr atom() {
            skip();
            if (i >= s.length()) throw st.error("Something is missing at the end.");
            if (take("(")) { Expr e = or(); need(")"); return e; }
            char c = s.charAt(i);
            if (Character.isDigit(c) || c == '.') {
                int k = i;
                while (i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')) i++;
                if (i < s.length() && (s.charAt(i) == 'e' || s.charAt(i) == 'E')) {
                    int j = i + 1;
                    if (j < s.length() && (s.charAt(j) == '-' || s.charAt(j) == '+')) j++;
                    if (j < s.length() && Character.isDigit(s.charAt(j))) { i = j; while (i < s.length() && Character.isDigit(s.charAt(i))) i++; }
                }
                try { return new Num(Double.parseDouble(s.substring(k, i))); } catch (NumberFormatException e) { throw st.error("Not a number: " + s.substring(k, i)); }
            }
            if (c == '"' || c == '\'') { Arg a = arg(); return new Ref("\"", List.of(a)); }
            if (!name(c)) throw st.error("Not understood: \"" + s.substring(i).strip().lines().findFirst().orElse("") + "\"");
            String n = id();
            skip();
            boolean open = i < s.length() && s.charAt(i) == '(';
            if ((n.equals("sum") || n.equals("prod")) && open) return aggregate(n.equals("prod"));
            if (FUNCTIONS.contains(n) && open && !n.equals("sam")) {
                i++;
                List<Expr> a = new ArrayList<>();
                do a.add(or()); while (take(","));
                need(")");
                return new Call(n, a);
            }
            if (!open) return new Ref(n, List.of());
            i++;
            List<Arg> a = new ArrayList<>();
            do a.add(arg()); while (take(","));
            need(")");
            return new Ref(n, a);
        }
        String id() { skip(); int k = i; while (i < s.length() && name(s.charAt(i))) i++; if (k == i) throw st.error("A name was expected at \"" + s.substring(k) + "\"."); return s.substring(k, i); }
        Arg arg() {
            skip();
            char c = i < s.length() ? s.charAt(i) : ' ';
            if (c == '"' || c == '\'') {
                int e = s.indexOf(c, i + 1);
                if (e < 0) throw st.error("A closing quote is missing.");
                Arg a = new Arg(s.substring(i + 1, e), true);
                i = e + 1;
                return a;
            }
            Arg a = new Arg(id(), false);
            skip();
            if (i < s.length() && s.charAt(i) != ',' && s.charAt(i) != ')') throw st.error("Inside brackets come index names or elements. Put an element with a sign in it in quotes: \"a-farm\".");
            return a;
        }
        Expr aggregate(boolean product) {
            need("(");
            List<String> ix = new ArrayList<>();
            Expr cond = null;
            ix.add(id());
            while (true) {
                if (take("if")) { cond = or(); need(","); break; }
                need(",");
                // another index, if a name follows and then a comma or "if"
                int k = i;
                skip();
                if (i < s.length() && Character.isLetter(s.charAt(i))) {
                    String n = id();
                    int m = i;
                    boolean more = take("if");
                    i = m;
                    skip();
                    if (more || i < s.length() && s.charAt(i) == ',') { ix.add(n); i = m; continue; }
                }
                i = k;
                break;
            }
            Expr b = or();
            need(")");
            return new Agg(product, ix, cond, b);
        }
    }
}
