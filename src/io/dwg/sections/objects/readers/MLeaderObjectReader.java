package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgMLeader;
import io.dwg.sections.objects.EntityHeaderReader;
import io.dwg.sections.objects.ObjectReader;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MULTILEADER (a class), spec §20.4.48, with its embedded context MLeaderAnnotContext (§20.4.86),
 * read in the order and with the types of the specification's tables into the entity's values
 * (names after the fields' meaning). The handles the fields refer to are read from the handle
 * stream in the same order.
 * <p>Settled on the 15 MULTILEADERs of the samples (R14 to R2018 copies of the same drawings),
 * where the specification is unclear or differs; with these, all end their data and handles
 * exactly, and the copies agree:
 * <ul>
 *   <li>The embedded context starts with the scale handle; the fields of AcDbObjectContextData
 *       (§20.4.89) are not repeated.</li>
 *   <li>A leader line's break info: a count, then per entry the segment index and the start/end
 *       pairs (the table lists them once).</li>
 *   <li>The style block handle is present only when the content type is block (the table marks
 *       its DXF group as optional).</li>
 *   <li>The arrow head and block label lists ("-R2007" in the table) are present up to R2007;
 *       from R2010 only one list of the two is there. The samples' lists are empty, which does
 *       not tell which one; this reader takes the arrow heads.</li>
 * </ul>
 */
public class MLeaderObjectReader implements ObjectReader {

    private static final int BLOCK_CONTENT = 1;

    @Override
    public int objectType() { return DwgObjectType.MULTILEADER.typeCode(); }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        EntityHeaderReader.readEntityHeader(r, v);
        EntityHeaderReader.readCommonEntityData(r, v);
        DwgMLeader m = (DwgMLeader) target;
        boolean r2010 = v.from(DwgVersion.R2010);
        if (r2010) {
            Fields.read(m, r, "VERSION BS");
        }
        Map<String, Object> context = new LinkedHashMap<>();
        m.setValue("CONTEXT", context);
        readContext(context, r, r2010);

        CellStyles.slot(r, values(m), "STYLE");
        Fields.read(m, r, "OVERRIDES BL", "LEADERTYPE BS", "LEADERCOLOR CMC");
        CellStyles.slot(r, values(m), "LEADERLINETYPE");
        Fields.read(m, r, "LINEWEIGHT BL", "LANDING B", "DOGLEG B", "LANDINGDISTANCE BD");
        CellStyles.slot(r, values(m), "ARROWHEAD");
        Fields.read(m, r, "ARROWSIZE BD", "CONTENTTYPE BS");
        CellStyles.slot(r, values(m), "TEXTSTYLE");
        Fields.read(m, r, "TEXTLEFTATTACHMENT BS", "TEXTRIGHTATTACHMENT BS", "TEXTANGLETYPE BS",
                "UNKNOWN BS", "TEXTCOLOR CMC", "TEXTFRAME B");
        if (Integer.valueOf(BLOCK_CONTENT).equals(m.value("CONTENTTYPE"))) {
            CellStyles.slot(r, values(m), "BLOCK");
        }
        Fields.read(m, r, "BLOCKCOLOR CMC", "BLOCKSCALE 3BD", "BLOCKROTATION BD", "BLOCKATTACHMENT BS",
                "ANNOTATIVE B");
        {
            List<Map<String, Object>> arrows = new ArrayList<>();
            for (int i = r.readBitLong(); i > 0; i--) {
                Map<String, Object> a = new LinkedHashMap<>();
                a.put("DEFAULT", r.getInput().readBit());
                CellStyles.slot(r, a, "ARROWHEAD");
                arrows.add(a);
            }
            m.setValue("ARROWHEADS", arrows);
            List<Map<String, Object>> labels = new ArrayList<>();
            for (int i = r2010 ? 0 : r.readBitLong(); i > 0; i--) {
                Map<String, Object> l = new LinkedHashMap<>();
                CellStyles.slot(r, l, "ATTDEF");
                l.put("TEXT", r.readVariableText());
                l.put("INDEX", r.readBitShort());
                l.put("WIDTH", r.readBitDouble());
                labels.add(l);
            }
            m.setValue("BLOCKLABELS", labels);
        }
        Fields.read(m, r, "TEXTDIRECTIONNEGATIVE B", "IPEALIGN BS", "JUSTIFICATION BS", "SCALE BD");
        if (r2010) {
            Fields.read(m, r, "ATTACHMENTDIRECTION BS", "TEXTTOPATTACHMENT BS", "TEXTBOTTOMATTACHMENT BS");
        }
        if (v.from(DwgVersion.R2013)) {
            Fields.read(m, r, "EXTENDEDTOTEXT B");
        }
    }

    /** MLeaderAnnotContext, §20.4.86 (after the scale handle of §20.4.71). */
    private static void readContext(Map<String, Object> c, BitStreamReader r, boolean r2010) {
        CellStyles.slot(r, c, "SCALEHANDLE");     // not "SCALE": that is the scale BD below
        List<Map<String, Object>> roots = new ArrayList<>();
        c.put("ROOTS", roots);
        for (int i = r.readBitLong(); i > 0; i--) {
            Map<String, Object> root = new LinkedHashMap<>();
            roots.add(root);
            put(root, r, "CONTENTVALID B", "UNKNOWN B", "CONNECTION 3BD", "DIRECTION 3BD");
            root.put("BREAKS", pairs(r));
            put(root, r, "INDEX BL", "LANDINGDISTANCE BD");
            List<Map<String, Object>> lines = new ArrayList<>();
            root.put("LINES", lines);
            for (int j = r.readBitLong(); j > 0; j--) {
                Map<String, Object> line = new LinkedHashMap<>();
                lines.add(line);
                List<Object> points = new ArrayList<>();
                for (int k = r.readBitLong(); k > 0; k--) {
                    points.add(Fields.read("3BD", r));
                }
                line.put("POINTS", points);
                List<Map<String, Object>> breaks = new ArrayList<>();
                for (int k = r.readBitLong(); k > 0; k--) {
                    Map<String, Object> b = new LinkedHashMap<>();
                    put(b, r, "SEGMENTINDEX BL");
                    b.put("PAIRS", pairs(r));
                    breaks.add(b);
                }
                line.put("BREAKS", breaks);
                put(line, r, "INDEX BL");
                if (r2010) {
                    put(line, r, "LEADERTYPE BS", "COLOR CMC");
                    CellStyles.slot(r, line, "LINETYPE");
                    put(line, r, "LINEWEIGHT BL", "ARROWSIZE BD");
                    CellStyles.slot(r, line, "ARROWHEAD");
                    put(line, r, "OVERRIDES BL");
                }
            }
            if (r2010) {
                put(root, r, "ATTACHMENTDIRECTION BS");
            }
        }
        put(c, r, "SCALE BD", "BASE 3BD", "TEXTHEIGHT BD", "ARROWSIZE BD", "LANDINGGAP BD",
                "LEFTATTACHMENT BS", "RIGHTATTACHMENT BS", "TEXTALIGN BS", "ATTACHMENTTYPE BS", "HASTEXT B");
        if (Boolean.TRUE.equals(c.get("HASTEXT"))) {
            put(c, r, "TEXT TV", "NORMAL 3BD");
            CellStyles.slot(r, c, "TEXTSTYLE");
            put(c, r, "LOCATION 3BD", "TEXTDIRECTION 3BD", "ROTATION BD", "WIDTH BD", "HEIGHT BD",
                    "LINESPACINGFACTOR BD", "LINESPACINGSTYLE BS", "TEXTCOLOR CMC", "ALIGNMENT BS",
                    "FLOWDIRECTION BS", "BACKGROUNDCOLOR CMC", "BACKGROUNDSCALE BD",
                    "BACKGROUNDTRANSPARENCY BL", "BACKGROUNDFILL B", "BACKGROUNDMASK B", "COLUMNTYPE BS",
                    "AUTOHEIGHT B", "COLUMNWIDTH BD", "COLUMNGUTTER BD", "COLUMNFLOWREVERSED B");
            List<Object> sizes = new ArrayList<>();
            for (int i = r.readBitLong(); i > 0; i--) {
                sizes.add(r.readBitDouble());
            }
            c.put("COLUMNSIZES", sizes);
            put(c, r, "WORDBREAK B", "UNKNOWN B");
        } else {
            put(c, r, "HASBLOCK B");
            if (Boolean.TRUE.equals(c.get("HASBLOCK"))) {
                CellStyles.slot(r, c, "BLOCK");
                put(c, r, "BLOCKNORMAL 3BD", "BLOCKLOCATION 3BD", "BLOCKSCALE 3BD", "BLOCKROTATION BD",
                        "BLOCKCOLOR CMC");
                double[] matrix = new double[16];
                for (int i = 0; i < 16; i++) {
                    matrix[i] = r.readBitDouble();
                }
                c.put("BLOCKMATRIX", matrix);
            }
        }
        put(c, r, "BASEPOINT 3BD", "BASEDIRECTION 3BD", "BASEVERTICAL 3BD", "NORMALREVERSED B");
        if (r2010) {
            put(c, r, "TOPATTACHMENT BS", "BOTTOMATTACHMENT BS");
        }
    }

    private static List<Object[]> pairs(BitStreamReader r) {
        List<Object[]> pairs = new ArrayList<>();
        for (int i = r.readBitLong(); i > 0; i--) {
            pairs.add(new Object[] {Fields.read("3BD", r), Fields.read("3BD", r)});
        }
        return pairs;
    }

    private static void put(Map<String, Object> map, BitStreamReader r, String... specs) {
        for (String spec : specs) {
            int space = spec.indexOf(' ');
            map.put(spec.substring(0, space), Fields.read(spec.substring(space + 1), r));
        }
    }

    /** A map view that stores into the entity's values, for handle slots. */
    private static Map<String, Object> values(DwgMLeader m) {
        return new java.util.AbstractMap<String, Object>() {
            @Override
            public Object put(String key, Object value) {
                m.setValue(key, value);
                return null;
            }

            @Override
            public java.util.Set<Entry<String, Object>> entrySet() {
                return m.values().entrySet();
            }
        };
    }

    @Override
    public void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        CellStyles.readHandleSlots(r, target.handle());
    }

    // --- writing: the counterparts of the methods above, in the same order ---

    @Override
    public boolean writes() { return getClass() == MLeaderObjectReader.class; }

    @SuppressWarnings("unchecked")
    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        EntityHeaderReader.writeEntityStart(source, w, v, c);
        DwgMLeader m = (DwgMLeader) source;
        boolean r2010 = v.from(DwgVersion.R2010);
        if (r2010) {
            Fields.write(m, w, v, "VERSION BS");
        }
        writeContext(map(m.value("CONTEXT")), w, v, c, r2010);

        slot(c, m, "STYLE");
        Fields.write(m, w, v, "OVERRIDES BL", "LEADERTYPE BS", "LEADERCOLOR CMC");
        slot(c, m, "LEADERLINETYPE");
        Fields.write(m, w, v, "LINEWEIGHT BL", "LANDING B", "DOGLEG B", "LANDINGDISTANCE BD");
        slot(c, m, "ARROWHEAD");
        Fields.write(m, w, v, "ARROWSIZE BD", "CONTENTTYPE BS");
        slot(c, m, "TEXTSTYLE");
        Fields.write(m, w, v, "TEXTLEFTATTACHMENT BS", "TEXTRIGHTATTACHMENT BS", "TEXTANGLETYPE BS",
                "UNKNOWN BS", "TEXTCOLOR CMC", "TEXTFRAME B");
        if (Integer.valueOf(BLOCK_CONTENT).equals(m.value("CONTENTTYPE"))) {
            slot(c, m, "BLOCK");
        }
        Fields.write(m, w, v, "BLOCKCOLOR CMC", "BLOCKSCALE 3BD", "BLOCKROTATION BD", "BLOCKATTACHMENT BS",
                "ANNOTATIVE B");
        List<Map<String, Object>> arrows = list(m.value("ARROWHEADS"));
        w.writeBitLong(arrows.size());
        for (Map<String, Object> a : arrows) {
            w.writeBit(Boolean.TRUE.equals(a.get("DEFAULT")));
            CellStyles.slot(c, a, "ARROWHEAD");
        }
        List<Map<String, Object>> labels = list(m.value("BLOCKLABELS"));
        if (!r2010) {
            w.writeBitLong(labels.size());
            for (Map<String, Object> l : labels) {
                CellStyles.slot(c, l, "ATTDEF");
                w.writeVariableText(CellStyles.text(l, "TEXT"));
                w.writeBitShort(CellStyles.integer(l, "INDEX"));
                w.writeBitDouble(CellStyles.real(l, "WIDTH"));
            }
        }
        Fields.write(m, w, v, "TEXTDIRECTIONNEGATIVE B", "IPEALIGN BS", "JUSTIFICATION BS", "SCALE BD");
        if (r2010) {
            Fields.write(m, w, v, "ATTACHMENTDIRECTION BS", "TEXTTOPATTACHMENT BS", "TEXTBOTTOMATTACHMENT BS");
        }
        if (v.from(DwgVersion.R2013)) {
            Fields.write(m, w, v, "EXTENDEDTOTEXT B");
        }
    }

    /** Counterpart of {@link #readContext}. */
    private static void writeContext(Map<String, Object> ctx, BitWriter w, DwgVersion v, ObjectWriteContext c, boolean r2010) {
        CellStyles.slot(c, ctx, "SCALEHANDLE");
        List<Map<String, Object>> roots = list(ctx.get("ROOTS"));
        w.writeBitLong(roots.size());
        for (Map<String, Object> root : roots) {
            put(root, w, v, "CONTENTVALID B", "UNKNOWN B", "CONNECTION 3BD", "DIRECTION 3BD");
            pairs(root.get("BREAKS"), w, v);
            put(root, w, v, "INDEX BL", "LANDINGDISTANCE BD");
            List<Map<String, Object>> lines = list(root.get("LINES"));
            w.writeBitLong(lines.size());
            for (Map<String, Object> line : lines) {
                List<Object> points = objects(line.get("POINTS"));
                w.writeBitLong(points.size());
                for (Object p : points) {
                    Fields.write("3BD", p, w, v);
                }
                List<Map<String, Object>> breaks = list(line.get("BREAKS"));
                w.writeBitLong(breaks.size());
                for (Map<String, Object> b : breaks) {
                    put(b, w, v, "SEGMENTINDEX BL");
                    pairs(b.get("PAIRS"), w, v);
                }
                put(line, w, v, "INDEX BL");
                if (r2010) {
                    put(line, w, v, "LEADERTYPE BS", "COLOR CMC");
                    CellStyles.slot(c, line, "LINETYPE");
                    put(line, w, v, "LINEWEIGHT BL", "ARROWSIZE BD");
                    CellStyles.slot(c, line, "ARROWHEAD");
                    put(line, w, v, "OVERRIDES BL");
                }
            }
            if (r2010) {
                put(root, w, v, "ATTACHMENTDIRECTION BS");
            }
        }
        put(ctx, w, v, "SCALE BD", "BASE 3BD", "TEXTHEIGHT BD", "ARROWSIZE BD", "LANDINGGAP BD",
                "LEFTATTACHMENT BS", "RIGHTATTACHMENT BS", "TEXTALIGN BS", "ATTACHMENTTYPE BS", "HASTEXT B");
        if (Boolean.TRUE.equals(ctx.get("HASTEXT"))) {
            put(ctx, w, v, "TEXT TV", "NORMAL 3BD");
            CellStyles.slot(c, ctx, "TEXTSTYLE");
            put(ctx, w, v, "LOCATION 3BD", "TEXTDIRECTION 3BD", "ROTATION BD", "WIDTH BD", "HEIGHT BD",
                    "LINESPACINGFACTOR BD", "LINESPACINGSTYLE BS", "TEXTCOLOR CMC", "ALIGNMENT BS",
                    "FLOWDIRECTION BS", "BACKGROUNDCOLOR CMC", "BACKGROUNDSCALE BD",
                    "BACKGROUNDTRANSPARENCY BL", "BACKGROUNDFILL B", "BACKGROUNDMASK B", "COLUMNTYPE BS",
                    "AUTOHEIGHT B", "COLUMNWIDTH BD", "COLUMNGUTTER BD", "COLUMNFLOWREVERSED B");
            List<Object> sizes = objects(ctx.get("COLUMNSIZES"));
            w.writeBitLong(sizes.size());
            for (Object s : sizes) {
                Fields.write("BD", s, w, v);
            }
            put(ctx, w, v, "WORDBREAK B", "UNKNOWN B");
        } else {
            put(ctx, w, v, "HASBLOCK B");
            if (Boolean.TRUE.equals(ctx.get("HASBLOCK"))) {
                CellStyles.slot(c, ctx, "BLOCK");
                put(ctx, w, v, "BLOCKNORMAL 3BD", "BLOCKLOCATION 3BD", "BLOCKSCALE 3BD", "BLOCKROTATION BD",
                        "BLOCKCOLOR CMC");
                double[] matrix = ctx.get("BLOCKMATRIX") instanceof double[] ? (double[]) ctx.get("BLOCKMATRIX") : new double[16];
                for (int i = 0; i < 16; i++) {
                    w.writeBitDouble(matrix[i]);
                }
            }
        }
        put(ctx, w, v, "BASEPOINT 3BD", "BASEDIRECTION 3BD", "BASEVERTICAL 3BD", "NORMALREVERSED B");
        if (r2010) {
            put(ctx, w, v, "TOPATTACHMENT BS", "BOTTOMATTACHMENT BS");
        }
    }

    private static void pairs(Object value, BitWriter w, DwgVersion v) {
        List<Object> pairs = objects(value);
        w.writeBitLong(pairs.size());
        for (Object o : pairs) {
            Object[] pair = (Object[]) o;
            Fields.write("3BD", pair[0], w, v);
            Fields.write("3BD", pair[1], w, v);
        }
    }

    private static void put(Map<String, Object> map, BitWriter w, DwgVersion v, String... specs) {
        for (String spec : specs) {
            int space = spec.indexOf(' ');
            Fields.write(spec.substring(space + 1), map.get(spec.substring(0, space)), w, v);
        }
    }

    private static void slot(ObjectWriteContext c, DwgMLeader m, String name) {
        c.handleSlots().add(Fields.handle(m, name));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : new LinkedHashMap<>();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Object o) {
        return o instanceof List ? (List<Map<String, Object>>) o : new ArrayList<>();
    }

    @SuppressWarnings("unchecked")
    private static List<Object> objects(Object o) {
        return o instanceof List ? (List<Object>) o : new ArrayList<>();
    }

    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        CellStyles.writeHandleSlots(w, c, source.handle());
    }
}
