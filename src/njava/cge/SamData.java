package njava.cge;

import njava.wdi.WDI;
import tech.tablesaw.api.*;
import tech.tablesaw.columns.Column;

import java.util.*;

/** A small social accounting matrix of a country from the World Development Indicators. */
final class SamData {
    private SamData() {}

    private static Table t;
    private static double get(String c, double other) { Column<?> x = t.column(c); if (x.isMissing(0)) return other; return ((NumericColumn<?>) x).getDouble(0); }
    private static double need(String c, String what, String iso, int year) { double v = get(c, Double.NaN); if (Double.isNaN(v)) throw new IllegalStateException("The World Bank has no " + what + " for " + iso + " in " + year + ". Try another year."); return v; }

    static synchronized Sam country(String iso, int year, double wages) {
        if (!(wages > 0 && wages < 1)) throw new IllegalArgumentException("The share of wages in value added is a number between 0 and 1.");
        t = WDI.get(iso, "gdp=NY.GDP.MKTP.CN c=NE.CON.PRVT.CN g=NE.CON.GOVT.CN i=NE.GDI.TOTL.CN x=NE.EXP.GNFS.CN m=NE.IMP.GNFS.CN farm=NV.AGR.TOTL.CN ind=NV.IND.TOTL.CN serv=NV.SRV.TOTL.CN tax=NY.TAX.NIND.CN duty=GC.TAX.INTT.CN inctax=GC.TAX.YPKG.CN "
                + "xg=TX.VAL.MRCH.CD.WT xs=BX.GSR.NFSV.CD xfood=TX.VAL.FOOD.ZS.UN xraw=TX.VAL.AGRI.ZS.UN mg=TM.VAL.MRCH.CD.WT ms=BM.GSR.NFSV.CD mfood=TM.VAL.FOOD.ZS.UN mraw=TM.VAL.AGRI.ZS.UN", year, year);
        if (t.rowCount() == 0) throw new IllegalStateException("The World Bank has no data for " + iso + " in " + year + ".");
        double f = need("farm", "value added of farming", iso, year), n = need("ind", "value added of industry", iso, year), s = need("serv", "value added of services", iso, year);
        double c = need("c", "household consumption", iso, year), g = need("g", "government consumption", iso, year), i = need("i", "investment", iso, year), x = need("x", "exports", iso, year), m = need("m", "imports", iso, year), gdp = need("gdp", "GDP", iso, year);
        double unit = Math.pow(10, 3 * Math.floor(Math.log10(gdp / 1000) / 3));       // GDP between 1,000 and a million
        double tax = Math.max(0, get("tax", gdp - f - n - s)), duty = Math.min(Math.max(0, get("duty", 0)), 0.9 * tax), inc = Math.max(0, get("inctax", 0));
        double[] ex = trade(x, get("xg", Double.NaN), get("xs", Double.NaN), get("xfood", 20), get("xraw", 3)), im = trade(m, get("mg", Double.NaN), get("ms", Double.NaN), get("mfood", 15), get("mraw", 1));
        double[] va = {f, n, s};
        // first guesses: how much of output is value added, who uses what. They are ours and weigh little in the estimation.
        double[] vs = {0.65, 0.40, 0.60}, wage = {0.9, 0.8, 1.1};
        double[][] use = {{0.25, 0.20, 0.05}, {0.45, 0.50, 0.40}, {0.30, 0.30, 0.55}};
        double[] cons = {0.25, 0.40, 0.35}, inv = {0.02, 0.83, 0.15}, gov = {0, 0.05, 0.95};
        double w0 = 0;
        for (int j = 0; j < 3; j++) w0 += wage[j] * va[j];
        SamBuilder b = Sam.build("farm industry services");
        String[] sec = {"farm", "industry", "services"};
        double[] lab = new double[3], cap = new double[3], taxes = new double[3], duties = new double[3];
        for (int k = 0; k < 3; k++) { double[] r = new double[3]; for (int j = 0; j < 3; j++) r[j] = use[k][j] * va[j] * (1 / vs[j] - 1) / unit; b.inputs(sec[k], r); }
        double mg = im[0] + im[1];
        for (int j = 0; j < 3; j++) { lab[j] = Math.min(0.95 * va[j], wages * (f + n + s) * wage[j] * va[j] / w0) / unit; cap[j] = va[j] / unit - lab[j]; duties[j] = j < 2 ? duty * im[j] / mg / unit : 0; }
        double[] ts = {0.1, 0.6, 0.3};
        for (int j = 0; j < 3; j++) taxes[j] = (tax - duty) * ts[j] / unit;
        b.factor("labour", lab).factor("capital", cap).salesTax(taxes).tariffs(duties).imports(im[0] / unit, im[1] / unit, im[2] / unit).exports(ex[0] / unit, ex[1] / unit, ex[2] / unit);
        b.consumption("households", cons[0] * c / unit, cons[1] * c / unit, cons[2] * c / unit).government(gov[0] * g / unit, gov[1] * g / unit, gov[2] * g / unit).investment(inv[0] * i / unit, inv[1] * i / unit, inv[2] * i / unit);
        if (inc > 0) b.pay("tax_income", "households", inc / unit);
        Sam rough = b.make();
        SamEstimate e = rough.estimate().trust("c_*", "a_*", 0.2).keep("labour capital", "a_*").keep("row", "c_*").keep("tax_*", "c_*");
        // totals of the national accounts, which often miss each other by a few percent
        e.sum("c_*", "households", c / unit, 2).sum("c_*", "gov", g / unit, 1).sum("c_*", "s_i", i / unit, 2).sum("c_*", "row", x / unit, 1);
        Sam r = e.solve();
        return r.told("World Bank data for " + iso + " " + year + " in units of 10^" + Math.round(Math.log10(unit)) + "; inputs, budget shares and the wage share " + wages + " are assumptions fitted by cross entropy");
    }

    /** Trade by sector: food is taken as half farm and half industry goods. */
    private static double[] trade(double all, double goods, double services, double food, double raw) {
        double sh = Double.isNaN(goods) || Double.isNaN(services) ? 0.15 : services / (goods + services), farm = (food / 2 + raw) / 100;
        return new double[]{all * (1 - sh) * farm, all * (1 - sh) * (1 - farm), all * sh};
    }
}
