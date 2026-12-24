// Trade policy, market power and firms in CGE models. Paste it into the Workbench console.

// ===== Step 1: trade theory in numbers ==============================================
CgeModel small = CgeLibrary.model("trade_theory");
small.run("FS('capital') = 1.1*FS('capital')").summary();        // Rybczynski: one good grows by more than capital, the other shrinks
small.run("pw('cloth') = 1.1").summary();                        // Stolper-Samuelson: capital gains, labour loses
small.closure("specific_capital").run("pw('cloth') = 1.1").summary();     // the short run

// ===== Step 2: a limit on imports and its tariff ====================================
CgeModel quota = CgeLibrary.model("quota");
CgeResult q = quota.run("limit('industry') = 0.9*M('industry')");
q.summary();
CgeResult lost = quota.run("limit('industry') = 0.9*M('industry'); abroad = 1");      // foreign sellers keep the rent
CgeResult.compare("EV GDP TARIFF", "rent at home, rent abroad", q, lost);

// ===== Step 3: few firms, and fixed costs ===========================================
CgeLibrary.model("monopoly").run("firms('industry') = 3").show("EV GDP PRICE PROFITS");
CgeResult.compare("EV Z", "constant returns, increasing returns", CgeLibrary.model("textbook").run("tm = 0"), CgeLibrary.model("scale").run("tm = 0"));

// ===== Step 4: the best tariff and a tariff war =====================================
CgeModel world = CgeLibrary.model("two_countries");
CgeResult best = world.optimise("duty('north')", 0, 1, "EV('north')");
CgeResult war = world.nash(0, 1, "duty('north')", "EV('north')", "duty('south')", "EV('south')");
System.out.println("best tariff for the north: " + best.changes());
System.out.println("tariff war: " + war.changes());
CgeResult.compare("EV TOT EXPORTS", "north alone, tariff war", best, war);

// ===== Step 5: firms that differ (Melitz) ===========================================
CgeResult cheaper = CgeLibrary.model("firms").run("tau(s,r) = 0.9*tau(s,r) if s != r");
cheaper.summary();                                               // fewer but better firms, and gains as in the ACR formula
