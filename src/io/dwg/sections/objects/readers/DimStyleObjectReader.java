package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.CmColor;
import io.dwg.core.type.DwgHandleRef;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgDimStyle;
import io.dwg.sections.objects.EntityHeaderReader;
import io.dwg.sections.objects.ObjectReader;

/**
 * DIMSTYLE (type 69), spec §20.4.68: the name and table record flags, then the dimension
 * variables in the order and with the types of the specification's table (one list for R13–R14,
 * another for R2000+, with fields added in R2007 and R2010), then an unknown B.
 * One difference from the table, found with the samples: from R2004 the colors DIMCLRD, DIMCLRE
 * and DIMCLRT are CMC, not BS. Read as BS, none of the 437 R2004+ DIMSTYLEs of the samples ends
 * where its data ends; read as CMC, all do (except in one file whose objects are misread
 * throughout) and their values agree with the R2000 copies of the same drawings.
 * Handles: (control, reactors, xdictionary,) xref block, DIMTXSTY; R2000+ DIMLDRBLK, DIMBLK,
 * DIMBLK1, DIMBLK2; R2007+ DIMLTYPE, DIMLTEX1, DIMLTEX2.
 */
public class DimStyleObjectReader implements ObjectReader {

    /** Field types of the specification's table. */
    /** CI: a color index stored as BS, returned as a color like the CMC of later files. */
    private enum Type { B, RC, BS, BD, T, CMC, CI }

    /** A variable, read from files of {@code from} on and before {@code until} (null: no end). */
    private static final class Field {
        private final String name;
        private final Type type;
        private final DwgVersion from;
        private final DwgVersion until;

        Field(String name, Type type, DwgVersion from, DwgVersion until) {
            this.name = name;
            this.type = type;
            this.from = from;
            this.until = until;
        }

        public String name() {
            return name;
        }

        public Type type() {
            return type;
        }

        public DwgVersion from() {
            return from;
        }

        public DwgVersion until() {
            return until;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Field)) return false;
            Field other = (Field) o;
            return java.util.Objects.equals(name, other.name)
                    && java.util.Objects.equals(type, other.type)
                    && java.util.Objects.equals(from, other.from)
                    && java.util.Objects.equals(until, other.until);
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(name, type, from, until);
        }

        @Override
        public String toString() {
            return "Field[" + "name=" + name + ", " + "type=" + type + ", " + "from=" + from + ", " + "until=" + until + "]";
        }

        boolean in(DwgVersion v) {
            return v.from(from) && (until == null || !v.from(until));
        }
    }

    private static final Field[] R13_R14 = fields(DwgVersion.R13,
            "DIMTOL B", "DIMLIM B", "DIMTIH B", "DIMTOH B", "DIMSE1 B", "DIMSE2 B", "DIMALT B",
            "DIMTOFL B", "DIMSAH B", "DIMTIX B", "DIMSOXD B", "DIMALTD RC", "DIMZIN RC", "DIMSD1 B",
            "DIMSD2 B", "DIMTOLJ RC", "DIMJUST RC", "DIMFIT RC", "DIMUPT B", "DIMTZIN RC",
            "DIMALTZ RC", "DIMALTTZ RC", "DIMTAD RC", "DIMUNIT BS", "DIMAUNIT BS", "DIMDEC BS",
            "DIMTDEC BS", "DIMALTU BS", "DIMALTTD BS", "DIMSCALE BD", "DIMASZ BD", "DIMEXO BD",
            "DIMDLI BD", "DIMEXE BD", "DIMRND BD", "DIMDLE BD", "DIMTP BD", "DIMTM BD", "DIMTXT BD",
            "DIMCEN BD", "DIMTSZ BD", "DIMALTF BD", "DIMLFAC BD", "DIMTVP BD", "DIMTFAC BD",
            "DIMGAP BD", "DIMPOST T", "DIMAPOST T", "DIMBLK T", "DIMBLK1 T", "DIMBLK2 T",
            "DIMCLRD CI", "DIMCLRE CI", "DIMCLRT CI");

    private static final Field[] R2000_ON = concat(
            fields(DwgVersion.R2000,
                    "DIMPOST T", "DIMAPOST T", "DIMSCALE BD", "DIMASZ BD", "DIMEXO BD", "DIMDLI BD",
                    "DIMEXE BD", "DIMRND BD", "DIMDLE BD", "DIMTP BD", "DIMTM BD"),
            fields(DwgVersion.R2007, "DIMFXL BD", "DIMJOGANG BD", "DIMTFILL BS", "DIMTFILLCLR CMC"),
            fields(DwgVersion.R2000,
                    "DIMTOL B", "DIMLIM B", "DIMTIH B", "DIMTOH B", "DIMSE1 B", "DIMSE2 B",
                    "DIMTAD BS", "DIMZIN BS", "DIMAZIN BS"),
            fields(DwgVersion.R2007, "DIMARCSYM BS"),
            fields(DwgVersion.R2000,
                    "DIMTXT BD", "DIMCEN BD", "DIMTSZ BD", "DIMALTF BD", "DIMLFAC BD", "DIMTVP BD",
                    "DIMTFAC BD", "DIMGAP BD", "DIMALTRND BD", "DIMALT B", "DIMALTD BS", "DIMTOFL B",
                    "DIMSAH B", "DIMTIX B", "DIMSOXD B"),
            range(DwgVersion.R2000, DwgVersion.R2004, "DIMCLRD CI", "DIMCLRE CI", "DIMCLRT CI"),
            fields(DwgVersion.R2004, "DIMCLRD CMC", "DIMCLRE CMC", "DIMCLRT CMC"),
            fields(DwgVersion.R2000,
                    "DIMADEC BS", "DIMDEC BS", "DIMTDEC BS", "DIMALTU BS", "DIMALTTD BS",
                    "DIMAUNIT BS", "DIMFRAC BS", "DIMLUNIT BS", "DIMDSEP BS", "DIMTMOVE BS",
                    "DIMJUST BS", "DIMSD1 B", "DIMSD2 B", "DIMTOLJ BS", "DIMTZIN BS", "DIMALTZ BS",
                    "DIMALTTZ BS", "DIMUPT B", "DIMFIT BS"),
            fields(DwgVersion.R2007, "DIMFXLON B"),
            fields(DwgVersion.R2010, "DIMTXTDIRECTION B", "DIMALTMZF BD", "DIMALTMZS T", "DIMMZF BD",
                    "DIMMZS T"),
            fields(DwgVersion.R2000, "DIMLWD BS", "DIMLWE BS"));

    @Override
    public int objectType() { return DwgObjectType.DIMSTYLE.typeCode(); }

    @Override
    public boolean readsOwnHeader() { return false; }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        DwgDimStyle style = (DwgDimStyle) target;
        EntityHeaderReader.readTableRecordName(r, v, style);
        for (Field field : v.from(DwgVersion.R2000) ? R2000_ON : R13_R14) {
            if (field.in(v)) {
                style.set(field.name(), read(field.type(), r));
            }
        }
        r.keep(r.getInput().readBit() ? 1 : 0);    // unknown, sets bit 1 of DXF group 70
    }

    private static Object read(Type type, BitStreamReader r) {
        switch (type) {
            case B:   return r.getInput().readBit();
            case RC:  return r.readRawChar();
            case BS:  return r.readBitShort();
            case BD:  return r.readBitDouble();
            case T:   return r.readVariableText();
            case CMC: return Colors.of(r.readCmColor());
            case CI:  return new CmColor(r.readBitShort());
            default:  throw new IllegalStateException(type.name());
        }
    }

    @Override
    public void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        DwgDimStyle style = (DwgDimStyle) target;
        long self = target.handle();
        style.setXrefBlockHandle(r.readRef(self));
        style.set("DIMTXSTY", r.readRef(self));
        if (v.from(DwgVersion.R2000)) {
            for (String name : new String[] {"DIMLDRBLK", "DIMBLK", "DIMBLK1", "DIMBLK2"}) {
                style.set(name, r.readRef(self));
            }
        }
        if (v.from(DwgVersion.R2007)) {
            for (String name : new String[] {"DIMLTYPE", "DIMLTEX1", "DIMLTEX2"}) {
                style.set(name, r.readRef(self));
            }
        }
    }

    private static Field[] fields(DwgVersion from, String... specs) {
        return range(from, null, specs);
    }

    private static Field[] range(DwgVersion from, DwgVersion until, String... specs) {
        Field[] fields = new Field[specs.length];
        for (int i = 0; i < specs.length; i++) {
            String[] parts = specs[i].split(" ");
            fields[i] = new Field(parts[0], Type.valueOf(parts[1]), from, until);
        }
        return fields;
    }

    private static Field[] concat(Field[]... groups) {
        return java.util.Arrays.stream(groups).flatMap(java.util.Arrays::stream).toArray(Field[]::new);
    }

    @Override
    public boolean writes() { return getClass() == DimStyleObjectReader.class; }

    /**
     * A field the style does not have (it was read from another version) gets its counterpart
     * (DIMLUNIT and DIMUNIT), or the value of {@link io.dwg.sections.header.VersionDefaults}.
     * DIMBLK, DIMBLK1 and DIMBLK2 are block names up to R14 and block handles from R2000: they
     * are turned into each other with the drawing's block records.
     */
    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        DwgDimStyle style = (DwgDimStyle) source;
        EntityHeaderReader.writeTableRecordName(w, v, style);
        for (Field field : v.from(DwgVersion.R2000) ? R2000_ON : R13_R14) {
            if (field.in(v)) {
                Object value = value(style, field.name());
                if (field.type() == Type.T && value instanceof DwgHandleRef) {
                    value = c.blockName(((DwgHandleRef) value).rawHandle());
                }
                write(field.type(), value, w, v);
            }
        }
        w.writeBit(w.kept(0) != 0);
    }

    /** The style's value of {@code name}, or what a style of another version gives for it. */
    private static Object value(DwgDimStyle style, String name) {
        Object value = style.get(name);
        if (value != null) {
            return value;
        }
        if (name.equals("DIMLUNIT") && style.get("DIMUNIT") != null) {
            return style.get("DIMUNIT");
        }
        if (name.equals("DIMUNIT") && style.get("DIMLUNIT") != null) {
            return style.get("DIMLUNIT");
        }
        return io.dwg.sections.header.VersionDefaults.dimStyle(name);
    }

    private static void write(Type type, Object value, BitWriter w, DwgVersion v) {
        switch (type) {
            case B:   w.writeBit(Boolean.TRUE.equals(value)); break;
            case RC:  w.writeRawChar(value == null ? 0 : ((Number) value).intValue()); break;
            case BS:  w.writeBitShort(value == null ? 0 : ((Number) value).intValue()); break;
            case BD:  w.writeBitDouble(value == null ? 0.0 : ((Number) value).doubleValue()); break;
            case T:   w.writeVariableText(value == null ? "" : value.toString()); break;
            case CMC: Colors.write((CmColor) value, w, v); break;
            case CI:  w.writeBitShort(value == null ? 0 : ((CmColor) value).getColorIndex()); break;
            default:  throw new IllegalStateException(type.name());
        }
    }

    /** Codes when nothing was recorded: not yet checked against a file. */
    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        DwgDimStyle style = (DwgDimStyle) source;
        long self = source.handle();
        w.writeHandleReference(5, TextObjectReader.handle(style.xrefBlockHandle()), self);
        w.writeHandleReference(5, handle(style, "DIMTXSTY"), self);
        if (v.from(DwgVersion.R2000)) {
            for (String name : new String[] {"DIMLDRBLK", "DIMBLK", "DIMBLK1", "DIMBLK2"}) {
                Object value = style.get(name);
                // up to R14 the arrow blocks are names
                w.writeHandleReference(5, value instanceof String ? c.blockHandle((String) value) : handle(style, name), self);
            }
        }
        if (v.from(DwgVersion.R2007)) {
            for (String name : new String[] {"DIMLTYPE", "DIMLTEX1", "DIMLTEX2"}) {
                w.writeHandleReference(5, handle(style, name), self);
            }
        }
    }

    private static long handle(DwgDimStyle style, String name) {
        Object value = style.get(name);
        return value instanceof DwgHandleRef ? ((DwgHandleRef) value).rawHandle() : 0;
    }
}
