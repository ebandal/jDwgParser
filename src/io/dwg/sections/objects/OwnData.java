package io.dwg.sections.objects;

import java.util.ArrayList;
import java.util.List;

import io.dwg.core.io.BitStreamReader;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.ByteBufferBitInput;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.AbstractDwgObject;
import io.dwg.entities.DwgObject;

/**
 * The own data of objects of classes the specification does not describe, kept as bytes, put
 * into the form of another version where their layout is known from the samples: the texts go
 * from the data (T, up to R2004) to the string stream (TU, R2007+) or back, the other bits as
 * they were, and the fields a version adds after the others are added or dropped.
 *
 * <p>ACAD_MATERIAL (measured on the 383 materials of the samples: every one of R13-R2004 ends
 * where its data ends; R2007-R2018 have the same fields and then 20 more bits, or 140 in one
 * material):
 * <pre>
 *   TV name, TV description
 *   ambient: RC method, BD factor, BL color when the method is 1
 *   diffuse: the same, then a map; specular: the same, then a map
 *   BD (gloss), a map; BD (opacity), a map; a map; BD (refraction index), a map
 *   map: BD blend, RC, RC, RC, 16 BD (a matrix), RC source, TV file name when the source is 1
 *   R2007+: the added fields (most materials: 10101010010011111110)
 * </pre>
 * A material of R13-R2004 written as R2007+ gets the added fields most materials of the samples
 * have; one of R2007+ written as R2004 or earlier loses them (reported when they are not those).
 */
final class OwnData {

    private OwnData() {
    }

    /** The added R2007+ fields of most materials of the samples (219 of 236). */
    static final String MATERIAL_ADDED = "10101010010011111110";

    /** A part of the own data: bits to copy, a text, or the R2007+ added fields. */
    static final class Piece {
        long from = -1;
        long to = -1;
        String text;
        String added;               // as '0'/'1' characters
    }

    /** Whether the own data of {@code o} is put into the form of {@code to} by this class. */
    static boolean converts(DwgObject o, DwgVersion from, DwgVersion to) {
        if (from == null || from == to || !from.from(DwgVersion.R13) || ((AbstractDwgObject) o).rawData() == null) {
            return false;
        }
        String name = io.dwg.entities.concrete.DwgGenericEntity.classNameOf(o);
        if (name == null) {
            name = o.objectType().name();
        }
        if (!name.equals("ACAD_MATERIAL") || o instanceof io.dwg.entities.DwgEntity) {
            return false;
        }
        try {
            pieces(o, from, java.nio.charset.StandardCharsets.ISO_8859_1);
            return true;
        } catch (RuntimeException e) {
            return false;                   // not of the layout measured
        }
    }

    /** The own data of a material read from a {@code from} file, in parts. */
    static List<Piece> pieces(DwgObject o, DwgVersion from, java.nio.charset.Charset charset) {
        AbstractDwgObject x = (AbstractDwgObject) o;
        byte[] raw = x.rawData();
        ProxyWrapper.Parts p = ProxyWrapper.parse(raw, from, x.rawHandleStreamBits(), o.handle());
        BitStreamReader r = new BitStreamReader(new ByteBufferBitInput(raw), from);
        r.setTextCharset(charset);
        r.seek(p.dataFrom);
        BitStreamReader strings = null;
        if (from.usesUnicode() && p.stringsFrom >= 0) {
            strings = new BitStreamReader(new ByteBufferBitInput(raw), from);
            strings.seek(p.stringsFrom);
        }
        Material m = new Material(r, strings, from.usesUnicode(), p.dataTo);
        m.read();
        if (!from.usesUnicode()) {
            if (r.position() != p.dataTo) {
                throw new IllegalStateException("material data ends at " + r.position() + ", not " + p.dataTo);
            }
        } else {
            if (r.position() > p.dataTo) {
                throw new IllegalStateException("material data past its end");
            }
            Piece added = new Piece();
            StringBuilder b = new StringBuilder();
            for (long at = r.position(); at < p.dataTo; at++) {
                b.append(((raw[(int) (at >>> 3)] >>> (7 - (at & 7))) & 1) != 0 ? '1' : '0');
            }
            added.added = b.toString();
            m.pieces.add(added);
        }
        return m.pieces;
    }

    /** Reads a material's own data, noting the bits between the texts. */
    private static final class Material {
        final BitStreamReader r;
        final BitStreamReader strings;
        final boolean unicode;
        final long end;
        final List<Piece> pieces = new ArrayList<>();
        long runFrom;

        Material(BitStreamReader r, BitStreamReader strings, boolean unicode, long end) {
            this.r = r;
            this.strings = strings;
            this.unicode = unicode;
            this.end = end;
            this.runFrom = r.position();
        }

        void read() {
            text();
            text();
            color();                                    // ambient
            color();                                    // diffuse
            map();
            color();                                    // specular
            map();
            r.readBitDouble();                          // gloss
            map();                                      // reflection
            r.readBitDouble();                          // opacity
            map();
            map();                                      // bump
            r.readBitDouble();                          // refraction index
            map();
            run();
        }

        void color() {
            int method = r.readRawChar() & 0xFF;
            r.readBitDouble();
            if (method == 1) {
                r.readBitLong();
            }
        }

        void map() {
            r.readBitDouble();
            r.readRawChar();
            r.readRawChar();
            r.readRawChar();
            for (int i = 0; i < 16; i++) {
                r.readBitDouble();
            }
            int source = r.readRawChar() & 0xFF;
            if (source == 1) {
                text();
            }
        }

        void text() {
            run();
            Piece t = new Piece();
            if (unicode) {
                t.text = strings == null ? "" : strings.readUnicodeText();
            } else {
                t.text = r.readText();
            }
            pieces.add(t);
            runFrom = r.position();
            if (r.position() > end) {
                throw new IllegalStateException("material data past its end");
            }
        }

        void run() {
            if (r.position() > runFrom) {
                Piece p = new Piece();
                p.from = runFrom;
                p.to = r.position();
                pieces.add(p);
            }
            runFrom = r.position();
        }
    }

    /**
     * Writes the own data of {@code o} (read from a {@code from} file) in the form of {@code to}:
     * the texts with {@link BitWriter#writeVariableText} (the string stream from R2007), the bits
     * between them as they were, the R2007+ added fields.
     */
    static void write(DwgObject o, DwgVersion from, DwgVersion to, BitWriter w, ObjectWriteContext c) {
        byte[] raw = ((AbstractDwgObject) o).rawData();
        String added = null;
        for (Piece p : pieces(o, from, c.charset)) {
            if (p.text != null) {
                w.writeVariableText(p.text);
            } else if (p.added != null) {
                added = p.added;
            } else {
                copy(raw, p.from, p.to, w);
            }
        }
        if (to.usesUnicode()) {
            String bits = added != null ? added : MATERIAL_ADDED;
            for (int i = 0; i < bits.length(); i++) {
                w.writeBit(bits.charAt(i) == '1');
            }
        } else if (added != null && !added.equals(MATERIAL_ADDED)) {
            c.lose("material fields added in R2007 (a material of the form until R2004 has none)");
        }
    }

    static void copy(byte[] b, long from, long to, BitWriter w) {
        for (long at = from; at < to; ) {
            int n = (int) Math.min(32, to - at);
            int v = 0;
            for (int i = 0; i < n; i++, at++) {
                v = v << 1 | ((b[(int) (at >>> 3)] >>> (7 - (at & 7))) & 1);
            }
            w.writeBits(v, n);
        }
    }
}
