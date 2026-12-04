package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.DwgHandleRef;
import io.dwg.core.type.Point3D;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgAttrib;
import io.dwg.entities.concrete.DwgText;
import io.dwg.sections.objects.EntityHeaderReader;
import io.dwg.sections.objects.ObjectReader;

/**
 * ATTRIB (type 2), spec §20.4.4: the TEXT fields of §20.4.3, then the attribute fields.
 */
public class AttribObjectReader implements ObjectReader {

    /** The attribute fields shared by ATTRIB and ATTDEF. */
    static final class AttributeFields {
        String tag;
        int flags;
        int fieldLength;
        io.dwg.entities.EmbeddedMText multiLine;
        boolean lockPosition;
    }

    @Override
    public int objectType() { return DwgObjectType.ATTRIB.typeCode(); }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        EntityHeaderReader.readEntityHeader(r, v);
        EntityHeaderReader.readCommonEntityData(r, v);

        DwgAttrib attrib = (DwgAttrib) target;
        DwgText text = attrib.textData();
        TextObjectReader.readTextData(text, r, v);
        if (text.insertionPoint() != null) {
            attrib.setLocation(Point3D.of(text.insertionPoint().x(), text.insertionPoint().y(), text.elevation()));
        }
        attrib.setText(text.value());
        attrib.setHeight(text.height());
        attrib.setAngle(text.rotationAngle());

        AttributeFields fields = readAttributeFields(r, v);
        attrib.setTag(fields.tag);
        attrib.setFlags(fields.flags);
        attrib.setFieldLength(fields.fieldLength);
        attrib.setMultiLine(fields.multiLine);
        attrib.setLockPosition(fields.lockPosition);
    }

    /**
     * The attribute fields of §20.4.4 that follow the TEXT fields:
     * <pre>
     *   R2010+  version (RC)
     *   R2018+  attribute type (RC): 1 single line, 2 multi-line ATTRIB, 4 multi-line ATTDEF;
     *           for multi-line ones the embedded MTEXT and the annotative data follow
     *           tag (TV), field length (BS), flags (RC)
     *   R2007+  lock position (B)
     * </pre>
     */
    static AttributeFields readAttributeFields(BitStreamReader r, DwgVersion v) throws Exception {
        if (v.from(DwgVersion.R2010)) {
            r.keep(r.getInput().readBits(8));            // version (kept: not in the model)
        }
        AttributeFields fields = new AttributeFields();
        if (v.from(DwgVersion.R2018)) {
            int type = (int) r.keep(r.getInput().readBits(8));
            if (type > 1) {
                fields.multiLine = readEmbeddedMText(r, v, type);
            }
        }
        fields.tag = r.readVariableText();
        fields.fieldLength = r.readBitShort();
        fields.flags = r.getInput().readBits(8);
        if (v.from(DwgVersion.R2007)) {
            fields.lockPosition = r.getInput().readBit();
        }
        return fields;
    }

    /**
     * The embedded MTEXT of a multi-line attribute (§20.4.4), kept as its bits around the text.
     * The record is not noted for the bits (they are written back as they are), only for the text.
     */
    static io.dwg.entities.EmbeddedMText readEmbeddedMText(BitStreamReader r, DwgVersion v, int type) throws Exception {
        io.dwg.core.io.EncodingRecord record = r.record();
        r.setRecord(null);
        long start = r.position();
        EntityHeaderReader.skipMTextBeforeText(r, v);
        long beforeEnd = r.position();
        r.setRecord(record);
        String text = r.readVariableText();
        r.setRecord(null);
        long afterStart = r.position();
        boolean annotative = EntityHeaderReader.skipMTextAfterText(r, v);
        long end = r.position();
        r.setRecord(record);
        byte[] before = bits(r, start, beforeEnd);
        byte[] after = bits(r, afterStart, end);
        r.seek(end);
        return new io.dwg.entities.EmbeddedMText(type, before, beforeEnd - start, text, after, end - afterStart, annotative, null);
    }

    /** The bits from {@code from} to {@code to}, most significant bit first. */
    private static byte[] bits(BitStreamReader r, long from, long to) {
        r.seek(from);
        int n = (int) (to - from);
        byte[] out = new byte[(n + 7) / 8];
        for (int i = 0; i < n; i++) {
            if (r.getInput().readBit()) {
                out[i >> 3] |= (byte) (0x80 >>> (i & 7));
            }
        }
        return out;
    }

    /** Counterpart of {@link #readEmbeddedMText}. */
    static void writeEmbeddedMText(io.dwg.entities.EmbeddedMText m, BitWriter w) {
        writeBits(m.before(), m.beforeBits(), w);
        w.writeVariableText(m.text());
        writeBits(m.after(), m.afterBits(), w);
    }

    private static void writeBits(byte[] bits, long count, BitWriter w) {
        for (long i = 0; i < count; i++) {
            w.writeBit((bits[(int) (i >> 3)] & (0x80 >>> (i & 7))) != 0);
        }
    }

    /**
     * The STYLE handle; for a multi-line attribute with annotative data, then the registered
     * application handle (§20.4.4 lists it with the annotative data; its place in the handles
     * after the style is not yet checked against a file).
     */
    @Override
    public void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        DwgAttrib attrib = (DwgAttrib) target;
        attrib.textData().setStyleHandle(r.readRef(target.handle()));
        if (attrib.multiLine() != null) {
            attrib.setMultiLine(readEmbeddedHandles(attrib.multiLine(), r, target.handle()));
        }
    }

    /**
     * The handle references after the style of a multi-line attribute, up to the end of the
     * handle stream: kept as read. In AutoCAD's R2018 drawing with a multi-line ATTDEF and ATTRIB
     * (dwg/autocad-made/multiline_2018.dwg) both have six: the embedded MTEXT's owner (4, 0),
     * layer, linetype, a fourth handle and style (5), and the registered application (5, 0), also
     * without annotative data. Which of them are there follows the embedded MTEXT's flags, which
     * the model does not read; the last one is taken as the registered application.
     */
    static io.dwg.entities.EmbeddedMText readEmbeddedHandles(io.dwg.entities.EmbeddedMText m, BitStreamReader r, long self) {
        java.util.List<Long> refs = new java.util.ArrayList<>();
        while (r.bitsLeft() >= 8) {
            long at = r.position();
            int code = r.getInput().readBits(4);
            r.seek(at);
            refs.add((long) code);
            refs.add(r.readHandleReference(self));
        }
        long[] handles = new long[refs.size()];
        for (int i = 0; i < handles.length; i++) {
            handles[i] = refs.get(i);
        }
        io.dwg.entities.EmbeddedMText out = m.withHandles(handles);
        return handles.length >= 2 ? out.withApplication(io.dwg.core.type.DwgHandleRef.of(handles[handles.length - 1])) : out;
    }

    @Override
    public boolean writes() { return getClass() == AttribObjectReader.class; }

    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) throws Exception {
        EntityHeaderReader.writeEntityStart(source, w, v, c);
        DwgAttrib attrib = (DwgAttrib) source;
        TextObjectReader.writeTextData(attrib.textData(), w, v);
        writeAttributeFields(attrib.tag(), attrib.fieldLength(), attrib.flags(), attrib.multiLine(),
                attrib.isLockPosition(), w, v);
    }

    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v) throws Exception {
        DwgAttrib attrib = (DwgAttrib) source;
        w.writeHandleReference(5, TextObjectReader.handle(attrib.textData().styleHandle()), source.handle());
        writeApplication(attrib.multiLine(), w, v, source.handle());
    }

    /**
     * The handle references after the style of a multi-line attribute (see {@link #readHandles}):
     * as read; for one not read from a file, the registered application handle when it has
     * annotative data (not yet checked against a file).
     */
    static void writeApplication(io.dwg.entities.EmbeddedMText m, BitWriter w, DwgVersion v, long self) {
        long[] handles = m == null ? null : m.handles();
        if (v.from(DwgVersion.R2018) && handles != null) {
            for (int i = 0; i + 1 < handles.length; i += 2) {
                int code = (int) handles[i];
                if (code >= 2 && code <= 5) {
                    w.writeHandleReference(code, handles[i + 1], self);
                } else {
                    w.writeOwnerReference(handles[i + 1], self);     // an offset from the attribute
                }
            }
            return;
        }
        if (v.from(DwgVersion.R2018) && m != null && m.annotative()) {
            w.writeHandleReference(5, TextObjectReader.handle(m.application()), self);
        }
    }

    /**
     * Counterpart of {@link #readAttributeFields}. The R2010+ version as read (without a record 0,
     * as the R2010+ samples have it); the R2007+ lock position from the model (before R2007,
     * which does not have it, a locked one is reported as lost). A multi-line
     * attribute is written with its embedded MTEXT as read into R2018+; before R2018, which has
     * only single-line attributes, as a single-line one (its text is that of the TEXT fields),
     * which is reported as lost (not yet checked against a file).
     */
    static void writeAttributeFields(String tag, int fieldLength, int flags, io.dwg.entities.EmbeddedMText multiLine,
            boolean lockPosition, BitWriter w, DwgVersion v) {
        if (v.from(DwgVersion.R2010)) {
            w.writeRawChar((int) w.kept(0));
        }
        if (v.from(DwgVersion.R2018)) {
            w.kept(1);
            w.writeRawChar(multiLine != null ? multiLine.attributeType() : 1);
            if (multiLine != null) {
                writeEmbeddedMText(multiLine, w);
            }
        } else if (multiLine != null) {
            w.lost("multi-line attribute (written as a single-line one)");
        }
        w.writeVariableText(tag);
        w.writeBitShort(fieldLength);
        w.writeRawChar(flags);
        if (v.from(DwgVersion.R2007)) {
            w.writeBit(lockPosition);
        } else if (lockPosition) {
            w.lost("attribute lock position");
        }
    }
}
