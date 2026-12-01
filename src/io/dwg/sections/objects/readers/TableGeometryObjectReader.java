package io.dwg.sections.objects.readers;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.dwg.core.io.BitStreamReader;
import io.dwg.core.io.BitWriter;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgTableGeometry;
import io.dwg.sections.objects.ObjectReader;
import io.dwg.sections.objects.ObjectWriteContext;

/**
 * TABLEGEOMETRY (a class), spec §20.4.103: ROWCOUNT BL, COLUMNCOUNT BL, CELLCOUNT BL, then per cell
 * (row by row) FLAGS BL, WIDTHWITHGAP BD, HEIGHTWITHGAP BD, a handle (UNKNOWN, in the handle
 * stream), a BL count and per content TOPLEFT 3BD, CENTER 3BD, CONTENTWIDTH BD, CONTENTHEIGHT BD,
 * WIDTH BD, HEIGHT BD, UNKNOWN BL (the specification says BD; BL ends the samples' objects).
 */
public class TableGeometryObjectReader implements ObjectReader {

    private static final String[] CONTENT = {"TOPLEFT 3BD", "CENTER 3BD", "CONTENTWIDTH BD", "CONTENTHEIGHT BD",
            "WIDTH BD", "HEIGHT BD", "UNKNOWN BL"};

    @Override
    public int objectType() { return DwgObjectType.TABLEGEOMETRY.typeCode(); }

    @Override
    public boolean readsOwnHeader() { return false; }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        DwgTableGeometry g = (DwgTableGeometry) target;
        Fields.read(g, r, "ROWCOUNT BL", "COLUMNCOUNT BL", "CELLCOUNT BL");
        int rows = CellStyles.integer(g.values(), "ROWCOUNT");
        int columns = CellStyles.integer(g.values(), "COLUMNCOUNT");
        List<Map<String, Object>> cells = new ArrayList<>();
        for (int i = 0; i < rows * columns; i++) {
            Map<String, Object> cell = new LinkedHashMap<>();
            put(cell, r, "FLAGS BL", "WIDTHWITHGAP BD", "HEIGHTWITHGAP BD");
            CellStyles.slot(r, cell, "UNKNOWN");
            List<Map<String, Object>> contents = new ArrayList<>();
            for (int n = r.readBitLong(); n > 0; n--) {
                Map<String, Object> content = new LinkedHashMap<>();
                put(content, r, CONTENT);
                contents.add(content);
            }
            cell.put("CONTENTS", contents);
            cells.add(cell);
        }
        g.setValue("CELLS", cells);
    }

    private static void put(Map<String, Object> map, BitStreamReader r, String... specs) {
        for (String spec : specs) {
            int space = spec.indexOf(' ');
            map.put(spec.substring(0, space), Fields.read(spec.substring(space + 1), r));
        }
    }

    @Override
    public void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        CellStyles.readHandleSlots(r, target.handle());
    }

    @Override
    public boolean writes() { return getClass() == TableGeometryObjectReader.class; }

    @SuppressWarnings("unchecked")
    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        DwgTableGeometry g = (DwgTableGeometry) source;
        Fields.write(g, w, v, "ROWCOUNT BL", "COLUMNCOUNT BL", "CELLCOUNT BL");
        Object list = g.value("CELLS");
        for (Map<String, Object> cell : list instanceof List ? (List<Map<String, Object>>) list
                : new ArrayList<Map<String, Object>>()) {
            put(cell, w, v, "FLAGS BL", "WIDTHWITHGAP BD", "HEIGHTWITHGAP BD");
            CellStyles.slot(c, cell, "UNKNOWN", 4);                     // a soft pointer (§20.4.103)
            List<Map<String, Object>> contents = cell.get("CONTENTS") instanceof List
                    ? (List<Map<String, Object>>) cell.get("CONTENTS") : new ArrayList<>();
            w.writeBitLong(contents.size());
            for (Map<String, Object> content : contents) {
                put(content, w, v, CONTENT);
            }
        }
    }

    private static void put(Map<String, Object> map, BitWriter w, DwgVersion v, String... specs) {
        for (String spec : specs) {
            int space = spec.indexOf(' ');
            Fields.write(spec.substring(space + 1), map.get(spec.substring(0, space)), w, v);
        }
    }

    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        CellStyles.writeHandleSlots(w, c, source.handle());
    }
}
