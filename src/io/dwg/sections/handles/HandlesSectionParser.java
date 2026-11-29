package io.dwg.sections.handles;

import io.dwg.core.io.BitInput;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.io.SectionInputStream;
import io.dwg.core.version.DwgVersion;
import io.dwg.format.common.SectionType;
import io.dwg.sections.AbstractSectionParser;

/**
 * 스펙 §23 AcDb:Handles (Object Map) 섹션 파서.
 * 섹션을 RS 크기 단위 블록으로 읽어 handle↔offset 누적 합산.
 */
public class HandlesSectionParser extends AbstractSectionParser<HandleRegistry> {

    @Override
    public HandleRegistry parse(SectionInputStream stream, DwgVersion version) throws Exception {
        HandleRegistry registry = new HandleRegistry();

        if (version.until(io.dwg.core.version.DwgVersion.R14)) {
            BitInput input = stream.getBitInput();
            HandlesParsingUtil.parseHandlesBlocksR13(input, registry);
        } else {
            io.dwg.core.io.ByteBufferBitInput bitInput =
                new io.dwg.core.io.ByteBufferBitInput(stream.rawBytes());
            BitStreamReader reader = new BitStreamReader(bitInput, version);
            HandlesParsingUtil.parseHandlesPagesR2000(reader, registry);
        }

        return registry;
    }

    /** The longest section of the object map (spec §23.1), its size field included. */
    public static final int MAX_SECTION_SIZE = 2032;
    private static final int CRC_SEED = 0xC0C1;

    /**
     * Counterpart of {@link #parse} for R13–R2000 (spec §23.1): the handles in ascending order,
     * each as the handle's offset from the last (unsigned MC) and the location's offset from the
     * last (signed MC), in sections. Each section: its size (big-endian RS, the size field
     * included), the entries, CRC-16 (big-endian, seed 0xC0C1, over the size and the entries); the
     * last section is empty (size 2). The samples settled two points the spec leaves open (all 34
     * R2000 object maps come out the same only so): the offsets start from 0 again in each
     * section, and a new section begins once one has reached {@link #MAX_SECTION_SIZE} bytes, so
     * that its last entry may end a little past it (2033 and 2034 bytes in 7 files).
     */
    public static byte[] write(java.util.List<HandleEntry> entries) {
        return write(entries, null);
    }

    /**
     * {@link #write(java.util.List)} with the sections of a file: {@code counts} the number of
     * entries in each, as the file had them (one R13 file starts a section only past 2032 bytes,
     * one R14 file at a gap in the handles), or null for the rule above. Used only when they add
     * up to the entries.
     */
    public static byte[] write(java.util.List<HandleEntry> entries, int[] sectionCounts) {
        int[] counts = sectionCounts;
        if (counts != null) {
            long total = 0;
            for (int n : counts) {
                total += n;
            }
            if (total != entries.size() || counts.length == 0) {
                counts = null;
            }
        }
        int sectionIndex = 0;
        int inSection = 0;
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        java.io.ByteArrayOutputStream section = new java.io.ByteArrayOutputStream();
        long handle = 0;
        long location = 0;
        for (HandleEntry e : entries) {
            byte[] entry = concat(unsignedMc(e.handle() - handle), signedMc(e.offset() - location));
            if (counts != null ? inSection == counts[sectionIndex] && sectionIndex < counts.length - 1 : 2 + section.size() >= MAX_SECTION_SIZE) {
                flush(out, section.toByteArray());
                section.reset();
                handle = 0;
                location = 0;
                entry = concat(unsignedMc(e.handle()), signedMc(e.offset()));
                sectionIndex++;
                inSection = 0;
            }
            section.write(entry, 0, entry.length);
            inSection++;
            handle = e.handle();
            location = e.offset();
        }
        if (section.size() > 0) {
            flush(out, section.toByteArray());
        }
        flush(out, new byte[0]);
        return out.toByteArray();
    }

    private static void flush(java.io.ByteArrayOutputStream out, byte[] data) {
        byte[] s = new byte[2 + data.length];
        s[0] = (byte) (s.length >> 8);
        s[1] = (byte) s.length;
        System.arraycopy(data, 0, s, 2, data.length);
        int crc = io.dwg.core.util.Crc16.of(CRC_SEED, s, 0, s.length);
        out.write(s, 0, s.length);
        out.write(crc >> 8);
        out.write(crc);
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] c = java.util.Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, c, a.length, b.length);
        return c;
    }

    /** Unsigned modular char (spec §2.6): 7 bits a byte, low first, high bit: more follows. */
    static byte[] unsignedMc(long v) {
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        do {
            int b = (int) (v & 0x7F);
            v >>>= 7;
            o.write(v != 0 ? b | 0x80 : b);
        } while (v != 0);
        return o.toByteArray();
    }

    /** Signed modular char (spec §2.6): as unsigned, the 0x40 bit of the last byte the sign. */
    static byte[] signedMc(long v) {
        boolean negative = v < 0;
        long m = Math.abs(v);
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        while (true) {
            if (m < 0x40) {
                o.write((int) m | (negative ? 0x40 : 0));
                break;
            }
            o.write((int) (m & 0x7F) | 0x80);
            m >>>= 7;
        }
        return o.toByteArray();
    }

    /** The number of entries in each section of the object map {@code map} (as {@link #parse} reads it). */
    public static int[] sectionCounts(byte[] map) {
        java.util.List<Integer> counts = new java.util.ArrayList<>();
        int p = 0;
        while (p + 2 <= map.length) {
            int size = (map[p] & 0xFF) << 8 | (map[p + 1] & 0xFF);
            if (size <= 2 || p + size > map.length) {
                break;
            }
            int q = p + 2;
            int n = 0;
            while (q < p + size) {
                while ((map[q++] & 0x80) != 0) { }  // unsigned MC
                while ((map[q++] & 0x80) != 0) { }  // signed MC
                n++;
            }
            counts.add(n);
            p += size + 2;
        }
        return counts.stream().mapToInt(Integer::intValue).toArray();
    }

    @Override
    public String sectionName() {
        return SectionType.HANDLES.sectionName();
    }
}
