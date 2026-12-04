package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.Point3D;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgSpline;
import io.dwg.sections.objects.EntityHeaderReader;
import io.dwg.sections.objects.ObjectReader;

/**
 * SPLINE (type 36), spec §20.4.40.
 * <pre>
 *   scenario BL: 1 control points and knots, 2 fit points
 *   R2013+   spline flags 1 BL, knot parameter BL: the scenario becomes 2 when the spline is
 *            defined by fit points (flag 1) and 1 when the knot parameter is Custom (15)
 *   degree BL
 *   scenario 1: rational B, closed B, periodic B, knot tolerance BD, control tolerance BD,
 *               number of knots BL, number of control points BL, weights present B,
 *               knots BD each, control points 3BD each (followed by a weight BD if present)
 *   scenario 2: fit tolerance BD, start tangent 3BD, end tangent 3BD, number of fit points BL,
 *               fit points 3BD each
 * </pre>
 */
public class SplineObjectReader implements ObjectReader {

    private static final int METHOD_FIT_POINTS = 1;
    private static final int KNOT_PARAMETER_CUSTOM = 15;
    /** R2013+ spline flags (§20.4.40): closed, the knot parameter is used. */
    private static final int CLOSED = 4;
    private static final int USE_KNOT_PARAMETER = 8;

    @Override
    public int objectType() { return DwgObjectType.SPLINE.typeCode(); }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        EntityHeaderReader.readEntityHeader(r, v);
        EntityHeaderReader.readCommonEntityData(r, v);
        DwgSpline spline = (DwgSpline) target;

        spline.setScenario(r.readBitLong());
        if (v.from(DwgVersion.R2013)) {
            spline.setFlags(r.readBitLong());
            spline.setKnotParameter(r.readBitLong());
        }
        spline.setDegree(r.readBitLong());

        if ((scenario(spline, v) & 1) != 0) {
            readControlPoints(spline, r);
        } else {
            readFitPoints(spline, r);
        }
    }

    private static void readControlPoints(DwgSpline spline, BitStreamReader r) {
        spline.setRational(r.getInput().readBit());
        spline.setClosed(r.getInput().readBit());
        spline.setPeriodic(r.getInput().readBit());
        spline.setKnotTolerance(r.readBitDouble());
        spline.setControlTolerance(r.readBitDouble());
        int knotCount = r.readBitLong();
        int controlPointCount = r.readBitLong();
        boolean weighted = r.getInput().readBit();
        for (int i = 0; i < knotCount; i++) {
            spline.knots().add(r.readBitDouble());
        }
        for (int i = 0; i < controlPointCount; i++) {
            spline.addControlPoint(point(r.read3BitDouble()));
            if (weighted) {
                spline.weights().add(r.readBitDouble());
            }
        }
    }

    private static void readFitPoints(DwgSpline spline, BitStreamReader r) {
        spline.setFitTolerance(r.readBitDouble());
        spline.setStartTangent(r.read3BitDouble());
        spline.setEndTangent(r.read3BitDouble());
        int fitPointCount = r.readBitLong();
        for (int i = 0; i < fitPointCount; i++) {
            spline.addFitPoint(point(r.read3BitDouble()));
        }
    }

    private static Point3D point(double[] p) {
        return Point3D.of(p[0], p[1], p[2]);
    }

    /** Which data follows: the stored scenario, decided from R2013 by the flags and the knot parameter. */
    private static int scenario(DwgSpline spline, DwgVersion v) {
        int scenario = spline.scenario();
        if (v.from(DwgVersion.R2013)) {
            if ((spline.flags() & METHOD_FIT_POINTS) != 0) scenario = 2;
            if (spline.knotParameter() == KNOT_PARAMETER_CUSTOM) scenario = 1;
        }
        return scenario;
    }

    @Override
    public boolean writes() { return getClass() == SplineObjectReader.class; }

    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        EntityHeaderReader.writeEntityStart(source, w, v, c);
        DwgSpline spline = (DwgSpline) source;
        // the data the spline has: decided as R2013+ decide it, which keeps the stored scenario of
        // a spline of an earlier version (its flags and knot parameter are 0); before R2013 that
        // scenario is the one stored (a fit point spline of R2013+ lost its fit points when the
        // stored 1 was taken: 2013 and 2018 Spline.dwg saved as R2000)
        int scenario = scenario(spline, DwgVersion.R2013);
        boolean older = spline.flags() == 0 && spline.knotParameter() == 0;    // no R2013+ values
        if (v.from(DwgVersion.R2013) && older) {
            // R2013+ from an earlier spline, as AutoCAD's copies of the samples have them (all 581
            // splines of the R2013+ samples): scenario 1; a fit point spline flags 9 (fit points,
            // knot parameter used) and the knot parameter chord (0), a control point spline flags 0
            // and the knot parameter custom (15). Closed adds the flag 4 (§20.4.40; not yet checked
            // against a file: no closed spline in the samples)
            int closed = spline.isClosed() ? CLOSED : 0;
            w.writeBitLong(1);
            w.writeBitLong(scenario == 2 ? METHOD_FIT_POINTS | USE_KNOT_PARAMETER | closed : closed);
            w.writeBitLong(scenario == 2 ? 0 : KNOT_PARAMETER_CUSTOM);
        } else if (v.from(DwgVersion.R2013)) {
            w.writeBitLong(spline.scenario());
            w.writeBitLong(spline.flags());
            w.writeBitLong(spline.knotParameter());
        } else {
            w.writeBitLong(scenario);
        }
        w.writeBitLong(spline.degree());
        if ((scenario & 1) != 0) {
            w.writeBit(spline.isRational());
            w.writeBit(spline.isClosed());
            w.writeBit(spline.isPeriodic());
            w.writeBitDouble(spline.knotTolerance());
            w.writeBitDouble(spline.controlTolerance());
            w.writeBitLong(spline.knots().size());
            w.writeBitLong(spline.controlPoints().size());
            boolean weighted = !spline.weights().isEmpty();
            w.writeBit(weighted);
            for (double k : spline.knots()) {
                w.writeBitDouble(k);
            }
            for (int i = 0; i < spline.controlPoints().size(); i++) {
                w.write3BitDouble(spline.controlPoints().get(i));
                if (weighted) {
                    w.writeBitDouble(spline.weights().get(i));
                }
            }
        } else {
            w.writeBitDouble(spline.fitTolerance());
            double[] s = spline.startTangent();
            double[] e = spline.endTangent();
            w.write3BitDouble(s[0], s[1], s[2]);
            w.write3BitDouble(e[0], e[1], e[2]);
            w.writeBitLong(spline.fitPoints().size());
            for (Point3D p : spline.fitPoints()) {
                w.write3BitDouble(p);
            }
        }
    }
}
