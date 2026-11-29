package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.DwgHandleRef;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgStyle;
import io.dwg.sections.objects.EntityHeaderReader;
import io.dwg.sections.objects.ObjectReader;

/**
 * STYLE (type 53, SHAPEFILE in spec §20.4.56).
 * <pre>
 *   name TV, table record flags, vertical B, shape file B, fixed height BD, width factor BD,
 *   oblique angle BD, generation RC, last height BD, font name TV, big font name TV
 *   handles: (control, reactors, xdictionary,) xref block
 * </pre>
 */
public class StyleObjectReader implements ObjectReader {

    @Override
    public int objectType() { return DwgObjectType.STYLE.typeCode(); }

    @Override
    public boolean readsOwnHeader() { return false; }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        DwgStyle style = (DwgStyle) target;
        EntityHeaderReader.readTableRecordName(r, v, style);
        style.setVertical(r.getInput().readBit());
        style.setShapeFile(r.getInput().readBit());
        style.setFixedHeight(r.readBitDouble());
        style.setWidth(r.readBitDouble());
        style.setOblique(r.readBitDouble());
        style.setGeneration(r.readRawChar());
        style.setLastHeight(r.readBitDouble());
        style.setFontFilename(r.readVariableText());
        style.setBigFontFilename(r.readVariableText());
    }

    @Override
    public void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        ((DwgStyle) target).setXrefBlockHandle(r.readRef(target.handle()));
    }

    @Override
    public boolean writes() { return getClass() == StyleObjectReader.class; }

    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        DwgStyle style = (DwgStyle) source;
        EntityHeaderReader.writeTableRecordName(w, v, style);
        w.writeBit(style.isVertical());
        w.writeBit(style.isShapeFile());
        w.writeBitDouble(style.fixedHeight());
        w.writeBitDouble(style.width());
        w.writeBitDouble(style.oblique());
        w.writeRawChar(style.generation());
        w.writeBitDouble(style.lastHeight());
        w.writeVariableText(style.fontFilename() == null ? "" : style.fontFilename());
        w.writeVariableText(style.bigFontFilename() == null ? "" : style.bigFontFilename());
    }

    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v) {
        w.writeHandleReference(5, TextObjectReader.handle(((DwgStyle) source).xrefBlockHandle()), source.handle());
    }
}
