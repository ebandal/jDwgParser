package io.dwg.sections.objects.readers;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.dwg.core.type.CmColor;
import io.dwg.core.type.DwgHandleRef;

/**
 * The values of a TABLESTYLE (spec §20.4.101) in the form of another version: the row styles of
 * the format until R2007 (§20.4.101.1) against the cell styles of R2010+ (§20.4.101.2, §20.4.101.4).
 * <p>Settled on the samples, which have the same drawings saved by AutoCAD in both forms (all
 * their styles are "Standard", metric or imperial):
 * <ul>
 *   <li>An older file written by AutoCAD 2008 or later keeps the R2010+ cell styles _TITLE,
 *       _HEADER and _DATA in a CELLSTYLEMAP (§20.4.102) under the extension dictionary entry
 *       ACAD_ROUNDTRIP_2008_TABLESTYLE_CELLSTYLEMAP; they are AutoCAD's R2010+ cell styles field
 *       for field (all pairs of the samples). Without it they are made from the row styles.</li>
 *   <li>The cell style "Table" (ID 4, class 2) holds the table's margins: vertical and bottom the
 *       vertical margin, horizontal and right the horizontal one, the two spacings 3 times the
 *       margin; alignment 1, the data row's text height, no text style. Its borders and the
 *       first unknown BL depend on the AutoCAD release that saved the copy; the majority of each
 *       version is taken: no borders up to R2013 (17 of 18 R2010, 15 of 16 R2013 copies), from
 *       R2018 the six borders of the data row (15 of 17); the unknown 0 in R2010 (all), 8 from
 *       R2013 (15 of 17 R2013, 16 of 17 R2018 copies).</li>
 *   <li>The cell styles from the row styles: type 5, merge flags 0x8000 for the title, the row's
 *       alignment, colors, text style and height, data type, unit type and format, the table's
 *       margins, and six borders (edges 1, 2, 4, 8, 0x10, 0x20: top, right, bottom, left, inside
 *       vertical, inside horizontal, from the row's borders in the order top, horizontal inside,
 *       bottom, left, vertical inside, right), each of border type 1 with the row border's color,
 *       line weight (the BS read as a signed short) and visibility, double line spacing 0.75 times
 *       the margin. Each style of the list starts with its ID; the field after the two unknowns
 *       is 101 (custom cell style IDs start there).</li>
 * </ul>
 * The background of a row without one is the color method "none" (0xC8); back in the old format
 * the fill color is then index 7. With these, the 72 pairs of the samples (17 drawings and the
 * example drawing, old and R2010+ copies) give AutoCAD's values both ways, apart from the two
 * release-dependent fields above where a copy is not of the majority. Not yet checked against a
 * file: row styles with a background, styles with other borders, and the flow direction, flags
 * and suppressed title or header, which the R2010+ form is not known to hold (taken to be 0).
 */
public final class TableStyles {

    /** The extension dictionary entry of the cell style map (§20.4.102). */
    public static final String CELL_STYLE_MAP = "ACAD_ROUNDTRIP_2008_TABLESTYLE_CELLSTYLEMAP";

    private static final String[] NAMES = {"_TITLE", "_HEADER", "_DATA"};
    /** The row styles of the old format are data, title, header; the cell styles title, header, data. */
    private static final int[] ROW_OF_STYLE = {1, 2, 0};
    /** The old border of each R2010+ edge 1, 2, 4, 8, 0x10, 0x20. */
    private static final int[] OLD_BORDER_OF_EDGE = {0, 5, 2, 3, 4, 1};

    /** The color method "none" (no background), as AutoCAD writes it into the cell styles. */
    private static final int NONE = 0xC8;

    private TableStyles() {
    }

    private static CmColor none() {
        return new CmColor(0, 0, (byte) NONE);
    }

    /**
     * The cell styles of the cell style map of {@code style} (under its extension dictionary entry
     * {@link #CELL_STYLE_MAP}), or null.
     */
    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> cellStyleMap(io.dwg.entities.DwgObject style,
                                                  io.dwg.sections.objects.ObjectWriteContext c) {
        io.dwg.entities.concrete.DwgCellStyle map = mapObject(style, c::object);
        return map != null && map.value("CELLSTYLES") instanceof List
                ? (List<Map<String, Object>>) map.value("CELLSTYLES") : null;
    }

    /** The cell style map of {@code style}, or null. */
    public static io.dwg.entities.concrete.DwgCellStyle mapObject(io.dwg.entities.DwgObject style,
            java.util.function.LongFunction<io.dwg.entities.DwgObject> objects) {
        DwgHandleRef xdic = style.xDicHandle().orElse(null);
        io.dwg.entities.DwgObject d = xdic == null ? null : objects.apply(xdic.rawHandle());
        if (!(d instanceof io.dwg.entities.concrete.DwgDictionary)) {
            return null;
        }
        DwgHandleRef entry = ((io.dwg.entities.concrete.DwgDictionary) d).getEntry(CELL_STYLE_MAP);
        io.dwg.entities.DwgObject map = entry == null ? null : objects.apply(entry.rawHandle());
        return map instanceof io.dwg.entities.concrete.DwgCellStyle ? (io.dwg.entities.concrete.DwgCellStyle) map : null;
    }

    /** Whether {@code values} are those of the format until R2007. */
    static boolean isOld(Map<String, Object> values) {
        return values.get("ROWSTYLES") instanceof List;
    }

    /**
     * The R2010+ values of a style read from an older file, for a {@code target} file;
     * {@code map}: the cell styles of its cell style map, or null.
     */
    @SuppressWarnings("unchecked")
    static Map<String, Object> toR2010(Map<String, Object> old, List<Map<String, Object>> map,
                                       io.dwg.core.version.DwgVersion target) {
        List<Map<String, Object>> rows = (List<Map<String, Object>>) old.get("ROWSTYLES");
        double h = CellStyles.real(old, "HMARGIN");
        double v = CellStyles.real(old, "VMARGIN");
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("DESCRIPTION", old.get("DESCRIPTION"));
        s.put("UNKNOWN1", target.from(io.dwg.core.version.DwgVersion.R2013) ? 8 : 0);
        s.put("UNKNOWN2", 101);
        Map<String, Object> unknown = new LinkedHashMap<>();
        unknown.put("HANDLE", DwgHandleRef.of(0));
        s.put("UNKNOWN", unknown);

        Map<String, Object> table = cellStyle(0, none(), h, v);
        Map<String, Object> format = (Map<String, Object>) table.get("CONTENTFORMAT");
        format.put("ALIGNMENT", 1);
        format.put("COLOR", new CmColor(0, 0, (byte) 0xC1));
        format.put("TEXTSTYLE", DwgHandleRef.of(0));
        format.put("TEXTHEIGHT", CellStyles.real(rows.get(0), "TEXTHEIGHT"));
        table.put("BORDERS", target.from(io.dwg.core.version.DwgVersion.R2018)
                ? fromRow(rows.get(0), 2, h, v).get("BORDERS") : new ArrayList<>());
        table.put("ID", 4);
        table.put("CLASS", 2);
        table.put("NAME", "Table");
        s.put("TABLECELLSTYLE", table);

        List<Map<String, Object>> styles = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            Map<String, Object> st = new LinkedHashMap<>();
            st.put("UNKNOWN", i + 1);
            Map<String, Object> kept = named(map, NAMES[i]);
            if (kept != null) {
                st.putAll(kept);
            } else {
                st.putAll(fromRow(rows.get(ROW_OF_STYLE[i]), i, h, v));
            }
            styles.add(st);
        }
        s.put("CELLSTYLES", styles);
        return s;
    }

    /** The cell style made from a row style of the old format. */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> fromRow(Map<String, Object> row, int i, double h, double v) {
        boolean background = Boolean.TRUE.equals(row.get("BACKGROUNDENABLED"));
        Map<String, Object> st = cellStyle(i == 0 ? 0x8000 : 0,
                background ? (CmColor) row.get("FILLCOLOR") : none(), h, v);
        Map<String, Object> format = (Map<String, Object>) st.get("CONTENTFORMAT");
        if (row.containsKey("DATATYPE")) {
            format.put("VALUETYPE", row.get("DATATYPE"));
            format.put("VALUEUNITS", row.get("UNITTYPE"));
            format.put("VALUEFORMAT", row.get("FORMAT"));
        }
        format.put("ALIGNMENT", row.get("ALIGNMENT"));
        format.put("COLOR", row.get("TEXTCOLOR"));
        format.put("TEXTSTYLE", row.get("TEXTSTYLE"));
        format.put("TEXTHEIGHT", row.get("TEXTHEIGHT"));
        List<Map<String, Object>> old = (List<Map<String, Object>>) row.get("BORDERS");
        List<Map<String, Object>> borders = new ArrayList<>();
        for (int e = 0; e < 6; e++) {
            Map<String, Object> o = old.get(OLD_BORDER_OF_EDGE[e]);
            Map<String, Object> b = new LinkedHashMap<>();
            b.put("EDGES", 1 << e);
            b.put("OVERRIDES", 0);
            b.put("BORDERTYPE", 1);
            b.put("COLOR", o.get("COLOR"));
            b.put("LINEWEIGHT", (int) (short) CellStyles.integer(o, "LINEWEIGHT"));
            b.put("LINETYPE", DwgHandleRef.of(0));
            b.put("INVISIBLE", Boolean.TRUE.equals(o.get("VISIBLE")) ? 0 : 1);
            b.put("DOUBLESPACING", 0.75 * h);
            borders.add(b);
        }
        st.put("BORDERS", borders);
        st.put("ID", i + 1);
        st.put("CLASS", i == 2 ? 2 : 1);
        st.put("NAME", NAMES[i]);
        return st;
    }

    /** A cell style of type 5 with data, the margins of the table, an empty content format. */
    private static Map<String, Object> cellStyle(int mergeFlags, CmColor background, double h, double v) {
        Map<String, Object> st = new LinkedHashMap<>();
        st.put("TYPE", 5);
        st.put("HASDATA", 1);
        st.put("OVERRIDES", 0);
        st.put("MERGEFLAGS", mergeFlags);
        st.put("BACKGROUNDCOLOR", background);
        st.put("CONTENTLAYOUT", 1);
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("OVERRIDES", 0);
        f.put("PROPERTYFLAGS", 0);
        f.put("VALUETYPE", 512);
        f.put("VALUEUNITS", 0);
        f.put("VALUEFORMAT", "");
        f.put("ROTATION", 0.0);
        f.put("BLOCKSCALE", 1.0);
        st.put("CONTENTFORMAT", f);
        st.put("MARGINFLAGS", 1);
        st.put("MARGINVERTICAL", v);
        st.put("MARGINHORIZONTAL", h);
        st.put("MARGINBOTTOM", v);
        st.put("MARGINRIGHT", h);
        st.put("MARGINHSPACING", 3 * h);
        st.put("MARGINVSPACING", 3 * v);
        return st;
    }

    private static Map<String, Object> named(List<Map<String, Object>> styles, String name) {
        if (styles != null) {
            for (Map<String, Object> s : styles) {
                if (name.equals(s.get("NAME"))) {
                    return s;
                }
            }
        }
        return null;
    }

    /** The values of the format until R2007 ({@code r2007}: with the data types) of an R2010+ style. */
    @SuppressWarnings("unchecked")
    static Map<String, Object> toOld(Map<String, Object> s, boolean r2007) {
        Map<String, Object> table = s.get("TABLECELLSTYLE") instanceof Map
                ? (Map<String, Object>) s.get("TABLECELLSTYLE") : new LinkedHashMap<>();
        List<Map<String, Object>> styles = s.get("CELLSTYLES") instanceof List
                ? (List<Map<String, Object>>) s.get("CELLSTYLES") : new ArrayList<>();
        Map<String, Object> old = new LinkedHashMap<>();
        old.put("DESCRIPTION", s.get("DESCRIPTION"));
        old.put("FLOWDIRECTION", 0);
        old.put("FLAGS", 0);
        old.put("HMARGIN", CellStyles.real(table, "MARGINHORIZONTAL"));
        old.put("VMARGIN", CellStyles.real(table, "MARGINVERTICAL"));
        old.put("SUPPRESSTITLE", false);
        old.put("SUPPRESSHEADER", false);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int r = 0; r < 3; r++) {
            int i = r == 0 ? 2 : r - 1;                 // data, title, header
            Map<String, Object> st = named(styles, NAMES[i]);
            rows.add(toRow(st == null ? new LinkedHashMap<>() : st, r2007));
        }
        old.put("ROWSTYLES", rows);
        return old;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> toRow(Map<String, Object> st, boolean r2007) {
        Map<String, Object> f = st.get("CONTENTFORMAT") instanceof Map
                ? (Map<String, Object>) st.get("CONTENTFORMAT") : new LinkedHashMap<>();
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("TEXTSTYLE", f.get("TEXTSTYLE"));
        row.put("TEXTHEIGHT", CellStyles.real(f, "TEXTHEIGHT"));
        row.put("ALIGNMENT", CellStyles.integer(f, "ALIGNMENT"));
        row.put("TEXTCOLOR", f.get("COLOR"));
        CmColor background = (CmColor) st.get("BACKGROUNDCOLOR");
        boolean enabled = background != null && (background.getColorType() & 0xFF) != NONE;
        row.put("FILLCOLOR", enabled ? background : new CmColor(7, 7, (byte) 0xC3));
        row.put("BACKGROUNDENABLED", enabled);
        List<Map<String, Object>> borders = st.get("BORDERS") instanceof List
                ? (List<Map<String, Object>>) st.get("BORDERS") : new ArrayList<>();
        List<Map<String, Object>> old = new ArrayList<>();
        for (int k = 0; k < 6; k++) {
            int edge = 0;
            for (int e = 0; e < 6; e++) {
                if (OLD_BORDER_OF_EDGE[e] == k) {
                    edge = 1 << e;
                }
            }
            Map<String, Object> b = null;
            for (Map<String, Object> x : borders) {
                if ((CellStyles.integer(x, "EDGES") & edge) != 0) {
                    b = x;
                }
            }
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("LINEWEIGHT", (b == null ? -2 : CellStyles.integer(b, "LINEWEIGHT")) & 0xFFFF);
            o.put("VISIBLE", b == null || CellStyles.integer(b, "INVISIBLE") == 0);
            o.put("COLOR", b == null ? new CmColor(0, 0, (byte) 0xC1) : b.get("COLOR"));
            old.add(o);
        }
        row.put("BORDERS", old);
        if (r2007) {
            row.put("DATATYPE", CellStyles.integer(f, "VALUETYPE"));
            row.put("UNITTYPE", CellStyles.integer(f, "VALUEUNITS"));
            row.put("FORMAT", CellStyles.text(f, "VALUEFORMAT"));
        }
        return row;
    }
}
