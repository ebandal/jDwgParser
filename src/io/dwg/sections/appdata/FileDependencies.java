package io.dwg.sections.appdata;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * The AcDb:FileDepList section (spec chapter 17): the files a drawing depends on (fonts, images,
 * xrefs, plot configurations). Int32 feature count, that many feature names, Int32 file count,
 * then for each file: full name, found path, fingerprint GUID, version GUID (strings), Int32
 * feature index, Int32 timestamp, Int32 size, Int16 affects graphics, Int32 reference count. A
 * string is an Int32 byte length and its bytes: in the drawing's code page up to R2004, UTF-16LE
 * from R2007 (the samples: the same lists in both forms). Two R2007 samples have 4 bytes per
 * character (UTF-32LE); such strings are read as that.
 *
 * <p>The paths, times and sizes are those of the computer that saved the file, so the section is
 * not made from the drawing; a drawing saved into another version keeps the list it was read
 * with ({@link #convert}).
 */
public final class FileDependencies {

    private FileDependencies() {
    }

    /**
     * {@code data} (strings Unicode when {@code fromUnicode}, else in {@code charset}) with its
     * strings in the form of the version written ({@code toUnicode}); null when the data is not a
     * whole list as chapter 17 describes it.
     */
    public static byte[] convert(byte[] data, boolean fromUnicode, boolean toUnicode, Charset charset) {
        if (data == null) {
            return null;
        }
        ByteBuffer in = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            int features = count(in);
            int32(out, features);
            for (int i = 0; i < features; i++) {
                string(in, out, fromUnicode, toUnicode, charset);
            }
            int files = count(in);
            int32(out, files);
            for (int i = 0; i < files; i++) {
                for (int s = 0; s < 4; s++) {
                    string(in, out, fromUnicode, toUnicode, charset);
                }
                byte[] rest = new byte[4 + 4 + 4 + 2 + 4];
                in.get(rest);
                out.write(rest, 0, rest.length);
            }
        } catch (RuntimeException e) {
            return null;                // shorter than its counts say
        }
        while (in.hasRemaining()) {
            if (in.get() != 0) {
                return null;            // more than the list (zeros after it: the rest of a page)
            }
        }
        return out.toByteArray();
    }

    private static int count(ByteBuffer in) {
        int n = in.getInt();
        if (n < 0 || n > in.remaining()) {
            throw new IllegalArgumentException("count " + n);
        }
        return n;
    }

    private static void string(ByteBuffer in, ByteArrayOutputStream out, boolean fromUnicode, boolean toUnicode,
            Charset charset) {
        int length = count(in);
        byte[] bytes = new byte[length];
        in.get(bytes);
        if (fromUnicode != toUnicode) {
            String text = fromUnicode ? new String(bytes, wide(bytes) ? Charset.forName("UTF-32LE") : StandardCharsets.UTF_16LE)
                    : new String(bytes, charset);
            bytes = text.getBytes(toUnicode ? StandardCharsets.UTF_16LE : charset);
        }
        int32(out, bytes.length);
        out.write(bytes, 0, bytes.length);
    }

    /** Whether Unicode string bytes are 4 per character: every second UTF-16 unit is 0. */
    private static boolean wide(byte[] b) {
        if (b.length == 0 || b.length % 4 != 0) {
            return false;
        }
        for (int i = 2; i < b.length; i += 4) {
            if (b[i] != 0 || b[i + 1] != 0) {
                return false;
            }
        }
        return true;
    }

    private static void int32(ByteArrayOutputStream out, int v) {
        out.write(v);
        out.write(v >>> 8);
        out.write(v >>> 16);
        out.write(v >>> 24);
    }
}
