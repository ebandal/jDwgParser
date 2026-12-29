package io.dwg.sections.objects.readers;

import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.DwgHandleRef;
import io.dwg.core.type.Point3D;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.AbstractDwgEntity;

import java.util.ArrayList;
import java.util.List;

/**
 * The fields of IMAGE (spec §20.4.80), which WIPEOUT shares, kept in the entity's values:
 * <pre>
 *   CLASSVERSION BL, INSERTION, UVECTOR, VVECTOR 3BD, SIZE 2RD, DISPLAYPROPS BS, CLIPPING B,
 *   BRIGHTNESS, CONTRAST, FADE RC, R2010+ CLIPMODE B, CLIPBOUNDARYTYPE BS, then CLIPBOUNDARY:
 *   type 1 two corners 2RD, otherwise a BL count and that many 2RD
 *   handles: IMAGEDEF, IMAGEDEFREACTOR
 * </pre>
 */
public final class RasterImageFields {

    private static final int RECTANGLE = 1;

    private RasterImageFields() {
    }

    static void read(AbstractDwgEntity e, BitStreamReader r, DwgVersion v) {
        Fields.read(e, r, "CLASSVERSION BL", "INSERTION 3BD", "UVECTOR 3BD", "VVECTOR 3BD", "SIZE 2RD",
                "DISPLAYPROPS BS", "CLIPPING B", "BRIGHTNESS RC", "CONTRAST RC", "FADE RC");
        if (v.from(DwgVersion.R2010)) {
            Fields.read(e, r, "CLIPMODE B");
        }
        int type = r.readBitShort();
        e.setValue("CLIPBOUNDARYTYPE", type);
        int count = type == RECTANGLE ? 2 : r.readBitLong();
        List<Point3D> boundary = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            double[] p = r.read2RawDouble();
            boundary.add(Point3D.of(p[0], p[1], 0));
        }
        e.setValue("CLIPBOUNDARY", boundary);
    }

    /**
     * The own data of an IMAGEDEF (spec §20.4.81), kept in the object's values: CLASSVERSION,
     * SIZE in pixels, FILEPATH, ISLOADED, RESUNITS (0 none, 2 centimeters, 5 inches) and
     * PIXELSIZE in drawing units.
     */
    public static void readDefinition(io.dwg.entities.concrete.DwgGenericObject o, BitStreamReader r) {
        Fields.read(o, r, "CLASSVERSION BL", "SIZE 2RD", "FILEPATH TV", "ISLOADED B", "RESUNITS RC", "PIXELSIZE 2RD");
    }

    static void readHandles(AbstractDwgEntity e, BitStreamReader r) {
        e.setValue("IMAGEDEF", r.readRef(e.handle()));
        e.setValue("IMAGEDEFREACTOR", r.readRef(e.handle()));
    }

    /**
     * Counterpart of {@link #read}, from the entity's values (the typed members of IMAGE and
     * WIPEOUT are copies of them).
     */
    @SuppressWarnings("unchecked")
    static void write(AbstractDwgEntity e, BitWriter w, DwgVersion v) {
        Fields.write(e, w, v, "CLASSVERSION BL", "INSERTION 3BD", "UVECTOR 3BD", "VVECTOR 3BD", "SIZE 2RD",
                "DISPLAYPROPS BS", "CLIPPING B", "BRIGHTNESS RC", "CONTRAST RC", "FADE RC");
        if (v.from(DwgVersion.R2010)) {
            Fields.write(e, w, v, "CLIPMODE B");
        }
        Object type = e.value("CLIPBOUNDARYTYPE");
        int clipType = type instanceof Integer ? (Integer) type : RECTANGLE;
        Object b = e.value("CLIPBOUNDARY");
        List<Point3D> boundary = b instanceof List ? (List<Point3D>) b : new ArrayList<>();
        w.writeBitShort(clipType);
        if (clipType == RECTANGLE) {
            if (boundary.size() != 2) {
                throw new IllegalArgumentException("a rectangular clip boundary has 2 points, not " + boundary.size());
            }
        } else {
            w.writeBitLong(boundary.size());
        }
        for (Point3D q : boundary) {
            w.write2RawDouble(q.x(), q.y());
        }
    }

    /** Hard pointer to the definition, soft owner of the reactor, when nothing was recorded: not yet checked against a file. */
    static void writeHandles(AbstractDwgEntity e, BitWriter w) {
        w.writeHandleReference(5, Fields.handle(e, "IMAGEDEF"), e.handle());
        w.writeHandleReference(3, Fields.handle(e, "IMAGEDEFREACTOR"), e.handle());
    }

    static Point3D point(AbstractDwgEntity e, String name) {
        Object o = e.value(name);
        return o instanceof Point3D ? (Point3D) o : null;
    }

    static double[] vector(AbstractDwgEntity e, String name) {
        Point3D p = point(e, name);
        return p == null ? null : new double[] {p.x(), p.y(), p.z()};
    }
}
