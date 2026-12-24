// The data of UNI-CGE (Thierfelder and Burfisher), a teaching version of the IFPRI standard model, in NJava.
// Needs SAM-USA333.xlsx from the UNI-CGE v13 files somewhere under Documents, unzipped. Paste it into the Workbench console.

// ===== Step 1: the matrix of the United States with three sectors ===================
Sam usa = Sam.read("SAM-USA333.xlsx", "SAM-USA333");
usa.print();

// ===== Step 2: the model with the elasticities of UNI-CGE ===========================
CgeModel uni = CgeLibrary.model("standard", usa, """
    a = a-*; c = c-*; f = f-*; h = PRIV; e = ; gov = GOV; ts = COMTAX; tm = IMPTAX; te = EXPTAX; ta = ACTTAX;
    tf = tf-*; ty = DIRTAX; mg = ; si = S-I; row = ROW; fs = f-LAND;
    onfactor('tf-LAND','f-LAND') = 1; onfactor('tf-LABOR','f-LABOR') = 1; onfactor('tf-CAPITAL','f-CAPITAL') = 1;
    sigmaq = 0.7; sigmat = 2; sigmava = 0.8; etae('c-MFG') = 3; frisch = -2; elas = 1.5; elas('c-AGR',h) = 0.5""");
uni.check();
System.out.println(String.format("GDP %.4f, consumption %.4f, investment %.4f", uni.value("GDP"), uni.value("PRIV"), uni.value("INVEST")));

// ===== Step 3: experiments from the exercises of Burfisher's book ===================
CgeModel m = uni.closure("spending");             // the budget balance is fixed and public spending adjusts, as in UNI-CGE
CgeResult tariffs = m.run("rtm = 0");             // free trade
CgeResult subsidy = m.run("rta('a-AGR') = -0.05");                        // a farm subsidy of 5%
CgeResult workers = m.run("LF('f-LABOR') = 1.05*LF('f-LABOR')");          // immigration
CgeResult payroll = m.run("rtf('f-LABOR',a) = rtf('f-LABOR',a) + 0.01");  // one more point of labour tax
CgeResult.compare("GDP PRIV PUBLIC EVALL OUTPUT REAL", "no tariffs, farm subsidy, workers, labour tax", tariffs, subsidy, workers, payroll);

// ===== Step 4: what a dollar of tax costs ===========================================
CgeModel lump = uni.closure("income_tax");        // the money goes back through the income tax
CgeResult l = lump.run("rtf('f-LABOR',a) = rtf('f-LABOR',a) + 0.01");
System.out.println(String.format("welfare cost of one more point of labour tax: %.4f", -l.get("EVALL")));
