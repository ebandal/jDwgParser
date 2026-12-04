package io.dwg.format.r2007;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.dwg.core.util.Lz77Decompressor;
import io.dwg.core.util.R2007Crc;
import io.dwg.core.util.R2007Lz77Compressor;
import io.dwg.core.util.R2007Random;
import io.dwg.core.util.ReedSolomon;
import io.dwg.core.util.ReedSolomonDecoder;

/**
 * How an R2007 file arranged its container (spec chapter 5): the meta data, the file header, the
 * pages in file order, the page map and the section map. {@link #write} puts sections into this
 * arrangement again. A page whose data is unchanged keeps its bytes; another one is written
 * anew: compressed ({@link R2007Lz77Compressor}; stored as it is when that is not shorter, as
 * §5.3 and §5.4 allow), its checksum and CRC computed, Reed-Solomon encoded. The maps and the file header are written anew when what they
 * hold changed.
 *
 * <p>Found on the 19 R2007 samples (see doc/records, decision 20):
 * <ul>
 *   <li>Data page checksum (§5.4.1): of the page's uncompressed data, seed the file's CRC seed (0
 *       in all files); page CRC: mirrored, of the stored data, seed UpdateSeed1(CRC seed,
 *       length). All 312 pages.</li>
 *   <li>System pages: both CRCs mirrored with UpdateSeed1(CRC seed, length); repeat count and
 *       page size as §5.3 says. File header: check data, checking sequence (normal CRC, seed
 *       UpdateSeed1(0, 16)), compressed data CRC (normal, UpdateSeed2(0, length)) and header
 *       CRC (normal, UpdateSeed2(0, 0x110)) as §5.2.1 says.</li>
 *   <li>The 64-bit random values of §5.11 (check data, encoded seeds) are not those the
 *       specification's generator gives from RandomSeed: they are drawn from it all the same. The
 *       encoded seeds decode to the CRC seed whatever the random bits.</li>
 *   <li>Pages are not split at the section's maximum size, and the page size field of the
 *       section map is not their size: a section written again keeps its pages' offsets and
 *       sizes where it can.</li>
 *   <li>Pages of encoding 1 (preview, summary information, application information, file
 *       dependencies) are not laid out as §5.13.1 says: the data, then the parity of each code
 *       word in turn, then fill ({@link #dataPage1}).</li>
 *   <li>The "random bytes" of §5.13 and §5.2.1 (the last code word of a page, the end of a page,
 *       the file header after its copies) are the padding table of §5.11 made from RandomSeed,
 *       from its start, in all the samples; interleaved pages are padded to 0x20 with it too (not
 *       with zeros as §5.4 says).</li>
 * </ul>
 */
public final class R2007FileLayout implements io.dwg.format.common.SectionContainer {

    private static final int HEADER_AT = 0x80;
    private static final int HEADER_SIZE = 0x400;
    private static final int PAGES_AT = 0x480;
    private static final int FIELDS_SIZE = 0x110;
    private static final int ENCODED_SIZE = 0x3D8;

    /** A page of the file, in file order. */
    static final class Page {
        long id;
        long size;
        byte[] bytes;
    }

    /** A page of a section (§5.2, the section map). */
    static final class Entry {
        long offset;
        long size;
        long id;
        long uncompressed;
        long compressed;
        long checksum;
        long crc;
        byte[] plain;               // the page's data, uncompressed
        byte[] stored;              // a page written anew: its data as stored (compressed or not)
    }

    /** A section of the section map. */
    static final class Section {
        long dataSize;
        long maxSize;
        long encryption;
        long hash;
        long unknown;
        long encoding;
        byte[] name;
        String nameText;
        List<Entry> entries = new ArrayList<>();
    }

    byte[] meta;
    byte[] header;
    byte[] fields;
    final List<Page> pages = new ArrayList<>();
    final List<Section> sections = new ArrayList<>();
    byte[] pageMapPlain;
    byte[] sectionMapPlain;
    /** Whether the maps written from what was read are the maps of the file (needed to write them anew). */
    boolean mapsRoundTrip;

    private long freeSpaceTimeOffset;
    /** A layout not read from a file ({@link #standard}): new data pages take the ids from 3 on. */
    private long nextId = -1;
    /** For {@link #standard}: the order of the sections' pages in the file. */
    private List<String> pageOrder;
    /** Where the data of each section's first page went in the last {@link #write}. */
    private final Map<String, Long> dataAddresses = new HashMap<>();

    private R2007FileLayout() {
    }

    /**
     * The layout of an R2007 file for a drawing not read from one, for the sections of
     * {@code data}: the sections, their properties (maximum size, encoding, hash code: those of
     * the specification's table in §5.2, which all 19 R2007 samples have) and the order of their
     * pages as in the samples, without AcDb:AppInfo, AcDb:AppInfoHistory and AcDb:FileDepList
     * (as {@link io.dwg.format.r2004.R2004FileLayout#standard}). Meta data (§5.2): maintenance
     * {@code maintenance}, 3 at 0x0C, the application version 0x1F, 0x08 at 0x11 and again at 0x16,
     * 0x80 at 0x28, 2 at 0x34 (most samples). Page ids as in the samples: the data pages from 3,
     * then the section map and its copy, the page map and its copy 4 and 5 after the section
     * map. The fields of the file header the samples all have (§5.2: 0x70, 0x20, 0x40, 0xF800, 4,
     * 1, 0x60100, CRC seed 0); {@code randomSeed} for §5.11.
     */
    public static R2007FileLayout standard(int codePage, int maintenance, long randomSeed, Map<String, byte[]> data) {
        R2007FileLayout l = new R2007FileLayout();
        l.meta = new byte[HEADER_AT];
        byte[] id = "AC1021".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(id, 0, l.meta, 0, id.length);
        l.meta[0x0B] = (byte) maintenance;
        l.meta[0x0C] = 3;
        l.meta[0x11] = 0x1F;
        l.meta[0x12] = 0x08;
        l.meta[0x13] = (byte) codePage;
        l.meta[0x14] = (byte) (codePage >> 8);
        l.meta[0x16] = 0x1F;
        l.meta[0x17] = 0x08;
        set32(l.meta, 0x28, 0x80);
        set32(l.meta, 0x34, 2);
        // name, maximum size, encoding, hash code; in the order of the section map
        Object[][] list = {
            {"AcDb:FileDepList", 0x80L, 1L, 0x6C4205CAL},
            {"AcDb:Preview", 0x400L, 1L, 0x40AA0473L}, {"AcDb:SummaryInfo", 0x80L, 1L, 0x717A060FL},
            {"AcDb:RevHistory", 0x1000L, 4L, 0x60A205B3L}, {"AcDb:AcDbObjects", 0xF800L, 4L, 0x674C05A9L},
            {"AcDb:ObjFreeSpace", 0xF800L, 4L, 0x77E2061FL}, {"AcDb:Template", 0x400L, 4L, 0x4A1404CEL},
            {"AcDb:Handles", 0xF800L, 4L, 0x3F6E0450L}, {"AcDb:Classes", 0xF800L, 4L, 0x3F54045FL},
            {"AcDb:AuxHeader", 0x800L, 4L, 0x54F0050AL}, {"AcDb:Header", 0x800L, 4L, 0x32B803D9L},
            {"", 0xF800L, 4L, 0L},
        };
        long pages = 0;
        for (Object[] x : list) {
            if (x[0].equals("AcDb:FileDepList") && data.get("AcDb:FileDepList") == null) {
                continue;               // only with the data of one (chapter 17: optional)
            }
            Section s = new Section();
            s.nameText = (String) x[0];
            s.name = s.nameText.isEmpty() ? new byte[0] : (s.nameText + "\0").getBytes(StandardCharsets.UTF_16LE);
            s.maxSize = (Long) x[1];
            s.encoding = (Long) x[2];
            s.hash = (Long) x[3];
            // AcDb:FileDepList: encryption 2 in all 18 samples that have it, its data stored as it is
            s.encryption = s.nameText.equals("AcDb:FileDepList") ? 2 : 0;
            l.sections.add(s);
            byte[] d = data.get(s.nameText);
            if (d != null && d.length > 0) {
                pages += s.encoding == 1 ? 1 : (d.length + s.maxSize - 1) / s.maxSize;
            }
        }
        l.pageOrder = Arrays.asList("AcDb:SummaryInfo", "AcDb:Preview", "AcDb:FileDepList", "AcDb:RevHistory", "AcDb:AcDbObjects",
                "AcDb:ObjFreeSpace", "AcDb:Template", "AcDb:Handles", "AcDb:Classes", "AcDb:AuxHeader", "AcDb:Header", "");
        long last = 2 + pages;
        long sm = last + 1;
        long pm = last + 5;
        l.fields = new byte[FIELDS_SIZE];
        set(l.fields, 0x00, 0x70);
        set(l.fields, 0x30, pm + 1);
        set(l.fields, 0x40, pm);
        set(l.fields, 0x68, pm + 1);
        set(l.fields, 0x70, 0x20);
        set(l.fields, 0x78, 0x40);
        set(l.fields, 0x88, 0xF800);
        set(l.fields, 0x90, 4);
        set(l.fields, 0x98, 1);
        set(l.fields, 0xA0, l.sections.size());
        set(l.fields, 0xB8, sm + 1);
        set(l.fields, 0xC0, sm);
        set(l.fields, 0xE8, 0x60100);
        set(l.fields, 0x100, randomSeed);
        l.header = new byte[HEADER_SIZE];
        for (long pid : new long[] {pm, pm + 1, sm, sm + 1}) {
            l.pages.add(page(pid, new byte[pid >= pm ? 0x400 : 0]));
        }
        l.nextId = 2;
        l.mapsRoundTrip = true;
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

    @Override public long freeSpaceTimeOffset() { return freeSpaceTimeOffset; }
    @Override public void setFreeSpaceTimeOffset(long ms) { this.freeSpaceTimeOffset = ms; }

    // ------------------------------------------------------------------------------------
    // reading
    // ------------------------------------------------------------------------------------

    public static R2007FileLayout read(byte[] file) throws Exception {
        R2007FileLayout l = new R2007FileLayout();
        l.meta = Arrays.copyOf(file, HEADER_AT);
        l.header = Arrays.copyOfRange(file, HEADER_AT, HEADER_AT + HEADER_SIZE);
        l.fields = headerFields(l.header);
        long at = PAGES_AT;
        byte[] pm = systemData(file, PAGES_AT + l.f(0x38), l.f(0x50), l.f(0x58), l.f(0x18));
        l.pageMapPlain = pm;
        Map<Long, Page> byId = new HashMap<>();
        for (int p = 0; p + 16 <= pm.length; p += 16) {
            Page page = new Page();
            page.size = le64(pm, p);
            page.id = le64(pm, p + 8);
            page.bytes = Arrays.copyOfRange(file, (int) at, (int) (at + page.size));
            l.pages.add(page);
            byId.put(page.id, page);
            at += page.size;
        }
        Page sm = byId.get(l.f(0xC0));
        byte[] map = systemData(sm.bytes, 0, l.f(0xB0), l.f(0xC8), l.f(0xD8));
        l.sectionMapPlain = map;
        int p = 0;
        while (p + 64 <= map.length) {
            Section s = new Section();
            s.dataSize = le64(map, p);
            s.maxSize = le64(map, p + 8);
            s.encryption = le64(map, p + 16);
            s.hash = le64(map, p + 24);
            long nameLength = le64(map, p + 32);
            s.unknown = le64(map, p + 40);
            s.encoding = le64(map, p + 48);
            long count = le64(map, p + 56);
            p += 64;
            s.name = Arrays.copyOfRange(map, p, (int) (p + nameLength));
            String name = new String(s.name, StandardCharsets.UTF_16LE);
            s.nameText = name.indexOf('\0') >= 0 ? name.substring(0, name.indexOf('\0')) : name;
            p += (int) nameLength;
            for (long i = 0; i < count; i++) {
                Entry e = new Entry();
                e.offset = le64(map, p);
                e.size = le64(map, p + 8);
                e.id = le64(map, p + 16);
                e.uncompressed = le64(map, p + 24);
                e.compressed = le64(map, p + 32);
                e.checksum = le64(map, p + 40);
                e.crc = le64(map, p + 48);
                p += 56;
                Page page = byId.get(e.id);
                e.plain = page == null ? new byte[(int) e.uncompressed] : pageData(page.bytes, e, s.encoding);
                s.entries.add(e);
            }
            l.sections.add(s);
        }
        l.mapsRoundTrip = Arrays.equals(l.sectionMap(), map) && Arrays.equals(l.pageMap(l.pages), pm);
        return l;
    }

    /** The 0x110 bytes of the file header data (§5.2): RS data, then stored or decompressed. */
    private static byte[] headerFields(byte[] header) throws Exception {
        byte[] d = ReedSolomonDecoder.deinterleave(Arrays.copyOf(header, ENCODED_SIZE), 3, ReedSolomon.SYSTEM.k);
        int length = (int) le64(d, 0x18);
        if (length > 0) {
            return new Lz77Decompressor().decompress(Arrays.copyOfRange(d, 0x20, 0x20 + length), FIELDS_SIZE);
        }
        return Arrays.copyOfRange(d, 0x20, 0x20 - length);
    }

    /** The data of a system page (§5.3) at {@code at} of {@code b}. */
    private static byte[] systemData(byte[] b, long at, long compressed, long size, long repeat) throws Exception {
        long aligned = (compressed + 7) & -8L;
        int blocks = (int) ((aligned * repeat + ReedSolomon.SYSTEM.k - 1) / ReedSolomon.SYSTEM.k);
        byte[] encoded = Arrays.copyOfRange(b, (int) at, (int) at + blocks * ReedSolomon.N);
        byte[] data = ReedSolomonDecoder.deinterleave(encoded, blocks, ReedSolomon.SYSTEM.k);
        if (compressed < size) {
            return new Lz77Decompressor().decompress(Arrays.copyOf(data, (int) compressed), (int) size);
        }
        return Arrays.copyOf(data, (int) size);
    }

    /** The uncompressed data of a data page (§5.4). */
    private static byte[] pageData(byte[] page, Entry e, long encoding) throws Exception {
        long aligned = (e.compressed + 7) & -8L;
        int blocks = (int) ((aligned + ReedSolomon.DATA.k - 1) / ReedSolomon.DATA.k);
        byte[] data = encoding == 1 ? Arrays.copyOf(page, blocks * ReedSolomon.DATA.k)
                : ReedSolomonDecoder.deinterleave(page, blocks, ReedSolomon.DATA.k);
        if (e.compressed < e.uncompressed) {
            return new Lz77Decompressor().decompress(Arrays.copyOf(data, (int) e.compressed), (int) e.uncompressed);
        }
        return Arrays.copyOf(data, (int) e.uncompressed);
    }

    private long f(int at) {
        return le64(fields, at);
    }

    /** The names of the sections, in the order of the section map. */
    public List<String> sectionNames() {
        List<String> names = new ArrayList<>();
        for (Section s : sections) {
            names.add(s.nameText);
        }
        return names;
    }

    /** The data of section {@code name} as the file had it, or null. */
    @Override
    public byte[] sectionData(String name) {
        for (Section s : sections) {
            if (s.nameText.equals(name)) {
                byte[] out = new byte[(int) s.dataSize];
                for (Entry e : s.entries) {
                    int n = (int) Math.min(e.plain.length, out.length - e.offset);
                    if (n > 0) {
                        System.arraycopy(e.plain, 0, out, (int) e.offset, n);
                    }
                }
                return out;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------------------------
    // writing
    // ------------------------------------------------------------------------------------

    /**
     * The file with {@code data} (section name → its data) in this layout; sections not in
     * {@code data} keep the data they had.
     */
    @Override
    public byte[] write(Map<String, byte[]> data) {
        return write(data, false);
    }

    /** As {@link #write(Map)}; with {@code anew} the sections in {@code data} are written anew also when unchanged. */
    public byte[] write(Map<String, byte[]> data, boolean anew) {
        R2007Random random = new R2007Random(f(0x100));
        long crcSeed = f(0xF0);
        long maxId = 0;
        for (Page p : pages) {
            maxId = Math.max(maxId, Math.abs(p.id));
        }
        Map<Long, Page> byId = new HashMap<>();
        for (Page p : pages) {
            byId.put(p.id, p);
        }
        // the sections: their pages where they were, new pages after the section's last page
        if (nextId >= 0) {
            maxId = nextId;                                    // a standard layout: the data pages from 3
        }
        List<Page> out = new ArrayList<>(pages);
        List<Section> written = new ArrayList<>();
        boolean changed = false;
        List<Section> order = new ArrayList<>(sections);
        if (pageOrder != null) {
            order.sort(java.util.Comparator.comparingInt((Section s) -> pageOrder.indexOf(s.nameText)));
        }
        for (Section s : order) {
            byte[] content = data.containsKey(s.nameText) ? data.get(s.nameText) : null;
            if (content == null || (!anew && Arrays.equals(content, sectionData(s.nameText)))) {
                written.add(s);
                continue;
            }
            // encryption 2 (AcDb:FileDepList, "meaning unknown" in chapter 17) leaves the data of
            // its stored pages as they are: the samples settled it (18 of 18 R2007 files)
            if ((s.encoding != 4 && s.encoding != 1) || (s.encryption != 0 && !(s.encryption == 2 && s.encoding == 1))) {
                throw new UnsupportedOperationException("the R2007 section " + s.nameText
                        + " (encoding " + s.encoding + ", encryption " + s.encryption + ") is not written anew yet");
            }
            if (!mapsRoundTrip) {
                throw new UnsupportedOperationException("the maps of this R2007 file are not understood well enough to write them anew");
            }
            changed = true;
            if (s.encoding == 1) {
                // one page with all the data, stored as it is (as all the samples' pages of encoding 1)
                Section n = copy(s);
                n.dataSize = content.length;
                n.entries.clear();
                if (content.length > n.maxSize) {
                    int unit = s.nameText.equals("AcDb:Preview") ? 0x400 : 0x80;
                    n.maxSize = (content.length + unit - 1L) / unit * unit;
                }
                long id = s.entries.isEmpty() ? ++maxId : s.entries.get(0).id;
                Entry e = entry(id, 0, n.maxSize, content, crcSeed, false);
                Page fresh = dataPage1(e, random);
                if (s.entries.isEmpty()) {
                    out.add(sectionMapIndex(out), fresh);
                } else {
                    out.set(out.indexOf(byId.get(id)), fresh);
                    for (Entry old : s.entries.subList(1, s.entries.size())) {
                        out.remove(byId.get(old.id));
                    }
                }
                n.entries.add(e);
                written.add(n);
                continue;
            }
            Section n = copy(s);
            n.dataSize = content.length;
            n.entries.clear();
            long offset = 0;
            Page after = null;
            for (Entry old : s.entries) {
                if (offset >= content.length) {
                    out.remove(byId.get(old.id));          // the data has become shorter
                    continue;
                }
                long length = old == s.entries.get(s.entries.size() - 1) ? content.length - offset
                        : Math.min(old.uncompressed, content.length - offset);
                byte[] plain = Arrays.copyOfRange(content, (int) offset, (int) (offset + length));
                Page page = byId.get(old.id);
                if (!anew && old.offset == offset && Arrays.equals(old.plain, plain)) {
                    n.entries.add(old);
                } else {
                    Entry e = entry(old.id, offset, Math.max(old.size, length), plain, crcSeed);
                    Page fresh = dataPage(e, random);
                    out.set(out.indexOf(page), fresh);
                    page = fresh;
                    n.entries.add(e);
                }
                after = page;
                offset += length;
            }
            while (offset < content.length) {                // more data than pages: new pages after the last
                long length = Math.min(s.maxSize, content.length - offset);
                byte[] plain = Arrays.copyOfRange(content, (int) offset, (int) (offset + length));
                Entry e = entry(++maxId, offset, Math.max(s.maxSize, length), plain, crcSeed);
                Page fresh = dataPage(e, random);
                out.add(after == null ? sectionMapIndex(out) : out.indexOf(after) + 1, fresh);
                after = fresh;
                n.entries.add(e);
                offset += length;
            }
            written.add(n);
        }
        if (!changed) {
            return file(out, meta, header);
        }
        // the section map in its order
        List<Section> inMapOrder = new ArrayList<>();
        for (Section s : sections) {
            for (Section w : written) {
                if (w.nameText.equals(s.nameText)) {
                    inMapOrder.add(w);
                }
            }
        }
        written = inMapOrder;
        List<Section> keep = new ArrayList<>(sections);
        sections.clear();
        sections.addAll(written);
        byte[] sectionMap;
        try {
            sectionMap = sectionMap();
        } finally {
            sections.clear();
            sections.addAll(keep);
        }
        byte[] f = fields.clone();
        // the section map and its copy
        long smId = f(0xC0);
        long sm2Id = f(0xB8);
        Page smOld = byId.get(smId);
        SystemPage sm = systemPage(sectionMap, smOld.size, crcSeed, random);
        Page sm1 = page(smId, sm.bytes);
        Page sm2 = page(sm2Id, sm.bytes);
        out.set(out.indexOf(smOld), sm1);
        out.set(out.indexOf(byId.get(sm2Id)), sm2);
        set(f, 0xA8, sm.crcPlain);
        set(f, 0xB0, sm.storedLength);
        set(f, 0xC8, sectionMap.length);
        set(f, 0xD0, sm.crcStored);
        set(f, 0xD8, sm.repeat);
        // the page map and its copy (their sizes are in the map: kept while the map fits)
        long pmId = f(0x40);
        long pm2Id = f(0x30);
        Page pmOld = byId.get(pmId);
        // the page map holds its own size: the page as it was while 16 bytes per page fit it twice
        // (§5.3.1), otherwise the size of §5.3.1
        long pmSize = pmOld.size;
        long mapLength = 16L * out.size();
        if ((pmSize / ReedSolomon.N) * ReedSolomon.SYSTEM.k < mapLength) {
            long a = (mapLength * 2 + ReedSolomon.SYSTEM.k - 1) / ReedSolomon.SYSTEM.k * ReedSolomon.N;
            pmSize = a < 0x400 ? 0x400 : (a + 0x1F) & -0x20L;
        }
        out.set(out.indexOf(pmOld), page(pmId, new byte[(int) pmSize]));
        out.set(out.indexOf(byId.get(pm2Id)), page(pm2Id, new byte[(int) pmSize]));
        byte[] pageMap = pageMap(out);
        SystemPage pm = systemPage(pageMap, pmSize, crcSeed, random);
        for (int i = 0; i < out.size(); i++) {
            if (out.get(i).id == pmId || out.get(i).id == pm2Id) {
                out.set(i, page(out.get(i).id, pm.bytes));
            }
        }
        if (pm.bytes.length != pmSize) {
            throw new IllegalStateException("the page map does not fit its page");
        }
        set(f, 0x10, pm.crcStored);
        set(f, 0x18, pm.repeat);
        set(f, 0x50, pm.storedLength);
        set(f, 0x58, pageMap.length);
        set(f, 0x80, pm.crcPlain);
        long position = PAGES_AT;
        long pageMapAt = -1;
        long pageMap2At = -1;
        long last = 0;
        for (Page p : out) {
            if (p.id == pmId) pageMapAt = position;
            if (p.id == pm2Id) pageMap2At = position;
            position += p.bytes.length;
            last = Math.max(last, Math.abs(p.id));
        }
        set(f, 0x08, position + HEADER_SIZE);
        set(f, 0x28, pageMap2At - PAGES_AT);
        set(f, 0x38, pageMapAt - PAGES_AT);
        set(f, 0x48, position - PAGES_AT);
        set(f, 0x60, out.size());
        set(f, 0x68, Math.max(last, f(0x68)));
        // §5.2.1.1: the encoded seeds
        set(f, 0xE0, random.encode((int) crcSeed));
        set(f, 0x20, random.encode((int) crcSeed));
        byte[] newHeader = header(f, crcSeed, random);
        byte[] newMeta = meta.clone();
        long[] at = addresses(out);
        dataAddresses.clear();
        for (Section s : written) {
            long first = firstPage(s.nameText, written, at, out);
            if (first >= 0) {
                dataAddresses.put(s.nameText, first);
            }
        }
        String[] names = {"AcDb:Preview", "AcDb:SummaryInfo", "AcDb:AppInfo"};
        int[] fieldsAt = {0x0D, 0x20, 0x2C};
        for (int i = 0; i < names.length; i++) {
            long first = firstPage(names[i], written, at, out);
            if (first >= 0) {
                set32(newMeta, fieldsAt[i], first);
            }
        }
        return file(out, newMeta, newHeader);
    }

    private static Section copy(Section s) {
        Section n = new Section();
        n.dataSize = s.dataSize;
        n.maxSize = s.maxSize;
        n.encryption = s.encryption;
        n.hash = s.hash;
        n.unknown = s.unknown;
        n.encoding = s.encoding;
        n.name = s.name;
        n.nameText = s.nameText;
        n.entries.addAll(s.entries);
        return n;
    }

    private int sectionMapIndex(List<Page> out) {
        long smId = f(0xC0);
        for (int i = 0; i < out.size(); i++) {
            if (out.get(i).id == smId) {
                return i;
            }
        }
        return out.size();
    }

    private static Page page(long id, byte[] bytes) {
        Page p = new Page();
        p.id = id;
        p.size = bytes.length;
        p.bytes = bytes;
        return p;
    }

    private static long[] addresses(List<Page> out) {
        long[] at = new long[out.size()];
        long position = PAGES_AT;
        for (int i = 0; i < out.size(); i++) {
            at[i] = position;
            position += out.get(i).bytes.length;
        }
        return at;
    }

    private static long firstPage(String name, List<Section> sections, long[] at, List<Page> out) {
        for (Section s : sections) {
            if (s.nameText.equals(name)) {
                for (Entry e : s.entries) {
                    if (e.offset == 0) {
                        for (int i = 0; i < out.size(); i++) {
                            if (out.get(i).id == e.id) {
                                return at[i];
                            }
                        }
                    }
                }
            }
        }
        return -1;
    }

    private static byte[] file(List<Page> out, byte[] meta, byte[] header) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(meta, 0, meta.length);
        b.write(header, 0, header.length);
        for (Page p : out) {
            b.write(p.bytes, 0, p.bytes.length);
        }
        b.write(header, 0, header.length);              // the copy at the end (§5.2.1.8)
        return b.toByteArray();
    }

    /**
     * A data page entry for {@code plain} (§5.4): compressed when that makes it shorter, the
     * checksum of the data, the CRC of what is stored.
     */
    private static Entry entry(long id, long offset, long size, byte[] plain, long crcSeed) {
        return entry(id, offset, size, plain, crcSeed, true);
    }

    private static Entry entry(long id, long offset, long size, byte[] plain, long crcSeed, boolean compress) {
        Entry e = new Entry();
        e.id = id;
        e.offset = offset;
        e.size = size;
        e.plain = plain;
        byte[] compressed = compress ? R2007Lz77Compressor.compress(plain) : null;
        e.stored = compressed != null ? compressed : plain;
        e.uncompressed = plain.length;
        e.compressed = e.stored.length;
        e.checksum = R2007Crc.checksum(crcSeed, plain, 0, plain.length);
        e.crc = R2007Crc.mirrored(R2007Crc.updateSeed1(crcSeed, e.stored.length), e.stored, 0, e.stored.length);
        return e;
    }

    /**
     * The bytes of a data page of encoding 4 (§5.4): the data padded with zeros to 8 bytes, the
     * last code word filled with random bytes (§5.13.2), interleaved code words, random bytes to
     * the next 0x20.
     */
    private static Page dataPage(Entry e, R2007Random random) {
        int aligned = (int) ((e.compressed + 7) & -8L);
        int k = ReedSolomon.DATA.k;
        int blocks = (aligned + k - 1) / k;
        byte[] data = new byte[blocks * k];
        System.arraycopy(e.stored, 0, data, 0, e.stored.length);
        fill(data, aligned, random);
        byte[] encoded = ReedSolomon.DATA.encode(data, blocks, true);
        byte[] bytes = Arrays.copyOf(encoded, (encoded.length + 0x1F) & -0x20);
        fill(bytes, encoded.length, random);
        return page(e.id, bytes);
    }

    /**
     * The bytes of a data page of encoding 1, not interleaved (not as §5.13.1 says; found on the
     * 94 such pages of the samples): the data padded to 8 bytes with zeros (A bytes), then the 4
     * parity bytes of each code word in turn (code word i: the data bytes 251 i .. 251 i + 250,
     * the last one filled from the padding table), then the padding table up to the page's
     * length, the page size of the section map plus 4 bytes per 251 of it, to 0x20.
     */
    private static Page dataPage1(Entry e, R2007Random random) {
        int aligned = (int) ((e.compressed + 7) & -8L);
        int k = ReedSolomon.DATA.k;
        int blocks = (aligned + k - 1) / k;
        byte[] data = Arrays.copyOf(e.stored, blocks * k);
        Arrays.fill(data, (int) e.compressed, aligned, (byte) 0);
        fill(data, aligned, random);
        long length = Math.max((e.size + 4 * ((e.size + k - 1) / k) + 0x1F) & -0x20L,
                (aligned + 4L * blocks + 0x1F) & -0x20L);
        byte[] bytes = new byte[(int) length];
        System.arraycopy(data, 0, bytes, 0, aligned);
        for (int b = 0; b < blocks; b++) {
            System.arraycopy(ReedSolomon.DATA.parity(data, b * k), 0, bytes, aligned + 4 * b, 4);
        }
        fill(bytes, aligned + 4 * blocks, random);
        return page(e.id, bytes);
    }

    /** A system page (§5.3) and what the file header says of it. */
    private static final class SystemPage {
        byte[] bytes;
        long crcPlain;
        long crcStored;
        long repeat;
        int storedLength;
    }

    /**
     * {@code plain} as a system page of {@code size} bytes (§5.3): compressed when that makes it
     * shorter, padded with zeros to 8 bytes, repeated as often as it fits, the last code word
     * filled with random bytes, interleaved code words, random bytes to the end of the page. A
     * page too small for the data gets the size of §5.3.1.
     */
    private static SystemPage systemPage(byte[] plain, long size, long crcSeed, R2007Random random) {
        SystemPage s = new SystemPage();
        s.crcPlain = R2007Crc.mirrored(R2007Crc.updateSeed1(crcSeed, plain.length), plain, 0, plain.length);
        byte[] compressed = R2007Lz77Compressor.compress(plain);
        byte[] stored = compressed != null ? compressed : plain;
        s.storedLength = stored.length;
        s.crcStored = R2007Crc.mirrored(R2007Crc.updateSeed1(crcSeed, stored.length), stored, 0, stored.length);
        int aligned = (stored.length + 7) & -8;
        int k = ReedSolomon.SYSTEM.k;
        if ((size / ReedSolomon.N) * k < aligned) {
            long a = ((long) aligned * 2 + k - 1) / k * ReedSolomon.N;
            size = a < 0x400 ? 0x400 : (a + 0x1F) & -0x20L;
        }
        s.repeat = (size / ReedSolomon.N) * k / aligned;
        int length = (int) (s.repeat * aligned);
        int blocks = (length + k - 1) / k;
        byte[] data = new byte[blocks * k];
        for (int r = 0; r < s.repeat; r++) {
            System.arraycopy(stored, 0, data, r * aligned, stored.length);
        }
        fill(data, length, random);
        byte[] encoded = ReedSolomon.SYSTEM.encode(data, blocks, true);
        s.bytes = Arrays.copyOf(encoded, (int) size);
        fill(s.bytes, encoded.length, random);
        return s;
    }

    /**
     * The file header page (§5.2.1): the fields with their CRC, compressed (or, when that is not
     * shorter, stored with the negative length), the checking sequence, the block padded with
     * random bytes to 8 and repeated in 3 × 239 bytes, RS encoded, random bytes to 0x3D8, the
     * check data.
     */
    private static byte[] header(byte[] f, long crcSeed, R2007Random random) {
        // §5.2.1.1.5 check data
        long r1 = random.next();
        long r2 = random.next();
        long encodedSeed = random.encode((int) crcSeed);
        long[] nb = new long[8];
        nb[0] = rotate(r1, r2);
        nb[1] = rotate(nb[0], nb[0]);
        nb[2] = rotate(r2, nb[1]);
        nb[3] = rotate(nb[2], nb[2]);
        nb[4] = rotate(r1, nb[3]);
        nb[5] = rotate(nb[4], nb[4]);
        nb[6] = rotate(nb[5], nb[5]);
        nb[7] = rotate(nb[6], nb[6]);
        long normal = R2007Crc.normal(~r2, bytes(nb), 0, 64);
        long[] mb = new long[8];
        mb[0] = rotate(r1, r2);
        mb[1] = rotate(normal, mb[0]);
        mb[2] = rotate(r2, mb[1]);
        mb[3] = rotate(normal, mb[2]);
        mb[4] = rotate(r1, mb[3]);
        mb[5] = rotate(normal, mb[4]);
        mb[6] = rotate(r2, mb[5]);
        mb[7] = rotate(mb[6], mb[6]);
        long mirrored = R2007Crc.mirrored(~r1, bytes(mb), 0, 64);
        set(f, 0xF8, random.encode((int) crcSeed));     // §5.2.1.1.6
        set(f, 0x108, 0);
        set(f, 0x108, R2007Crc.normal(R2007Crc.updateSeed2(0, FIELDS_SIZE), f, 0, FIELDS_SIZE));
        // §5.2.1.3: compressed when shorter
        byte[] compressed = R2007Lz77Compressor.compress(f);
        byte[] stored = compressed != null ? compressed : f;
        long dataCrc = R2007Crc.normal(R2007Crc.updateSeed2(0, stored.length), stored, 0, stored.length);
        // §5.2.1.4 checking sequence
        long s0 = random.next();
        long[] seq = {s0, rotate(s0, s0)};
        long seqCrc = R2007Crc.normal(R2007Crc.updateSeed1(0, 16), bytes(seq), 0, 16);
        // §5.2.1.5 the block, repeated
        int k = ReedSolomon.SYSTEM.k;
        byte[] block = new byte[(0x20 + stored.length + 7) & -8];
        set(block, 0, seqCrc);
        set(block, 8, s0);
        set(block, 0x10, dataCrc);
        set32(block, 0x18, compressed != null ? stored.length : -FIELDS_SIZE);
        System.arraycopy(stored, 0, block, 0x20, stored.length);   // padded to 8 with zeros
        byte[] buffer = new byte[3 * k];
        int copies = buffer.length / block.length;
        for (int i = 0; i < copies; i++) {
            System.arraycopy(block, 0, buffer, i * block.length, block.length);
        }
        fill(buffer, copies * block.length, random);
        byte[] page = new byte[HEADER_SIZE];
        byte[] encoded = ReedSolomon.SYSTEM.encode(buffer, 3, true);
        System.arraycopy(encoded, 0, page, 0, encoded.length);
        fill(page, encoded.length, random);
        long[] check = {normal, mirrored, r1, r2, encodedSeed};
        System.arraycopy(bytes(check), 0, page, ENCODED_SIZE, 40);
        return page;
    }

    private static long rotate(long value, long control) {
        int shift = (int) (control & 0x1F);
        return shift == 0 ? value : (value << shift) | (value >>> (64 - shift));
    }

    /**
     * The fill of §5.11 from {@code from} to the end of {@code b}: the padding table, from its
     * start (and again from its start after its 0x200 bytes). The samples fill so wherever the
     * specification says random bytes: the last code word of a page, the end of a page, the file
     * header after its copies.
     */
    private static void fill(byte[] b, int from, R2007Random random) {
        byte[] padding = random.padding();
        for (int i = from; i < b.length; i++) {
            b[i] = padding[(i - from) % padding.length];
        }
    }

    /** The section map (§5.2) of {@link #sections}. */
    private byte[] sectionMap() {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (Section s : sections) {
            put(b, s.dataSize, s.maxSize, s.encryption, s.hash, s.name.length, s.unknown, s.encoding, s.entries.size());
            b.write(s.name, 0, s.name.length);
            for (Entry e : s.entries) {
                put(b, e.offset, e.size, e.id, e.uncompressed, e.compressed, e.checksum, e.crc);
            }
        }
        return b.toByteArray();
    }

    /** The page map (§5.2): size and id of each page, in file order. */
    private static byte[] pageMap(List<Page> out) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (Page p : out) {
            put(b, p.bytes == null ? p.size : p.bytes.length, p.id);
        }
        return b.toByteArray();
    }

    private static void put(ByteArrayOutputStream b, long... values) {
        for (long v : values) {
            for (int k = 0; k < 8; k++) {
                b.write((int) (v >>> (8 * k)));
            }
        }
    }

    private static byte[] bytes(long[] values) {
        byte[] b = new byte[8 * values.length];
        for (int i = 0; i < values.length; i++) {
            set(b, 8 * i, values[i]);
        }
        return b;
    }

    static long le64(byte[] b, int at) {
        long v = 0;
        for (int i = 7; i >= 0; i--) {
            v = v << 8 | (b[at + i] & 0xFF);
        }
        return v;
    }

    private static void set(byte[] b, int at, long v) {
        for (int k = 0; k < 8; k++) {
            b[at + k] = (byte) (v >>> (8 * k));
        }
    }

    private static void set32(byte[] b, int at, long v) {
        for (int k = 0; k < 4; k++) {
            b[at + k] = (byte) (v >>> (8 * k));
        }
    }
}
