package io.dwg.sections.objects.readers;

import java.util.ArrayList;
import java.util.List;

import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.Point3D;
import io.dwg.entities.concrete.DwgGenericObject;

/**
 * The own data of a SPATIAL_FILTER (spec §20.4.94), the clip boundary of a block reference, kept in
 * the object's values: CLIPBOUNDARY (a list of points; two are the corners of a rectangle),
 * EXTRUSION, ORIGIN, DISPLAYBOUNDARY, FRONTCLIP and BACKCLIP (the distances, null when off), and
 * the matrices INVERSEBLOCKTRANSFORM and CLIPTRANSFORM.
 *
 * <p>The matrices are double[12], three rows of four with the translation at the end of each: the
 * samples have them so, not by columns as the specification says.
 */
public final class SpatialFilterFields {
    private SpatialFilterFields() {
    }

    public static void read(DwgGenericObject o, BitStreamReader r) {
        int n = r.readBitShort() & 0xFFFF;
        List<Point3D> boundary = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            double[] p = r.read2RawDouble();
            boundary.add(Point3D.of(p[0], p[1], 0.0));
        }
        o.setValue("CLIPBOUNDARY", boundary);
        Fields.read(o, r, "EXTRUSION 3BD", "ORIGIN 3BD", "DISPLAYBOUNDARY BS");
        o.setValue("FRONTCLIP", r.readBitShort() != 0 ? (Object) r.readBitDouble() : null);
        o.setValue("BACKCLIP", r.readBitShort() != 0 ? (Object) r.readBitDouble() : null);
        o.setValue("INVERSEBLOCKTRANSFORM", matrix(r));
        o.setValue("CLIPTRANSFORM", matrix(r));
    }

    private static double[] matrix(BitStreamReader r) {
        double[] m = new double[12];
        for (int i = 0; i < 12; i++) {
            m[i] = r.readBitDouble();
        }
        return m;
    }
}
