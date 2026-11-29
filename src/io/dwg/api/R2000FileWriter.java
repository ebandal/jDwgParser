package io.dwg.api;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.dwg.core.io.EncodingRecord;
import io.dwg.core.type.DwgHandleRef;
import io.dwg.core.util.DwgStringDecoder;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.concrete.DwgAppId;
import io.dwg.format.r2000.R2000FileLayout;
import io.dwg.format.r2000.R2000FileParts;
import io.dwg.format.r2000.R2000SecondHeader;
import io.dwg.sections.appdata.AuxHeader;
import io.dwg.sections.classes.ClassesSectionParser;
import io.dwg.sections.handles.HandleEntry;
import io.dwg.sections.handles.HandlesSectionParser;
import io.dwg.sections.header.HeaderSectionParser;
import io.dwg.sections.header.HeaderVariables;
import io.dwg.sections.objects.ObjectEncoder;
import io.dwg.sections.objects.ObjectWriteContext;

/**
 * Writes a document as an R2000 file (doc/records/design-version-neutral-model.md, stage 2).
 * Not part of the API yet.
 *
 * <p>Each part is written from the model: the file header (§3.2), the header variables (§9),
 * the classes (§10), the objects (§20), the object map (§23), the object free space (§21), the
 * second header (§26), the template (§22), the preview images (§14) and the AuxHeader (§27: the
 * fields of the drawing from it, the others as the file had them, see {@link AuxHeader}). A
 * document read with {@link DwgReader#keepEncodings} has its file's layout and encodings, and
 * comes out byte for byte as the file was.
 */
public final class R2000FileWriter {

    /** The handles of the second header (§26), from the header variables, in their order. */
    private static final String[] SECOND_HEADER_HANDLES = {
        "HANDSEED", "BLOCK_CONTROL_OBJECT", "LAYER_CONTROL_OBJECT", "STYLE_CONTROL_OBJECT",
        "LINETYPE_CONTROL_OBJECT", "VIEW_CONTROL_OBJECT", "UCS_CONTROL_OBJECT", "VPORT_CONTROL_OBJECT",
        "APPID_CONTROL_OBJECT", "DIMSTYLE_CONTROL_OBJECT", "VIEWPORT_ENTITY_HEADER_CONTROL_OBJECT",
        "DICTIONARY_NAMED_OBJECTS", "DICTIONARY_ACAD_MLINESTYLE", "DICTIONARY_ACAD_GROUP",
    };

    /** Objects that could not be written (decision (a): left out and reported). */
    private final List<String> leftOut = new ArrayList<>();

    public List<String> leftOut() { return leftOut; }

    public byte[] write(DwgDocument doc) throws Exception {
        R2000FileLayout layout = doc.fileLayout() != null ? doc.fileLayout() : R2000FileLayout.standard();
        Charset charset = DwgStringDecoder.charsetForDwgCodePage(doc.codePage());
        HeaderVariables header = doc.header();
        // the maintenance version of the file read, if it was an R2000 file
        int maintenance = doc.version() == DwgVersion.R2000 ? doc.maintenanceVersion() : R2000FileLayout.STANDARD_MAINTENANCE;

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        long[][] sections = new long[6][];
        long imageSeeker = 0;
        long objectsAddress = 0;
        List<HandleEntry> map = new ArrayList<>();
        int headerSize = 0;
        for (R2000FileLayout.Part part : layout.parts()) {
            long at = out.size();
            byte[] b;
            switch (part.kind) {
                case FILE_HEADER:
                    headerSize = R2000FileParts.fileHeaderSize(layout.locatorCount());
                    b = new byte[headerSize];               // filled in at the end
                    break;
                case AUX_HEADER: {
                    // the fields the drawing has come from it; the others as the file had them
                    AuxHeader aux = AuxHeader.read(part.bytes);
                    if (aux == null) {
                        aux = AuxHeader.standard();
                    }
                    Object seed = header.get("HANDSEED");
                    b = aux.write(layout.applicationVersion(), maintenance, doc.saveCount(),
                            integer(header, "TDCREATE_DAY"), integer(header, "TDCREATE_MS"),
                            integer(header, "TDUPDATE_DAY"), integer(header, "TDUPDATE_MS"),
                            seed instanceof DwgHandleRef ? ((DwgHandleRef) seed).rawHandle() : 0);
                    sections[5] = new long[] {at, b.length};
                    break;
                }
                case IMAGE:
                    // without images an empty image area (not yet checked against a file)
                    b = (doc.preview() != null ? doc.preview() : new io.dwg.sections.appdata.PreviewImages()).write(at);
                    imageSeeker = at;
                    break;
                case HEADER_VARIABLES:
                    b = HeaderSectionParser.write(header, DwgVersion.R2000, doc.sectionEncodings().get("AcDb:Header"), charset);
                    sections[0] = new long[] {at, b.length};
                    break;
                case CLASSES:
                    b = ClassesSectionParser.write(doc.customClasses(), DwgVersion.R2000,
                            doc.sectionEncodings().get("AcDb:Classes"), charset);
                    sections[1] = new long[] {at, b.length};
                    break;
                case OBJECTS:
                    objectsAddress = at;
                    b = objects(doc, charset, at, map);
                    break;
                case OBJECT_MAP:
                    map.sort(Comparator.comparingLong(HandleEntry::handle));
                    b = HandlesSectionParser.write(map);
                    sections[2] = new long[] {at, b.length};
                    break;
                case OBJECT_FREE_SPACE:
                    b = R2000FileParts.objectFreeSpace(layout, map.size() + 3, integer(header, "TDUPDATE_DAY"),
                            integer(header, "TDUPDATE_MS"), objectsAddress);
                    sections[3] = new long[] {at, b.length};
                    break;
                case SECOND_HEADER: {
                    long[] handles = new long[SECOND_HEADER_HANDLES.length];
                    for (int i = 0; i < handles.length; i++) {
                        Object h = header.get(SECOND_HEADER_HANDLES[i]);
                        handles[i] = h instanceof DwgHandleRef ? ((DwgHandleRef) h).rawHandle() : 0;
                    }
                    b = R2000SecondHeader.write(at, sections, handles, layout);
                    break;
                }
                case TEMPLATE: {
                    Object d = header.get("TEMPLATEDESCRIPTION");
                    byte[] description = d == null ? new byte[0] : d.toString().getBytes(charset);
                    b = R2000FileParts.template(description, integer(header, "MEASUREMENT"));
                    sections[4] = new long[] {at, b.length};
                    break;
                }
                case BYTES:
                default:
                    b = part.bytes;
            }
            out.write(b, 0, b.length);
        }
        byte[] file = out.toByteArray();
        byte[] fileHeader = R2000FileParts.fileHeader(layout, imageSeeker, maintenance, doc.codePage(), sections);
        System.arraycopy(fileHeader, 0, file, 0, headerSize);
        return file;
    }

    /**
     * The objects in the order the file had them (by their old address), objects the file did
     * not have after them in the order of their handles. Fills {@code map} with the new addresses.
     */
    private byte[] objects(DwgDocument doc, Charset charset, long at, List<HandleEntry> map) {
        Map<Long, Long> oldAddress = new HashMap<>();
        for (HandleEntry e : doc.handleRegistry().sortedEntries()) {
            oldAddress.put(e.handle(), e.offset());
        }
        List<DwgObject> order = new ArrayList<>(doc.objectMap().values());
        order.sort(Comparator.comparingLong((DwgObject o) -> oldAddress.getOrDefault(o.handle(), Long.MAX_VALUE))
                .thenComparingLong(DwgObject::handle));
        Map<String, Long> applications = new HashMap<>();
        for (DwgAppId app : doc.objects(DwgAppId.class)) {
            applications.put(app.name(), app.handle());
        }
        ObjectWriteContext context = new ObjectWriteContext(applications, doc.codePage(), charset);
        context.setLinks(io.dwg.sections.objects.EntityChains.toLinks(doc.objectMap().values()));
        ObjectEncoder encoder = new ObjectEncoder(doc.classRegistry());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (DwgObject o : order) {
            if (!encoder.writes(o)) {
                leftOut.add(o.objectType() + " " + Long.toHexString(o.handle()) + ": not written yet");
                continue;
            }
            EncodingRecord record = doc.encodings().get(o.handle());
            byte[] b;
            try {
                b = encoder.encode(o, DwgVersion.R2000, record, context);
            } catch (Exception e) {
                leftOut.add(o.objectType() + " " + Long.toHexString(o.handle()) + ": " + e);
                continue;
            }
            map.add(new HandleEntry(o.handle(), at + out.size()));
            out.write(b, 0, b.length);
        }
        return out.toByteArray();
    }

    private static int integer(HeaderVariables header, String name) {
        Object v = header.get(name);
        return v instanceof Number ? ((Number) v).intValue() : 0;
    }
}
