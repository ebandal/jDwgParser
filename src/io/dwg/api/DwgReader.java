package io.dwg.api;

import io.dwg.core.io.BitInput;
import io.dwg.core.io.ReadLimits;
import io.dwg.core.io.ByteBufferBitInput;
import io.dwg.core.io.SectionInputStream;
import io.dwg.core.version.DwgVersion;
import io.dwg.core.version.DwgVersionDetector;
import io.dwg.format.common.DwgFileStructureHandler;
import io.dwg.format.common.DwgFileStructureHandlerFactory;
import io.dwg.format.common.FileHeaderFields;
import io.dwg.entities.AbstractDwgAcisEntity;
import io.dwg.sections.classes.ClassesSectionParser;
import io.dwg.sections.datastorage.DataStorageSectionParser;
import io.dwg.sections.classes.DwgClassDefinition;
import io.dwg.sections.classes.DwgClassRegistry;
import io.dwg.sections.handles.HandleRegistry;
import io.dwg.sections.handles.HandlesSectionParser;
import io.dwg.sections.header.HeaderSectionParser;
import io.dwg.sections.header.HeaderVariables;
import io.dwg.sections.objects.ObjectsSectionParser;
import io.dwg.entities.DwgObject;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * DWG 파일 읽기 진입점. Fluent Builder 패턴.
 */
public class DwgReader {

    /** At most this many issues are kept in a document; the listener sees all of them. */
    static final int MAX_KEPT_ISSUES = 10_000;

    private Consumer<ReadIssue> issueListener;
    private long maxBytes = Runtime.getRuntime().maxMemory();
    private long timeoutMillis;
    private boolean keepEncodings;

    private DwgReader() {}

    /**
     * Keeps how the file encoded its objects and other parts, so that {@link DwgFileWriter}
     * saves the document again in the same version byte for byte. Costs memory; off by default.
     * Without it a document saved in its own version has the objects of an AutoCAD file as they
     * were, and the other parts as AutoCAD writes them.
     */
    public DwgReader keepEncodings(boolean keep) {
        this.keepEncodings = keep;
        return this;
    }

    public static DwgReader defaultReader() {
        return new DwgReader();
    }

    /**
     * Calls {@code listener} for each problem met while reading (see {@link ReadIssue}). The
     * issues are also kept in the document, {@link DwgDocument#issues()}.
     */
    public DwgReader onIssue(Consumer<ReadIssue> listener) {
        this.issueListener = listener;
        return this;
    }

    /**
     * The most bytes one read may allocate for the sections of the file (decompressed data and
     * the like), in all (counting what is freed again). The default is the JVM's maximum heap. A file that would need
     * more fails with a {@link DwgReadException}, instead of exhausting the memory.
     */
    public DwgReader maxBytes(long bytes) {
        if (bytes <= 0) {
            throw new IllegalArgumentException("maxBytes must be positive: " + bytes);
        }
        this.maxBytes = bytes;
        return this;
    }

    /** The longest one read may take; 0 (the default) means no limit. */
    public DwgReader timeout(java.time.Duration timeout) {
        if (timeout.isNegative()) {
            throw new IllegalArgumentException("negative timeout: " + timeout);
        }
        this.timeoutMillis = timeout.toMillis();
        return this;
    }

    /** 파일 경로에서 DWG 파일 읽기 */
    public DwgDocument open(Path filePath) throws IOException {
        return read(new byte[][] {Files.readAllBytes(filePath)}, null);
    }

    /** 스트림에서 DWG 파일 읽기 (전체 메모리 로드) */
    public DwgDocument open(InputStream stream) throws IOException {
        return read(new byte[][] {readAll(stream)}, null);
    }

    /** The rest of the stream. */
    private static byte[] readAll(InputStream stream) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[65536];
        for (int n; (n = stream.read(buffer)) > 0; ) {
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    /**
     * Reads a DWG file without keeping its objects: each object is given to {@code each} as it is
     * read, in handle order, and can be dropped there. For work that goes through the objects
     * once (drawing, extracting text), this needs much less memory than {@link #open}: the
     * returned document has the header, classes and issues but no objects. Two things need all
     * objects and are left out: the R2013+ ACIS models of the data storage section, and the
     * names of extended data applications whose APPID comes after the object.
     *
     * @throws DwgReadException as {@link #open(byte[])}
     */
    public DwgDocument stream(Path filePath, Consumer<DwgObject> each) throws IOException {
        return read(new byte[][] {Files.readAllBytes(filePath)}, java.util.Objects.requireNonNull(each));
    }

    /**
     * Reads a DWG file. Damage inside its sections and objects is reported as {@link ReadIssue}s
     * and the rest is read; a file that cannot be read at all throws.
     *
     * @throws DwgReadException if the data is not a DWG file of a supported version, its file
     *     header or section structure cannot be read, or the read goes past a limit
     *     ({@link #maxBytes}, {@link #timeout})
     */
    public DwgDocument open(byte[] data) throws DwgReadException {
        return read(new byte[][] {data}, null);
    }

    /**
     * @param file the file's bytes in a holder of one, which this method may empty once the bytes
     *     are no longer needed (R2004+ files, after their sections are taken out)
     * @param sink where the objects go, or null to keep them in the document
     */
    private DwgDocument read(byte[][] file, Consumer<DwgObject> sink) throws DwgReadException {
        ReadLimits.begin(maxBytes, timeoutMillis);
        try {
            return readFile(file, sink);
        } catch (DwgReadException e) {
            throw e;
        } catch (ReadLimits.LimitExceededException e) {
            throw new DwgReadException(e.getMessage(), e);
        } catch (Exception | StackOverflowError e) {
            throw new DwgReadException("cannot read the file: " + e, e);
        } finally {
            ReadLimits.end();
        }
    }

    private DwgDocument readFile(byte[][] file, Consumer<DwgObject> sink) throws Exception {
        byte[] data = file[0];
        // ① 버전 감지
        DwgVersion version;
        try {
            version = DwgVersionDetector.detect(data);
        } catch (RuntimeException e) {
            throw new DwgReadException("not a DWG file of a supported version (R13 to R2018): " + e.getMessage(), e);
        }
        DwgDocument doc = new DwgDocument(version);
        List<ReadIssue> kept = new ArrayList<>();
        Consumer<ReadIssue> issues = issue -> {
            if (kept.size() < MAX_KEPT_ISSUES) {
                kept.add(issue);
            }
            if (issueListener != null) {
                issueListener.accept(issue);
            }
        };
        doc.setIssues(kept);

        // ② 포맷 핸들러 선택
        DwgFileStructureHandler handler = DwgFileStructureHandlerFactory.forVersion(version);
        BitInput input = new ByteBufferBitInput(data);

        // ③ 헤더 파싱
        FileHeaderFields headerFields;
        try {
            headerFields = handler.readHeader(input);
            doc.setCodePage(headerFields.codePage());
            doc.setMaintenanceVersion(headerFields.maintenanceVersion());
        } catch (ReadLimits.LimitExceededException e) {
            throw e;
        } catch (Exception e) {
            throw new DwgReadException("cannot read the file header: " + e, e);
        }

        // ④ 섹션 추출
        input = new ByteBufferBitInput(data); // 처음부터 다시
        Map<String, SectionInputStream> sections;
        try {
            sections = handler.readSections(input, headerFields);
        } catch (ReadLimits.LimitExceededException e) {
            throw e;
        } catch (Exception e) {
            throw new DwgReadException("cannot read the sections of the file: " + e, e);
        }
        ReadLimits.checkTime();
        boolean isPreR2004 = version == DwgVersion.R13 || version == DwgVersion.R14
                          || version == DwgVersion.R2000;
        if (version.from(DwgVersion.R2004)) {
            readR2004Parts(doc, data, sections, keepEncodings && sink == null, issues);
        }
        if (!isPreR2004) {
            // the objects are in the sections now: the file itself is not needed any more
            file[0] = null;
            data = null;
            input = null;
        }

        // ⑤ Header 섹션 파싱
        SectionInputStream headerStream = sections.get("AcDb:Header");
        if (headerStream != null) {
            try {
                HeaderSectionParser headerParser = new HeaderSectionParser();
                headerParser.setIssueListener(issues);
                if (keepEncodings && sink == null) {
                    io.dwg.core.io.EncodingRecord record = new io.dwg.core.io.EncodingRecord();
                    headerParser.setRecord(record);
                    doc.sectionEncodings().put("AcDb:Header", record);
                }
                HeaderVariables vars = headerParser.parse(headerStream, version);
                doc.setHeaderVariables(vars);
            } catch (ReadLimits.LimitExceededException e) {
                throw e;
            } catch (Exception e) {
                issues.accept(ReadIssue.section("cannot read AcDb:Header: " + e));
            }
        }

        if (version.from(DwgVersion.R2004)) {
            readTemplate(doc, sections, headerFields.codePage());
            readFreeSpaceTime(doc);
        }

        // ⑥ Classes 섹션 파싱
        DwgClassRegistry classRegistry = new DwgClassRegistry();
        SectionInputStream classStream = sections.get("AcDb:Classes");
        if (classStream != null) {
            try {
                ClassesSectionParser classesParser = new ClassesSectionParser();
                classesParser.setIssueListener(issues);
                if (keepEncodings && sink == null) {
                    io.dwg.core.io.EncodingRecord record = new io.dwg.core.io.EncodingRecord();
                    classesParser.setRecord(record);
                    doc.sectionEncodings().put("AcDb:Classes", record);
                }
                classesParser.setMaintenanceVersion(headerFields.maintenanceVersion());
                classesParser.setTextCharset(
                    io.dwg.core.util.DwgStringDecoder.charsetForDwgCodePage(headerFields.codePage()));
                List<DwgClassDefinition> classes = classesParser.parse(classStream, version);
                doc.setCustomClasses(classes);
                classes.forEach(classRegistry::register);
            } catch (ReadLimits.LimitExceededException e) {
                throw e;
            } catch (Exception e) {
                issues.accept(ReadIssue.section("cannot read AcDb:Classes; objects of custom classes are UNKNOWN: " + e));
            }
        }
        doc.setClassRegistry(classRegistry);

        // ⑦ Handles 섹션 파싱
        HandleRegistry handleRegistry = new HandleRegistry();
        SectionInputStream handlesStream = sections.get("AcDb:Handles");
        if (handlesStream != null) {
            try {
                HandlesSectionParser handlesParser = new HandlesSectionParser();
                handlesParser.setIssueListener(issues);
                handleRegistry = handlesParser.parse(handlesStream, version);
            } catch (ReadLimits.LimitExceededException e) {
                throw e;
            } catch (Exception e) {
                issues.accept(ReadIssue.section("cannot read AcDb:Handles; no objects can be found: " + e));
            }
        }
        doc.setHandleRegistry(handleRegistry);

        // ⑧ Objects 섹션 파싱
        // Try both naming conventions (R2007+ uses AcDb:AcDbObjects, R2004 uses AcDb:Objects)
        SectionInputStream objectsStream = sections.get("AcDb:AcDbObjects");
        if (objectsStream == null) {
            objectsStream = sections.get("AcDb:Objects");
        }
        // R13/R14/R2000: Objects are not a separate named section.
        // They are located via offsets in the Handles section.
        // Use the whole file as the pseudo-section so HandleRegistry offsets resolve correctly.
        if (objectsStream == null && isPreR2004 && !handleRegistry.allHandles().isEmpty()) {
            objectsStream = new SectionInputStream(data, "AcDb:AcDbObjects");
        }
        if (objectsStream != null) {
            ObjectsSectionParser objParser = new ObjectsSectionParser();
            objParser.setIssueListener(issues);
            objParser.setHandleRegistry(handleRegistry);
            objParser.setClassRegistry(classRegistry);
            objParser.setTextCharset(
                io.dwg.core.util.DwgStringDecoder.charsetForDwgCodePage(headerFields.codePage()));
            objParser.setObjectSink(sink);
            if (keepEncodings && sink == null) {
                Map<Long, io.dwg.core.io.EncodingRecord> encodings = new java.util.HashMap<>();
                objParser.setEncodings(encodings);
                doc.setEncodings(encodings);
            }
            try {
                Map<Long, DwgObject> objectMap = objParser.parse(objectsStream, version);
                if (isPreR2004) {
                    io.dwg.sections.objects.EntityChains.toLists(objectMap, objParser.entityLinks());
                }
                doc.setObjectMap(objectMap);
                if (isPreR2004 && data != null) {
                    readR2000Parts(doc, data, headerFields, handleRegistry, keepEncodings && sink == null, issues);
                }
            } catch (ReadLimits.LimitExceededException e) {
                throw e;
            } catch (Exception e) {
                issues.accept(ReadIssue.section("cannot read the objects: " + e));
            }
        }

        // R2013+: the data storage section holds the ACIS models of REGION and 3DSOLID
        SectionInputStream dataStorage = sections.get("AcDb:AcDsPrototype_1b");
        if (dataStorage != null && sink == null) {
            try {
                Map<Long, byte[]> records = DataStorageSectionParser.parse(dataStorage.rawBytes());
                doc.setDataStorage(records);
                attachAcisModels(doc, records);
            } catch (ReadLimits.LimitExceededException e) {
                throw e;
            } catch (Exception e) {
                issues.accept(ReadIssue.section("cannot read AcDb:AcDsPrototype_1b; R2013+ ACIS models are missing: " + e));
            }
        }

        return doc;
    }

    /**
     * The parts of an R2000 file besides the sections: the preview images (§14.2), the template
     * (§22: its description and MEASUREMENT go into the header variables as TEMPLATEDESCRIPTION
     * and MEASUREMENT) and, when {@code layout}, how the file arranged its parts.
     */
    private static void readR2000Parts(DwgDocument doc, byte[] data, FileHeaderFields fields,
                                       HandleRegistry handles, boolean layout, Consumer<ReadIssue> issues) {
        try {
            doc.setPreview(io.dwg.sections.appdata.PreviewImages.read(data, (int) fields.previewOffset()));
            long objectMapEnd = 0;
            for (Object o : fields.sectionLocators()) {
                io.dwg.format.r13.R13SectionLocator l = (io.dwg.format.r13.R13SectionLocator) o;
                if (l.recordNumber() == 4 && l.size() >= 4 && doc.header() != null) {
                    java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(data).order(java.nio.ByteOrder.LITTLE_ENDIAN);
                    int at = (int) l.seeker();
                    int length = bb.getShort(at) & 0xFFFF;
                    doc.header().set("TEMPLATEDESCRIPTION", new String(data, at + 2, length,
                            io.dwg.core.util.DwgStringDecoder.charsetForDwgCodePage(fields.codePage())));
                    doc.header().set("MEASUREMENT", bb.getShort(at + 2 + length) & 0xFFFF);
                }
                if (l.recordNumber() == 2) {
                    objectMapEnd = l.seeker() + l.size();
                }
            }
            for (Object o : fields.sectionLocators()) {
                io.dwg.format.r13.R13SectionLocator l = (io.dwg.format.r13.R13SectionLocator) o;
                if (l.recordNumber() == 5 && l.size() == io.dwg.sections.appdata.AuxHeader.SIZE
                        && l.seeker() + l.size() <= data.length) {
                    io.dwg.sections.appdata.AuxHeader aux = io.dwg.sections.appdata.AuxHeader.read(
                            java.util.Arrays.copyOfRange(data, (int) l.seeker(), (int) (l.seeker() + l.size())));
                    doc.setSaveCount(aux.get("SAVES"));
                }
            }
            if (!layout) {
                return;
            }
            List<long[]> objects = new ArrayList<>();
            for (io.dwg.sections.handles.HandleEntry e : handles.sortedEntries()) {
                long start = e.offset();
                long[] size = io.dwg.format.r2000.R2000Objects.extent(data, start);
                if (size != null) {
                    objects.add(new long[] {size[0], size[1], e.handle()});
                }
            }
            long second = io.dwg.format.r2000.R2000Objects.find(data, io.dwg.format.r2000.R2000SecondHeader.START, objectMapEnd);
            int[] update = {number(doc.header(), "TDUPDATE_DAY"), number(doc.header(), "TDUPDATE_MS")};
            io.dwg.format.r2000.R2000FileLayout fileLayout = io.dwg.format.r2000.R2000FileLayout.read(data, objects, second, update);
            for (Object o : fields.sectionLocators()) {
                io.dwg.format.r13.R13SectionLocator l = (io.dwg.format.r13.R13SectionLocator) o;
                if (l.recordNumber() == 2 && l.seeker() + l.size() <= data.length) {
                    fileLayout.setObjectMapSections(HandlesSectionParser.sectionCounts(
                            java.util.Arrays.copyOfRange(data, (int) l.seeker(), (int) (l.seeker() + l.size()))));
                }
            }
            doc.setFileLayout(fileLayout);
        } catch (ReadLimits.LimitExceededException e) {
            throw e;
        } catch (RuntimeException e) {
            issues.accept(ReadIssue.section("cannot read the parts of the R2000 file: " + e));
        }
    }

    /**
     * The parts of an R2004 file besides the sections read from the model: the save count (of
     * AcDb:AuxHeader, §27), the preview images and, when {@code layout}, how the container
     * arranged its pages.
     * The template (§22) is read after the header variables, see {@link #readTemplate}.
     */
    private static void readR2004Parts(DwgDocument doc, byte[] data, Map<String, SectionInputStream> sections,
                                       boolean layout, Consumer<ReadIssue> issues) {
        try {
            SectionInputStream dependencies = sections.get("AcDb:FileDepList");
            if (dependencies != null) {
                doc.setFileDependencies(dependencies.rawBytes());
            }
            SectionInputStream storage = sections.get("AcDb:AcDsPrototype_1b");
            if (storage != null) {
                byte[] raw = storage.rawBytes();
                long size = storage.declaredSize();
                doc.setDataStorageSection(size >= 0 && size < raw.length ? java.util.Arrays.copyOf(raw, (int) size) : raw);
            }
            SectionInputStream aux = sections.get("AcDb:AuxHeader");
            if (aux != null && aux.rawBytes().length >= io.dwg.sections.appdata.AuxHeader.SIZE) {
                io.dwg.sections.appdata.AuxHeader a = io.dwg.sections.appdata.AuxHeader.read(
                        java.util.Arrays.copyOf(aux.rawBytes(), io.dwg.sections.appdata.AuxHeader.SIZE));
                if (a != null) {
                    doc.setSaveCount(a.get("SAVES"));
                }
            }
            // the preview (§14.2) is a stored section of one page: its images give file addresses,
            // so it is read in the file, at the address of §4.1 0x0D (the page's data)
            if (data.length >= 0x11) {
                int at = (data[0x0D] & 0xFF) | (data[0x0E] & 0xFF) << 8 | (data[0x0F] & 0xFF) << 16 | (data[0x10] & 0xFF) << 24;
                doc.setPreview(io.dwg.sections.appdata.PreviewImages.read(data, at));
            }
            if (layout && doc.version() == DwgVersion.R2007) {
                doc.setR2007Layout(io.dwg.format.r2007.R2007FileLayout.read(data));
            } else if (layout) {
                doc.setContainerLayout(io.dwg.format.r2004.R2004FileLayout.read(data));
            }
        } catch (ReadLimits.LimitExceededException e) {
            throw e;
        } catch (RuntimeException e) {
            issues.accept(ReadIssue.section("cannot read the parts of the R2004 file: " + e));
        } catch (Exception e) {
            issues.accept(ReadIssue.section("cannot read the container of the R2007 file: " + e));
        }
    }

    /**
     * The template section of R2004+ (§22: RS length and the description, RS MEASUREMENT) into
     * the header variables TEMPLATEDESCRIPTION and MEASUREMENT, as for R13–R2000. A template
     * of zeros only is not stored (a section without pages): then nothing is set.
     */
    /** {@link io.dwg.format.r2004.R2004FileLayout#freeSpaceTimeOffset}, from the header and the section. */
    private static void readFreeSpaceTime(DwgDocument doc) {
        io.dwg.format.common.SectionContainer layout = doc.container();
        if (layout == null || doc.header() == null) {
            return;
        }
        byte[] free = layout.sectionData("AcDb:ObjFreeSpace");
        int at = doc.version().from(DwgVersion.R2010) ? 16 : 8;
        if (free == null || free.length < at + 8) {
            return;
        }
        java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(free).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        long stored = bb.getInt(at) * 86400000L + bb.getInt(at + 4);
        long update = number(doc.header(), "TDUPDATE_DAY") * 86400000L + number(doc.header(), "TDUPDATE_MS");
        layout.setFreeSpaceTimeOffset(stored - update);
    }

    private static void readTemplate(DwgDocument doc, Map<String, SectionInputStream> sections, int codePage) {
        SectionInputStream t = sections.get("AcDb:Template");
        if (t == null || doc.header() == null || t.rawBytes().length < 4) {
            return;
        }
        Object[] values = io.dwg.format.r2000.R2000FileParts.readTemplate(t.rawBytes(), doc.version(),
                io.dwg.core.util.DwgStringDecoder.charsetForDwgCodePage(codePage));
        if (values != null) {
            doc.header().set("TEMPLATEDESCRIPTION", values[0]);
            doc.header().set("MEASUREMENT", values[1]);
        }
    }

    private static int number(HeaderVariables header, String name) {
        Object v = header == null ? null : header.get(name);
        return v instanceof Number ? ((Number) v).intValue() : 0;
    }

    /** Gives the R2013+ ACIS entities whose ACIS empty bit is set their model from the data storage. */
    private static void attachAcisModels(DwgDocument doc, Map<Long, byte[]> records) {
        for (Map.Entry<Long, byte[]> record : records.entrySet()) {
            DwgObject o = doc.objectMap().get(record.getKey());
            if (!(o instanceof AbstractDwgAcisEntity) || !((AbstractDwgAcisEntity) o).isEmpty()) {
                continue;
            }
            AbstractDwgAcisEntity e = (AbstractDwgAcisEntity) o;
            byte[] data = record.getValue();
            e.setAcisVersion(2);
            if (startsWith(data, "ACIS BinaryFile") || startsWith(data, "ASM BinaryFile")) {
                e.setSabData(data);
            } else {
                e.setSatText(new String(data, java.nio.charset.StandardCharsets.ISO_8859_1));
            }
        }
    }

    private static boolean startsWith(byte[] data, String prefix) {
        byte[] p = prefix.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        if (data.length < p.length) {
            return false;
        }
        for (int i = 0; i < p.length; i++) {
            if (data[i] != p[i]) {
                return false;
            }
        }
        return true;
    }

    /** 버전만 빠르게 감지 */
    public DwgVersion detectVersion(Path filePath) throws Exception {
        byte[] header = new byte[6];
        try (InputStream stream = Files.newInputStream(filePath)) {
            stream.read(header);
        }
        return DwgVersionDetector.detect(header);
    }
}
