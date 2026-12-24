// First steps with CGE models in NJava. Paste it into the Workbench console.

// ===== Step 1: what there is ========================================================
CgeLibrary.guide();
CgeLibrary.list();

// ===== Step 2: the textbook open economy ============================================
CgeModel m = CgeLibrary.model("textbook");
m.sam().print();                                  // the data: a social accounting matrix
m.equations();                                    // the model, as you would write it on paper
m.check();                                        // does it repeat its data? is money neutral?

// ===== Step 3: abolish the import tariffs ===========================================
CgeResult free = m.run("tm = 0");
free.summary();                                   // EV counts what the household consumes; the government loses revenue and buys less
System.out.println(String.format("welfare %.2f, farm output %.2f%%", free.get("EV('home')"), free.change("OUTPUT('farm')")));

// ===== Step 4: compare scenarios ====================================================
CgeResult onlyFarm = m.run("tm('farm') = 0");
CgeResult dearer = m.run("pwm('industry') = 1.1");
CgeResult harvest = m.run("TFP('farm') = 1.1");
CgeResult.compare("EV GDP REXR OUTPUT", "no tariffs, no farm tariff, dear imports, harvest", free, onlyFarm, dearer, harvest);
harvest.plot("OUTPUT");

// ===== Step 5: other elasticities ===================================================
m.with("sigma = 4; psi = 4").run("tm = 0").show("OUTPUT EXPORTS IMPORTS");
Data.show(m.sensitivity("tm = 0", "EV('home'), GDP, Z('farm')", "sigma", 1.5, 2, 3, 4));
CgeResult.spread(m.draws("tm = 0", "EV('home'), GDP, Z('farm')", "sigma, psi, sigmaf", 30, 500, 1));

// ===== Step 6: the linear solution of Johansen, MONASH and GTAP =====================
CgeResult johansen = m.linear("tm = 0", 1);       // one step: a first-order approximation
CgeResult euler = m.linear("tm = 0", 50);         // fifty steps: close to the exact answer
System.out.println(String.format("farm output: Johansen %.3f%%, Euler %.3f%%, exact %.3f%%", johansen.change("Z('farm')"), euler.change("Z('farm')"), free.change("Z('farm')")));
