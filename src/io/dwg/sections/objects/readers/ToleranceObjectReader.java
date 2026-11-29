package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.DwgHandleRef;
import io.dwg.core.type.Point3D;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgTolerance;
import io.dwg.sections.objects.EntityHeaderReader;
import io.dwg.sections.objects.ObjectReader;

/**
 * TOLERANCE (type 46), spec §20.4.49: R13–R14 unknown BS, height BD, dimgap BD (in the values
 * HEIGHT, DIMGAP); insertion point 3BD, x direction 3BD, extrusion 3BD, text TV; handle: DIMSTYLE
 * (in the values). The specification gives the text as BS; it is a TV. The R13–R14 "unknown
 * short" is a BS (read as a raw short, the R13 and R14 samples fail; as a BS they end exactly).
 */
public class ToleranceObjectReader implements ObjectReader {
    @Override
    public int objectType() { return DwgObjectType.TOLERANCE.typeCode(); }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        EntityHeaderReader.readEntityHeader(r, v);
        EntityHeaderReader.readCommonEntityData(r, v);
        DwgTolerance tolerance = (DwgTolerance) target;
        if (!v.from(DwgVersion.R2000)) {
            r.keep(r.readBitShort());              // unknown
            Fields.read(tolerance, r, "HEIGHT BD", "DIMGAP BD");
        }
        double[] p = r.read3BitDouble();
        tolerance.setInsertionPoint(Point3D.of(p[0], p[1], p[2]));
        tolerance.setDirection(r.read3BitDouble());
        Fields.read(tolerance, r, "EXTRUSION 3BD");
        tolerance.setToleranceText(r.readVariableText());
    }

    @Override
    public void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        ((DwgTolerance) target).setValue("DIMSTYLE", r.readRef(target.handle()));
    }

    @Override
    public boolean writes() { return getClass() == ToleranceObjectReader.class; }

    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        EntityHeaderReader.writeEntityStart(source, w, v, c);
        DwgTolerance tolerance = (DwgTolerance) source;
        if (!v.from(DwgVersion.R2000)) {
            w.writeKeptBitShort(0);
            Fields.write(tolerance, w, v, "HEIGHT BD", "DIMGAP BD");
        }
        w.write3BitDouble(tolerance.insertionPoint() == null ? Point3D.of(0, 0, 0) : tolerance.insertionPoint());
        double[] d = tolerance.direction();
        w.write3BitDouble(d[0], d[1], d[2]);
        Fields.write(tolerance, w, v, "EXTRUSION 3BD");
        w.writeVariableText(tolerance.toleranceText() == null ? "" : tolerance.toleranceText());
    }

    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v) {
        w.writeHandleReference(5, Fields.handle((DwgTolerance) source, "DIMSTYLE"), source.handle());
    }
}
