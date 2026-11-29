package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.Point3D;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgLeader;
import io.dwg.sections.objects.EntityHeaderReader;
import io.dwg.sections.objects.ObjectReader;

/**
 * LEADER (type 45), spec §20.4.47. The fields the model has no member for are kept in the
 * entity's values under these names:
 * <pre>
 *   UNKNOWN B, ANNOTTYPE BS, path type BS, point count BL, the points 3BD, ORIGIN 3BD,
 *   extrusion 3BD, XDIRECTION 3BD, OFFSETTOBLOCK 3BD, R14+ ENDPTPROJ 3BD, R13–R14 DIMGAP BD,
 *   before R2010 BOXHEIGHT BD, BOXWIDTH BD, HOOKLINEONXDIR B, arrowhead on B,
 *   R13–R14 ARROWHEADTYPE BS, DIMASZ BD, UNKNOWN2 B, UNKNOWN3 B, UNKNOWN4 BS, BYBLOCKCOLOR BS,
 *   UNKNOWN5 B, UNKNOWN6 B; R2000+ UNKNOWN4 BS, UNKNOWN5 B, UNKNOWN6 B
 *   handles: ASSOCIATED (the annotation), DIMSTYLE
 * </pre>
 */
public class LeaderObjectReader implements ObjectReader {

    @Override
    public int objectType() { return DwgObjectType.LEADER.typeCode(); }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        EntityHeaderReader.readEntityHeader(r, v);
        EntityHeaderReader.readCommonEntityData(r, v);

        DwgLeader leader = (DwgLeader) target;
        Fields.read(leader, r, "UNKNOWN B", "ANNOTTYPE BS");
        leader.setPathType(r.readBitShort());
        int numPoints = r.readBitLong();
        if (numPoints < 0 || numPoints > 1_000_000) {
            throw new IllegalStateException("bad LEADER point count " + numPoints);
        }
        for (int i = 0; i < numPoints; i++) {
            double[] pt = r.read3BitDouble();
            leader.addPoint(Point3D.of(pt[0], pt[1], pt[2]));
        }
        Fields.read(leader, r, "ORIGIN 3BD");
        leader.setExtrusion(r.read3BitDouble());
        Fields.read(leader, r, middle(v));
        leader.setArrowheadOn(r.getInput().readBit());
        leader.setArrow(leader.isArrowheadOn() ? 1 : 0);
        Fields.read(leader, r, end(v));
    }

    /** The fields between the extrusion and the arrowhead flag. */
    private static String[] middle(DwgVersion v) {
        List<String> f = new ArrayList<>(Arrays.asList("XDIRECTION 3BD", "OFFSETTOBLOCK 3BD"));
        if (v.from(DwgVersion.R14)) {
            f.add("ENDPTPROJ 3BD");
        }
        if (!v.from(DwgVersion.R2000)) {
            f.add("DIMGAP BD");
        }
        if (!v.from(DwgVersion.R2010)) {
            f.add("BOXHEIGHT BD");
            f.add("BOXWIDTH BD");
        }
        f.add("HOOKLINEONXDIR B");
        return f.toArray(new String[0]);
    }

    /** The fields after the arrowhead flag. */
    private static String[] end(DwgVersion v) {
        if (!v.from(DwgVersion.R2000)) {
            return new String[] {"ARROWHEADTYPE BS", "DIMASZ BD", "UNKNOWN2 B", "UNKNOWN3 B", "UNKNOWN4 BS",
                "BYBLOCKCOLOR BS", "UNKNOWN5 B", "UNKNOWN6 B"};
        }
        return new String[] {"UNKNOWN4 BS", "UNKNOWN5 B", "UNKNOWN6 B"};
    }

    @Override
    public void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        Fields.reading(r, v, target.handle()).handles((DwgLeader) target, 5, "ASSOCIATED", "DIMSTYLE");
    }

    @Override
    public boolean writes() { return getClass() == LeaderObjectReader.class; }

    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        EntityHeaderReader.writeEntityStart(source, w, v, c);
        DwgLeader leader = (DwgLeader) source;
        Fields.write(leader, w, v, "UNKNOWN B", "ANNOTTYPE BS");
        w.writeBitShort(leader.pathType());
        w.writeBitLong(leader.points().size());
        for (Point3D p : leader.points()) {
            w.write3BitDouble(p);
        }
        Fields.write(leader, w, v, "ORIGIN 3BD");
        double[] x = leader.extrusion();
        w.write3BitDouble(x[0], x[1], x[2]);
        Fields.write(leader, w, v, middle(v));
        w.writeBit(leader.isArrowheadOn());
        Fields.write(leader, w, v, end(v));
    }

    /** Hard pointers (spec §20.4.47) when nothing was recorded. */
    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v) {
        Fields.writing(w, v, source.handle()).handles((DwgLeader) source, 5, "ASSOCIATED", "DIMSTYLE");
    }
}
