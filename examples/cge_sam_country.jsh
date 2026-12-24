// A SAM of a country from World Bank data, and a CGE model on it. Needs the internet. Paste it into the Workbench console.

// ===== Step 1: estimate the matrix ==================================================
// National accounts, taxes and trade come from the World Development Indicators. Input-output coefficients,
// budget shares and the wage share are rough assumptions that cross entropy fits to those numbers.
Sam zambia = Sam.country("ZMB", 2021);            // or another country, year and wage share: Sam.country("KEN", 2019, 0.45)
zambia.print();
zambia.check();

// ===== Step 2: correct it with what you know ========================================
// Say wages are known to be 45% of value added, and farm inputs bought from industry are 9,000.
double va = zambia.get("labour capital", "a_*");
Sam better = zambia.estimate().
    sum("labour", "a_*", 0.45 * va).
    cell("c_industry", "a_farm", 9000).
    keep("row", "c_*").
    solve();
better.compare(zambia);

// ===== Step 3: a CGE model ==========================================================
CgeModel m = CgeLibrary.model("standard", better, """
    a = a_*; c = c_*; f = labour capital; h = households; e = ; gov = gov;
    ts = tax_sales; tm = tax_imp; te = ; ta = ; tf = ; ty = tax_income; mg = ; si = s_i; row = row; fs = capital""");
m.check();

// ===== Step 4: better export prices for industry (copper) ===========================
CgeResult shortRun = m.closure("specific").run("pwe('c_industry') = 1.1");
CgeResult longRun = m.run("pwe('c_industry') = 1.1");
CgeResult.compare("GDP PRIV INVEST REXR EVALL OUTPUT", "short run, long run", shortRun, longRun);
