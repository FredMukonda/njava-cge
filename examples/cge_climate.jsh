// CGE modelling of global environmental issues: seven regions, energy, CO2, trade and climate damage. Paste it into the Workbench console.
// The data (2022) are in the package. No internet is needed.

// ===== Step 1: the world and who emits ==============================================
CgeModel world = CgeLibrary.model("climate");
world.check();                                    // 1,200 equations
world.solve().levels("CARBON CO2 PERHEAD GDP");   // million tonnes, tonnes per person, billions of dollars

// ===== Step 2: one carbon price for the world =======================================
CgeResult tax = world.run("ctax = 50");           // 50 dollars per tonne of CO2 everywhere
tax.summary();
tax.plot("CO2");
for (int p : new int[]{25, 50, 100, 200}) {       // each further tonne costs more
    CgeResult r = world.run("ctax = " + p);
    System.out.println(String.format("%3d dollars: CO2 %.1f%%, world GDP %.2f%%", p, r.change("WORLD"), r.change("GWP")));
}

// ===== Step 3: quotas, and trade in quotas ==========================================
// Every region cuts by 20%: alone, or with a market for quotas. The market does the same for less.
CgeResult alone = world.run("quota = 0.8*EMIT");
CgeResult market = world.run("quota = 0.8*EMIT; trade = 1");
// The same limit for the world, shared out by the number of people.
CgeResult people = world.run("quota(r) = 0.8*WORLD*POP(r)/sum(s, POP(s)); trade = 1");
CgeResult.compare("CARBON EVALL PRICE EV SOLD", "alone, market, by people", alone, market, people);

// ===== Step 4: carbon leakage and a border charge ===================================
// Europe and the USA cut by 20%. Part of the emissions moves to the other regions.
String club = "quota('europe') = 0.8*EMIT('europe'); quota('usa') = 0.8*EMIT('usa'); trade('europe') = 1; trade('usa') = 1";
CgeResult open = world.run(club);
CgeResult border = world.run(club + "; border('europe') = 1; border('usa') = 1");        // imports pay for their carbon
CgeResult.compare("CARBON CO2 HEAVY EV", "no border charge, border charge", open, border);
for (CgeResult r : List.of(open, border)) {
    double cut = r.get("EMIT('europe') + EMIT('usa')") - r.base("EMIT('europe') + EMIT('usa')");
    double all = r.get("WORLD") - r.base("WORLD");
    System.out.println(String.format("leakage: %.1f%% of the cut", 100 * (1 - all / cut)));
}

// ===== Step 5: gases from farms =====================================================
// Methane and nitrous oxide. Farms can only cut them by producing less, which is on the safe side. The cost falls on regions with many animals and rice fields.
CgeResult farms = world.run("ctax = 50; farms = 1");
CgeResult.compare("FARMGAS CONS", "CO2 only, farms too", tax, farms);

// ===== Step 6: warming and its damage, 2022 to 2100 =================================
// Every tonne of CO2 warms the earth, and warming takes a share of output that grows with its square.
String growth = """
    FS('capital',r) = (1-dep)*FS('capital',r) + ror*INV(r)
    FS('labour',r) = 1.003*FS('labour',r)
    FS('labour','africa') = 1.02*FS('labour','africa')
    TFP = 1.008*TFP
    AEEI = 1.02*AEEI
    RES = 1.005*RES
    TEMP = TEMP + tcre*WORLD/1000000
    """;
CgePath usual = world.path(2022, 2100, growth);
CgePath policy = world.path(2022, 2100, growth, """
    2026: ctax = 30
    2030: ctax = 60
    2040: ctax = 120
    2050: ctax = 200
    """);
for (int y : new int[]{2022, 2030, 2050, 2075, 2100}) System.out.println(String.format("%d  CO2 %,.0f and %,.0f  warming %.2f and %.2f  world GDP %+.2f%%", y, usual.year(y).get("WORLD"), policy.year(y).get("WORLD"), usual.year(y).get("TEMP"), policy.year(y).get("TEMP"), 100 * (policy.year(y).get("GWP") / usual.year(y).get("GWP") - 1)));
usual.plot("CARBON", "business as usual, carbon price", policy);
usual.plot("TEMP", "business as usual, carbon price", policy);

// ===== Step 7: the social cost of carbon ============================================
// The damage that ten thousand million more tonnes of CO2 do until 2100, in dollars of today, for each tonne.
CgePath pulse = world.path(2022, 2100, growth, "2023: TEMP = TEMP + tcre*10000/1000000");
double[] a = usual.get("GWP");
double[] b = pulse.get("GWP");
double cost = 0;
for (int t = 1; t < a.length; t++) cost += (a[t] - b[t]) / Math.pow(1.03, t - 1);
System.out.println(String.format("social cost of carbon: %.0f dollars per tonne at 3%% interest", cost / 10));

// ===== Step 8: where damage is larger ===============================================
// An assumption to play with: hot regions lose twice as much.
CgeModel hot = world.with("dam('africa') = 0.00688; dam('india') = 0.00688");
hot.run("TEMP = 3").show("LOSS GDP CONS");
