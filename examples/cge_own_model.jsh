// Write your own CGE model in NJava. Paste it into the Workbench console.

// ===== Step 1: data and equations as text ===========================================
String text = """
    title My first model
    set i, j goods: bread milk
    set f factors: labour capital
    sam
              bread milk labour capital home
      bread       .    .      .       .   15
      milk        .    .      .       .   35
      labour     10   15      .       .    .
      capital     5   20      .       .    .
      home        .    .     25      25    .
    end

    # calibration: the parameters that repeat the matrix
    par F0(f,j) factor use in the base year = sam(f,j)
    par X0(j) output in the base year = sum(f, F0(f,j))
    par beta(f,j) factor shares = F0(f,j)/X0(j)
    par b(j) productivity = X0(j)/prod(f, F0(f,j)^beta(f,j))
    par alpha(i) budget shares = X0(i)/sum(j, X0(j))
    par FS(f) factor supply = sum(j, F0(f,j))

    var X(i) output = X0(i)
    var F(f,j) factor use = F0(f,j)
    var P(i) price = 1
    var W(f) factor price = 1
    var walras check = 0

    eq production(j): X(j) = b(j)*prod(f, F(f,j)^beta(f,j))
    eq factor_demand(f,j): W(f)*F(f,j) = beta(f,j)*P(j)*X(j)
    eq demand(i): P(i)*X(i) = alpha(i)*(sum(f, W(f)*FS(f)) + walras)
    eq factor_market(f): sum(j, F(f,j)) = FS(f)
    numeraire W('labour')

    out U welfare = prod(i, X(i)^alpha(i))
    """;
CgeModel mine = CgeModel.of(text);
mine.check();
mine.run("FS('capital') = 1.2*FS('capital')").summary();
mine.run("b('bread') = 1.1*b('bread')").show("X P F W U");

// ===== Step 2: change an equation ===================================================
// extend() adds statements. An equation with an old name replaces the old one. Here a tax on milk goes back to the household.
CgeModel taxed = mine.extend("""
    par tax(i) sales tax rate = 0
    eq demand(i): (1+tax(i))*P(i)*X(i) = alpha(i)*(sum(f, W(f)*FS(f)) + sum(j, tax(j)*P(j)*X(j)) + walras)
    out REVENUE tax revenue = sum(j, tax(j)*P(j)*X(j))
    """);
taxed.run("tax('milk') = 0.2").summary();
taxed.target("tax('milk')", 0, 2, "REVENUE", 5).summary();       // the tax rate that brings in 5

// ===== Step 3: the same words in a big model ========================================
System.out.println(CgeLibrary.text("quota"));     // the ready-made models are texts like yours

// ===== Step 4: how a model is closed matters ========================================
// In a structuralist economy investment moves output (Keynes) as long as there is idle capacity.
// At full capacity it only moves prices, and wages pay for it (forced saving).
CgeModel taylor = CgeLibrary.model("structuralist");
CgeResult idle = taylor.run("INV = 1.1*INV");
CgeResult limit = taylor.closure("full_capacity").run("INV = 1.1*INV");
CgeResult.compare("OUTPUT EMPLOYMENT PRICES RWAGE LSHARE INCOME", "idle capacity, full capacity", idle, limit);
