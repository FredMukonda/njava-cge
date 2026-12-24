// Energy, emissions and carbon policy in a CGE model, in one year and over time. Paste it into the Workbench console.

// ===== Step 1: the model ============================================================
CgeModel m = CgeLibrary.model("energy");
m.describe();
m.check();

// ===== Step 2: a cap and the tax that does the same =================================
CgeResult cap = m.run("cap = 0.8*EMIT");          // 20% fewer emissions
cap.summary();
double price = cap.get("CPRICE");
CgeResult tax = m.run("ctax = " + price);
CgeResult.compare("EMISSIONS CPRICE GDP EV USER", "cap, tax", cap, tax);

// ===== Step 3: growth, year by year =================================================
// Investment builds capital, workers grow by 1% a year, productivity and energy efficiency by 1%.
String growth = "FS('capital') = (1-dep)*FS('capital') + ror*INV; FS('labour') = 1.01*FS('labour'); TFP = 1.01*TFP; AEEI = 1.01*AEEI";
CgePath usual = m.path(2025, 2050, growth);
CgePath policy = m.path(2025, 2050, growth, """
    2030: cap = 0.9*EMIT
    2040: cap = 0.7*cap
    """);
policy.show("GDP EMISSIONS CPRICE CREVENUE");
policy.against(usual, "GDP EMISSIONS CONS");
policy.plot("EMISSIONS", "policy, business as usual", usual);
policy.plot("GDP", "policy, business as usual", usual);
