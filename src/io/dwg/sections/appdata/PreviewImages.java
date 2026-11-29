package io.dwg.sections.appdata;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The preview images of a drawing (spec §14.2, R13C3 and later): what the image area holds,
 * by code: 1 header data, 2 a BMP, 3 a WMF (R2013+: 6 a PNG).
 * <pre>
 *   start sentinel, RL overall size (from after it up to the end sentinel), RC count,
 *   count × (RC code, RL start, RL size): start is an absolute file address,
 *   the data of each in that order, end sentinel
 * </pre>
 */
public final class PreviewImages {

    static final byte[] START = {0x1F, 0x25, 0x6D, 0x07, (byte) 0xD4, 0x36, 0x28, 0x28, (byte) 0x9D, 0x57,
        (byte) 0xCA, 0x3F, (byte) 0x9D, 0x44, 0x10, 0x2B};
    static final byte[] END = {(byte) 0xE0, (byte) 0xDA, (byte) 0x92, (byte) 0xF8, 0x2B, (byte) 0xC9, (byte) 0xD7,
        (byte) 0xD7, 0x62, (byte) 0xA8, 0x35, (byte) 0xC0, 0x62, (byte) 0xBB, (byte) 0xEF, (byte) 0xD4};

    /** One image: its code and its bytes. */
    public static final class Image {
        public final int code;
        private final byte[] data;

        public Image(int code, byte[] data) {
            this.code = code;
            this.data = data.clone();
        }

        public byte[] data() { return data.clone(); }
    }

    private final List<Image> images = new ArrayList<>();

    /** No images. */
    public PreviewImages() {
    }

    public List<Image> images() { return Collections.unmodifiableList(images); }

    public void add(Image image) { images.add(image); }

    /**
     * Reads the image area at {@code at} of {@code file}. Returns null when it is not in the
     * form above (the data not in the order of the entries, right after them), so that writing it
     * again would not give the same bytes.
     */
    public static PreviewImages read(byte[] file, int at) {
        if (at < 0 || at + 21 > file.length || !Arrays.equals(Arrays.copyOfRange(file, at, at + 16), START)) {
            return null;
        }
        ByteBuffer bb = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
        int count = file[at + 20] & 0xFF;
        int expected = at + 21 + 9 * count;
        PreviewImages p = new PreviewImages();
        for (int i = 0; i < count; i++) {
            int e = at + 21 + 9 * i;
            int code = file[e] & 0xFF;
            int start = bb.getInt(e + 1);
            int size = bb.getInt(e + 5);
            if (start != expected || size < 0 || start + size > file.length) {
                return null;
            }
            p.add(new Image(code, Arrays.copyOfRange(file, start, start + size)));
            expected = start + size;
        }
        long overall = bb.getInt(at + 16) & 0xFFFFFFFFL;
        if (expected != at + 20 + overall
                || !Arrays.equals(Arrays.copyOfRange(file, expected, expected + 16), END)) {
            return null;
        }
        return p;
    }

    /** The image area placed at file address {@code at}. */
    public byte[] write(long at) {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        int headerSize = 16 + 4 + 1 + 9 * images.size();
        byte[] entries = new byte[9 * images.size()];
        ByteBuffer eb = ByteBuffer.wrap(entries).order(ByteOrder.LITTLE_ENDIAN);
        long start = at + headerSize;
        for (int i = 0; i < images.size(); i++) {
            Image image = images.get(i);
            eb.put(9 * i, (byte) image.code);
            eb.putInt(9 * i + 1, (int) start);
            eb.putInt(9 * i + 5, image.data.length);
            data.write(image.data, 0, image.data.length);
            start += image.data.length;
        }
        byte[] d = data.toByteArray();
        byte[] out = new byte[headerSize + d.length + 16];
        ByteBuffer bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN);
        System.arraycopy(START, 0, out, 0, 16);
        bb.putInt(16, 1 + entries.length + d.length);
        out[20] = (byte) images.size();
        System.arraycopy(entries, 0, out, 21, entries.length);
        System.arraycopy(d, 0, out, headerSize, d.length);
        System.arraycopy(END, 0, out, headerSize + d.length, 16);
        return out;
    }
}
