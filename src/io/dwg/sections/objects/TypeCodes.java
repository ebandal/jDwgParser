package io.dwg.sections.objects;

import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.sections.classes.DwgClassDefinition;
import io.dwg.sections.classes.DwgClassRegistry;

/**
 * The type code an object is written with in a version. The specification lists LAYOUT (0x52)
 * and ACDBPLACEHOLDER (0x50) among the fixed types and also among the types of varying numbers
 * (§20.2.1); AutoCAD's files have them by their class number up to R2000 and by the fixed code
 * from R2004 (the samples settled it: all 71 LAYOUT and 22 PLACEHOLDER objects of the R2000
 * samples, all of R2004 to R2018), while their classes are in the classes section of both.
 */
public final class TypeCodes {

    private static final int PLACEHOLDER = 0x50;
    private static final int LAYOUT = 0x52;

    private TypeCodes() {
    }

    /** The type code of {@code o} in {@code v}: the one it was read with but for the two types above. */
    public static int forVersion(DwgObject o, DwgVersion v, DwgClassRegistry classes) {
        int raw = o.rawTypeCode();
        if (v.from(DwgVersion.R2004)) {
            DwgClassDefinition c = raw >= 500 ? classes.find(raw).orElse(null) : null;
            int fixed = c == null ? -1 : fixed(c.dxfRecordName());
            return fixed >= 0 ? fixed : raw;
        }
        return classNumber(o, classes);
    }

    /** The number of the class of {@code o} (for the fixed codes above, of the class of that name), else its type code. */
    public static int classNumber(DwgObject o, DwgClassRegistry classes) {
        int raw = o.rawTypeCode();
        String name = raw == LAYOUT ? "LAYOUT" : raw == PLACEHOLDER ? "ACDBPLACEHOLDER" : null;
        return name == null ? raw : classes.findByDxfName(name).map(DwgClassDefinition::classNumber).orElse(raw);
    }

    private static int fixed(String dxfName) {
        return "LAYOUT".equals(dxfName) ? LAYOUT : "ACDBPLACEHOLDER".equals(dxfName) ? PLACEHOLDER : -1;
    }
}
