package io.dwg.sections.objects.readers;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.dwg.core.type.DwgHandleRef;
import io.dwg.core.type.Point3D;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.XDataRecord;
import io.dwg.entities.concrete.DwgDictionary;
import io.dwg.entities.concrete.DwgTable;
import io.dwg.entities.concrete.DwgTableContent;
import io.dwg.entities.concrete.DwgTableGeometry;
import io.dwg.entities.concrete.DwgXrecord;
import io.dwg.sections.objects.ObjectWriteContext;

/**
 * The R2010+ values (spec §20.4.96.2) of an ACAD_TABLE read from an older file (§20.4.96.1).
 * <p>An older file written by AutoCAD 2008 or later keeps the table's R2010 data: the extension
 * dictionary entry ACAD_XREC_ROUNDTRIP is an XRECORD whose items are 102
 * "ACAD_ROUNDTRIP_2008_TABLE_ENTITY", 360 the TABLECONTENT (§20.4.97), 361 the TABLEGEOMETRY
 * (§20.4.103), 10 the position and two 90s the first and last row of the table's row range.
 * Settled on the samples (the example drawing saved by AutoCAD in R2007 and R2010): AutoCAD's
 * R2010 table content is that TABLECONTENT without the cell custom data item
 * ACAD_ROUNDTRIP_2008_CELL_CHECKSUM, each cell with its geometry from the TABLEGEOMETRY
 * (UNKNOWNFLAG 1, UNKNOWN1 the geometry flags, UNKNOWN2 and UNKNOWN3 the width and height with
 * gap, its handle, GEOMETRYFLAGS the number of contents, GEOMETRY the first content's geometry
 * with FLAGS its last field), and the value of a cell whose text the older data changed taken
 * from the older cell. The other fields: 0, a null handle, 0, then R2010 true, R2013+ 0; after
 * the content 6 (the only value of the samples; the specification gives 38), the horizontal
 * direction, no break data, the row range.
 * <p>A table without that data (written by AutoCAD 2005 to 2007) gets a content made from its
 * cells: their texts (or blocks), the column widths, row heights and merged cells, the rows
 * the cell styles title, header and data. The cells' and the table's format overrides are not
 * carried over (reported as lost). Not yet checked against a file.
 */
final class TableConversion {

    private TableConversion() {
    }

    /** The values of {@code t} (of an older file) in the R2010+ form, for a {@code v} file. */
    static Map<String, Object> toR2010(DwgTable t, DwgVersion v, ObjectWriteContext c) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("UNKNOWN1", 0);
        s.put("UNKNOWNHANDLE", DwgHandleRef.of(0));
        s.put("UNKNOWN2", 0);
        if (v.from(DwgVersion.R2013)) {
            s.put("UNKNOWN4", 0);
        } else {
            s.put("UNKNOWN3", true);
        }
        List<XDataRecord> trip = roundTrip(t, c);
        DwgObject content = trip == null ? null : object(trip, 360, c);
        DwgObject geometry = trip == null ? null : object(trip, 361, c);
        Map<String, Object> values;
        if (content instanceof DwgTableContent) {
            values = fromRoundTrip((DwgTableContent) content,
                    geometry instanceof DwgTableGeometry ? (DwgTableGeometry) geometry : null, t);
        } else {
            values = fromCells(t, c);
        }
        s.put("CONTENT", values);
        s.put("UNKNOWN5", 6);
        s.put("HORIZONTALDIRECTION", t.value("HORIZONTALDIRECTION"));
        s.put("HASBREAKDATA", 0);
        Map<String, Object> range = new LinkedHashMap<>();
        range.put("POSITION", Point3D.of(0, 0, 0));
        range.put("STARTROW", 0);
        range.put("ENDROW", CellStyles.integer(t.values(), "ROWCOUNT") - 1);
        if (trip != null) {
            List<Object> after = after(trip, 10);
            if (after.size() >= 3) {
                range.put("POSITION", after.get(0));
                range.put("STARTROW", ((Number) after.get(1)).intValue());
                range.put("ENDROW", ((Number) after.get(2)).intValue());
            }
        }
        List<Map<String, Object>> ranges = new ArrayList<>();
        ranges.add(range);
        s.put("ROWRANGES", ranges);
        return s;
    }

    /** The items of the table's round-trip XRECORD, or null. */
    private static List<XDataRecord> roundTrip(DwgTable t, ObjectWriteContext c) {
        DwgHandleRef xdic = t.xDicHandle().orElse(null);
        DwgObject d = xdic == null ? null : c.object(xdic.rawHandle());
        if (!(d instanceof DwgDictionary)) {
            return null;
        }
        DwgHandleRef entry = ((DwgDictionary) d).getEntry("ACAD_XREC_ROUNDTRIP");
        DwgObject x = entry == null ? null : c.object(entry.rawHandle());
        if (!(x instanceof DwgXrecord)) {
            return null;
        }
        List<XDataRecord> items = ((DwgXrecord) x).items();
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).groupCode() == 102 && "ACAD_ROUNDTRIP_2008_TABLE_ENTITY".equals(items.get(i).value())) {
                return items.subList(i + 1, items.size());
            }
        }
        return null;
    }

    private static DwgObject object(List<XDataRecord> items, int code, ObjectWriteContext c) {
        for (XDataRecord r : items) {
            if (r.groupCode() == code && r.value() instanceof DwgHandleRef) {
                return c.object(((DwgHandleRef) r.value()).rawHandle());
            }
        }
        return null;
    }

    /** The values of the items from the one of group {@code code} on. */
    private static List<Object> after(List<XDataRecord> items, int code) {
        List<Object> out = new ArrayList<>();
        boolean on = false;
        for (XDataRecord r : items) {
            on |= r.groupCode() == code;
            if (on) {
                out.add(r.value());
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> fromRoundTrip(DwgTableContent content, DwgTableGeometry geometry, DwgTable t) {
        Map<String, Object> values = (Map<String, Object>) copy(content.values());
        List<Map<String, Object>> rows = (List<Map<String, Object>>) values.get("ROWS");
        List<Map<String, Object>> geometryCells = geometry == null ? null
                : (List<Map<String, Object>>) geometry.value("CELLS");
        int columns = geometry == null ? 0 : CellStyles.integer(geometry.values(), "COLUMNCOUNT");
        List<Map<String, Object>> oldCells = t.value("CELLS") instanceof List
                ? (List<Map<String, Object>>) t.value("CELLS") : new ArrayList<>();
        int oldColumns = CellStyles.integer(t.values(), "COLUMNCOUNT");
        for (int r = 0; r < rows.size(); r++) {
            List<Map<String, Object>> cells = (List<Map<String, Object>>) rows.get(r).get("CELLS");
            for (int k = 0; k < cells.size(); k++) {
                Map<String, Object> cell = cells.get(k);
                Map<String, Object> custom = (Map<String, Object>) cell.get("CUSTOMDATA");
                if (custom != null) {
                    custom.remove("ACAD_ROUNDTRIP_2008_CELL_CHECKSUM");
                }
                if (r * oldColumns + k < oldCells.size()) {
                    keepOldValue(cell, oldCells.get(r * oldColumns + k));
                }
                int at = r * columns + k;
                if (geometryCells != null && k < columns && at < geometryCells.size()) {
                    putGeometry(cell, geometryCells.get(at));
                }
            }
        }
        return values;
    }

    /**
     * The value of the older cell where the round-trip content says otherwise: another string, or
     * a value of a type other than 0 (no data) for an empty older cell; then the value is that of
     * the older cell, without a format override when it is empty. In the samples one cell of the
     * table (empty, round-trip value of type 512 with a format override) is so in AutoCAD's R2010
     * and R2013 copies.
     */
    @SuppressWarnings("unchecked")
    private static void keepOldValue(Map<String, Object> cell, Map<String, Object> old) {
        List<Map<String, Object>> contents = (List<Map<String, Object>>) cell.get("CONTENTS");
        if (contents == null || contents.isEmpty() || CellStyles.integer(contents.get(0), "TYPE") != 1) {
            return;
        }
        Map<String, Object> content = contents.get(0);
        Map<String, Object> value = (Map<String, Object>) content.get("VALUE");
        Object oldValue = old.get("VALUE");
        String oldText = old.get("TEXT") instanceof String ? (String) old.get("TEXT")
                : oldValue instanceof Map ? (String) ((Map<String, Object>) oldValue).get("DATA") : null;
        String text = value == null ? null : (String) (value.get("DATA") instanceof String ? value.get("DATA") : null);
        boolean empty = oldText == null || oldText.isEmpty();
        if (empty ? value == null || CellStyles.integer(value, "TYPE") == 0
                : oldText.equals(text)) {
            return;
        }
        if (oldValue instanceof Map) {
            content.put("VALUE", copy(oldValue));
        } else {
            content.put("VALUE", text(oldText));
        }
        if (empty) {
            content.put("HASFORMATOVERRIDES", 0);
            content.remove("FORMAT");
        }
    }

    private static void putGeometry(Map<String, Object> cell, Map<String, Object> g) {
        cell.put("UNKNOWNFLAG", 1);
        cell.put("UNKNOWN1", g.get("FLAGS"));
        cell.put("UNKNOWN2", g.get("WIDTHWITHGAP"));
        cell.put("UNKNOWN3", g.get("HEIGHTWITHGAP"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> contents = (List<Map<String, Object>>) g.get("CONTENTS");
        int n = contents == null ? 0 : contents.size();
        cell.put("GEOMETRYFLAGS", n);
        cell.put("UNKNOWNHANDLE", g.get("UNKNOWN") == null ? DwgHandleRef.of(0) : g.get("UNKNOWN"));
        if (n > 0) {
            Map<String, Object> first = contents.get(0);
            Map<String, Object> geometry = new LinkedHashMap<>();
            for (String k : new String[] {"TOPLEFT", "CENTER", "CONTENTWIDTH", "CONTENTHEIGHT", "WIDTH", "HEIGHT"}) {
                geometry.put(k, first.get(k));
            }
            geometry.put("FLAGS", first.get("UNKNOWN"));
            cell.put("GEOMETRY", geometry);
        }
    }

    /** A string value of R2007+ (§20.4.99), or no data for an empty text. */
    private static Map<String, Object> text(String s) {
        Map<String, Object> v = new LinkedHashMap<>();
        if (s == null || s.isEmpty()) {
            v.put("FLAGS", 7);
            v.put("TYPE", 0);
        } else {
            v.put("FLAGS", 6);
            v.put("TYPE", 4);
            v.put("DATA", s);
        }
        v.put("UNITS", 0);
        v.put("FORMAT", "");
        v.put("VALUESTRING", s == null ? "" : s);
        return v;
    }

    /** The content of a table without round-trip data, from its cells. */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> fromCells(DwgTable t, ObjectWriteContext c) {
        double[] widths = t.value("COLUMNWIDTHS") instanceof double[] ? (double[]) t.value("COLUMNWIDTHS") : new double[0];
        double[] heights = t.value("ROWHEIGHTS") instanceof double[] ? (double[]) t.value("ROWHEIGHTS") : new double[0];
        List<Map<String, Object>> cells = t.value("CELLS") instanceof List
                ? (List<Map<String, Object>>) t.value("CELLS") : new ArrayList<>();
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("NAME", "");
        content.put("DESCRIPTION", "");
        List<Map<String, Object>> columns = new ArrayList<>();
        for (double w : widths) {
            Map<String, Object> col = new LinkedHashMap<>();
            col.put("NAME", "");
            col.put("CUSTOM", 0);
            col.put("CUSTOMDATA", new LinkedHashMap<>());
            col.put("CELLSTYLE", emptyStyle(3));
            col.put("CELLSTYLEID", 0);
            col.put("WIDTH", w);
            columns.add(col);
        }
        content.put("COLUMNS", columns);
        List<Map<String, Object>> rows = new ArrayList<>();
        List<int[]> merged = new ArrayList<>();
        boolean overrides = false;
        for (int r = 0; r < heights.length; r++) {
            List<Map<String, Object>> rowCells = new ArrayList<>();
            for (int k = 0; k < widths.length; k++) {
                Map<String, Object> old = r * widths.length + k < cells.size() ? cells.get(r * widths.length + k)
                        : new LinkedHashMap<>();
                overrides |= Boolean.TRUE.equals(old.get("HASOVERRIDES"));
                if (!Boolean.TRUE.equals(old.get("MERGED")) && (CellStyles.integer(old, "MERGEDWIDTH") > 1
                        || CellStyles.integer(old, "MERGEDHEIGHT") > 1)) {
                    merged.add(new int[] {r, k, r + Math.max(1, CellStyles.integer(old, "MERGEDHEIGHT")) - 1,
                            k + Math.max(1, CellStyles.integer(old, "MERGEDWIDTH")) - 1});
                }
                rowCells.add(cellOf(old));
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("CELLS", rowCells);
            row.put("CUSTOM", 0);
            row.put("CUSTOMDATA", new LinkedHashMap<>());
            row.put("CELLSTYLE", emptyStyle(2));
            row.put("CELLSTYLEID", r == 0 ? 1 : r == 1 ? 2 : 3);
            row.put("HEIGHT", heights[r]);
            rows.add(row);
        }
        content.put("ROWS", rows);
        content.put("FIELDS", new ArrayList<>());
        content.put("TABLECELLSTYLE", emptyStyle(4));
        content.put("MERGEDRANGES", merged);
        content.put("TABLESTYLE", t.value("TABLESTYLE"));
        if (overrides || t.value("TABLEOVERRIDES") != null || t.value("BORDERCOLOROVERRIDES") != null
                || t.value("BORDERLINEWEIGHTOVERRIDES") != null || t.value("BORDERVISIBILITYOVERRIDES") != null) {
            c.lose("table format overrides (a table without R2010 round-trip data)");
        }
        return content;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> cellOf(Map<String, Object> old) {
        Map<String, Object> cell = new LinkedHashMap<>();
        cell.put("STATE", 0);
        cell.put("TOOLTIP", "");
        cell.put("CUSTOM", 0);
        cell.put("CUSTOMDATA", new LinkedHashMap<>());
        cell.put("HASLINKEDDATA", 0);
        List<Map<String, Object>> contents = new ArrayList<>();
        if (CellStyles.integer(old, "TYPE") == 2 && old.get("CONTENTHANDLE") instanceof DwgHandleRef
                && ((DwgHandleRef) old.get("CONTENTHANDLE")).rawHandle() != 0) {
            Map<String, Object> block = new LinkedHashMap<>();
            block.put("TYPE", 4);
            block.put("BLOCK", old.get("CONTENTHANDLE"));
            List<Map<String, Object>> attributes = new ArrayList<>();
            Object list = old.get("ATTRIBUTES");
            for (Map<String, Object> a : list instanceof List ? (List<Map<String, Object>>) list
                    : new ArrayList<Map<String, Object>>()) {
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("ATTDEF", a.get("ATTDEF"));
                x.put("VALUE", a.get("TEXT"));
                x.put("INDEX", a.get("INDEX"));
                attributes.add(x);
            }
            block.put("ATTRIBUTES", attributes);
            block.put("HASFORMATOVERRIDES", 0);
            contents.add(block);
        } else {
            Object value = old.get("VALUE");
            String text = old.get("TEXT") instanceof String ? (String) old.get("TEXT")
                    : value instanceof Map ? (String) (((Map<String, Object>) value).get("DATA") instanceof String
                            ? ((Map<String, Object>) value).get("DATA") : null) : null;
            if (text != null && !text.isEmpty()) {
                Map<String, Object> c = new LinkedHashMap<>();
                c.put("TYPE", 1);
                c.put("VALUE", value instanceof Map ? copy(value) : text(text));
                c.put("ATTRIBUTES", new ArrayList<>());
                c.put("HASFORMATOVERRIDES", 0);
                contents.add(c);
            }
        }
        cell.put("CONTENTS", contents);
        cell.put("CELLSTYLE", emptyStyle(1));
        cell.put("CELLSTYLEID", 0);
        cell.put("UNKNOWNFLAG", 0);
        return cell;
    }

    private static Map<String, Object> emptyStyle(int type) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("TYPE", type);
        s.put("HASDATA", 0);
        return s;
    }

    /**
     * The values of an R2010+ table ({@code t}) in the form until R2007 (§20.4.96.1), for a
     * {@code v} file. Settled on the samples (the example drawing saved by AutoCAD in R2010 and in
     * R14 to R2007): flags 22 (0x06, always set, and 0x10, direction down); the column widths and
     * row heights of the content; per cell (row by row) type 1, or 2 for a block content, no edge
     * flags, not autofit, the merged ranges as merged width and height of the first cell and the
     * others merged, the content's rotation; the text (until R2004) or the value (R2007: empty, no
     * data, when the cell has no content or an empty string; a string with flags 6, as AutoCAD's
     * R2007 copies have it also from R2018 contents, whose flags differ); the override flag 0x40000, which holds no field, on the
     * cells with a text whose content has format overrides (all text cells of the samples; R2013+
     * contents have format overrides on empty cells too, which AutoCAD's older copies do not
     * flag), no other overrides; R2007 the unknown BL 0; no table overrides; the table style of the content.
     * A cell with more than one content keeps the first (the rest is reported as lost). Not yet
     * checked against a file: block cells, rotations, cells with cell style overrides (they are
     * not carried over).
     */
    @SuppressWarnings("unchecked")
    static Map<String, Object> toOld(DwgTable t, DwgVersion v, ObjectWriteContext c) {
        Map<String, Object> content = (Map<String, Object>) t.value("CONTENT");
        List<Map<String, Object>> columns = list(content.get("COLUMNS"));
        List<Map<String, Object>> rows = list(content.get("ROWS"));
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("FLAGS", 22);
        s.put("HORIZONTALDIRECTION", t.value("HORIZONTALDIRECTION"));
        double[] widths = new double[columns.size()];
        for (int k = 0; k < widths.length; k++) {
            widths[k] = CellStyles.real(columns.get(k), "WIDTH");
        }
        double[] heights = new double[rows.size()];
        for (int r = 0; r < heights.length; r++) {
            heights[r] = CellStyles.real(rows.get(r), "HEIGHT");
        }
        s.put("COLUMNCOUNT", widths.length);
        s.put("ROWCOUNT", heights.length);
        s.put("COLUMNWIDTHS", widths);
        s.put("ROWHEIGHTS", heights);
        int[][] span = new int[heights.length][widths.length];       // 0 free, -1 merged into another
        for (Object o : content.get("MERGEDRANGES") instanceof List ? (List<Object>) content.get("MERGEDRANGES")
                : new ArrayList<Object>()) {
            int[] m = (int[]) o;
            for (int r = m[0]; r <= m[2] && r < heights.length; r++) {
                for (int k = m[1]; k <= m[3] && k < widths.length; k++) {
                    span[r][k] = -1;
                }
            }
            if (m[0] < heights.length && m[1] < widths.length) {
                span[m[0]][m[1]] = (m[3] - m[1] + 1) << 16 | (m[2] - m[0] + 1);
            }
        }
        List<Map<String, Object>> cells = new ArrayList<>();
        for (int r = 0; r < heights.length; r++) {
            List<Map<String, Object>> rowCells = list(rows.get(r).get("CELLS"));
            for (int k = 0; k < widths.length; k++) {
                Map<String, Object> cell = k < rowCells.size() ? rowCells.get(k) : new LinkedHashMap<>();
                cells.add(oldCell(cell, span[r][k], v, c));
            }
        }
        s.put("CELLS", cells);
        s.put("TABLESTYLE", content.get("TABLESTYLE"));
        return s;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> oldCell(Map<String, Object> cell, int span, DwgVersion v, ObjectWriteContext c) {
        List<Map<String, Object>> contents = list(cell.get("CONTENTS"));
        if (contents.size() > 1) {
            c.lose("table cell contents after the first (a cell of the form until R2007 has one)");
        }
        Map<String, Object> content = contents.isEmpty() ? new LinkedHashMap<>() : contents.get(0);
        Map<String, Object> format = content.get("FORMAT") instanceof Map ? (Map<String, Object>) content.get("FORMAT")
                : new LinkedHashMap<>();
        boolean block = CellStyles.integer(content, "TYPE") == 4;
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("TYPE", block ? 2 : 1);
        o.put("EDGEFLAGS", 0);
        o.put("MERGED", span == -1);
        o.put("AUTOFIT", false);
        o.put("MERGEDWIDTH", span > 0 ? span >>> 16 : 1);
        o.put("MERGEDHEIGHT", span > 0 ? span & 0xFFFF : 1);
        o.put("ROTATION", CellStyles.real(format, "ROTATION"));
        Map<String, Object> value = content.get("VALUE") instanceof Map ? (Map<String, Object>) content.get("VALUE") : null;
        String text = value != null && value.get("DATA") instanceof String ? (String) value.get("DATA") : "";
        if (block) {
            o.put("BLOCKSCALE", format.containsKey("BLOCKSCALE") ? CellStyles.real(format, "BLOCKSCALE") : 1.0);
            List<Map<String, Object>> attributes = new ArrayList<>();
            for (Map<String, Object> a : list(content.get("ATTRIBUTES"))) {
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("INDEX", a.get("INDEX"));
                x.put("TEXT", a.get("VALUE"));
                x.put("ATTDEF", a.get("ATTDEF"));
                attributes.add(x);
            }
            o.put("HASATTRIBUTES", !attributes.isEmpty());
            o.put("ATTRIBUTES", attributes);
        } else if (!v.from(DwgVersion.R2007)) {
            o.put("TEXT", text);
        }
        boolean overrides = CellStyles.integer(content, "HASFORMATOVERRIDES") != 0 && !text.isEmpty();
        o.put("HASOVERRIDES", overrides);
        if (overrides) {
            o.put("OVERRIDEFLAGS", 0x40000);
            o.put("VIRTUALEDGES", 0);
        }
        if (v.from(DwgVersion.R2007)) {
            o.put("UNKNOWN", 0);
            Object data = value == null ? null : value.get("DATA");
            int type = value == null ? 0 : CellStyles.integer(value, "TYPE");
            // a long, double, date or point with its data; a general value (512) is empty in the
            // R2007 copy of the samples' table
            boolean other = !block && type != 0 && type != 4 && type != 512 && data != null;
            o.put("VALUE", other ? copy(value) : text(block ? "" : text));      // strings as in R2007 copies
        }
        o.put("CONTENTHANDLE", block ? content.get("BLOCK") : DwgHandleRef.of(0));
        return o;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Object o) {
        return o instanceof List ? (List<Map<String, Object>>) o : new ArrayList<>();
    }

    /** A deep copy of maps and lists (the other values are not changed, so they are shared). */
    @SuppressWarnings("unchecked")
    static Object copy(Object o) {
        if (o instanceof Map) {
            Map<String, Object> m = new LinkedHashMap<>();
            for (Map.Entry<String, Object> e : ((Map<String, Object>) o).entrySet()) {
                m.put(e.getKey(), copy(e.getValue()));
            }
            return m;
        }
        if (o instanceof List) {
            List<Object> l = new ArrayList<>();
            for (Object x : (List<Object>) o) {
                l.add(copy(x));
            }
            return l;
        }
        return o;
    }
}
