package io.dwg.sections.objects;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.dwg.core.io.BitStreamReader;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.ByteBufferBitInput;
import io.dwg.core.version.DwgVersion;

/**
 * The own data of a VISUALSTYLE object, field by field, in the forms of R2000 to R2018. The
 * specification does not describe the object. The fields are named by the DXF group codes of the
 * published DXF reference (AutoCAD 2012 and 2014 DXF Reference, VISUALSTYLE), whose order was
 * the hypothesis; the samples settled the layout: AutoCAD's copies of the samples in the other
 * versions (dwg/autocad-saveas) and the samples, every visual style of every version ending
 * where its data does (R2000 52 + 58 forms, R2004 83 + 49, R2007 74 + 61, R2010 81 + 49), and
 * drawings AutoCAD made with one visual style variable changed at a time, which placed the
 * fields after the silhouette width.
 * <pre>
 *   R2000-R2004: TV description (R2007+: in the string stream)
 *   R2000-R2007: 70 BS type, 71 BS lighting model, 72 BS lighting quality, 73 BS color mode,
 *     40 BD opacity, 41 BD specular (negative when its bit of 90 is not set), 62 color,
 *     90 BL face modifiers, 74 BS edge model, 91 BL edge style, 64 color, 65 color,
 *     75 BS obscured linetype, 42 BD crease angle, 92 BL edge modifiers, 66 color, 43 BD,
 *     76 BS width, 77 BS overhang, 78 BS jitter, 67 color, 79 BS silhouette width,
 *     170 RC halo gap, 171 BS isolines, 290 B hide precision, 174 BS, 175 BS, 93 BL,
 *     44 BL brightness, 173 BS shadow type, R2007: a BS, 291 B internal use only
 *     (colors: R2000 a BS index, R2004+ a CMC: BS index, BL color, RC flags)
 *   R2010+: 70 BS type, a BS (2 in all), 291 B, then each of 71, 72, 73, 90, 40, 41 (both
 *     positive), 62, 74, 91, 64, 65, 75, 175, 42, 92, 66, 43, 76, 77, 78, 67, 79, 170 (a BS),
 *     171, 290, 93, 44 (a BD), 173 followed by a BS flag: 0 for the types 20-22 (92: 2), 1 for
 *     the others (all visual styles of the samples); R2013+: then 520 bits (see OwnData)
 * </pre>
 * Between the versions the values are the same (1,869 of 1,958 pairs of AutoCAD's copies R2007
 * and R2010; the others: brightness -50 as BL and BD, lighting quality 3 of R2010 being 2 in
 * R2007). 174 and the R2007 BS are 0 in all visual styles of the samples.
 */
final class VisualStyleFields {

    /** The fields of R2000-R2007 in their order (Y07: the BS of R2007). */
    private static final String[] OLD = {"70", "71", "72", "73", "40", "41", "62", "90", "74", "91", "64", "65", "75",
        "42", "92", "66", "43", "76", "77", "78", "67", "79", "170", "171", "290", "174", "175", "93", "44", "173",
        "Y07", "291"};

    /** The flagged fields of R2010+ in their order. */
    private static final String[] NEW = {"71", "72", "73", "90", "40", "41", "62", "74", "91", "64", "65", "75", "175",
        "42", "92", "66", "43", "76", "77", "78", "67", "79", "170", "171", "290", "93", "44", "173"};

    private static final java.util.Set<String> COLORS = new java.util.HashSet<>(java.util.Arrays.asList("62", "64", "65", "66", "67"));
    private static final java.util.Set<String> DOUBLES = new java.util.HashSet<>(java.util.Arrays.asList("40", "41", "42", "43"));
    private static final java.util.Set<String> LONGS = new java.util.HashSet<>(java.util.Arrays.asList("90", "91", "92", "93"));

    final Map<String, Object> values = new LinkedHashMap<>();
    String description = "";
    /** Texts of the string stream after the description (R2013+: strokes_ogs.tif). */
    final List<String> moreTexts = new ArrayList<>();
    /** The bits after the fields (R2013+). */
    String tail = "";

    private VisualStyleFields() {
    }

    /** A color: index, color (BL) and flags of a CMC; an R2000 color has only its index. */
    static final class Color {
        final int index;
        final long rgb;

        Color(int index, long rgb) {
            this.index = index;
            this.rgb = rgb;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Color && ((Color) o).index == index && ((Color) o).rgb == rgb;
        }

        @Override
        public int hashCode() {
            return index * 31 + Long.hashCode(rgb);
        }
    }

    /** The visual style {@code raw} of a {@code v} file; an exception when it is not of the measured form. */
    static VisualStyleFields read(byte[] raw, ProxyWrapper.Parts p, DwgVersion v, java.nio.charset.Charset charset) {
        VisualStyleFields f = new VisualStyleFields();
        BitStreamReader r = new BitStreamReader(new ByteBufferBitInput(raw), v);
        r.setTextCharset(charset);
        r.seek(p.dataFrom);
        if (!v.usesUnicode()) {
            f.description = r.readText();
        } else if (p.stringsFrom >= 0) {
            BitStreamReader s = new BitStreamReader(new ByteBufferBitInput(raw), v);
            s.seek(p.stringsFrom);
            List<String> texts = new ArrayList<>();
            while (p.stringsTo - s.position() >= 2) {
                texts.add(s.readUnicodeText());
            }
            if (!texts.isEmpty()) {
                f.description = texts.remove(0);
            }
            f.moreTexts.addAll(texts);
        }
        if (v.from(DwgVersion.R2010)) {
            f.values.put("70", r.readBitShort());
            f.values.put("h1", r.readBitShort());
            f.values.put("291", r.getInput().readBit() ? 1 : 0);
            for (String n : NEW) {
                f.values.put(n, readField(r, n, v));
                f.values.put("f" + n, r.readBitShort());
            }
            StringBuilder tail = new StringBuilder();
            while (r.position() < p.dataTo) {
                tail.append(r.getInput().readBit() ? '1' : '0');
            }
            f.tail = tail.toString();
        } else {
            for (String n : OLD) {
                if (n.equals("Y07") && v != DwgVersion.R2007) {
                    continue;
                }
                f.values.put(n, readField(r, n, v));
            }
            // opacity and specular: positive in the model, their bits of 90 say whether set
            f.values.put("40", Math.abs((Double) f.values.get("40")));
            f.values.put("41", Math.abs((Double) f.values.get("41")));
        }
        if (r.position() != p.dataTo) {
            throw new IllegalStateException("visual style data ends at " + r.position() + ", not " + p.dataTo);
        }
        return f;
    }

    private static Object readField(BitStreamReader r, String n, DwgVersion v) {
        if (COLORS.contains(n)) {
            if (!v.from(DwgVersion.R2004)) {
                return new Color(r.readBitShort(), -1);
            }
            int index = r.readBitShort();
            long rgb = r.readBitLong() & 0xFFFFFFFFL;
            int flags = r.readRawChar();
            if (flags != 0) {
                throw new IllegalStateException("a visual style color with a name");   // none in the samples
            }
            return new Color(index, rgb);
        }
        if (DOUBLES.contains(n)) {
            return r.readBitDouble();
        }
        if (n.equals("44")) {
            return v.from(DwgVersion.R2010) ? r.readBitDouble() : (double) r.readBitLong();
        }
        if (LONGS.contains(n)) {
            return r.readBitLong();
        }
        if (n.equals("170") && !v.from(DwgVersion.R2010)) {
            return r.readRawChar();
        }
        if (n.equals("290") || n.equals("291")) {
            return r.getInput().readBit() ? 1 : 0;
        }
        return r.readBitShort();
    }

    /** Writes the data of the visual style in the form of {@code v}; the texts are {@link #texts}. */
    void write(DwgVersion v, BitWriter w, ObjectWriteContext c) {
        int type = (Integer) values.get("70");
        if (!v.usesUnicode()) {
            w.writeVariableText(description);
        }
        if (v.from(DwgVersion.R2010)) {
            w.writeBitShort(type);
            w.writeBitShort(values.containsKey("h1") ? (Integer) values.get("h1") : 2);
            w.writeBit((Integer) values.get("291") != 0);
            boolean internal = type >= 20 && type <= 22;
            for (String n : NEW) {
                Object value = values.containsKey(n) ? values.get(n) : (n.equals("175") ? 1 : 0);
                writeField(w, n, value, v, c);
                Object flag = values.get("f" + n);
                int standard = internal ? (n.equals("92") ? 2 : 0) : 1;
                w.writeBitShort(flag != null ? (Integer) flag : standard);
            }
            if (v.from(DwgVersion.R2013)) {
                writeBits(w, tail.isEmpty() ? standardTail(type) : tail);
            }
            return;
        }
        long modifiers = values.get("90") instanceof Number ? ((Number) values.get("90")).longValue() : 0;
        for (String n : OLD) {
            if (n.equals("Y07") && v != DwgVersion.R2007) {
                continue;
            }
            Object value = values.get(n);
            if (value == null) {
                value = 0;                                  // 174 and the R2007 BS: 0 in all samples
            }
            if (n.equals("40") || n.equals("41")) {
                double d = Math.abs((Double) value);
                long bit = n.equals("40") ? 1 : 2;
                value = (modifiers & bit) != 0 ? d : -d;
            }
            if (n.equals("72") && ((Integer) value) > 2) {
                c.lose("visual style lighting quality " + value + " (before R2010: 2)");
                value = 2;
            }
            writeField(w, n, value, v, c);
        }
    }

    private static void writeField(BitWriter w, String n, Object value, DwgVersion v, ObjectWriteContext c) {
        if (COLORS.contains(n)) {
            Color color = (Color) value;
            if (!v.from(DwgVersion.R2004)) {
                w.writeBitShort(index(color, c));
                return;
            }
            long rgb = color.rgb >= 0 ? color.rgb : rgbOf(color.index);
            w.writeBitShort(color.rgb >= 0 ? color.index : 0);
            w.writeBitLong((int) rgb);
            w.writeRawChar(0);
            return;
        }
        if (DOUBLES.contains(n)) {
            w.writeBitDouble((Double) value);
            return;
        }
        if (n.equals("44")) {
            double d = ((Number) value).doubleValue();
            if (v.from(DwgVersion.R2010)) {
                w.writeBitDouble(d);
            } else {
                if (d != Math.rint(d)) {
                    c.lose("visual style brightness " + d + " (before R2010 a whole number)");
                }
                w.writeBitLong((int) Math.round(d));
            }
            return;
        }
        if (LONGS.contains(n)) {
            w.writeBitLong(((Number) value).longValue());
            return;
        }
        if (n.equals("170") && !v.from(DwgVersion.R2010)) {
            w.writeRawChar((Integer) value);
            return;
        }
        if (n.equals("290") || n.equals("291")) {
            w.writeBit((Integer) value != 0);
            return;
        }
        w.writeBitShort((Integer) value);
    }

    /**
     * The R2000 index of a color: an index color its index, "none" 257 (all visual styles of the
     * samples), a true color the nearest of the indices 1-9 (the samples: white 7, gray
     * 0x808080 and 0x787878 8; other colors not yet checked against a file).
     */
    private static int index(Color color, ObjectWriteContext c) {
        if (color.rgb < 0) {
            return color.index;
        }
        int method = (int) (color.rgb >>> 24) & 0xFF;
        if (method == 0xC3) {
            return (int) color.rgb & 0xFF;
        }
        if (method == 0xC8) {
            return 257;
        }
        if (method == 0xC0) {
            return 256;
        }
        if (method == 0xC1) {
            return 0;
        }
        int rgb = (int) color.rgb & 0xFFFFFF;
        int best = 7;
        long bestDistance = Long.MAX_VALUE;
        for (int i = 1; i < BASIC.length; i++) {
            long d = distance(rgb, BASIC[i]);
            if (d < bestDistance) {
                bestDistance = d;
                best = i;
            }
        }
        if (bestDistance != 0) {
            c.lose("visual style true color (before R2004 the nearest color index)");
        }
        return best;
    }

    /** The colors of the indices 1-9. */
    private static final int[] BASIC = {0, 0xFF0000, 0xFFFF00, 0x00FF00, 0x00FFFF, 0x0000FF, 0xFF00FF, 0xFFFFFF, 0x808080, 0xC0C0C0};

    private static long distance(int a, int b) {
        long dr = ((a >> 16) & 0xFF) - ((b >> 16) & 0xFF);
        long dg = ((a >> 8) & 0xFF) - ((b >> 8) & 0xFF);
        long db = (a & 0xFF) - (b & 0xFF);
        return dr * dr + dg * dg + db * db;
    }

    /** The CMC color of an R2000 index: 257 "none" (0xC8), 256 by layer, 0 by block, else by index. */
    private static long rgbOf(int index) {
        if (index == 257) {
            return 0xC8000000L;
        }
        if (index == 256) {
            return 0xC0000000L;
        }
        if (index == 0) {
            return 0xC1000000L;
        }
        return 0xC3000000L | (index & 0xFF);
    }

    /**
     * The bits R2013+ add, for a visual style of R2010 or before: those of all visual styles of
     * AutoCAD's R2013 copies of type {@code type} (types 0-27 but 4: the R2013 fields of OwnData;
     * type 4: the same but bits 0 and 22, 196 of 196; types 20-22 have another, shorter form in 13
     * of 196, which is not told by the fields).
     */
    static String standardTail(int type) {
        String t = OwnData.VISUALSTYLE_ADDED_2013;
        if (type != 4) {
            return t;
        }
        char[] b = t.toCharArray();
        for (int i : new int[] {0, 22}) {
            b[i] = b[i] == '0' ? '1' : '0';
        }
        return new String(b);
    }

    /** Whether the R2010+ flags (and the BS after the type) are those all samples have. */
    boolean standardFlags() {
        int type = (Integer) values.get("70");
        boolean internal = type >= 20 && type <= 22;
        if (values.containsKey("h1") && (Integer) values.get("h1") != 2) {
            return false;
        }
        for (String n : NEW) {
            Object flag = values.get("f" + n);
            if (flag != null && (Integer) flag != (internal ? (n.equals("92") ? 2 : 0) : 1)) {
                return false;
            }
        }
        return true;
    }

    /** Whether 174 or the R2007 BS (fields only before R2010) are not 0, as they are in all samples. */
    boolean oldOnlySet() {
        for (String n : new String[] {"174", "Y07"}) {
            Object v = values.get(n);
            if (v != null && (Integer) v != 0) {
                return true;
            }
        }
        return false;
    }

    /** The texts of the string stream in the form of {@code v} (R2007+). */
    List<String> texts(DwgVersion v, DwgVersion from) {
        List<String> out = new ArrayList<>();
        out.add(description);
        if (v.from(DwgVersion.R2013)) {
            if (from.from(DwgVersion.R2013)) {
                out.addAll(moreTexts);
            } else {
                out.add(OwnData.VISUALSTYLE_TEXT_2013);
            }
        }
        return out;
    }

    private static void writeBits(BitWriter w, String bits) {
        for (int i = 0; i < bits.length(); i++) {
            w.writeBit(bits.charAt(i) == '1');
        }
    }
}
