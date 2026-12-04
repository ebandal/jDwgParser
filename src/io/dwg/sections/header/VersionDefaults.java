package io.dwg.sections.header;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import io.dwg.core.type.CmColor;
import io.dwg.core.type.Point3D;

/**
 * The values a drawing saved in another version gets for the header variables, DIMSTYLE
 * fields and fields of other objects that the version it was read from does not have. The specification lists the
 * variables of each version but says nothing of the values a drawing gets when it moves
 * between them; these are the values of the samples: for the variables a version added, the
 * value its samples have (all of them unless noted), for the R13/R14 variables R2000 dropped,
 * the value most R13/R14 samples have. Handles, GUIDs and the variables that have a counterpart
 * in the other version are not here (see {@code DwgFileWriter}). Not yet checked: what AutoCAD
 * itself gives them when it saves a drawing in another version.
 */
public final class VersionDefaults {

    private static final Map<String, Object> HEADER = new HashMap<>();
    private static final Map<String, Object> DIMSTYLE = new HashMap<>();
    private static final Map<String, Object> FIELDS = new HashMap<>();

    private static void h(String name, Object value) {
        HEADER.put(name, value);
    }

    private static void d(String name, Object value) {
        DIMSTYLE.put(name, value);
    }

    private static void f(String type, String name, Object value) {
        FIELDS.put(type + "." + name, value);
    }

    static {
        // R13/R14 only (R2000 has them in the registry): most of the 5 R13/R14 samples
        h("UNKNOWN_11", 256);          // 3 of 5
        h("DIMSAV", false);
        h("BLIPMODE", false);
        h("ATTREQ", true);
        h("ATTDIA", true);             // 3 of 5
        h("WIREFRAME", false);
        h("DELOBJ", true);
        h("DRAGMODE", 2);
        h("OSMODE", 37);               // 4 of 5
        h("COORDS", 1);                // 4 of 5
        h("PICKSTYLE", 1);
        // new in R2000 (22 samples)
        h("PSVPSCALE", 0.0);
        h("PUCSORTHOVIEW", 0);
        h("UCSORTHOVIEW", 0);
        for (String s : new String[] {"TOP", "BOTTOM", "LEFT", "RIGHT", "FRONT", "BACK"}) {
            h("PUCSORG" + s, Point3D.of(0, 0, 0));
            h("UCSORG" + s, Point3D.of(0, 0, 0));
        }
        h("DIMAZIN", 0);
        h("DIMALTRND", 0.0);
        h("DIMADEC", 0);
        h("DIMFRAC", 0);
        h("DIMLUNIT", 2);
        h("DIMDSEP", 46);              // '.'
        h("DIMTMOVE", 0);
        h("DIMATFIT", 3);
        h("DIMLWD", 65534);            // by block
        h("DIMLWE", 65534);
        h("TSTACKALIGN", 1);
        h("TSTACKSIZE", 70);
        h("HYPERLINKBASE", "");
        h("STYLESHEET", "");
        h("FLAGS", 10781);             // 20 of 22
        h("INSUNITS", 1);              // 21 of 22
        h("CEPSNTYPE", 0);
        // new in R2004 (21 samples)
        h("UNKNOWN_12", false);
        h("UNKNOWN_13", 959854902);    // 15 of 21
        h("UNKNOWN_14", 335548160);    // 15 of 21
        h("UNKNOWN_15", 1295403062);   // 15 of 21
        h("UNKNOWN_16", 1295403062);   // 15 of 21
        h("UNKNOWN_17", 335548160);    // 15 of 21
        h("UNKNOWN_18", 959854902);    // 15 of 21
        h("SORTENTS", 127);
        h("INDEXCTL", 0);
        h("HIDETEXT", 1);
        h("XCLIPFRAME", 2);
        h("DIMASSOC", 2);
        h("HALOGAP", 0);
        h("OBSCUREDCOLOR", 257);
        h("INTERSECTIONCOLOR", 257);
        h("OBSCUREDLTYPE", 0);
        h("INTERSECTIONDISPLAY", 0);
        h("PROJECTNAME", "");
        // new in R2007 (18 samples)
        h("DIMFXL", 1.0);
        h("DIMJOGANG", Math.PI / 4);
        h("DIMTFILL", 0);
        h("DIMTFILLCLR", new CmColor(0, 0, (byte) 0xC1));        // by block
        h("DIMARCSYM", 0);
        h("DIMFXLON", false);
        h("CAMERADISPLAY", false);
        h("UNKNOWN_20", 0);
        h("UNKNOWN_21", 10);
        h("UNKNOWN_22", 1.0);
        h("STEPSPERSEC", 2.0);
        h("STEPSIZE", 6.0);
        h("3DDWFPREC", 2.0);
        h("LENSLENGTH", 50.0);
        h("CAMERAHEIGHT", 0.0);        // 17 of 18
        h("SOLIDHIST", 0);             // 17 of 18
        h("SHOWHIST", 1);
        h("PSOLWIDTH", 0.25);
        h("PSOLHEIGHT", 4.0);
        h("LOFTANG1", Math.PI / 2);
        h("LOFTANG2", Math.PI / 2);
        h("LOFTMAG1", 0.0);
        h("LOFTMAG2", 0.0);
        h("LOFTPARAM", 7);
        h("LOFTNORMALS", 1);
        h("LATITUDE", 37.795);
        h("LONGITUDE", -122.394);
        h("NORTHDIRECTION", 0.0);
        h("TIMEZONE", -8000);
        h("LIGHTGLYPHDISPLAY", 1);
        h("TILEMODELIGHTSYNCH", 1);
        h("DWFFRAME", 2);
        h("DGNFRAME", 0);
        h("UNKNOWN_23", true);
        h("INTERFERECOLOR", new CmColor(1, 1, (byte) 0xC3));     // index 1
        h("CSHADOW", 0);
        h("UNKNOWN_24", 0.0);
        h("UNKNOWN_29", 175);
        // new in R2010 (18 samples)
        h("DIMTXTDIRECTION", false);
        h("DIMALTMZF", 100.0);
        h("DIMALTMZS", "");
        h("DIMMZF", 100.0);
        h("DIMMZS", "");
        // new in R2013 (19 samples)
        h("REQUIREDVERSIONS", 0L);

        // DIMSTYLE: new in R2000 (42 styles of the samples)
        d("DIMADEC", 0);
        d("DIMALTRND", 0.0);
        d("DIMAZIN", 0);
        d("DIMDSEP", 46);
        d("DIMFRAC", 0);
        d("DIMLUNIT", 2);
        d("DIMLWD", 65534);
        d("DIMLWE", 65534);
        d("DIMTMOVE", 0);
        // new in R2007 (35 styles)
        d("DIMARCSYM", 0);
        d("DIMFXL", 1.0);
        d("DIMFXLON", false);
        d("DIMJOGANG", Math.PI / 4);
        d("DIMTFILL", 0);
        d("DIMTFILLCLR", new CmColor(0, 0, (byte) 0xC1));
        // new in R2010 (36 styles)
        d("DIMALTMZF", 100.0);
        d("DIMALTMZS", "");
        d("DIMMZF", 100.0);
        d("DIMMZS", "");
        d("DIMTXTDIRECTION", false);

        // VPORT fields new in R2007: the values of AutoCAD's R2007 copies of the 17 R2004 drawings (all 17)
        f("VPORT", "GRIDFLAGS", 3);
        f("VPORT", "GRIDMAJOR", 5);
        f("VPORT", "DEFAULTLIGHTS", true);
        f("VPORT", "LIGHTINGTYPE", 1);
        f("VPORT", "AMBIENTCOLOR", new CmColor(0, 0x333333, (byte) 0xC2));
        // VPORT fields new in R2000: AutoCAD's R2000 copies of the 2 R14 drawings with VPORTs
        f("VPORT", "UCSPERVIEWPORT", true);
        f("VPORT", "UCSXDIR", Point3D.of(1, 0, 0));
        f("VPORT", "UCSYDIR", Point3D.of(0, 1, 0));
        // LAYOUT fields new in R2004: AutoCAD's R2004 copies of the R2000 drawings (all 51 layouts)
        f("LAYOUT", "SHADEPLOTDPI", 300);
        f("LAYOUT", "SHADEPLOTRESLEVEL", 2);
    }

    private VersionDefaults() {
    }

    /** The value for header variable {@code name} when the drawing has none, or null. */
    public static Object header(String name) {
        return HEADER.get(name);
    }

    /** The value for DIMSTYLE field {@code name} when the style has none, or null. */
    public static Object dimStyle(String name) {
        return DIMSTYLE.get(name);
    }

    /** The value for field {@code name} of an object of type {@code type} when the object has none, or null. */
    public static Object field(String type, String name) {
        return FIELDS.get(type + "." + name);
    }

    /** The header variables there is a value for. */
    public static Map<String, Object> headerValues() {
        return Collections.unmodifiableMap(HEADER);
    }
}
