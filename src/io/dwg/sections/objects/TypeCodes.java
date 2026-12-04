package io.dwg.sections.objects;

import java.util.ArrayList;
import java.util.List;

import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.sections.classes.DwgClassDefinition;
import io.dwg.sections.classes.DwgClassRegistry;

/**
 * The type code an object is written with in a version, and the classes a version then needs.
 * The specification lists LWPOLYLINE (0x4D), HATCH (0x4E), XRECORD (0x4F), ACDBPLACEHOLDER
 * (0x50) and LAYOUT (0x52) among the fixed types and also among the types of varying numbers
 * (§20.2.1). AutoCAD's files have them by a class number before a version and by the fixed code
 * from it on (the samples settled it):
 * <ul>
 *   <li>LWPOLYLINE, HATCH, XRECORD: classes in all R13/R14 samples, fixed codes from R2000.
 *       AutoCAD's R14 copies of R2000 drawings add their classes at the end of the list (in this
 *       order; an R13 sample has another order), the R2000 copies have none of them.</li>
 *   <li>LAYOUT, ACDBPLACEHOLDER: classes in all 71 and 22 objects of the R2000 samples, fixed
 *       codes from R2004 (their classes are in the class list of both).</li>
 * </ul>
 */
public final class TypeCodes {

    /** dxf name, C++ class name, fixed code, the version from which the fixed code is used, entity. */
    private static final Object[][] TYPES = {
        {"LWPOLYLINE", "AcDbPolyline", 0x4D, DwgVersion.R2000, true},
        {"HATCH", "AcDbHatch", 0x4E, DwgVersion.R2000, true},
        {"XRECORD", "AcDbXrecord", 0x4F, DwgVersion.R2000, false},
        {"ACDBPLACEHOLDER", "AcDbPlaceHolder", 0x50, DwgVersion.R2004, false},
        {"LAYOUT", "AcDbLayout", 0x52, DwgVersion.R2004, false},
    };

    private TypeCodes() {
    }

    /**
     * The type code of {@code o} in {@code v}: the one it was read with but for the types above.
     * {@code source} holds the classes of the drawing read, {@code target} those written.
     */
    public static int forVersion(DwgObject o, DwgVersion v, DwgClassRegistry source, DwgClassRegistry target) {
        Object[] type = type(o, source);
        if (type == null) {
            return o.rawTypeCode();
        }
        if (v.from((DwgVersion) type[3])) {
            return (Integer) type[2];
        }
        return target.findByDxfName((String) type[0]).map(DwgClassDefinition::classNumber).orElse(o.rawTypeCode());
    }

    /** The number of the class of {@code o} in {@code target}: for the types above that of the class of their name. */
    public static int classNumber(DwgObject o, DwgClassRegistry source, DwgClassRegistry target) {
        Object[] type = type(o, source);
        if (type == null) {
            return o.rawTypeCode();
        }
        return target.findByDxfName((String) type[0]).map(DwgClassDefinition::classNumber).orElse(o.rawTypeCode());
    }

    /**
     * The classes of a drawing read from {@code from} for {@code to}: across R2000, the classes of
     * the types above that have fixed codes from R2000 are added at the end (to R13/R14) or left
     * out when they end the list (from R13/R14). Otherwise the classes as they are.
     */
    public static List<DwgClassDefinition> classesFor(List<DwgClassDefinition> classes, DwgVersion from, DwgVersion to) {
        List<DwgClassDefinition> out = new ArrayList<>(classes);
        boolean fromOld = from != null && !from.from(DwgVersion.R2000);
        if (fromOld == !to.from(DwgVersion.R2000)) {
            return out;
        }
        if (fromOld) {
            while (!out.isEmpty() && fixedFrom2000(out.get(out.size() - 1).dxfRecordName())) {
                out.remove(out.size() - 1);
            }
            return out;
        }
        int next = 500;
        for (DwgClassDefinition c : out) {
            next = Math.max(next, c.classNumber() + 1);
        }
        for (Object[] type : TYPES) {
            if (type[3] != DwgVersion.R2000 || has(out, (String) type[0])) {
                continue;
            }
            DwgClassDefinition d = new DwgClassDefinition();
            d.setClassNumber(next++);
            d.setVersion(0);
            d.setApplicationName("ObjectDBX Classes");
            d.setCppClassName((String) type[1]);
            d.setDxfRecordName((String) type[0]);
            d.setAnEntity((Boolean) type[4]);
            out.add(d);
        }
        return out;
    }

    /** A registry of {@code classes}. */
    public static DwgClassRegistry registry(List<DwgClassDefinition> classes) {
        DwgClassRegistry r = new DwgClassRegistry();
        for (DwgClassDefinition c : classes) {
            r.register(c);
        }
        return r;
    }

    private static boolean fixedFrom2000(String dxfName) {
        for (Object[] type : TYPES) {
            if (type[3] == DwgVersion.R2000 && type[0].equals(dxfName)) {
                return true;
            }
        }
        return false;
    }

    private static boolean has(List<DwgClassDefinition> classes, String dxfName) {
        for (DwgClassDefinition c : classes) {
            if (dxfName.equals(c.dxfRecordName())) {
                return true;
            }
        }
        return false;
    }

    /** The row of {@link #TYPES} of {@code o}, by its fixed code or the name of its class; null for other types. */
    private static Object[] type(DwgObject o, DwgClassRegistry source) {
        int raw = o.rawTypeCode();
        String name = raw >= 500 ? source.find(raw).map(DwgClassDefinition::dxfRecordName).orElse(null) : null;
        for (Object[] type : TYPES) {
            if (raw == (Integer) type[2] || type[0].equals(name)) {
                return type;
            }
        }
        return null;
    }
}
