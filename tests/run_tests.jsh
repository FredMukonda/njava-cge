// Offline tests of njava.cge. In the NJava console, from this folder: /open tests/run_tests.jsh
// Data made here, closed forms and known theory.
int failed = 0;
int done = 0;
void check(String what, boolean ok) { done++; System.out.println((ok ? "ok      " : "FAILED  ") + what); if (!ok) failed++; }
boolean near(double a, double b, double tol) { return Math.abs(a - b) <= tol; }
String err(Runnable r) { try { r.run(); return ""; } catch (RuntimeException e) { return String.valueOf(e.getMessage()); } }

// ----- every model repeats its data, is square and homogeneous
for (String n : CgeLibrary.names()) check("model " + n, CgeLibrary.model(n).test().ok());

// ----- a closed form: Cobb-Douglas economy
String cd = """
    set i goods: x y
    set f factors: L K
    par a(f,i): L.x 0.6, K.x 0.4, L.y 0.3, K.y 0.7
    par c(i): x 0.5, y 0.5
    par FS(f): L 45, K 55
    par X0(i) = 100*c(i)
    par A(i) = X0(i)/prod(f, (a(f,i)*X0(i))^a(f,i))
    var X(i) output = X0(i)
    var W(f) factor price = 1
    var P(i) price = 1
    eq price(i): P(i)*A(i) = prod(f, (W(f)/a(f,i))^a(f,i))
    eq demand(i): P(i)*X(i) = c(i)*sum(f, W(f)*FS(f))
    eq market: W('K')*FS('K') = sum(i, a('K',i)*P(i)*X(i))
    numeraire W('L')
    """;
CgeResult k = CgeModel.of(cd).run("FS('K') = 1.3*FS('K')");
check("Cobb-Douglas: output grows with K to its share", near(k.change("X('x')"), 100 * (Math.pow(1.3, .4) - 1), 1e-8) && near(k.change("X('y')"), 100 * (Math.pow(1.3, .7) - 1), 1e-8) && near(k.get("W('K')"), 1 / 1.3, 1e-10));

// ----- theory
CgeModel th = CgeLibrary.model("trade_theory");
CgeResult ry = th.run("FS('capital') = 1.1*FS('capital')");
check("Rybczynski", ry.change("OUTPUT('cloth')") > 10 && ry.change("OUTPUT('food')") < 0);
CgeModel tb = CgeLibrary.model("textbook");
CgeResult ex = tb.run("tm = 0");
check("linear solution converges to the exact one", near(tb.linear("tm = 0", 400).change("Z('farm')"), ex.change("Z('farm')"), 2e-3) && Math.abs(tb.linear("tm = 0", 1).change("Z('farm')") - ex.change("Z('farm')")) > 0.05);
CgeModel q = CgeLibrary.model("quota");
double before = q.value("M('industry')");
CgeResult qr = q.run("limit('industry') = 0.9*M('industry')");
CgeResult free = q.run("limit('industry') = 5*M('industry')");
check("quota binds, or does nothing", near(qr.get("M('industry')"), 0.9 * before, 1e-7) && qr.get("RENT('industry')") > 0 && near(free.get("M('industry')"), before, 1e-7));
CgeResult mz = CgeLibrary.model("firms").run("tau(s,r) = 0.9*tau(s,r) if s != r");
check("Melitz gains equal the ACR formula", near(mz.get("WELFARE('home')") / mz.base("WELFARE('home')"), 1 + mz.get("ACR('home')") / 100, 1e-8));
CgeModel en = CgeLibrary.model("energy");
CgeResult cap = en.run("cap = 0.8*EMIT");
CgeResult tax = en.run("ctax = " + cap.get("CPRICE"));
check("cap and tax are the same", near(tax.change("EMISSIONS"), -20, 1e-5) && near(tax.get("EV"), cap.get("EV"), 1e-5));
CgePath pa = en.path(2025, 2028, "FS = 1.02*FS");
check("path: homogeneous growth", pa.years().length == 4 && near(pa.year(2028).get("GDP") / pa.year(2025).get("GDP"), Math.pow(1.02, 3), 1e-6));
CgeModel w2 = CgeLibrary.model("two_countries");
CgeResult best = w2.optimise("duty('north')", 0, 1, "EV('north')");
check("best tariff is positive and better than its neighbours", best.get("EV('north')") > w2.run("duty('north') = 0.3").get("EV('north')") && best.get("EV('north')") > w2.run("duty('north') = 0.6").get("EV('north')"));
Table dr = tb.draws("tm = 0", "GDP", "sigma", 30, 20, 1);
check("draws", dr.rowCount() == 20);

// ----- the world and its climate
CgeModel wo = CgeLibrary.model("climate");
CgeResult wt = wo.run("ctax = 50");
CgeResult wq = wo.run("quota = " + wt.get("WORLD / 7") + "; trade = 1");
check("climate: a market for quotas gives the emissions and the price of a world tax", near(wq.get("WORLD"), wt.get("WORLD"), 1e-3) && near(wq.get("POOL"), 50, 1.5));
CgeResult wa = wo.run("quota = 0.8*EMIT");
CgeResult wm = wo.run("quota = 0.8*EMIT; trade = 1");
check("climate: trade in quotas makes the same cut cheaper", near(wa.change("WORLD"), -20, 1e-5) && near(wm.change("WORLD"), -20, 1e-5) && wm.get("EVALL") > wa.get("EVALL"));
check("climate: money from quotas adds up to zero between regions", near(wm.get("sum(r, SOLD(r))"), 0, 1e-6));
CgeResult wl = wo.run("ctax('europe') = 80");
CgeResult wb = wo.run("ctax('europe') = 80; border('europe') = 1");
check("climate: carbon leaks, and less with a border charge", wl.get("EMIT('china')") > wo.value("EMIT('china')") && wb.get("WORLD") < wl.get("WORLD"));
check("climate: damage of three degrees", near(wo.run("TEMP = 3").get("LOSS('usa')"), 100 * (1 - (1 - 0.00344 * 9) / (1 - 0.00344 * 1.44)), 1e-8));

// ----- SAM: build, estimate, balance
Sam mac = Sam.macro("consumption 60, government 15, investment 25, exports 30, imports 32, wages 45, sales tax 6, tariffs 2, income tax 9, intermediate 70");
check("macro SAM balances, and GDP adds up", mac.balanced() && near(mac.get("lab", "act") + mac.get("cap", "act") + 8, 60 + 15 + 25 + 30 - 32, 1e-9));
Sam rough = Sam.build("farm industry").inputs("farm", 10, 25).inputs("industry", 12, 80).factor("labour", 45, 60).factor("capital", 25, 55).consumption("home", 60, 125).investment(0, 10).make();
Sam s = rough.estimate().keep("labour", "a_*").sum("c_*", "home", 180).solve();
check("estimate meets its conditions", s.balanced() && near(s.get("labour", "a_farm"), 45, 1e-6) && near(s.get("c_*", "home"), 180, 1e-6));
Sam t = Sam.parse("""
         a  b  c
      a  .  5  9
      b  8  .  6
      c  7  9  .
    """);
Sam ce = t.balance();
Sam ra = t.ras();
check("balance and RAS", ce.balanced() && ra.balanced());
Sam hole = ce.set("a", "b", Double.NaN).set("b", "c", Double.NaN).complete();
check("complete finds what follows from the balances", near(hole.get("a", "b"), ce.get("a", "b"), 1e-6) && near(hole.get("b", "c"), ce.get("b", "c"), 1e-6));
String dir = java.nio.file.Files.createTempDirectory("cge").toString();
s.save(dir + "/s.xlsx"); s.save(dir + "/s.csv");
Sam bx = Sam.read(dir + "/s.xlsx");
Sam bc = Sam.read(dir + "/s.csv");
check("save and read Excel and csv", near(bx.get("c_industry", "a_farm"), s.get("c_industry", "a_farm"), 1e-9) && near(bc.get("c_industry", "a_farm"), s.get("c_industry", "a_farm"), 1e-9) && bx.balanced());
Sam ag = s.aggregate("a_all = a_farm a_industry; c_all = c_farm c_industry");
check("aggregate keeps totals", ag.balanced() && near(ag.get("labour", "a_all"), 105, 1e-6));
Sam mu = Sam.parse("""
         a  h  x
      a  .  6  4
      h  10 .  .
      x  .  4  .
    """).multipliers("x");
check("multiplier 1/(1-0.6)", near(mu.get("a", "a"), 2.5, 1e-9));

// ----- a country model on a matrix made here, and helpful errors
CgeModel sm = CgeLibrary.model("standard", mac, "a = act; c = com; f = lab cap; h = hhd; e = ; gov = gov; ts = tax_sales; tm = tax_imp; te = ; ta = ; tf = ; ty = tax_inc; mg = ; si = s_i; row = row; fs = cap");
check("standard model on a macro SAM", sm.test().ok() && sm.run("rtm = 0").get("REVENUE") < sm.value("REVENUE"));
check("closure keeps public saving", near(sm.closure("sales_tax").run("rtm = 0").change("GOVSAV"), 0, 1e-6));
check("errors are explained", err(() -> tb.run("nothing = 1")).contains("nothing") && err(() -> CgeLibrary.model("nothing")).contains("textbook") && err(() -> Sam.read("no_such_file_here.csv")).contains("no file"));

System.out.println(failed == 0 ? "All " + done + " checks passed." : failed + " of " + done + " checks FAILED.");
