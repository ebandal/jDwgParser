package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgTableStyle;
import io.dwg.sections.objects.ObjectReader;

/**
 * TABLESTYLE (a class), spec §20.4.101, kept in the object's values.
 * <pre>
 *   until R2007: DESCRIPTION TV, FLOWDIRECTION BS, FLAGS BS, HMARGIN BD, VMARGIN BD,
 *     SUPPRESSTITLE B, SUPPRESSHEADER B, then ROWSTYLES, three maps (data, title, header):
 *     TEXTSTYLE (handle), TEXTHEIGHT BD, ALIGNMENT BS, TEXTCOLOR TC, FILLCOLOR TC,
 *     BACKGROUNDENABLED B, BORDERS (six maps: LINEWEIGHT BS, VISIBLE B, COLOR TC),
 *     R2007 DATATYPE BL, UNITTYPE BL, FORMAT TV
 *   R2010+: unknown RC, DESCRIPTION TV, unknown BL, unknown BL, a handle (UNKNOWN),
 *     TABLECELLSTYLE (cell style, ID, class, name), CELLSTYLES (BL count, then per style an
 *     unknown BL, the cell style, ID, class, name)
 *   handles: (parent, reactors, xdictionary,) the handles of the fields above, in order
 * </pre>
 * Two points differ from the specification, settled on the samples: the colors of the old
 * format are TC (the R2004 CMC form) in every version, as the table data written by newer
 * AutoCAD into R13–R2000 files has them; and from R2010 each style of the list starts with an
 * unknown BL (1 in the samples). With both, all TABLESTYLEs of the samples end exactly.
 */
public class TableStyleObjectReader implements ObjectReader {

    @Override
    public int objectType() { return DwgObjectType.ACAD_TABLESTYLE.typeCode(); }

    @Override
    public boolean readsOwnHeader() { return false; }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        DwgTableStyle style = (DwgTableStyle) target;
        if (v.from(DwgVersion.R2010)) {
            r.keep(r.readRawChar());               // unknown
            Fields.read(style, r, "DESCRIPTION TV", "UNKNOWN1 BL", "UNKNOWN2 BL");
            java.util.Map<String, Object> unknown = new java.util.LinkedHashMap<>();
            CellStyles.slot(r, unknown, "HANDLE");
            style.setValue("UNKNOWN", unknown);
            style.setValue("TABLECELLSTYLE", CellStyleObjectReader.readNamedStyle(r));
            int count = r.readBitLong();
            java.util.List<java.util.Map<String, Object>> styles = new java.util.ArrayList<>();
            style.setValue("CELLSTYLES", styles);
            for (int i = 0; i < count; i++) {
                java.util.Map<String, Object> st = new java.util.LinkedHashMap<>();
                styles.add(st);
                st.put("UNKNOWN", r.readBitLong());
                CellStyleObjectReader.readNamedStyle(r, st);
            }
            return;
        }
        Fields.read(style, r, "DESCRIPTION TV", "FLOWDIRECTION BS", "FLAGS BS", "HMARGIN BD", "VMARGIN BD",
                "SUPPRESSTITLE B", "SUPPRESSHEADER B");
        java.util.List<java.util.Map<String, Object>> rows = new java.util.ArrayList<>();
        for (int i = 0; i < 3; i++) {
            java.util.Map<String, Object> row = new java.util.LinkedHashMap<>();
            CellStyles.slot(r, row, "TEXTSTYLE");
            row.put("TEXTHEIGHT", r.readBitDouble());
            row.put("ALIGNMENT", r.readBitShort());
            row.put("TEXTCOLOR", Colors.of(r.readTrueColor()));
            row.put("FILLCOLOR", Colors.of(r.readTrueColor()));
            row.put("BACKGROUNDENABLED", r.getInput().readBit());
            java.util.List<java.util.Map<String, Object>> borders = new java.util.ArrayList<>();
            for (int j = 0; j < 6; j++) {
                java.util.Map<String, Object> b = new java.util.LinkedHashMap<>();
                b.put("LINEWEIGHT", r.readBitShort());
                b.put("VISIBLE", r.getInput().readBit());
                b.put("COLOR", Colors.of(r.readTrueColor()));
                borders.add(b);
            }
            row.put("BORDERS", borders);
            if (v.from(DwgVersion.R2007)) {
                row.put("DATATYPE", r.readBitLong());
                row.put("UNITTYPE", r.readBitLong());
                row.put("FORMAT", r.readVariableText());
            }
            rows.add(row);
        }
        style.setValue("ROWSTYLES", rows);
    }

    @Override
    public void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        CellStyles.readHandleSlots(r, target.handle());
    }

    @Override
    public boolean writes() { return getClass() == TableStyleObjectReader.class; }

    @SuppressWarnings("unchecked")
    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        DwgTableStyle style = in(v, (DwgTableStyle) source, c);
        if (v.from(DwgVersion.R2010)) {
            w.writeRawChar((int) w.kept(0));
            Fields.write(style, w, v, "DESCRIPTION TV", "UNKNOWN1 BL", "UNKNOWN2 BL");
            Object unknown = style.value("UNKNOWN");
            CellStyles.slot(c, unknown instanceof java.util.Map ? (java.util.Map<String, Object>) unknown
                    : new java.util.LinkedHashMap<>(), "HANDLE");
            Object cell = style.value("TABLECELLSTYLE");
            CellStyleObjectReader.writeNamedStyle(cell instanceof java.util.Map ? (java.util.Map<String, Object>) cell
                    : new java.util.LinkedHashMap<>(), w, c);
            Object styles = style.value("CELLSTYLES");
            java.util.List<java.util.Map<String, Object>> list = styles instanceof java.util.List
                    ? (java.util.List<java.util.Map<String, Object>>) styles : new java.util.ArrayList<>();
            w.writeBitLong(list.size());
            for (java.util.Map<String, Object> st : list) {
                w.writeBitLong(CellStyles.integer(st, "UNKNOWN"));
                CellStyleObjectReader.writeNamedStyle(st, w, c);
            }
            return;
        }
        Fields.write(style, w, v, "DESCRIPTION TV", "FLOWDIRECTION BS", "FLAGS BS", "HMARGIN BD", "VMARGIN BD",
                "SUPPRESSTITLE B", "SUPPRESSHEADER B");
        Object rowValue = style.value("ROWSTYLES");
        java.util.List<java.util.Map<String, Object>> rows = rowValue instanceof java.util.List
                ? (java.util.List<java.util.Map<String, Object>>) rowValue : new java.util.ArrayList<>();
        if (rows.size() != 3) {
            throw new IllegalArgumentException("a table style has 3 row styles, not " + rows.size());
        }
        for (java.util.Map<String, Object> row : rows) {
            CellStyles.slot(c, row, "TEXTSTYLE");
            w.writeBitDouble(CellStyles.real(row, "TEXTHEIGHT"));
            w.writeBitShort(CellStyles.integer(row, "ALIGNMENT"));
            Colors.writeTrueColor((io.dwg.core.type.CmColor) row.get("TEXTCOLOR"), w);
            Colors.writeTrueColor((io.dwg.core.type.CmColor) row.get("FILLCOLOR"), w);
            w.writeBit(Boolean.TRUE.equals(row.get("BACKGROUNDENABLED")));
            java.util.List<java.util.Map<String, Object>> borders = (java.util.List<java.util.Map<String, Object>>) row.get("BORDERS");
            if (borders == null || borders.size() != 6) {
                throw new IllegalArgumentException("a row style has 6 borders");
            }
            for (java.util.Map<String, Object> b : borders) {
                w.writeBitShort(CellStyles.integer(b, "LINEWEIGHT"));
                w.writeBit(Boolean.TRUE.equals(b.get("VISIBLE")));
                Colors.writeTrueColor((io.dwg.core.type.CmColor) b.get("COLOR"), w);
            }
            if (v.from(DwgVersion.R2007)) {
                w.writeBitLong(CellStyles.integer(row, "DATATYPE"));
                w.writeBitLong(CellStyles.integer(row, "UNITTYPE"));
                w.writeVariableText(CellStyles.text(row, "FORMAT"));
            }
        }
    }

    /**
     * {@code style} with the values of the form of {@code v} ({@link TableStyles}): those of an
     * R2010+ style in an older file, or the other way round; until R2007 the R2007 fields when
     * the style has none (data type 512, unit type 0, no format: those of all the samples' R2007
     * copies of older styles).
     */
    @SuppressWarnings("unchecked")
    private static DwgTableStyle in(DwgVersion v, DwgTableStyle style, ObjectWriteContext c) {
        java.util.Map<String, Object> values;
        if (v.from(DwgVersion.R2010) && TableStyles.isOld(style.values())) {
            values = TableStyles.toR2010(style.values(), TableStyles.cellStyleMap(style, c), v);
        } else if (!v.from(DwgVersion.R2010) && !TableStyles.isOld(style.values())) {
            values = TableStyles.toOld(style.values(), v.from(DwgVersion.R2007));
        } else if (v.from(DwgVersion.R2007) && !v.from(DwgVersion.R2010)
                && style.values().get("ROWSTYLES") instanceof java.util.List
                && !((java.util.List<java.util.Map<String, Object>>) style.values().get("ROWSTYLES")).isEmpty()
                && !((java.util.List<java.util.Map<String, Object>>) style.values().get("ROWSTYLES")).get(0).containsKey("DATATYPE")) {
            values = new java.util.LinkedHashMap<>(style.values());
            java.util.List<java.util.Map<String, Object>> rows = new java.util.ArrayList<>();
            for (java.util.Map<String, Object> row : (java.util.List<java.util.Map<String, Object>>) values.get("ROWSTYLES")) {
                java.util.Map<String, Object> r = new java.util.LinkedHashMap<>(row);
                r.put("DATATYPE", 512);
                r.put("UNITTYPE", 0);
                r.put("FORMAT", "");
                rows.add(r);
            }
            values.put("ROWSTYLES", rows);
        } else {
            return style;
        }
        DwgTableStyle copy = new DwgTableStyle();
        values.forEach(copy::setValue);
        return copy;
    }

    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        if (v.from(DwgVersion.R2010) && !c.handleSlots().isEmpty()) {
            // the first, the unknown handle, is a hard owner (§20.4.101.2), code 3 in the samples
            w.writeHandleReference(3, c.handleSlots().remove(0), source.handle());
        }
        CellStyles.writeHandleSlots(w, c, source.handle());
    }
}
