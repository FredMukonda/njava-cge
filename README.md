# njava-cge

**CGE modelling and social accounting matrices**, a package for [NJava](https://github.com/FredMukonda), the pure-Java
econometrics platform. No GAMS, no other solver and no licence are needed.

## Install

```java
xenoInstall("cge");            // brings wdi with it
CgeLibrary.guide();            // what there is
example("cge", "cge_first");   // a first example
```

## A simulation

```java
CgeModel m = CgeLibrary.model("textbook");
m.equations();                                  // the model
m.check();                                      // repeats its data? doubled prices change no quantity?
CgeResult r = m.run("tm = 0");                  // no import tariffs
r.summary();
m.with("sigma = 4").run("tm = 0").show("OUTPUT EXPORTS");
```

## The models

| name | what it is |
|---|---|
| `two_goods` | two goods, labour and capital (CES), one household |
| `inputs`, `les` | goods that are also inputs; linear expenditure system |
| `government` | taxes, transfers and public spending |
| `textbook` | open economy: Armington imports, CET exports, taxes, saving, investment |
| `quota`, `monopoly`, `scale` | the textbook economy with import limits, few firms, increasing returns |
| `trade_theory` | small open economy: Rybczynski, Stolper-Samuelson, specific factors |
| `two_countries` | trade between two countries, optimal tariffs, tariff wars |
| `firms` | Armington, Krugman and Melitz trade |
| `structuralist` | markup prices, demand-led output, forced saving, income classes |
| `energy` | energy nests, emissions, carbon cap and tax, growth over time |
| `climate` | regions of the world: energy, CO2, trade, carbon taxes and markets, leakage, border charges, farm gases, warming and damage |
| `standard` | a full country model for any SAM: many activities, goods, factors and households, enterprises, all common taxes, margins, home consumption, nine closures |

`CgeLibrary.text("textbook")` prints the text of a model. Copy it and change it.

## Global environmental issues

```java
CgeModel world = CgeLibrary.model("climate");                          // seven regions in 2022, no internet needed
world.run("ctax = 50").summary();                                      // 50 dollars per tonne of CO2 everywhere
world.run("quota = 0.8*EMIT; trade = 1");                              // quotas and a market for them
world.run("ctax('europe') = 80; border('europe') = 1");                // imports pay for their carbon
CgeModel mine = CgeLibrary.climate("zambia = ZMB; sadc = SADC; africa = SSF; rest = WLD", 2022);    // your regions, live data
```

GDP, trade, electricity and emissions come from the World Bank for about 200 countries. Assumptions of the package: values of fuel
(20 tonnes of CO2 per 1,000 dollars of coal, 5 for oil and gas), a price of 9 cents per kWh, inputs per unit of output, factor
shares, the split of fuel between users, trade between countries (spread by distance to fit exports and imports), and all
elasticities. Warming is 0.45 degrees per million million tonnes of CO2 (IPCC AR6); damage is 0.344% of output per squared degree,
which gives the 3.1% at three degrees of DICE-2023 (Barrage and Nordhaus, 2024). Land use, forests, water, air pollution and new
technologies such as carbon capture are not in the model.

When Europe and the USA cut by 20%, 22% of the cut leaks to other regions, and 8% with a border charge. The comparison of models by
the Energy Modeling Forum (EMF 29) found 5 to 19% without and 2 to 12% with a charge, for a different group of countries and cut.

## Your own model

A model is a text. Each statement starts with a keyword at the start of a line.

| statement | example |
|---|---|
| `title`, `note` | `title My model` |
| `set` | `set i, j goods: bread milk`, `set e(i) exported = E0(i) > 0` |
| `sam ... end` | the data; or give a `Sam`: `CgeModel.of(text, sam)` |
| `par` | `par beta(f,j) shares = F0(f,j)/X0(j)`, `par a(i): bread 5, milk 3` |
| `var` | `var X(i) output = X0(i)`; the number is the base value; `if` drops elements |
| `eq` | `eq demand(i): P(i)*X(i) = alpha(i)*Y` |
| inequality | `eq cap: limit >= M with RENT` (RENT is zero unless the limit binds) |
| `fix`, `free`, `numeraire`, `drop` | `fix FSAV`, `numeraire CPI`, `drop eq demand` |
| `closure` | `closure keynes fixed wage: fix W; free LS` |
| `out` | `out GDP real GDP = sum(i, X(i))` |

In expressions: `sum(i, ...)`, `sum(i if x(i) > 0, ...)`, `prod`, `exp`, `log`, `sqrt`, `abs`, `min`, `max`,
`base(X(i))` (the value in the base year), `sam(row,col)`, `i in e`, `i == j`. A `#` starts a comment.

`m.extend(text)` adds statements to a model. A statement with an old name replaces the old one.

A change is a text too: `m.run("tm('farm') = 0; FS('labour') = 1.1*FS('labour')")`. Left out, an element means all of them.
`m.run("free A; fix B")` changes what is given and what is found.

## Solutions

- `run`: the exact solution (Newton's method with exact derivatives and sparse blocks; complementarity for limits).
- `linear(changes, steps)`: percentage-change solution. One step is Johansen's method; many steps are Euler's, as in ORANI, MONASH and GTAP.
- `path`: year after year (recursive dynamics). `target`, `optimise`, `nash`: policy that reaches a goal, best policy, policy war.
- `sensitivity`, `draws`: results under other elasticities, one by one or at random.

## A social accounting matrix

| you have | use |
|---|---|
| a table in Excel or csv | `Sam.read("my_sam.xlsx")` |
| an input-output table and national accounts | `Sam.build("farm industry").inputs(...).factor(...) ... .make()` |
| only national accounts | `Sam.macro("consumption 60, government 15, ...")`, then `.sectors("farm 20, industry 35, services 45")` |
| nothing | `Sam.country("ZMB", 2021)`: a rough matrix of three sectors from World Bank data |
| cells you don't know | write `?` in the file, then `sam.complete()` |
| a matrix that does not balance | `sam.balance()` (cross entropy), `sam.ras()` |
| other knowledge: totals, sums, shares, sure and unsure cells | `sam.estimate().keep(..).total(..).sum(..).trust(..).solve()`; `.squares()` for least squares |

`aggregate`, `split`, `rename`, `clean` reshape a matrix; `multipliers` and `paths` analyse it.

`Sam.country` takes national accounts, taxes and trade from the World Bank. Input-output coefficients, budget shares and
the wage share are assumptions that cross entropy fits to those numbers. Correct them with what you know before you rely on them.

## What was checked

- The three open-economy tables 8.1, 8.4 and 8.5 of Hosoe, Gasawa and Hashimoto come out to the published decimals, up to rounding in the last one.
- The base year of UNI-CGE v13 (333 matrix of the United States) comes out, taxes and GDP included.
- 52 simulations of the Stata package cge-stata agree to 1e-10, those with a minimum wage to 3e-8 because the original smooths the switch.
- Every model repeats its data and is homogeneous of degree zero in prices; the Melitz model gives the gains of the ACR formula.
- `tests/run_tests.jsh` checks theory and closed forms with its own data.

## Limits

- Elasticities are conventions, not estimates. Set your own with `with(...)` and look at `sensitivity` and `draws`.
- EV counts private consumption only. Look at public consumption and investment too, or use a closure that keeps them fixed.
- Models of many countries with inputs and tariffs (exact hat algebra) are in the package `trade` (`WorldCge`).
- Value added tax credits, public debt and health modules are not included.

## Sources

The code is written from scratch for NJava. The methods come from:

- M. E. Burfisher, *Introduction to Computable General Equilibrium Models*; K. Thierfelder and M. E. Burfisher, *UNI-CGE* (CC BY-SA 4.0), itself based on the IFPRI standard model of H. Lofgren, R. L. Harris and S. Robinson.
- N. Hosoe, K. Gasawa and H. Hashimoto, *Textbook of Computable General Equilibrium Modelling*.
- B. Decaluwe, A. Lemelin, V. Robichaud and H. Maisonnave, the PEP standard models; the Stata package cge-stata, against which results were compared.
- P. B. Dixon and D. W. Jorgenson (editors), *Handbook of Computable General Equilibrium Modeling*; L. Johansen; the ORANI and GTAP models.
- L. Taylor, structuralist macroeconomics; P. Krugman; M. J. Melitz; C. Arkolakis, A. Costinot and A. Rodriguez-Clare.
- A. Golan, G. Judge and S. Robinson, and S. Robinson, A. Cattaneo and M. El-Said, cross-entropy estimation of a SAM; J. Defourny and E. Thorbecke, structural path analysis.
