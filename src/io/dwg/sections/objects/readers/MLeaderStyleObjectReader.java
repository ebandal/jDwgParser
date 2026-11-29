package io.dwg.sections.objects.readers;

import io.dwg.core.io.BitStreamReader;
import io.dwg.core.io.BitWriter;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgMLeaderStyle;
import io.dwg.sections.objects.ObjectHeaderData;
import io.dwg.sections.objects.ObjectReader;
import io.dwg.sections.objects.ObjectWriteContext;

/**
 * MLEADERSTYLE (a class), spec §20.4.87, in the order and with the types of the specification's
 * table, kept in the object's values:
 * <pre>
 *   R2010+ VERSION BS; CONTENTTYPE, DRAWMLEADERORDER, DRAWLEADERORDER BS, MAXPOINTS BL,
 *   FIRSTSEGANGLE, SECONDSEGANGLE BD, LEADERTYPE BS, LEADERCOLOR CMC, LEADERLINEWEIGHT BL,
 *   LANDING B, LANDINGGAP BD, DOGLEG B, LANDINGDISTANCE BD, DESCRIPTION TV, ARROWSIZE BD,
 *   TEXTDEFAULT TV, LEFTATTACHMENT, RIGHTATTACHMENT BS, new format: TEXTANGLETYPE BS,
 *   TEXTALIGNMENT BS, TEXTCOLOR CMC, TEXTHEIGHT BD, TEXTFRAME B, new format: ALIGNLEFT B,
 *   ALIGNSPACE BD, BLOCKCOLOR CMC, BLOCKSCALE 3BD, BLOCKSCALEENABLED B, BLOCKROTATION BD,
 *   BLOCKROTATIONENABLED B, BLOCKCONNECTION BS, SCALE BD, CHANGED, ANNOTATIVE B, BREAKSIZE BD,
 *   R2010+ ATTACHMENTDIRECTION, TOPATTACHMENT, BOTTOMATTACHMENT BS, R2013+ UNKNOWN2013 B
 *   handles: (parent, reactors, xdictionary,) LEADERLINETYPE, ARROWHEAD, TEXTSTYLE, BLOCK
 * </pre>
 * The table places the handles among the fields; they are in the handle stream, in that order.
 * "New format" (the two fields) is R2010+, or an object with the extended data of the
 * application ACAD_MLEADERVER (§20.4.87). The reader does not know application names, so before
 * R2010 it reads the data the way that ends where the data ends; the result is NEWFORMAT.
 */
public class MLeaderStyleObjectReader implements ObjectReader {

    private static final String[] FIRST = {
        "CONTENTTYPE BS", "DRAWMLEADERORDER BS", "DRAWLEADERORDER BS", "MAXPOINTS BL",
        "FIRSTSEGANGLE BD", "SECONDSEGANGLE BD", "LEADERTYPE BS", "LEADERCOLOR CMC",
        "LEADERLINEWEIGHT BL", "LANDING B", "LANDINGGAP BD", "DOGLEG B", "LANDINGDISTANCE BD",
        "DESCRIPTION TV", "ARROWSIZE BD", "TEXTDEFAULT TV", "LEFTATTACHMENT BS", "RIGHTATTACHMENT BS",
    };
    private static final String[] SECOND = {"TEXTALIGNMENT BS", "TEXTCOLOR CMC", "TEXTHEIGHT BD", "TEXTFRAME B"};
    private static final String[] THIRD = {
        "ALIGNSPACE BD", "BLOCKCOLOR CMC", "BLOCKSCALE 3BD", "BLOCKSCALEENABLED B", "BLOCKROTATION BD",
        "BLOCKROTATIONENABLED B", "BLOCKCONNECTION BS", "SCALE BD", "CHANGED B", "ANNOTATIVE B", "BREAKSIZE BD",
    };

    @Override
    public int objectType() { return DwgObjectType.MLEADERSTYLE.typeCode(); }

    @Override
    public boolean readsOwnHeader() { return false; }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        DwgMLeaderStyle style = (DwgMLeaderStyle) target;
        boolean newFormat = v.from(DwgVersion.R2010) || endsAtDataEnd(r, v, target.handle());
        style.setValue("NEWFORMAT", newFormat);
        fields(style, Fields.reading(r, v, target.handle()), newFormat);
    }

    /** Whether the data, read in the new format, ends where the data ends (read without noting anything). */
    private static boolean endsAtDataEnd(BitStreamReader r, DwgVersion v, long self) {
        ObjectHeaderData header = ObjectHeaderData.of(r);
        long end = header.dataLimit(v.from(DwgVersion.R2007));
        long at = r.position();
        io.dwg.core.io.EncodingRecord record = r.record();
        long stringsAt = header.stringInput == null ? -1 : header.stringInput.position();
        r.setRecord(null);
        boolean ends;
        try {
            fields(new DwgMLeaderStyle(), Fields.reading(r, v, self), true);
            ends = r.position() == end;
        } catch (RuntimeException e) {
            ends = false;
        } finally {
            r.seek(at);
            if (stringsAt >= 0) {
                header.stringInput.seek(stringsAt);
            }
            r.setRecord(record);
        }
        return ends;
    }

    /** The data, both ways. */
    private static void fields(DwgMLeaderStyle style, Fields.Io io, boolean newFormat) {
        if (io.v.from(DwgVersion.R2010)) {
            io.fields(style, "VERSION BS");
        }
        io.fields(style, FIRST);
        if (newFormat) {
            io.fields(style, "TEXTANGLETYPE BS");
        }
        io.fields(style, SECOND);
        if (newFormat) {
            io.fields(style, "ALIGNLEFT B");
        }
        io.fields(style, THIRD);
        if (io.v.from(DwgVersion.R2010)) {
            io.fields(style, "ATTACHMENTDIRECTION BS", "TOPATTACHMENT BS", "BOTTOMATTACHMENT BS");
        }
        if (io.v.from(DwgVersion.R2013)) {
            // not in the specification: every R2013+ style of the samples has one bit more
            // (its other values are those of their R2010 copies)
            io.fields(style, "UNKNOWN2013 B");
        }
    }

    @Override
    public void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        Fields.reading(r, v, target.handle()).handles((DwgMLeaderStyle) target, 5,
                "LEADERLINETYPE", "ARROWHEAD", "TEXTSTYLE", "BLOCK");
    }

    @Override
    public boolean writes() { return getClass() == MLeaderStyleObjectReader.class; }

    /**
     * The new format from R2010, and before R2010 when the style was read in it (from a file of
     * that version) or, read from an R2010+ file, gets the extended data of ACAD_MLEADERVER (see
     * {@link #extendedData}); the R2010+ fields a style of an earlier file has not get its version
     * from that extended data (else 2) and the values of the samples' R2010+ styles (attachment
     * direction 0, top and bottom attachment 9: not yet checked against a file).
     */
    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        DwgMLeaderStyle style = (DwgMLeaderStyle) source;
        boolean newFormat = v.from(DwgVersion.R2010) || (Boolean.TRUE.equals(style.value("NEWFORMAT")) && !fromR2010(style))
                || (fromR2010(style) && c.applicationHandle(VERSION_APPLICATION) != null);
        if (v.from(DwgVersion.R2010)) {
            if (style.value("VERSION") == null) {
                Integer version = versionData(style, c);
                style.setValue("VERSION", version != null ? version : 2);
            }
            if (style.value("ATTACHMENTDIRECTION") == null) style.setValue("ATTACHMENTDIRECTION", 0);
            if (style.value("TOPATTACHMENT") == null) style.setValue("TOPATTACHMENT", 9);
            if (style.value("BOTTOMATTACHMENT") == null) style.setValue("BOTTOMATTACHMENT", 9);
        }
        fields(style, Fields.writing(w, v, source.handle()), newFormat);
    }

    private static final String VERSION_APPLICATION = "ACAD_MLEADERVER";

    /**
     * The version of the style is a field from R2010; before, the samples' styles (all 113 of
     * R2000–R2007) give it in the extended data of ACAD_MLEADERVER (1070 2), which R2010+ copies
     * have not. So an R2010+ style written into an earlier file gets that extended data, and the
     * extended data of a style of an earlier file is left out in an R2010+ file.
     */
    @Override
    public java.util.List<io.dwg.entities.XDataRecord> extendedData(DwgObject source, DwgVersion v, ObjectWriteContext c) {
        DwgMLeaderStyle style = (DwgMLeaderStyle) source;
        Long app = c.applicationHandle(VERSION_APPLICATION);
        if (app == null) {
            return source.xData();
        }
        java.util.List<io.dwg.entities.XDataRecord> out = new java.util.ArrayList<>();
        boolean in = false;
        for (io.dwg.entities.XDataRecord x : source.xData()) {
            if (x.groupCode() == 1001) {
                in = isApplication(x, app);
            }
            if (!in) {
                out.add(x);
            }
        }
        if (!v.from(DwgVersion.R2010) && fromR2010(style)) {
            out.add(new io.dwg.entities.XDataRecord(1001, io.dwg.core.type.DwgHandleRef.of(app)));
            out.add(new io.dwg.entities.XDataRecord(1070, ((Number) style.value("VERSION")).shortValue()));
        } else if (!v.from(DwgVersion.R2010)) {
            return source.xData();
        }
        return out;
    }

    /** The 1070 value of the style's ACAD_MLEADERVER extended data, or null. */
    private static Integer versionData(DwgMLeaderStyle style, ObjectWriteContext c) {
        Long app = c.applicationHandle(VERSION_APPLICATION);
        boolean in = false;
        for (io.dwg.entities.XDataRecord x : style.xData()) {
            if (x.groupCode() == 1001) {
                in = app != null && isApplication(x, app);
            } else if (in && x.groupCode() == 1070 && x.value() instanceof Number) {
                return ((Number) x.value()).intValue();
            }
        }
        return null;
    }

    private static boolean isApplication(io.dwg.entities.XDataRecord x, long app) {
        Object value = x.value();
        return value instanceof io.dwg.core.type.DwgHandleRef ? ((io.dwg.core.type.DwgHandleRef) value).rawHandle() == app
                : VERSION_APPLICATION.equals(value);
    }

    /** Whether the style was read from an R2010+ file (it has their VERSION field). */
    private static boolean fromR2010(DwgMLeaderStyle style) {
        return style.value("VERSION") != null;
    }

    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v) {
        Fields.writing(w, v, source.handle()).handles((DwgMLeaderStyle) source, 5,
                "LEADERLINETYPE", "ARROWHEAD", "TEXTSTYLE", "BLOCK");
    }
}
