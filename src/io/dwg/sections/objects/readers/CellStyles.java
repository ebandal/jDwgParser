package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.type.CmColor;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.DwgHandleRef;
import io.dwg.sections.objects.ObjectHeaderData;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The content format (spec §20.4.101.3) and cell style (§20.4.101.4) of TABLESTYLE, CELLSTYLEMAP
 * and the table objects, read into maps under the DXF group codes' meaning. Colors are TC: the
 * R2004+ CMC form in every version. The handles they refer to are in the handle stream; they are
 * registered as slots ({@link ObjectHeaderData#handleSlots}) and filled by {@link #readHandleSlots}.
 */
final class CellStyles {

    private static final int MARGIN_OVERRIDES = 1;

    private CellStyles() {
    }

    static Map<String, Object> readCellStyle(BitStreamReader r) {
        return readCellStyle(r, new LinkedHashMap<>());
    }

    /** Reads the cell style fields into {@code s}. */
    static Map<String, Object> readCellStyle(BitStreamReader r, Map<String, Object> s) {
        s.put("TYPE", r.readBitLong());
        int data = r.readBitShort();
        s.put("HASDATA", data);
        if (data == 0) {
            return s;
        }
        s.put("OVERRIDES", r.readBitLong());
        s.put("MERGEFLAGS", r.readBitLong());
        s.put("BACKGROUNDCOLOR", Colors.of(r.readTrueColor()));
        s.put("CONTENTLAYOUT", r.readBitLong());
        s.put("CONTENTFORMAT", readContentFormat(r));
        int marginFlags = r.readBitShort();
        s.put("MARGINFLAGS", marginFlags);
        if ((marginFlags & MARGIN_OVERRIDES) != 0) {
            String[] names = {"MARGINVERTICAL", "MARGINHORIZONTAL", "MARGINBOTTOM", "MARGINRIGHT",
                              "MARGINHSPACING", "MARGINVSPACING"};
            for (String name : names) {
                s.put(name, r.readBitDouble());
            }
        }
        int borders = r.readBitLong();
        List<Map<String, Object>> list = new ArrayList<>();
        for (int i = 0; i < borders; i++) {
            Map<String, Object> b = new LinkedHashMap<>();
            int edges = r.readBitLong();
            b.put("EDGES", edges);
            if (edges != 0) {
                b.put("OVERRIDES", r.readBitLong());
                b.put("BORDERTYPE", r.readBitLong());
                b.put("COLOR", Colors.of(r.readTrueColor()));
                b.put("LINEWEIGHT", r.readBitLong());
                slot(r, b, "LINETYPE");
                b.put("INVISIBLE", r.readBitLong());
                b.put("DOUBLESPACING", r.readBitDouble());
            }
            list.add(b);
        }
        s.put("BORDERS", list);
        return s;
    }

    static Map<String, Object> readContentFormat(BitStreamReader r) {
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("OVERRIDES", r.readBitLong());
        f.put("PROPERTYFLAGS", r.readBitLong());
        f.put("VALUETYPE", r.readBitLong());
        f.put("VALUEUNITS", r.readBitLong());
        f.put("VALUEFORMAT", r.readVariableText());
        f.put("ROTATION", r.readBitDouble());
        f.put("BLOCKSCALE", r.readBitDouble());
        f.put("ALIGNMENT", r.readBitLong());
        f.put("COLOR", Colors.of(r.readTrueColor()));
        slot(r, f, "TEXTSTYLE");
        f.put("TEXTHEIGHT", r.readBitDouble());
        return f;
    }

    /** Registers a handle of the handle stream that belongs under {@code name} in {@code map}. */
    static void slot(BitStreamReader r, Map<String, Object> map, String name) {
        map.put(name, null);
        ObjectHeaderData.of(r).handleSlots.add(h -> map.put(name, h));
    }

    /** Fills the registered slots from the handle stream, in order. */
    static void readHandleSlots(BitStreamReader r, long self) {
        for (java.util.function.Consumer<DwgHandleRef> slot : ObjectHeaderData.of(r).handleSlots) {
            slot.accept(r.readRef(self));
        }
    }

    // --- writing: the counterparts of the methods above ---

    /** Counterpart of {@link #readCellStyle}. */
    @SuppressWarnings("unchecked")
    static void writeCellStyle(Map<String, Object> s, BitWriter w, ObjectWriteContext c) {
        w.writeBitLong(integer(s, "TYPE"));
        int data = integer(s, "HASDATA");
        w.writeBitShort(data);
        if (data == 0) {
            return;
        }
        w.writeBitLong(integer(s, "OVERRIDES"));
        w.writeBitLong(integer(s, "MERGEFLAGS"));
        Colors.writeTrueColor((CmColor) s.get("BACKGROUNDCOLOR"), w);
        w.writeBitLong(integer(s, "CONTENTLAYOUT"));
        writeContentFormat((Map<String, Object>) s.get("CONTENTFORMAT"), w, c);
        int marginFlags = integer(s, "MARGINFLAGS");
        w.writeBitShort(marginFlags);
        if ((marginFlags & MARGIN_OVERRIDES) != 0) {
            String[] names = {"MARGINVERTICAL", "MARGINHORIZONTAL", "MARGINBOTTOM", "MARGINRIGHT",
                              "MARGINHSPACING", "MARGINVSPACING"};
            for (String name : names) {
                w.writeBitDouble(real(s, name));
            }
        }
        List<Map<String, Object>> borders = (List<Map<String, Object>>) s.get("BORDERS");
        if (borders == null) {
            borders = new ArrayList<>();
        }
        w.writeBitLong(borders.size());
        for (Map<String, Object> b : borders) {
            int edges = integer(b, "EDGES");
            w.writeBitLong(edges);
            if (edges != 0) {
                w.writeBitLong(integer(b, "OVERRIDES"));
                w.writeBitLong(integer(b, "BORDERTYPE"));
                Colors.writeTrueColor((CmColor) b.get("COLOR"), w);
                w.writeBitLong(integer(b, "LINEWEIGHT"));
                slot(c, b, "LINETYPE");
                w.writeBitLong(integer(b, "INVISIBLE"));
                w.writeBitDouble(real(b, "DOUBLESPACING"));
            }
        }
    }

    /** Counterpart of {@link #readContentFormat}. */
    static void writeContentFormat(Map<String, Object> f, BitWriter w, ObjectWriteContext c) {
        if (f == null) {
            f = new LinkedHashMap<>();
        }
        w.writeBitLong(integer(f, "OVERRIDES"));
        w.writeBitLong(integer(f, "PROPERTYFLAGS"));
        w.writeBitLong(integer(f, "VALUETYPE"));
        w.writeBitLong(integer(f, "VALUEUNITS"));
        w.writeVariableText(text(f, "VALUEFORMAT"));
        w.writeBitDouble(real(f, "ROTATION"));
        w.writeBitDouble(real(f, "BLOCKSCALE"));
        w.writeBitLong(integer(f, "ALIGNMENT"));
        Colors.writeTrueColor((CmColor) f.get("COLOR"), w);
        slot(c, f, "TEXTSTYLE");
        w.writeBitDouble(real(f, "TEXTHEIGHT"));
    }

    /** Counterpart of {@link #slot(BitStreamReader, Map, String)}: the handle under {@code name} goes to the handle stream. */
    static void slot(ObjectWriteContext c, Map<String, Object> map, String name) {
        Object h = map.get(name);
        c.handleSlots().add(h instanceof DwgHandleRef ? ((DwgHandleRef) h).rawHandle() : 0L);
    }

    /** {@link #slot(ObjectWriteContext, Map, String)} with the code {@code code} when nothing was recorded. */
    static void slot(ObjectWriteContext c, Map<String, Object> map, String name, int code) {
        slot(c, map, name);
        c.handleSlotCodes().put(c.handleSlots().size() - 1, code);
    }

    /** Counterpart of {@link #readHandleSlots}; code 5 when nothing was recorded: not yet checked against a file. */
    static void writeHandleSlots(BitWriter w, ObjectWriteContext c, long self) {
        for (int i = 0; i < c.handleSlots().size(); i++) {
            w.writeHandleReference(c.handleSlotCodes().getOrDefault(i, 5), c.handleSlots().get(i), self);
        }
    }

    static int integer(Map<String, Object> m, String key) {
        Object o = m.get(key);
        if (o instanceof Boolean) {
            return (Boolean) o ? 1 : 0;
        }
        return o == null ? 0 : ((Number) o).intValue();
    }

    static double real(Map<String, Object> m, String key) {
        Object o = m.get(key);
        return o == null ? 0.0 : ((Number) o).doubleValue();
    }

    static String text(Map<String, Object> m, String key) {
        Object o = m.get(key);
        return o == null ? "" : o.toString();
    }
}
