package io.dwg.sections.objects;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import io.dwg.core.version.DwgVersion;

/**
 * Proxy entity graphics (spec chapter 29) in the form of another version. The graphics are an RL
 * total size, an RL number of chunks, then the chunks (RL size, RL type, the data); all the
 * samples' graphics end exactly so. Before R2007 a text is a TEXT (10) or TEXT2 (11) with strings
 * in the drawing's code page (PS); from R2007 a "Unicode text" (36) or "Unicode text 2" (38)
 * with UTF-16 strings (PUS), all zero terminated and padded to 4 bytes. Settled on the samples:
 * all their texts are 11 before R2007 and 38 from R2007, and the same drawings' copies differ in
 * nothing else that depends on the version (example table, multileaders, ARC_DIMENSION ...).
 * A 38 has, after the fields of an 11, bold 0, italic 0, charset 1, pitch and family 0 and an
 * empty type face, then the font and big font names (all the samples' 38s of SHX fonts, whose 11
 * counterparts have those font names). A TrueType font (the samples' Arial) is the type face of a
 * 38, with no font file and pitch and family 34, and the font name of an 11; the name of a font
 * without a file extension is taken to be a type face. Padding bytes are written as zeros (AutoCAD
 * leaves other bytes there in some samples). Graphics that do not parse are left as they are.
 * Not yet checked against a file: TEXT (10) and Unicode text (36), the pitch and family of
 * TrueType fonts other than Arial, bold and italic.
 */
public final class ProxyGraphics {

    private static final int TEXT = 10;
    private static final int TEXT2 = 11;
    private static final int UNICODE_TEXT = 36;
    private static final int UNICODE_TEXT2 = 38;
    /** Start point, normal and text direction: 9 RD. */
    private static final int POINTS = 72;

    private ProxyGraphics() {
    }

    /** {@code graphics} of a {@code from} file in the form of a {@code to} file (the same array when nothing changes). */
    public static byte[] forVersion(byte[] graphics, DwgVersion from, DwgVersion to, Charset charset) {
        if (graphics == null || from == null || from.from(DwgVersion.R2007) == to.from(DwgVersion.R2007)) {
            return graphics;
        }
        try {
            return convert(graphics, to.from(DwgVersion.R2007), charset != null ? charset : StandardCharsets.ISO_8859_1);
        } catch (RuntimeException e) {
            return graphics;                        // not graphics as chapter 29 describes them
        }
    }

    private static byte[] convert(byte[] g, boolean unicode, Charset cs) {
        if (le(g, 0) != g.length) {
            throw new IllegalArgumentException("not the total size");
        }
        int count = le(g, 4);
        ByteArrayOutputStream out = new ByteArrayOutputStream(g.length + 64);
        putLe(out, 0);
        putLe(out, count);
        int pos = 8;
        boolean changed = false;
        for (int i = 0; i < count; i++) {
            int size = le(g, pos);
            int type = le(g, pos + 4);
            if (size < 8 || pos + size > g.length) {
                throw new IllegalArgumentException("chunk size");
            }
            byte[] chunk = null;
            if (unicode && (type == TEXT || type == TEXT2)) {
                chunk = toUnicode(g, pos + 8, pos + size, type == TEXT2, cs);
            } else if (!unicode && (type == UNICODE_TEXT || type == UNICODE_TEXT2)) {
                chunk = toCodePage(g, pos + 8, pos + size, type == UNICODE_TEXT2, cs);
            }
            if (chunk == null) {
                out.write(g, pos, size);
            } else {
                putLe(out, chunk.length + 8);
                putLe(out, unicode ? (type == TEXT ? UNICODE_TEXT : UNICODE_TEXT2) : (type == UNICODE_TEXT ? TEXT : TEXT2));
                out.write(chunk, 0, chunk.length);
                changed = true;
            }
            pos += size;
        }
        if (pos != g.length) {
            throw new IllegalArgumentException("chunks do not end the graphics");
        }
        if (!changed) {
            return g;
        }
        byte[] b = out.toByteArray();
        int n = b.length;
        b[0] = (byte) n;
        b[1] = (byte) (n >>> 8);
        b[2] = (byte) (n >>> 16);
        b[3] = (byte) (n >>> 24);
        return b;
    }

    /** The data of a TEXT (10) or TEXT2 (11) as that of a Unicode text (36) or Unicode text 2 (38). */
    private static byte[] toUnicode(byte[] g, int p, int end, boolean two, Charset cs) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int[] at = {p};
        out.write(g, p, POINTS);
        at[0] = p + POINTS;
        if (!two) {
            // TEXT: height, width factor, oblique angle (3 RD), then the string
            out.write(g, at[0], 24);
            at[0] += 24;
            putUnicode(out, codePage(g, at, cs));
            return checked(out, at[0], end);
        }
        putUnicode(out, codePage(g, at, cs));
        out.write(g, at[0], 60);                    // length, raw, 4 RD, 5 RL
        at[0] += 60;
        String font = codePage(g, at, cs);
        String bigFont = codePage(g, at, cs);
        boolean trueType = !font.isEmpty() && font.indexOf('.') < 0;      // a type face, not a font file
        putLe(out, 0);                              // bold
        putLe(out, 0);                              // italic
        putLe(out, 1);                              // charset
        putLe(out, trueType ? 34 : 0);              // pitch and family
        putUnicode(out, trueType ? font : "");      // type face
        putUnicode(out, trueType ? "" : font);
        putUnicode(out, bigFont);
        return checked(out, at[0], end);
    }

    /** The data of a Unicode text (36) or Unicode text 2 (38) as that of a TEXT (10) or TEXT2 (11). */
    private static byte[] toCodePage(byte[] g, int p, int end, boolean two, Charset cs) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int[] at = {p};
        out.write(g, p, POINTS);
        at[0] = p + POINTS;
        if (!two) {
            out.write(g, at[0], 24);
            at[0] += 24;
            putCodePage(out, unicode(g, at), cs);
            return checked(out, at[0], end);
        }
        putCodePage(out, unicode(g, at), cs);
        out.write(g, at[0], 60);
        at[0] += 76;                                // and bold, italic, charset, pitch and family
        String face = unicode(g, at);
        String font = unicode(g, at);
        String bigFont = unicode(g, at);
        if (font.isEmpty()) {
            font = face;                            // a TrueType font: a TEXT2 names its type face
        }
        putCodePage(out, font, cs);
        putCodePage(out, bigFont, cs);
        return checked(out, at[0], end);
    }

    private static byte[] checked(ByteArrayOutputStream out, int at, int end) {
        if (at != end) {
            throw new IllegalArgumentException("a text chunk does not end where its size says");
        }
        return out.toByteArray();
    }

    /** PS: bytes up to a 0, padded to 4 bytes (from the start of the graphics, as the chunks are). */
    private static String codePage(byte[] g, int[] at, Charset cs) {
        int s = at[0];
        int p = s;
        while (g[p] != 0) {
            p++;
        }
        String text = new String(g, s, p - s, cs);
        at[0] = (p + 1 + 3) & ~3;
        return text;
    }

    /** PUS: UTF-16LE up to a 0 character, padded to 4 bytes. */
    private static String unicode(byte[] g, int[] at) {
        int s = at[0];
        int p = s;
        while (g[p] != 0 || g[p + 1] != 0) {
            p += 2;
        }
        String text = new String(g, s, p - s, StandardCharsets.UTF_16LE);
        at[0] = (p + 2 + 3) & ~3;
        return text;
    }

    /** The bytes of {@code s} in the code page, a 0, and zeros up to a multiple of 4. */
    private static void putCodePage(ByteArrayOutputStream out, String s, Charset cs) {
        byte[] b = s.getBytes(cs);
        out.write(b, 0, b.length);
        zeros(out, b.length, 1);
    }

    /** {@code s} in UTF-16LE, a 0 character, and zeros up to a multiple of 4. */
    private static void putUnicode(ByteArrayOutputStream out, String s) {
        byte[] b = s.getBytes(StandardCharsets.UTF_16LE);
        out.write(b, 0, b.length);
        zeros(out, b.length, 2);
    }

    /** A terminator of {@code terminator} zero bytes after {@code n} bytes, then zeros up to a multiple of 4. */
    private static void zeros(ByteArrayOutputStream out, int n, int terminator) {
        int total = n + terminator;
        for (int i = 0; i < terminator + ((4 - total % 4) % 4); i++) {
            out.write(0);
        }
    }

    private static int le(byte[] b, int i) {
        return (b[i] & 0xFF) | (b[i + 1] & 0xFF) << 8 | (b[i + 2] & 0xFF) << 16 | (b[i + 3] & 0xFF) << 24;
    }

    private static void putLe(ByteArrayOutputStream out, int v) {
        out.write(v);
        out.write(v >>> 8);
        out.write(v >>> 16);
        out.write(v >>> 24);
    }
}
