package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.DwgHandleRef;
import io.dwg.core.type.Point3D;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgMText;
import io.dwg.sections.objects.EntityHeaderReader;
import io.dwg.sections.objects.ObjectReader;

/**
 * MTEXT (type 44), spec §20.4.46.
 * <pre>
 *   insertion point 3BD, extrusion 3BD, x-axis direction 3BD, rectangle width BD,
 *   R2007+ rectangle height BD, text height BD, attachment BS, drawing direction BS,
 *   extents height BD, extents width BD, text TV,
 *   R2000+ line spacing style BS, line spacing factor BD, unknown B
 *   R2004+ background flags BL; with flag 1 (R2018+ also 0x10): background scale BD,
 *          background color CMC, background transparency BL
 *   R2018+ not annotative B; if not annotative: version BS, default flag B, attachment BL,
 *          x-axis direction 3BD, insertion point 3BD, rectangle width BD, rectangle height BD,
 *          extents width BD, extents height BD, column type BS; with columns: column count BL,
 *          column width BD, gutter BD, auto height B, flow reversed B, and for dynamic columns
 *          without auto height one height BD per column
 *   handles: STYLE, R2018+ not annotative: the registered application
 * </pre>
 * The specification gives the background scale as BL; it is a BD. Read as BL, each of the 81
 * MTEXTs of the samples that have a background ends 24 bits before its data does; read as BD,
 * all end exactly.
 */
public class MTextObjectReader implements ObjectReader {

    private static final int BACKGROUND_FILL = 0x01;
    private static final int TEXT_FRAME = 0x10;
    private static final int DYNAMIC_COLUMNS = 2;

    @Override
    public int objectType() { return DwgObjectType.MTEXT.typeCode(); }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        EntityHeaderReader.readEntityHeader(r, v);
        EntityHeaderReader.readCommonEntityData(r, v);
        DwgMText mtext = (DwgMText) target;

        mtext.setLocation(point(r.read3BitDouble()));
        mtext.setExtrusion(r.read3BitDouble());
        double[] xAxis = r.read3BitDouble();
        mtext.setXAxisDirection(point(xAxis));
        mtext.setAngle(Math.atan2(xAxis[1], xAxis[0]));

        mtext.setWidth(r.readBitDouble());
        if (v.from(DwgVersion.R2007)) {
            mtext.setRectangleHeight(r.readBitDouble());
        }
        mtext.setHeight(r.readBitDouble());
        mtext.setAttachmentPoint(r.readBitShort());
        mtext.setDrawingDirection(r.readBitShort());
        mtext.setExtentsHeight(r.readBitDouble());
        mtext.setExtentsWidth(r.readBitDouble());
        mtext.setText(r.readVariableText());

        if (v.from(DwgVersion.R2000)) {
            mtext.setLineSpacingStyle(r.readBitShort());
            mtext.setLineSpacingFactor(r.readBitDouble());
            r.keep(r.getInput().readBit() ? 1 : 0);      // unknown bit
        }
        if (v.from(DwgVersion.R2004)) {
            int flags = r.readBitLong();
            mtext.setBackgroundFlags(flags);
            boolean background = (flags & BACKGROUND_FILL) != 0
                    || (v.from(DwgVersion.R2018) && (flags & TEXT_FRAME) != 0);
            if (background) {
                mtext.setBackgroundScale(r.readBitDouble());
                mtext.setBackgroundColor(Colors.of(r.readCmColor()));
                mtext.setBackgroundTransparency(r.readBitLong());
            }
        }
        if (v.from(DwgVersion.R2018)) {
            boolean notAnnotative = r.getInput().readBit();
            mtext.setNotAnnotative(notAnnotative);
            if (notAnnotative) {
                readRedundantFields(mtext, r);
            }
        }
    }

    private static void readRedundantFields(DwgMText mtext, BitStreamReader r) {
        r.keep(r.readBitShort());                        // version (kept: not in the model)
        r.keep(r.getInput().readBit() ? 1 : 0);          // default flag (kept)
        r.readBitLong();                                 // attachment point
        r.read3BitDouble();                              // x-axis direction
        r.read3BitDouble();                              // insertion point
        r.readBitDouble();                               // rectangle width
        r.readBitDouble();                               // rectangle height
        r.readBitDouble();                               // extents width
        r.readBitDouble();                               // extents height
        int columnType = r.readBitShort();
        mtext.setColumnType(columnType);
        if (columnType != 0) {
            int count = r.readBitLong();
            mtext.setColumnCount(count);
            mtext.setColumnWidth(r.readBitDouble());
            mtext.setColumnGutter(r.readBitDouble());
            boolean autoHeight = r.getInput().readBit();
            mtext.setColumnAutoHeight(autoHeight);
            mtext.setColumnFlowReversed(r.getInput().readBit());
            if (!autoHeight && columnType == DYNAMIC_COLUMNS) {
                for (int i = 0; i < count; i++) {
                    mtext.addColumnHeight(r.readBitDouble());
                }
            }
        }
    }

    @Override
    public void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        DwgMText mtext = (DwgMText) target;
        mtext.setStyleHandle(r.readRef(target.handle()));
        if (v.from(DwgVersion.R2018) && mtext.isNotAnnotative()) {
            mtext.setApplicationHandle(r.readRef(target.handle()));     // registered application
        }
    }

    private static Point3D point(double[] p) {
        return Point3D.of(p[0], p[1], p[2]);
    }

    @Override
    public boolean writes() { return getClass() == MTextObjectReader.class; }

    /**
     * R2018+, not annotative: the copy of the fields is written from the main ones (attachment,
     * x axis, insertion point, rectangle and extents sizes), the version and default flag as read
     * (2 and false without a record: not yet checked against a file).
     */
    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        EntityHeaderReader.writeEntityStart(source, w, v, c);
        DwgMText mtext = (DwgMText) source;
        w.write3BitDouble(mtext.location());
        double[] x = mtext.extrusion();
        w.write3BitDouble(x[0], x[1], x[2]);
        Point3D axis = mtext.xAxisDirection() != null ? mtext.xAxisDirection()
                : Point3D.of(Math.cos(mtext.angle()), Math.sin(mtext.angle()), 0);
        w.write3BitDouble(axis);
        w.writeBitDouble(mtext.width());
        if (v.from(DwgVersion.R2007)) {
            w.writeBitDouble(mtext.rectangleHeight());
        }
        w.writeBitDouble(mtext.height());
        w.writeBitShort(mtext.attachmentPoint());
        w.writeBitShort(mtext.drawingDirection());
        w.writeBitDouble(mtext.extentsHeight());
        w.writeBitDouble(mtext.extentsWidth());
        w.writeVariableText(mtext.text() == null ? "" : mtext.text());
        if (v.from(DwgVersion.R2000)) {
            w.writeBitShort(mtext.lineSpacingStyle());
            w.writeBitDouble(mtext.lineSpacingFactor());
            w.writeBit(w.kept(0) != 0);
        }
        if (v.from(DwgVersion.R2004)) {
            int flags = mtext.backgroundFlags();
            w.writeBitLong(flags);
            boolean background = (flags & BACKGROUND_FILL) != 0
                    || (v.from(DwgVersion.R2018) && (flags & TEXT_FRAME) != 0);
            if (background) {
                w.writeBitDouble(mtext.backgroundScale());
                Colors.write(mtext.backgroundColor(), w, v);
                w.writeBitLong(mtext.backgroundTransparency());
            }
        }
        if (v.from(DwgVersion.R2018)) {
            w.writeBit(mtext.isNotAnnotative());
            if (mtext.isNotAnnotative()) {
                // without a record version 4 and default flag 1, as all 38 such MTEXTs of the R2018 samples
                w.writeBitShort((int) w.peekKept(1, 4));
                w.kept(0);
                w.writeBit(w.kept(1) == 1);
                w.writeBitLong(mtext.attachmentPoint());
                w.write3BitDouble(axis);
                w.write3BitDouble(mtext.location());
                w.writeBitDouble(mtext.width());
                w.writeBitDouble(mtext.rectangleHeight());
                w.writeBitDouble(mtext.extentsWidth());
                w.writeBitDouble(mtext.extentsHeight());
                int columnType = mtext.columnType();
                w.writeBitShort(columnType);
                if (columnType != 0) {
                    w.writeBitLong(mtext.columnCount());
                    w.writeBitDouble(mtext.columnWidth());
                    w.writeBitDouble(mtext.columnGutter());
                    w.writeBit(mtext.isColumnAutoHeight());
                    w.writeBit(mtext.isColumnFlowReversed());
                    if (!mtext.isColumnAutoHeight() && columnType == DYNAMIC_COLUMNS) {
                        for (double h : mtext.columnHeights()) {
                            w.writeBitDouble(h);
                        }
                    }
                }
            }
        }
    }

    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v) {
        DwgMText mtext = (DwgMText) source;
        w.writeHandleReference(5, TextObjectReader.handle(mtext.styleHandle()), source.handle());
        if (v.from(DwgVersion.R2018) && mtext.isNotAnnotative()) {
            w.writeHandleReference(5, TextObjectReader.handle(mtext.applicationHandle()), source.handle());
        }
    }
}
