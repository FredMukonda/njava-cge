// Zambia in a global CGE model of energy and climate. The regions are your choice; the data come from the World Bank. Needs the internet.
// Paste it into the Workbench console.

// ===== Step 1: choose the regions ===================================================
// A country belongs to the first region that names it. Codes: ZMB, SADC, SSF (Africa south of the Sahara), EUROPE, HIC, WLD ...
CgeModel world = CgeLibrary.climate("zambia = ZMB; sadc = SADC; africa = SSF; europe = EUROPE; usa = USA; china = CHN; rest = WLD", 2022);
world.check();
world.solve().levels("CO2 PERHEAD GDP");

// ===== Step 2: a carbon price in the whole world ====================================
CgeResult tax = world.run("ctax = 50");
// The same price, but the quotas are shared out by the number of people, so Zambia sells quotas.
CgeResult people = world.run("quota(r) = 0.84*WORLD*POP(r)/sum(s, POP(s)); trade = 1");
CgeResult.compare("CARBON PRICE CO2 CONS SOLD", "tax, quotas by people", tax, people);

// ===== Step 3: Europe charges imports for their carbon ==============================
// Heavy goods are metals, chemicals, cement and paper. Zambia's power comes mostly from water, so little of it is in the carbon of its metals.
System.out.println(String.format("tonnes of CO2 per 1,000 dollars of heavy goods: Zambia %.2f, SADC %.2f, China %.2f", world.value("CONT('heavy','zambia')"), world.value("CONT('heavy','sadc')"), world.value("CONT('heavy','china')")));
CgeResult eu = world.run("ctax('europe') = 80");
CgeResult charge = world.run("ctax('europe') = 80; border('europe') = 1");
CgeResult.compare("CARBON HEAVY CONS", "no border charge, border charge", eu, charge);

// ===== Step 4: warming ==============================================================
// Two degrees, with twice the usual damage in southern Africa (an assumption: farming depends on rain).
CgeModel dry = world.with("dam('zambia') = 0.00688; dam('sadc') = 0.00688");
dry.run("TEMP = 2").show("LOSS GDP CONS OUTPUT");

// ===== Step 5: to use the model later without the internet ==========================
String text = CgeLibrary.climateText("zambia = ZMB; africa = SSF; rest = WLD", 2022);
java.nio.file.Files.writeString(java.nio.file.Path.of("zambia_climate.cge"), text);
CgeModel small = CgeModel.read("zambia_climate.cge");
small.run("ctax = 50").show("CO2 CONS");
