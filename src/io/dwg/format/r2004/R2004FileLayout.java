package io.dwg.format.r2004;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.dwg.core.util.CrcCalculator;
import io.dwg.core.util.R2004Lz77Compressor;
import io.dwg.core.util.R2004Lz77Decompressor;

/**
 * How an R2004-family file arranged its container (spec chapter 4): the file header, the pages
 * in file order with their compressed data and filling, the section page map and the section
 * map. {@link #write} puts sections into this arrangement again: a page whose data is unchanged
 * keeps its compressed bytes (the specification does not say which matches the compressor
 * chooses, so they could not be made again), other pages are compressed anew; the maps, the
 * addresses and the checksums follow from the pages.
 *
 * <p>Found on the 50 R2004–R2018 samples where the specification is silent or differs:
 * <ul>
 *   <li>Data page header (§4.6): the start offset is 8 bytes (0x10); at 0x18 is the header
 *       checksum (of the 32 bytes with 0 there, seeded with the data checksum), at 0x1C the
 *       data checksum (of the compressed data, seed 0); 0x0C holds the page's size in the file,
 *       not its decompressed size. All 1433 data pages agree.</li>
 *   <li>System pages (§4.3): the checksum is of the 20 header bytes (checksum 0, seed 0), then of
 *       the compressed data seeded with it (100 of 100). The 20 bytes after the data are the
 *       header again with sizes and checksum 0.</li>
 *   <li>A compressed page always holds the section's maximum page size (0x7400) of data, the end
 *       of the last page padded with zeros.</li>
 *   <li>Pages are padded to 0x20 bytes with the magic sequence of §4.1 from its start; after a
 *       system page also with other bytes, kept as they are.</li>
 *   <li>The second copy of the file header data (at 0x34) comes right after the page map's data
 *       (and its 20 bytes after the data), inside the size the page map gives its own page, and
 *       ends the file.</li>
 *   <li>The 64 bytes of a section name are kept: after the name they hold left-over bytes.</li>
 * </ul>
 */
public final class R2004FileLayout implements io.dwg.format.common.SectionContainer {

    static final int DATA_PAGE = 0x4163043b;
    static final int PAGE_MAP = 0x41630e3b;
    static final int SECTION_MAP = 0x4163003b;
    private static final int PAGE_HEADER = 0x20;
    private static final int SYSTEM_HEADER = 0x14;
    private static final int HEADER_DATA = 0x6C;
    /** Fields of the plain header that hold the address of a section's first page + 0x20. */
    private static final int[] ADDRESS_FIELDS = {0x0D, 0x20, 0x24, 0x2C, 0x30};

    /** A page of the file, in file order. */
    static final class Page {
        int number;                 // < 0: a gap
        long size;                  // in the file (the page map's size)
        int[] gap;                  // parent, left, right, 0 of a gap
        int section = -1;           // data page: the section id
        long start;                 // data page: start offset in the section
        byte[] data;                // data page: the compressed (or stored) data
        byte[] plain;               // data page: the data decompressed (compressed pages: the maximum page size)
        byte[] bytes;               // system page or gap: the bytes in the file
        byte[] filling;             // data page: the bytes after the data up to the next page
    }

    /** A section of the section map (§4.5). */
    static final class Section {
        long size;
        int maxPage;
        int unknown;
        int compressed;             // 1 stored, 2 compressed
        int id;
        int encrypted;
        byte[] name = new byte[64];
        String nameText;
    }

    byte[] plain;                   // 0x00–0x80
    byte[] headerData;              // the 0x6C bytes at 0x80, decrypted
    byte[] headerTail;              // 0xEC–0x100
    final List<Page> pages = new ArrayList<>();
    final List<Section> sections = new ArrayList<>();
    final Map<Integer, String> addressFields = new HashMap<>();
    int[] sectionMapHeader = new int[5];
    byte[] pageMapPlain;
    byte[] sectionMapPlain;
    int pageMapNumber;
    int sectionMapNumber;
    byte[] trailing = new byte[0];
    /** For a layout not read from a file: the order of the pages of sections, by name. */
    List<String> pageOrder;
    /** Whether this is {@link #standard}: stored sections get a page size from their data. */
    boolean standard;
    /**
     * The time in the object free space (§21) minus TDUPDATE, in milliseconds, as the file had
     * them: 0 in the R2004–R2013 samples, one hour in most R2018 ones (universal time, it seems;
     * the header variables do not have it). Set by the reader.
     */
    private long freeSpaceTimeOffset;

    @Override public long freeSpaceTimeOffset() { return freeSpaceTimeOffset; }
    @Override public void setFreeSpaceTimeOffset(long ms) { this.freeSpaceTimeOffset = ms; }

    /** Where the data of each section's first page went in the last {@link #write}. */
    private final Map<String, Long> dataAddresses = new HashMap<>();

    private R2004FileLayout() {
    }

    /**
     * The layout of an R2004 file for a drawing not read from one: the sections, their ids and
     * properties and the order of their pages as in the 22 R2004 samples (where they agree), but
     * without the sections AcDb:AppInfo, AcDb:AppInfoHistory and AcDb:FileDepList, which tell
     * which application wrote the file and which files it used (the specification calls AppInfo
     * optional, 5 samples have no FileDepList): an R2004 file without them is not yet checked
     * against AutoCAD.
     *
     * <p>File header (§4.1): {@code maintenance} at 0x0B, 3 at 0x0C (22 of 22), the application
     * version 0x1F, 0x08 at 0x11 and again at 0x16 (15 of 22; the specification has 3 zero bytes
     * at 0x15), {@code codePage} at 0x13, 0x80 at 0x28, 2 at 0x34 (15 of 22; the specification has
     * zeros from 0x2C). Header data: the constants of §4.1, the other fields from the pages. The
     * 0x14 bytes before 0x100 are those of all 22 samples. Section map header (§4.5): the number
     * of sections, 2, 0x7400, 0, the number of sections (22 of 22). Page numbers: the data pages
     * from 1, the section map 3 and the page map 4 after the last (22 of 22).
     */
    public static R2004FileLayout standard(int codePage, int maintenance) {
        return standard(io.dwg.core.version.DwgVersion.R2004, codePage, maintenance);
    }

    /**
     * As {@link #standard(int, int)}, for R2004, R2010, R2013 or R2018 (spec chapters 6–8: the
     * container of R2004). The sections, ids and page order of the samples are those of R2004
     * (R2013+ samples also have AcDb:AcDsPrototype_1b, which 2 R2018 samples do not: not written).
     * File header: 0x11, 0x12 and 0x16, 0x17 the values most samples of the version have (R2010
     * 15 of 18, R2013 15 of 19: 0x1F, 0x08 twice; R2018: 0x21 and the maintenance version (19 of 19), 0 and 0), 0x34 2
     * (R2018: 0).
     */
    public static R2004FileLayout standard(io.dwg.core.version.DwgVersion version, int codePage, int maintenance) {
        return standard(version, codePage, maintenance, false);
    }

    /**
     * As {@link #standard(io.dwg.core.version.DwgVersion, int, int)}, with an AcDb:FileDepList
     * section when {@code fileDepList} (chapter 17): as in all samples that have one, first in the
     * section map after the unnamed section, stored, encrypted 2, its page after the preview's
     * (where AppInfo and AppInfoHistory would be); id 11, the one after the others here (the
     * samples have 13 or 14, after AppInfo and AppInfoHistory).
     */
    public static R2004FileLayout standard(io.dwg.core.version.DwgVersion version, int codePage, int maintenance,
            boolean fileDepList) {
        return standard(version, codePage, maintenance, fileDepList, false);
    }

    /**
     * As {@link #standard(io.dwg.core.version.DwgVersion, int, int, boolean)}, with an
     * AcDb:AcDsPrototype_1b section (chapter 24) when {@code dataStorage}: as in all 38 R2013 and
     * R2018 samples, compressed, not encrypted, pages of 0x7400, in the section map after the
     * FileDepList (or the unnamed section) and its pages after the FileDepList's (36 of 38); id 11,
     * the FileDepList's then 12 (in the samples the FileDepList's id is one more than its).
     */
    public static R2004FileLayout standard(io.dwg.core.version.DwgVersion version, int codePage, int maintenance,
            boolean fileDepList, boolean dataStorage) {
        R2004FileLayout l = new R2004FileLayout();
        l.standard = true;
        l.plain = new byte[0x80];
        boolean r2018 = version.from(io.dwg.core.version.DwgVersion.R2018);
        String code = version == io.dwg.core.version.DwgVersion.R2004 ? "AC1018"
                : version == io.dwg.core.version.DwgVersion.R2010 ? "AC1024"
                : version == io.dwg.core.version.DwgVersion.R2013 ? "AC1027" : "AC1032";
        byte[] id = code.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(id, 0, l.plain, 0, id.length);
        l.plain[0x0B] = (byte) maintenance;
        l.plain[0x0C] = 3;
        l.plain[0x11] = (byte) (r2018 ? 0x21 : 0x1F);
        l.plain[0x12] = (byte) (r2018 ? maintenance : 0x08);    // R2018: the maintenance version (19 of 19 samples, 99 of 99 copies AutoCAD saves now)
        l.plain[0x13] = (byte) codePage;
        l.plain[0x14] = (byte) (codePage >> 8);
        l.plain[0x16] = (byte) (r2018 ? 0 : 0x1F);
        l.plain[0x17] = (byte) (r2018 ? 0 : 0x08);
        set32(l.plain, 0x28, 0x80);
        set32(l.plain, 0x34, r2018 ? 0 : 2);
        l.headerData = new byte[HEADER_DATA];
        byte[] fileId = "AcFssFcAJMB".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(fileId, 0, l.headerData, 0, fileId.length);
        set32(l.headerData, 0x10, 0x6C);
        set32(l.headerData, 0x14, 0x04);
        set32(l.headerData, 0x24, 1);
        set32(l.headerData, 0x44, 0x20);
        set32(l.headerData, 0x48, 0x80);
        set32(l.headerData, 0x4C, 0x40);
        l.headerTail = new byte[] {
            (byte) 0xF8, 0x46, 0x6A, 0x04, (byte) 0x96, 0x73, 0x0E, (byte) 0xD9, 0x16, 0x2F,
            0x67, 0x68, (byte) 0xD4, (byte) 0xF7, 0x4A, 0x4A, (byte) 0xD0, 0x57, 0x68, 0x76,
        };
        // name, id, compressed (2) or stored (1); in the order of the section map
        List<Object[]> sections = new ArrayList<>(java.util.Arrays.asList(new Object[][] {
            {"", 0, 2},
            {"AcDb:Preview", 10, 1}, {"AcDb:SummaryInfo", 9, 1}, {"AcDb:RevHistory", 8, 2},
            {"AcDb:AcDbObjects", 7, 2}, {"AcDb:ObjFreeSpace", 6, 2}, {"AcDb:Template", 5, 2},
            {"AcDb:Handles", 4, 2}, {"AcDb:Classes", 3, 2}, {"AcDb:AuxHeader", 2, 2}, {"AcDb:Header", 1, 2},
        }));
        if (fileDepList) {
            sections.add(1, new Object[] {"AcDb:FileDepList", dataStorage ? 12 : 11, 1});
        }
        if (dataStorage) {
            sections.add(fileDepList ? 2 : 1, new Object[] {"AcDb:AcDsPrototype_1b", 11, 2});
        }
        for (Object[] x : sections) {
            Section s = new Section();
            s.nameText = (String) x[0];
            byte[] n = s.nameText.getBytes(StandardCharsets.US_ASCII);
            System.arraycopy(n, 0, s.name, 0, n.length);
            s.id = (Integer) x[1];
            s.compressed = (Integer) x[2];
            s.maxPage = 0x7400;
            s.unknown = 1;
            s.encrypted = s.nameText.equals("AcDb:FileDepList") ? 2 : 0;
            l.sections.add(s);
        }
        l.sectionMapHeader = new int[] {sections.size(), 2, 0x7400, 0, sections.size()};
        l.sectionMapNumber = 3;
        l.pageMapNumber = 4;
        l.pageOrder = java.util.Arrays.asList("AcDb:SummaryInfo", "AcDb:Preview", "AcDb:FileDepList", "AcDb:AcDsPrototype_1b", "AcDb:RevHistory",
                "AcDb:AcDbObjects", "AcDb:ObjFreeSpace", "AcDb:Template", "AcDb:Handles", "AcDb:Classes",
                "AcDb:AuxHeader", "AcDb:Header");
        l.addressFields.put(0x0D, "AcDb:Preview");
        l.addressFields.put(0x20, "AcDb:SummaryInfo");
        return l;
    }

    /**
     * The address of the data of section {@code name}'s first page in the file the last
     * {@link #write} made (the preview's images give their file addresses, §14.2); -1 when the
     * section had no page.
     */
    public long dataAddress(String name) {
        Long at = dataAddresses.get(name);
        return at == null ? -1 : at;
    }

    /** The names of the sections, in the order of the section map. */
    public List<String> sectionNames() {
        List<String> names = new ArrayList<>();
        for (Section s : sections) {
            names.add(s.nameText);
        }
        return Collections.unmodifiableList(names);
    }

    /** The data of section {@code name} as the file had it (its size), or null. */
    @Override
    public byte[] sectionData(String name) {
        for (Section s : sections) {
            if (s.nameText.equals(name)) {
                byte[] out = new byte[(int) s.size];
                for (Page p : pages) {
                    if (p.section == s.id && p.plain != null && p.start < out.length) {
                        System.arraycopy(p.plain, 0, out, (int) p.start, (int) Math.min(p.plain.length, out.length - p.start));
                    }
                }
                return out;
            }
        }
        return null;
    }

    /** Reads the layout of {@code file}; throws when the file is not laid out as chapter 4 says. */
    public static R2004FileLayout read(byte[] file) {
        R2004FileLayout l = new R2004FileLayout();
        l.plain = Arrays.copyOf(file, 0x80);
        l.headerData = crypt(file, 0x80);
        l.headerTail = Arrays.copyOfRange(file, 0x80 + HEADER_DATA, 0x100);
        long pageMapAt = le64(l.headerData, 0x54) + 0x100;
        l.pageMapNumber = le32(l.headerData, 0x50);
        l.sectionMapNumber = le32(l.headerData, 0x5C);
        l.pageMapPlain = systemData(file, (int) pageMapAt, PAGE_MAP);
        long second = le64(l.headerData, 0x34);

        long address = 0x100;
        byte[] m = l.pageMapPlain;
        for (int p = 0; p + 8 <= m.length; ) {
            Page page = new Page();
            page.number = le32(m, p);
            page.size = le32(m, p + 4) & 0xFFFFFFFFL;
            p += 8;
            if (page.number < 0) {
                page.gap = new int[] {le32(m, p), le32(m, p + 4), le32(m, p + 8), le32(m, p + 12)};
                p += 16;
            }
            int at = (int) address;
            int end = (int) Math.min(file.length, address + page.size);
            if (p + 8 > m.length) {
                end = (int) second;                 // the second header data follows the last page's data
            }
            if (page.number > 0 && page.number != l.pageMapNumber && page.number != l.sectionMapNumber
                    && at + PAGE_HEADER <= file.length && (le32(file, at) ^ (0x4164536b ^ at)) == DATA_PAGE) {
                int mask = 0x4164536b ^ at;
                int[] h = new int[8];
                for (int k = 0; k < 8; k++) {
                    h[k] = le32(file, at + 4 * k) ^ mask;
                }
                page.section = h[1];
                page.start = (h[4] & 0xFFFFFFFFL) | ((long) h[5] << 32);
                page.data = Arrays.copyOfRange(file, at + PAGE_HEADER, at + PAGE_HEADER + h[2]);
                page.filling = Arrays.copyOfRange(file, at + PAGE_HEADER + h[2], end);
            } else {
                page.bytes = Arrays.copyOfRange(file, at, end);
            }
            l.pages.add(page);
            address += page.size;
        }
        l.trailing = Arrays.copyOfRange(file, (int) Math.min(file.length, second + HEADER_DATA), file.length);

        for (Page p : l.pages) {
            if (p.number == l.sectionMapNumber) {
                l.sectionMapPlain = systemData(p.bytes, 0, SECTION_MAP);
            }
        }
        if (l.sectionMapPlain == null) {
            throw new IllegalStateException("no section map page");
        }
        byte[] sm = l.sectionMapPlain;
        for (int i = 0; i < 5; i++) {
            l.sectionMapHeader[i] = le32(sm, 4 * i);
        }
        Map<Integer, Section> byId = new HashMap<>();
        int p = 20;
        for (int i = 0; i < l.sectionMapHeader[0]; i++) {
            Section s = new Section();
            s.size = le64(sm, p);
            int count = le32(sm, p + 8);
            s.maxPage = le32(sm, p + 12);
            s.unknown = le32(sm, p + 16);
            s.compressed = le32(sm, p + 20);
            s.id = le32(sm, p + 24);
            s.encrypted = le32(sm, p + 28);
            System.arraycopy(sm, p + 32, s.name, 0, 64);
            int n = 0;
            while (n < 64 && s.name[n] != 0) {
                n++;
            }
            s.nameText = new String(s.name, 0, n, StandardCharsets.US_ASCII);
            p += 0x60 + 16 * count;                 // the pages are known from the page headers
            l.sections.add(s);
            byId.put(s.id, s);
        }
        R2004Lz77Decompressor lz = new R2004Lz77Decompressor();
        for (Page page : l.pages) {
            Section s = page.data == null ? null : byId.get(page.section);
            if (s == null) {
                continue;
            }
            page.plain = s.compressed == 2 ? lz.decompress(page.data, s.maxPage) : page.data;
        }
        for (int field : ADDRESS_FIELDS) {
            long value = le32(l.plain, field) & 0xFFFFFFFFL;
            long at = 0x100;
            for (Page page : l.pages) {
                if (value != 0 && at + PAGE_HEADER == value && page.data != null && page.start == 0 && byId.containsKey(page.section)) {
                    l.addressFields.put(field, byId.get(page.section).nameText);
                }
                at += page.size;
            }
        }
        return l;
    }

    /**
     * The file with {@code data} (section name → its data) in this layout; sections not in
     * {@code data} keep the data they had.
     */
    @Override
    public byte[] write(Map<String, byte[]> data) {
        // the data pages, section by section, where the section's first page was
        Map<Integer, Section> byId = new HashMap<>();
        for (Section s : sections) {
            byId.put(s.id, s);
        }
        Map<Integer, byte[]> content = new HashMap<>();
        for (Section s : sections) {
            content.put(s.id, data.containsKey(s.nameText) ? data.get(s.nameText) : sectionData(s.nameText));
            if (standard && s.compressed == 1) {
                // a stored section has one page of its size rounded up: to 0x400 for the
                // preview, to 0x80 for the others (22 of 22 samples)
                int unit = s.nameText.equals("AcDb:Preview") ? 0x400 : 0x80;
                s.maxPage = (int) Math.max(unit, (content.get(s.id).length + unit - 1L) / unit * unit);
            }
        }
        Map<Integer, List<Page>> oldPages = new HashMap<>();
        for (Page p : pages) {
            if (p.data != null) {
                oldPages.computeIfAbsent(p.section, k -> new ArrayList<>()).add(p);
            }
        }
        List<Page> out = new ArrayList<>();
        java.util.Set<Integer> placed = new java.util.HashSet<>();
        Page sectionMapPage = null;
        Page pageMapPage = null;
        Page newSectionMap = new Page();
        Page newPageMap = new Page();
        // a section's pages where its pages were, one for one; more after its last page
        Map<Integer, List<Page>> newPages = new HashMap<>();
        Map<Integer, Integer> seen = new HashMap<>();
        for (Page p : pages) {
            if (p.data != null) {
                Section s = byId.get(p.section);
                if (placed.add(p.section)) {
                    newPages.put(s.id, pagesOf(s, content.get(s.id), oldPages.get(s.id)));
                }
                List<Page> mine = newPages.get(s.id);
                int k = seen.merge(s.id, 1, Integer::sum) - 1;
                boolean lastOld = k == oldPages.get(s.id).size() - 1;
                for (int j = k; j < mine.size() && (j == k || lastOld); j++) {
                    out.add(mine.get(j));
                }
            } else if (p.number == sectionMapNumber) {
                sectionMapPage = p;
                out.add(newSectionMap);
            } else if (p.number == pageMapNumber) {
                pageMapPage = p;
                out.add(newPageMap);
            } else {
                out.add(p);                           // a gap, or a page the layout does not know
            }
        }
        if (!out.contains(newSectionMap)) {
            out.add(newSectionMap);
        }
        if (!out.contains(newPageMap)) {
            out.add(newPageMap);
        }
        // sections that had no pages: before the section map
        List<Section> rest = new ArrayList<>(sections);
        if (pageOrder != null) {
            rest.sort(java.util.Comparator.comparingInt((Section s) -> pageOrder.indexOf(s.nameText) < 0
                    ? Integer.MAX_VALUE : pageOrder.indexOf(s.nameText)));
        }
        for (Section s : rest) {
            if (placed.add(s.id)) {
                out.addAll(out.indexOf(newSectionMap), pagesOf(s, content.get(s.id), Collections.<Page>emptyList()));
            }
        }
        // numbers: the data pages in file order from 1, the maps as far after the last as before
        int number = 0;
        int lastDataBefore = 0;
        for (Page p : pages) {
            if (p.data != null) {
                lastDataBefore = Math.max(lastDataBefore, p.number);
            }
        }
        for (Page p : out) {
            if (p.data != null) {
                p.number = ++number;
            }
        }
        int newSectionMapNumber = number + (sectionMapNumber - lastDataBefore);
        int newPageMapNumber = number + (pageMapNumber - lastDataBefore);

        // the section map
        ByteArrayOutputStream sm = new ByteArrayOutputStream();
        put32(sm, sections.size());
        for (int i = 1; i < 4; i++) {
            put32(sm, sectionMapHeader[i]);
        }
        put32(sm, sectionMapHeader[4] == sectionMapHeader[0] ? sections.size() : sectionMapHeader[4]);
        for (Section s : sections) {
            List<Page> ps = new ArrayList<>();
            for (Page p : out) {
                if (p.data != null && p.section == s.id) {
                    ps.add(p);
                }
            }
            put64(sm, content.get(s.id).length);
            put32(sm, ps.size());
            put32(sm, s.maxPage);
            put32(sm, s.unknown);
            put32(sm, s.compressed);
            put32(sm, s.id);
            put32(sm, s.encrypted);
            sm.write(s.name, 0, 64);
            for (Page p : ps) {
                put32(sm, p.number);
                put32(sm, p.data.length);
                put64(sm, p.start);
            }
        }
        Page section = systemPage(SECTION_MAP, sm.toByteArray(), sectionMapPlain, sectionMapPage);
        newSectionMap.bytes = section.bytes;
        newSectionMap.size = section.size;
        newSectionMap.number = newSectionMapNumber;

        // the page map, which has its own size in it: the size the layout had while the data
        // fits (the 20 bytes after the data may lie past it), otherwise the data's size
        newPageMap.number = newPageMapNumber;
        newPageMap.size = pageMapPage == null ? 0 : pageMapPage.size;
        for (int attempt = 0; attempt < 8; attempt++) {
            ByteArrayOutputStream pm = new ByteArrayOutputStream();
            for (Page p : out) {
                put32(pm, p.number);
                put32(pm, (int) p.size);
                if (p.gap != null) {
                    for (int g : p.gap) {
                        put32(pm, g);
                    }
                }
            }
            Page map = systemPage(PAGE_MAP, pm.toByteArray(), pageMapPlain, pageMapPage);
            newPageMap.bytes = map.bytes;
            long needed = map.bytes.length - SYSTEM_HEADER;
            if (needed <= newPageMap.size) {
                break;
            }
            newPageMap.size = padded(needed);
        }

        // the file; the second copy of the header data follows the last page's data
        ByteArrayOutputStream f = new ByteArrayOutputStream();
        f.write(new byte[0x100], 0, 0x100);
        Map<Integer, Long> firstPage = new HashMap<>();
        int gaps = 0;
        int count = 0;
        int maxNumber = 0;
        long pageMapAt = 0;
        long lastEnd = 0;
        for (int i = 0; i < out.size(); i++) {
            Page p = out.get(i);
            long at = f.size();
            if (p.data != null) {
                firstPage.putIfAbsent(p.section, at);
                f.write(dataPageHeader(p, (int) at), 0, PAGE_HEADER);
                f.write(p.data, 0, p.data.length);
                if (i < out.size() - 1) {
                    f.write(p.filling, 0, p.filling.length);
                }
            } else {
                f.write(p.bytes, 0, p.bytes.length);
                long shortBy = at + p.size - f.size();
                if (i < out.size() - 1 && shortBy > 0) {
                    byte[] fill = magic((int) shortBy);      // a page map given more room than its data needs
                    f.write(fill, 0, fill.length);
                }
            }
            if (p == newPageMap) {
                pageMapAt = at;
            }
            if (p.number < 0) {
                gaps++;
            } else {
                count++;
            }
            maxNumber = Math.max(maxNumber, p.number);
            lastEnd = at + p.size;
        }
        long secondAt = f.size();
        Page last = out.get(out.size() - 1);

        byte[] h = headerData.clone();
        set32(h, 0x28, last.number);
        set64(h, 0x2C, lastEnd - 0x100);
        set64(h, 0x34, secondAt);
        set32(h, 0x3C, gaps);
        set32(h, 0x40, count);
        set32(h, 0x50, newPageMapNumber);
        set64(h, 0x54, pageMapAt - 0x100);
        set32(h, 0x5C, newSectionMapNumber);
        set32(h, 0x60, maxNumber);
        set32(h, 0x68, 0);
        set32(h, 0x68, new CrcCalculator.Crc32Calculator().calculate(h, 0));
        byte[] encrypted = crypt(h, 0);
        f.write(encrypted, 0, encrypted.length);
        f.write(trailing, 0, trailing.length);

        byte[] file = f.toByteArray();
        dataAddresses.clear();
        for (Section s : sections) {
            if (firstPage.containsKey(s.id)) {
                dataAddresses.put(s.nameText, firstPage.get(s.id) + PAGE_HEADER);
            }
        }
        System.arraycopy(plain, 0, file, 0, 0x80);
        for (Map.Entry<Integer, String> e : addressFields.entrySet()) {
            Long at = null;
            for (Section s : sections) {
                if (s.nameText.equals(e.getValue())) {
                    at = firstPage.get(s.id);
                }
            }
            set32(file, e.getKey(), at == null ? 0 : (int) (at + PAGE_HEADER));
        }
        System.arraycopy(encrypted, 0, file, 0x80, HEADER_DATA);
        System.arraycopy(headerTail, 0, file, 0x80 + HEADER_DATA, headerTail.length);
        return file;
    }

    /**
     * The pages of section {@code s} holding {@code data}: one per maximum page size, but none
     * for parts that hold zeros only (§4.5); a page the layout had with the same data keeps its
     * bytes.
     */
    private static List<Page> pagesOf(Section s, byte[] data, List<Page> old) {
        List<Page> out = new ArrayList<>();
        for (long start = 0; start < data.length; start += s.maxPage) {
            int n = (int) Math.min(s.maxPage, data.length - start);
            byte[] plain = Arrays.copyOfRange(data, (int) start, (int) start + n);
            Page before = null;
            if (old != null) {
                for (Page p : old) {
                    if (p.start == start) {
                        before = p;
                    }
                }
            }
            if (before == null && zeros(plain)) {
                continue;
            }
            Page p = new Page();
            p.section = s.id;
            p.start = start;
            if (s.compressed == 2) {
                p.plain = Arrays.copyOf(plain, s.maxPage);
                if (before != null && Arrays.equals(before.plain, p.plain)) {
                    p.data = before.data;
                    p.filling = before.filling;
                } else {
                    p.data = R2004Lz77Compressor.compress(p.plain);
                }
            } else {
                // stored: the bytes after the section's end as they were
                byte[] stored = before != null && before.data.length >= n ? before.data.clone() : new byte[Math.max(n, s.maxPage)];
                System.arraycopy(plain, 0, stored, 0, n);
                p.plain = stored;
                p.data = stored;
                if (before != null && Arrays.equals(before.data, stored)) {
                    p.filling = before.filling;
                }
            }
            if (p.filling != null) {
                p.size = before.size;             // as it was (the file's last page has no filling)
            } else {
                p.filling = magic((int) (padded(PAGE_HEADER + p.data.length) - PAGE_HEADER - p.data.length));
                p.size = PAGE_HEADER + p.data.length + p.filling.length;
            }
            out.add(p);
        }
        return out;
    }

    /**
     * A system page holding {@code plain}: the layout's page when its data was the same, otherwise
     * the header, the compressed data, the header with sizes and checksum 0, and the filling.
     */
    private static Page systemPage(int type, byte[] plain, byte[] oldPlain, Page old) {
        Page p = new Page();
        if (old != null && Arrays.equals(plain, oldPlain)) {
            p.bytes = old.bytes;
            p.size = old.size;
            return p;
        }
        byte[] data = R2004Lz77Compressor.compress(plain);
        byte[] head = new byte[SYSTEM_HEADER];
        set32(head, 0, type);
        set32(head, 4, plain.length);
        set32(head, 8, data.length);
        set32(head, 12, 2);
        int sum = checksum(checksum(0, head, 0, SYSTEM_HEADER), data, 0, data.length);
        set32(head, 16, sum);
        byte[] tail = new byte[SYSTEM_HEADER];
        set32(tail, 0, type);
        set32(tail, 12, 2);
        int length = SYSTEM_HEADER + data.length + SYSTEM_HEADER;
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(head, 0, head.length);
        b.write(data, 0, data.length);
        b.write(tail, 0, tail.length);
        if (type != PAGE_MAP) {                     // the second header data follows the page map
            byte[] fill = magic((int) (padded(length) - length));
            b.write(fill, 0, fill.length);
        }
        p.bytes = b.toByteArray();
        p.size = padded(p.bytes.length);
        return p;
    }

    /** The 32 bytes before a data page's data, encrypted for its address (§4.6). */
    private static byte[] dataPageHeader(Page p, int at) {
        byte[] h = new byte[PAGE_HEADER];
        set32(h, 0, DATA_PAGE);
        set32(h, 4, p.section);
        set32(h, 8, p.data.length);
        set32(h, 12, (int) p.size);
        set64(h, 16, p.start);
        int dataSum = checksum(0, p.data, 0, p.data.length);
        set32(h, 28, dataSum);
        set32(h, 24, checksum(dataSum, h, 0, PAGE_HEADER));
        int mask = 0x4164536b ^ at;
        for (int k = 0; k < 8; k++) {
            set32(h, 4 * k, le32(h, 4 * k) ^ mask);
        }
        return h;
    }

    private static byte[] systemData(byte[] file, int at, int type) {
        if (le32(file, at) != type) {
            throw new IllegalStateException("no system page of type " + Integer.toHexString(type) + " at " + Integer.toHexString(at));
        }
        int size = le32(file, at + 4);
        int compressedSize = le32(file, at + 8);
        byte[] data = Arrays.copyOfRange(file, at + SYSTEM_HEADER, at + SYSTEM_HEADER + compressedSize);
        return le32(file, at + 12) == 2 ? new R2004Lz77Decompressor().decompress(data, size) : data;
    }

    /** The section page checksum of §4.2. */
    static int checksum(int seed, byte[] b, int at, int size) {
        long sum1 = seed & 0xFFFF;
        long sum2 = (seed >>> 16) & 0xFFFF;
        while (size != 0) {
            int chunk = Math.min(0x15B0, size);
            size -= chunk;
            for (int i = 0; i < chunk; i++) {
                sum1 += b[at++] & 0xFF;
                sum2 += sum1;
            }
            sum1 %= 0xFFF1;
            sum2 %= 0xFFF1;
        }
        return (int) ((sum2 << 16) | (sum1 & 0xFFFF));
    }

    /** The magic sequence of §4.1: bytes 16–23 of seed = seed * 0x343FD + 0x269EC3, from seed 1. */
    static byte[] magic(int n) {
        byte[] out = new byte[n];
        int seed = 1;
        for (int i = 0; i < n; i++) {
            seed = seed * 0x343FD + 0x269EC3;
            out[i] = (byte) (seed >>> 16);
        }
        return out;
    }

    /** The 0x6C bytes at {@code at} XORed with the magic sequence (§4.1). */
    private static byte[] crypt(byte[] b, int at) {
        byte[] m = magic(HEADER_DATA);
        byte[] out = new byte[HEADER_DATA];
        for (int i = 0; i < HEADER_DATA; i++) {
            out[i] = (byte) (b[at + i] ^ m[i]);
        }
        return out;
    }

    private static boolean zeros(byte[] b) {
        for (byte x : b) {
            if (x != 0) {
                return false;
            }
        }
        return true;
    }

    private static long padded(long n) {
        return (n + 0x1F) & ~0x1FL;
    }

    static int le32(byte[] b, int at) {
        return (b[at] & 0xFF) | (b[at + 1] & 0xFF) << 8 | (b[at + 2] & 0xFF) << 16 | (b[at + 3] & 0xFF) << 24;
    }

    static long le64(byte[] b, int at) {
        return (le32(b, at) & 0xFFFFFFFFL) | (long) le32(b, at + 4) << 32;
    }

    private static void set32(byte[] b, int at, int v) {
        b[at] = (byte) v;
        b[at + 1] = (byte) (v >> 8);
        b[at + 2] = (byte) (v >> 16);
        b[at + 3] = (byte) (v >> 24);
    }

    private static void set64(byte[] b, int at, long v) {
        set32(b, at, (int) v);
        set32(b, at + 4, (int) (v >>> 32));
    }

    private static void put32(ByteArrayOutputStream o, int v) {
        o.write(v);
        o.write(v >> 8);
        o.write(v >> 16);
        o.write(v >> 24);
    }

    private static void put64(ByteArrayOutputStream o, long v) {
        put32(o, (int) v);
        put32(o, (int) (v >>> 32));
    }
}
