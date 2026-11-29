package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.DwgHandleRef;
import io.dwg.core.type.Point3D;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgShape;
import io.dwg.sections.objects.EntityHeaderReader;
import io.dwg.sections.objects.ObjectReader;

/**
 * SHAPE (type 33), spec §20.4.37: insertion point 3BD, scale BD, rotation BD, width factor BD,
 * oblique BD, thickness BD, shape number BS, extrusion 3BD; handle: the STYLE (shape file).
 * The width factor, oblique, thickness and shape number are in the entity's values (WIDTH,
 * OBLIQUE, THICKNESS, SHAPENO); the style handle is STYLE.
 */
public class ShapeObjectReader implements ObjectReader {

    @Override
    public int objectType() { return DwgObjectType.SHAPE.typeCode(); }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        EntityHeaderReader.readEntityHeader(r, v);
        EntityHeaderReader.readCommonEntityData(r, v);
        DwgShape shape = (DwgShape) target;
        double[] p = r.read3BitDouble();
        shape.setInsertionPoint(Point3D.of(p[0], p[1], p[2]));
        shape.setScale(r.readBitDouble());
        shape.setAngle(r.readBitDouble());
        Fields.read(shape, r, "WIDTH BD", "OBLIQUE BD", "THICKNESS BD", "SHAPENO BS");
        shape.setExtrusion(r.read3BitDouble());
    }

    @Override
    public void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        ((DwgShape) target).setValue("STYLE", r.readRef(target.handle()));
    }

    @Override
    public boolean writes() { return getClass() == ShapeObjectReader.class; }

    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        EntityHeaderReader.writeEntityStart(source, w, v, c);
        DwgShape shape = (DwgShape) source;
        w.write3BitDouble(shape.insertionPoint() == null ? Point3D.of(0, 0, 0) : shape.insertionPoint());
        w.writeBitDouble(shape.scale());
        w.writeBitDouble(shape.angle());
        Fields.write(shape, w, v, "WIDTH BD", "OBLIQUE BD", "THICKNESS BD", "SHAPENO BS");
        double[] x = shape.extrusion();
        w.write3BitDouble(x[0], x[1], x[2]);
    }

    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v) {
        w.writeHandleReference(5, Fields.handle((DwgShape) source, "STYLE"), source.handle());
    }
}
