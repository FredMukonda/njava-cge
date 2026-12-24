// Building, estimating and using a social accounting matrix (SAM) in NJava. Paste it into the Workbench console.
// The numbers are made up. Put your own in their place.

// ===== Step 1: from national accounts alone =========================================
// Profits and savings follow from the other numbers.
Sam macro = Sam.macro("consumption 60, government 15, investment 25, exports 30, imports 32, wages 45, sales tax 6, tariffs 2, income tax 9, intermediate 70");
macro.print();
macro.check();

// ===== Step 2: from an input-output table ===========================================
// One number per sector, in the order farm, industry, services.
Sam rough = Sam.build("farm industry services").
    inputs("farm", 10, 25, 5).                    // farm goods used by farm, industry, services
    inputs("industry", 12, 80, 30).
    inputs("services", 8, 40, 45).
    factor("labour", 45, 60, 110).
    factor("capital", 25, 55, 60).
    imports(8, 70, 15).
    tariffs(1, 9, 0).
    exports(20, 45, 10).
    consumption("rural", 22, 44, 41).
    consumption("urban", 25, 56, 82).
    government(0, 5, 36).
    investment(2, 60, 10).
    income("labour", "rural 40, urban 60").       // who earns the wages
    pay("gov", "urban", 25).                      // income tax
    make();
rough.check();                                    // uses and supply of goods differ, as in real data

// ===== Step 3: estimate the matrix that fits ========================================
// Cross entropy: change the numbers as little as possible, but meet every condition.
Sam sam = rough.estimate().
    keep("row", "c_*").                           // imports come from customs and stay as they are
    sum("labour capital", "a_*", 355).            // GDP at factor cost is known
    sum("c_*", "rural urban", 270, 2).            // consumption is known up to 2%
    trust("c_*", "a_*", 0.5).                     // the input-output table is old
    solve();
sam.check();
sam.compare(rough);                               // what moved, and by how much
sam.print();

// ===== Step 4: cells nobody knows ===================================================
// Double.NaN (or ? in a file) marks an unknown payment.
Sam holes = sam.set("rural", "labour", Double.NaN).set("s_i", "urban", Double.NaN);
Sam full = holes.complete();                      // finds what follows from the balances
System.out.println(String.format("rural wages found: %.2f, true: %.2f", full.get("rural", "labour"), sam.get("rural", "labour")));

// ===== Step 5: other ways to start ==================================================
Sam typed = Sam.parse("""
           farm  shop  work  home
    farm      .    20     .    30
    shop     10     .     .    45
    work     40    35     .     .
    home      .     .    75     .
    """);
typed.check();
Sam three = macro.sectors("farm 20, industry 35, services 45");      // divides a macro matrix into sectors
Sam small = sam.aggregate("a_goods = a_farm a_industry; c_goods = c_farm c_industry");
small.balance().check();
// sam.save("my_sam.xlsx");                       // and Sam.read("my_sam.xlsx") brings it back

// ===== Step 6: what the matrix says =================================================
Sam mult = sam.multipliers("gov tax_* s_i row");  // income multipliers with fixed prices
mult.print("c_*");
Data.show(sam.paths("c_farm", "rural", "gov tax_* s_i row", 5));     // how spending on farm goods reaches rural homes

// ===== Step 7: a CGE model on this matrix ===========================================
CgeModel m = CgeLibrary.model("standard", sam, """
    a = a_*; c = c_*; f = labour capital; h = rural urban; e = ; gov = gov;
    ts = ; tm = tax_imp; te = ; ta = ; tf = ; ty = ; mg = ; si = s_i; row = row; fs = capital""");
m.check();
m.run("rtm = 0").summary();
