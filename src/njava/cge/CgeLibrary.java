package njava.cge;

import njava.Out;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Ready-made CGE models, from the first textbook economy to a full country model. Their equations are text that you can read, print and change. */
public final class CgeLibrary {
    private CgeLibrary() {}

    private record Entry(String name, String on, String what) {}
    private static final List<Entry> ALL = List.of(
            new Entry("two_goods", null, "two goods, labour and capital (CES), one household"),
            new Entry("inputs", null, "three goods that are also inputs (input-output, Leontief)"),
            new Entry("les", "inputs", "the same with a linear expenditure system for demand"),
            new Entry("government", null, "taxes, transfers and public spending"),
            new Entry("textbook", null, "open economy: trade, taxes, saving, investment"),
            new Entry("quota", "textbook", "the same with limits on imports"),
            new Entry("monopoly", "textbook", "the same with a monopoly or a few firms per good"),
            new Entry("scale", "textbook", "the same with fixed costs and increasing returns"),
            new Entry("trade_theory", null, "small open economy: Rybczynski, Stolper-Samuelson"),
            new Entry("two_countries", null, "countries that trade with each other, tariff wars"),
            new Entry("firms", null, "Armington, Krugman and Melitz: trade with many firms"),
            new Entry("structuralist", null, "markup prices, demand-led output, income classes"),
            new Entry("energy", null, "energy nests, emissions, carbon cap and carbon tax"),
            new Entry("climate", null, "regions of the world: trade, energy, carbon markets, climate damage"),
            new Entry("standard", null, "full country model for any social accounting matrix"));

    /** The names of the models. */
    public static List<String> names() { return ALL.stream().map(Entry::name).toList(); }

    private static Entry entry(String n) {
        for (Entry e : ALL) if (e.name.equals(n)) return e;
        String c = State.near(n, names());
        throw new IllegalArgumentException("There is no model " + n + (c == null ? ". There are: " + String.join(", ", names()) + "." : ". Did you mean " + c + "?"));
    }

    /** The equations and data of a model as text. */
    public static String text(String name) {
        Entry e = entry(name);
        return (e.on == null ? "" : text(e.on) + "\n") + load(name);
    }
    private static String load(String name) { return (name.equals("climate") ? file("climate_data.cge") + "\n" : "") + file(name + ".cge"); }
    static String file(String name) {
        try (InputStream in = CgeLibrary.class.getResourceAsStream(name)) {
            if (in == null) throw new IllegalStateException("The file of the model " + name + " is missing from the package.");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    /** A model with its own small data set. */
    public static CgeModel model(String name) { return CgeModel.of(text(name)); }
    /** A model with your social accounting matrix. Name its accounts with sets: model("textbook", sam, "i = farm shop; h = lab cap"). */
    public static CgeModel model(String name, Sam sam, String with) { return CgeModel.of(text(name), sam, with); }

    /** The model "climate" for regions of your choice, with World Bank data: climate("zambia = ZMB; africa = SSF; europe = EUROPE; rest = WLD", 2022). A country belongs to the first region that names it. */
    public static CgeModel climate(String regions, int year) { return CgeModel.of(climateText(regions, year)); }
    /** The text of that model, data included. Save it to use it without the internet. */
    public static String climateText(String regions, int year) { return WorldData.text(regions, year) + "\n" + file("climate.cge"); }

    /** Prints the list of models. */
    public static void list() {
        Out.print(Out.title("CGE models in this package") + "\n" + Out.block(new String[]{"name", "what it is"}, ALL.stream().map(e -> new String[]{e.name, e.what}).toArray(String[][]::new), new boolean[]{false, false}, 2) + "\n"
                + Out.reading("CgeModel m = CgeLibrary.model(\"textbook\"); m.describe(); m.equations(); m.run(\"tm = 0\").summary();"));
    }

    /** Prints what the package can do. */
    public static void guide() {
        String[][] r = {
                {"build a SAM", "Sam.build(\"farm industry\").inputs(...). ... .make()"}, {"SAM from national accounts", "Sam.macro(\"consumption 60, ...\")"}, {"SAM of a country", "Sam.country(\"ZMB\", 2021)"}, {"read, type in", "Sam.read(file), Sam.parse(text)"},
                {"fill, balance, estimate", "s.complete(), s.balance(), s.estimate(). ... .solve()"}, {"multipliers, paths", "s.multipliers(\"gov s_i row\"), s.paths(from, to, ...)"},
                {"models", "CgeLibrary.list(), CgeLibrary.model(\"textbook\")"}, {"your own model", "CgeModel.of(text, sam)"}, {"look and check", "m.describe(), m.equations(), m.check()"},
                {"simulate", "r = m.run(\"tm = 0\"); r.summary(); r.show(\"X Q\"); r.plot(\"X\")"}, {"other closures", "m.closures(), m.closure(\"name\"), m.run(\"free A; fix B\")"},
                {"other elasticities", "m.with(\"sigma = 4\"), m.sensitivity(...), m.draws(...)"}, {"compare scenarios", "CgeResult.compare(\"GDP EV\", \"one, two\", r1, r2)"},
                {"year by year", "m.path(2025, 2040, \"K = 0.95*K + I\")"}, {"best policy", "m.optimise(...), m.target(...), m.nash(...)"}, {"linear solution", "m.linear(\"tm = 0\", 1)"}};
        Out.print(Out.title("cge, tools for CGE modelling") + "\n" + Out.block(new String[]{"task", "how"}, r, new boolean[]{false, false}, 2) + "\n" + Out.reading("example(\"cge\", \"cge_first\") opens an example to start with."));
    }
}
