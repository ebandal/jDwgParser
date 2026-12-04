package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.Point3D;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgAttdef;
import io.dwg.entities.concrete.DwgText;
import io.dwg.sections.objects.EntityHeaderReader;
import io.dwg.sections.objects.ObjectReader;

/**
 * ATTDEF (type 3), spec §20.4.5: the ATTRIB data of §20.4.4 (TEXT fields and attribute fields),
 * then for R2010+ a version (RC), then the prompt (TV).
 */
public class AttdefObjectReader implements ObjectReader {

    @Override
    public int objectType() { return DwgObjectType.ATTDEF.typeCode(); }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        EntityHeaderReader.readEntityHeader(r, v);
        EntityHeaderReader.readCommonEntityData(r, v);

        DwgAttdef attdef = (DwgAttdef) target;
        DwgText text = new DwgText();
        TextObjectReader.readTextData(text, r, v);
        attdef.setInsertionPoint(Point3D.of(text.insertionPoint().x(), text.insertionPoint().y(), 0.0));
        attdef.setDefaultValue(text.value());

        AttribObjectReader.AttributeFields fields = AttribObjectReader.readAttributeFields(r, v);
        attdef.setTag(fields.tag);
        attdef.setFlags(fields.flags);
        attdef.setFieldLength(fields.fieldLength);
        attdef.setMultiLine(fields.multiLine);
        attdef.setLockPosition(fields.lockPosition);
        attdef.setTextData(text);
        if (v.from(DwgVersion.R2010)) {
            r.keep(r.getInput().readBits(8));            // ATTDEF version (kept: not in the model)
        }
        attdef.setPrompt(r.readVariableText());
    }

    /** The STYLE handle, as for ATTRIB. */
    @Override
    public void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        DwgAttdef attdef = (DwgAttdef) target;
        attdef.setStyleHandle(new io.dwg.core.type.DwgHandleRef(r.readHandleReference(target.handle())));
        if (attdef.multiLine() != null && attdef.multiLine().annotative()) {
            attdef.setMultiLine(attdef.multiLine().withApplication(r.readRef(target.handle())));
        }
    }

    @Override
    public boolean writes() { return getClass() == AttdefObjectReader.class; }

    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) throws Exception {
        EntityHeaderReader.writeEntityStart(source, w, v, c);
        DwgAttdef attdef = (DwgAttdef) source;
        TextObjectReader.writeTextData(attdef.textData(), w, v);
        AttribObjectReader.writeAttributeFields(attdef.tag(), attdef.fieldLength(), attdef.flags(), attdef.multiLine(),
                attdef.isLockPosition(), w, v);
        if (v.from(DwgVersion.R2010)) {
            w.writeRawChar((int) w.kept(0));             // ATTDEF version as read (0 without a record: not yet checked)
        }
        w.writeVariableText(attdef.prompt());
    }

    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v) throws Exception {
        w.writeHandleReference(5, TextObjectReader.handle(((DwgAttdef) source).styleHandle()), source.handle());
        AttribObjectReader.writeApplication(((DwgAttdef) source).multiLine(), w, v, source.handle());
    }
}
