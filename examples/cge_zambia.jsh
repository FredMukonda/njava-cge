// The full country model on the IFPRI matrix of Zambia: 42 activities, 5 factors, 10 households.
// Needs the file IFPRI_SAM_ZMB_2021.csv somewhere under Documents (IFPRI Nexus project, free). Paste it into the Workbench console.

// ===== Step 1: the matrix and the model =============================================
Sam sam = Sam.read("IFPRI_SAM_ZMB_2021.csv");
sam.check();
CgeModel zambia = CgeLibrary.model("standard", sam, """
    a = a*; c = c*; f = f*; h = hhd-*; e = ent; gov = gov;
    ts = stax; tm = mtax; te = etax; ta = ; tf = ; ty = dtax; mg = trc; si = s-i dstk; row = row;
    fs = fcap flnd""");
zambia.check();                                   // 1,484 equations
zambia.closures();                                // other ways to close the model

// ===== Step 2: copper sells for 10% more ============================================
// Short run: capital and land stay where they are.
CgeResult copper = zambia.closure("specific").run("pwe('cmetl') = 1.1*pwe('cmetl')");
copper.show("GDP PRIV INVEST EXPORTS IMPORTS REXR EVALL EV REAL");
copper.plot("EV");

// ===== Step 3: no import tariffs, and three ways to pay for it ======================
CgeResult borrow = zambia.run("rtm = 0");                        // the government saves less
CgeResult income = zambia.closure("income_tax").run("rtm = 0");
CgeResult sales = zambia.closure("sales_tax").run("rtm = 0");
CgeResult.compare("GDP PRIV INVEST GOVSAV EVALL EV", "borrowing, income tax, sales tax", borrow, income, sales);

// ===== Step 4: a better maize harvest ===============================================
CgeResult maize = zambia.closure("specific").run("tfpa('amaiz') = 1.2");
maize.show("GDP EVALL EV");
System.out.println(String.format("maize: output %.1f%%, price %.1f%%", maize.change("QA('amaiz')"), maize.change("PQ('cmaiz')")));

// ===== Step 5: jobs at a fixed real wage ============================================
// Workers without much schooling find jobs at the going real wage.
CgeModel jobs = zambia.with("fs = flab-n flab-p").closure("unemployed");
jobs.run("pwe('cmetl') = 1.1*pwe('cmetl')").show("GDP EVALL JOBS REAL");
