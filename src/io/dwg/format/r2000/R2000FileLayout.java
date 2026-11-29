package io.dwg.format.r2000;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * How an R13–R2000 file arranged its parts (spec §3.1), for writing it again byte for byte
 * (doc/records/design-version-neutral-model.md §5.1). It is not part of the drawing: the parts
 * themselves are written from the model; this holds their order, the bytes between them, and the
 * values the specification does not explain. Not part of the API yet.
 *
 * <p>Found on the 34 R2000 samples: the parts are in the order of §3.1, with the AuxHeader
 * (locator record 5) and the image right after the file header; between the classes and the
 * objects AutoCAD writes an RL 0x0DCA (the spec names it only for R18+), other writers the
 * 0x200 bytes of §11 padding (not zeros: leftover data); one file has 16 bytes between the
 * header variables and the classes.
 */
public final class R2000FileLayout {

    /** The parts of the file. */
    public enum Kind {
        FILE_HEADER, AUX_HEADER, IMAGE, HEADER_VARIABLES, CLASSES, OBJECTS, OBJECT_MAP,
        OBJECT_FREE_SPACE, SECOND_HEADER, TEMPLATE,
        /** Bytes no part covers: kept as they are. */
        BYTES
    }

    /** One part in file order; {@link #bytes} for {@link Kind#BYTES} and the parts kept as read. */
    public static final class Part {
        public final Kind kind;
        public final byte[] bytes;

        Part(Kind kind, byte[] bytes) {
            this.kind = kind;
            this.bytes = bytes;
        }
    }

    final List<Part> parts = new ArrayList<>();
    /** File header 0x06–0x0C (§3.2.1) and the application version at 0x11. */
    byte[] headerBytes = {0, 0, 0, 0, 0, 0, 1};
    int applicationVersion;
    /** The record numbers of the section-locator records, in their order in the file header. */
    int[] locatorOrder = {0, 1, 2, 3, 4, 5};
    /** Second header (§26): the bits before record 0, record 4, and the 8 bytes after the CRC. */
    int secondHeaderBits = 44;
    byte[] secondHeaderBytes = new byte[6];
    long secondHeaderRecord4Address;
    long secondHeaderRecord4Size;
    byte[] secondHeaderTail = new byte[8];
    int secondHeaderRecords = 6;
    boolean secondHeaderRecord4IsTemplate;
    int secondHeaderPadding;

    /** Seeker and size of section-locator record {@code number} of {@code file}'s header, {0, 0} when there is none. */
    long[] locator(byte[] file, int number) {
        int count = le32(file, 0x15);
        for (int i = 0; i < count; i++) {
            int at = 0x19 + 9 * i;
            if ((file[at] & 0xFF) == number) {
                return new long[] {le32(file, at + 1) & 0xFFFFFFFFL, le32(file, at + 5) & 0xFFFFFFFFL};
            }
        }
        return new long[2];
    }
    /** Locator record 3 (§21.1): the object count as stored and the fields after the objects' address. */
    long freeSpaceObjectCount = -1;
    /** The first Int32 of locator record 3: 0 as §21.1 says, 0x155 in one R14 file. */
    int freeSpaceFirst;
    byte[] freeSpaceTail;
    /**
     * The TDUPDATE of locator record 3 and the header variables' TDUPDATE when the file was read.
     * They differ in one sample (PolyLine2D.dwg); the stored one is written again while the
     * drawing's TDUPDATE is unchanged.
     */
    int[] freeSpaceUpdate;
    int[] headerUpdate;

    public List<Part> parts() { return Collections.unmodifiableList(parts); }

    /** Bytes between objects (old data in R13/R14 files), by the handle of the object after them. */
    final java.util.Map<Long, byte[]> objectGaps = new java.util.HashMap<>();

    int[] objectMapSections;

    /** The number of entries in each section of the file's object map, or null. */
    public int[] objectMapSections() { return objectMapSections; }

    public void setObjectMapSections(int[] counts) { this.objectMapSections = counts; }

    /** The bytes the file had right before the object {@code handle}, or null. */
    public byte[] gapBefore(long handle) { return objectGaps.get(handle); }

    /** The maintenance version AutoCAD writes into the R2000 files of the samples (with application version 31). */
    public static final int STANDARD_MAINTENANCE = 8;

    /**
     * The layout for a drawing not read from an R2000 file: the one AutoCAD writes (31 of the 34
     * samples): file header, AuxHeader, image, header variables, classes, RL 0x0DCA, objects,
     * object map, second header, template; six locator records, record 3 empty. The values the
     * spec does not explain are those of most of those files (application version 31,
     * maintenance 8, file header 0x06–0x0C 00 00 00 00 00 0F 01, the second header's 44 unknown
     * bits); the second header's 8 bytes after the CRC are zeros. Not yet checked: whether
     * AutoCAD opens a file written so.
     */
    public static R2000FileLayout standard() {
        R2000FileLayout l = new R2000FileLayout();
        l.headerBytes = new byte[] {0, 0, 0, 0, 0, 0x0F, 1};
        l.applicationVersion = 31;
        l.standard = true;
        l.secondHeaderBits = 44;
        // 0000, then 7C 20 78 01 06
        l.secondHeaderBytes = new byte[] {0x07, (byte) 0xC2, 0x07, (byte) 0x80, 0x10, 0x60};
        for (Kind k : new Kind[] {Kind.FILE_HEADER, Kind.AUX_HEADER, Kind.IMAGE, Kind.HEADER_VARIABLES, Kind.CLASSES}) {
            l.parts.add(new Part(k, null));
        }
        l.parts.add(new Part(Kind.BYTES, new byte[] {(byte) 0xCA, 0x0D, 0, 0}));
        for (Kind k : new Kind[] {Kind.OBJECTS, Kind.OBJECT_MAP, Kind.SECOND_HEADER, Kind.TEMPLATE}) {
            l.parts.add(new Part(k, null));
        }
        return l;
    }

    /** The maintenance version of the file header of a standard layout. */
    int standardMaintenance = STANDARD_MAINTENANCE;

    public int standardMaintenance() { return standardMaintenance; }

    /**
     * The standard layout of {@code v}: {@link #standard()} for R2000; for R14 the one AutoCAD
     * writes (the 3 AutoCAD R14 samples): as R2000 without the AuxHeader, five locator records,
     * application version 31, maintenance 125 (2 of the 3), file header 0x06–0x0C 00 00 00 00 00
     * 0A 01, the second header's 44 unknown bits of those two files, its bits up to the byte
     * before the CRC 1111, 8 zero bytes after the CRC. For R13 (its one sample is not from
     * AutoCAD): the order of spec §3.1 for R13C3 and later (header variables, classes, the
     * template, padding to 0x200 bytes with the template (§11, zeros), objects, object map, object
     * free space, second header, image at the end), the file header of §3.2.1 (six zero bytes
     * and a 1 at 0x06), application and maintenance version 0, five locator records, the second
     * header's record 4 the template; its 44 unknown bits, padding and the bytes after its CRC
     * (none) as the sample has them; no RL 0x0DCA before the objects (the sample has none).
     * Not yet checked: whether AutoCAD opens a file written so.
     */
    public static R2000FileLayout standard(io.dwg.core.version.DwgVersion v) {
        if (v == io.dwg.core.version.DwgVersion.R2000) {
            return standard();
        }
        if (v == io.dwg.core.version.DwgVersion.R13) {
            R2000FileLayout l = new R2000FileLayout();
            l.headerBytes = new byte[] {0, 0, 0, 0, 0, 0, 1};
            l.applicationVersion = 0;
            l.standardMaintenance = 0;
            l.standard = true;
            l.locatorOrder = new int[] {0, 1, 2, 3, 4};
            l.secondHeaderRecords = 5;
            l.secondHeaderRecord4IsTemplate = true;
            l.secondHeaderBits = 44;
            l.secondHeaderBytes = new byte[] {0x05, (byte) 0xC1, (byte) 0x87, (byte) 0x80, 0x10, 0x50};
            l.secondHeaderPadding = 0;
            l.secondHeaderTail = new byte[0];
            for (Kind k : new Kind[] {Kind.FILE_HEADER, Kind.HEADER_VARIABLES, Kind.CLASSES, Kind.TEMPLATE}) {
                l.parts.add(new Part(k, null));
            }
            l.parts.add(new Part(Kind.BYTES, new byte[0x200 - 4]));     // with an empty template's 4 bytes
            for (Kind k : new Kind[] {Kind.OBJECTS, Kind.OBJECT_MAP, Kind.OBJECT_FREE_SPACE, Kind.SECOND_HEADER, Kind.IMAGE}) {
                l.parts.add(new Part(k, null));
            }
            return l;
        }
        if (v != io.dwg.core.version.DwgVersion.R14) {
            throw new UnsupportedOperationException("no standard layout for " + v + " yet");
        }
        R2000FileLayout l = new R2000FileLayout();
        l.headerBytes = new byte[] {0, 0, 0, 0, 0, 0x0A, 1};
        l.applicationVersion = 31;
        l.standardMaintenance = 125;
        l.standard = true;
        l.locatorOrder = new int[] {0, 1, 2, 3, 4};
        l.secondHeaderRecords = 5;
        l.secondHeaderBits = 44;
        l.secondHeaderBytes = new byte[] {0x07, (byte) 0xDF, 0x47, (byte) 0x80, 0x10, 0x50};
        l.secondHeaderPadding = 0xF;
        for (Kind k : new Kind[] {Kind.FILE_HEADER, Kind.IMAGE, Kind.HEADER_VARIABLES, Kind.CLASSES}) {
            l.parts.add(new Part(k, null));
        }
        l.parts.add(new Part(Kind.BYTES, new byte[] {(byte) 0xCA, 0x0D, 0, 0}));
        for (Kind k : new Kind[] {Kind.OBJECTS, Kind.OBJECT_MAP, Kind.SECOND_HEADER, Kind.TEMPLATE}) {
            l.parts.add(new Part(k, null));
        }
        return l;
    }

    /** Whether this is {@link #standard()}, not the layout of a file. */
    boolean standard;

    public boolean isStandard() { return standard; }

    /** The application version of the file header (0x11). */
    public int applicationVersion() { return applicationVersion; }

    /** The number of section-locator records of the file header. */
    public int locatorCount() { return locatorOrder.length; }

    /**
     * The AuxHeader (§27) as read, or null: the source of its fields that the drawing does not
     * have (the writer takes the others from the drawing).
     */
    public byte[] auxHeader() {
        for (Part p : parts) {
            if (p.kind == Kind.AUX_HEADER) {
                return p.bytes;
            }
        }
        return null;
    }

    /**
     * Reads the layout of {@code file}. {@code objects} are the start, end and handle of every
     * object (from the object map), {@code secondHeader} the start of the second header.
     */
    public static R2000FileLayout read(byte[] file, List<long[]> objects, long secondHeader, int[] headerUpdate) {
        R2000FileLayout layout = new R2000FileLayout();
        layout.headerUpdate = headerUpdate;
        layout.headerBytes = Arrays.copyOfRange(file, 6, 13);
        layout.applicationVersion = file[0x11] & 0xFF;
        int count = le32(file, 0x15);
        layout.locatorOrder = new int[count];
        List<long[]> found = new ArrayList<>();              // start, end, kind ordinal
        found.add(new long[] {0, 0x19 + 9L * count + 2 + 16, Kind.FILE_HEADER.ordinal()});
        for (int i = 0; i < count; i++) {
            int at = 0x19 + 9 * i;
            int number = file[at] & 0xFF;
            layout.locatorOrder[i] = number;
            long seeker = le32(file, at + 1) & 0xFFFFFFFFL;
            long size = le32(file, at + 5) & 0xFFFFFFFFL;
            Kind kind = kindOf(number);
            if (size > 0 && kind != null) {
                found.add(new long[] {seeker, seeker + size, kind.ordinal()});
            }
        }
        long image = le32(file, 0x0D) & 0xFFFFFFFFL;
        if (image > 0 && image + 20 <= file.length) {
            long size = le32(file, (int) image + 16) & 0xFFFFFFFFL;
            found.add(new long[] {image, image + 16 + 4 + size + 16, Kind.IMAGE.ordinal()});
        }
        if (secondHeader > 0) {
            long size = le32(file, (int) secondHeader + 16) & 0xFFFFFFFFL;
            found.add(new long[] {secondHeader, secondHeader + 16 + size + 16, Kind.SECOND_HEADER.ordinal()});
            R2000SecondHeader.readKept(file, (int) secondHeader, layout);
        }
        long first = Long.MAX_VALUE;
        long last = -1;
        List<long[]> sorted = new ArrayList<>(objects);
        sorted.sort((a, b) -> Long.compare(a[0], b[0]));
        for (long[] o : sorted) {
            if (last >= 0 && o[0] > last && o.length > 2) {
                layout.objectGaps.put(o[2], Arrays.copyOfRange(file, (int) last, (int) o[0]));
            }
            first = Math.min(first, o[0]);
            last = Math.max(last, o[1]);
        }
        if (last > 0) {
            found.add(new long[] {first, last, Kind.OBJECTS.ordinal()});
        }
        found.sort((a, b) -> Long.compare(a[0], b[0]));
        long at = 0;
        for (long[] p : found) {
            if (p[0] > at) {
                layout.parts.add(new Part(Kind.BYTES, Arrays.copyOfRange(file, (int) at, (int) p[0])));
            }
            Kind kind = Kind.values()[(int) p[2]];
            byte[] kept = kind == Kind.AUX_HEADER ? Arrays.copyOfRange(file, (int) p[0], (int) p[1]) : null;
            if (kind == Kind.OBJECT_FREE_SPACE) {
                layout.freeSpaceFirst = le32(file, (int) p[0]);
                layout.freeSpaceObjectCount = le32(file, (int) p[0] + 4) & 0xFFFFFFFFL;
                layout.freeSpaceUpdate = new int[] {le32(file, (int) p[0] + 8), le32(file, (int) p[0] + 12)};
                layout.freeSpaceTail = Arrays.copyOfRange(file, (int) p[0] + 20, (int) p[1]);
            }
            layout.parts.add(new Part(kind, kept));
            at = Math.max(at, p[1]);
        }
        if (at < file.length) {
            layout.parts.add(new Part(Kind.BYTES, Arrays.copyOfRange(file, (int) at, file.length)));
        }
        return layout;
    }

    /** The parts of section-locator record {@code number} (§3.2.6). */
    static Kind kindOf(int number) {
        switch (number) {
            case 0: return Kind.HEADER_VARIABLES;
            case 1: return Kind.CLASSES;
            case 2: return Kind.OBJECT_MAP;
            case 3: return Kind.OBJECT_FREE_SPACE;
            case 4: return Kind.TEMPLATE;
            case 5: return Kind.AUX_HEADER;
            default: return null;
        }
    }

    static int le32(byte[] b, int at) {
        return (b[at] & 0xFF) | (b[at + 1] & 0xFF) << 8 | (b[at + 2] & 0xFF) << 16 | (b[at + 3] & 0xFF) << 24;
    }
}
