package io.dwg.sections.objects.readers;

import io.dwg.core.type.CmColor;

/** Turns the values of a CMC (§2.11, as {@link io.dwg.core.io.BitStreamReader#readCmColor}) into a color. */
public final class Colors {

    /** Color methods in the high byte of the R2004+ RGB value. */
    private static final int BY_LAYER = 0xC0;
    private static final int BY_BLOCK = 0xC1;
    private static final int BY_INDEX = 0xC3;

    private static final int INDEX_BY_BLOCK = 0;
    private static final int INDEX_BY_LAYER = 256;

    private Colors() {
    }

    /**
     * Up to R2000 the CMC is the color index. In R2004+ the index field is not used: the high
     * byte of the RGB value says how the color is given. Measured against the R2000 copies of
     * the sample drawings: 0xC0 is ByLayer, 0xC1 ByBlock, and with 0xC3 the low byte is the
     * color index. Other methods (true colors; none in the samples) keep the index field. The
     * method and RGB value are kept in the color.
     */
    /** Counterpart of {@link #of} for a CMC: up to R2000 the color index, from R2004 a TC. */
    public static void write(CmColor color, io.dwg.core.io.BitWriter w, io.dwg.core.version.DwgVersion v) {
        if (v.from(io.dwg.core.version.DwgVersion.R2004)) {
            writeTrueColor(color, w);
            return;
        }
        w.writeCmColor(color == null ? INDEX_BY_LAYER : color.getColorIndex());
        int method = color == null ? 0 : color.getColorType() & 0xFF;
        if (method != 0 && method != BY_LAYER && method != BY_BLOCK && method != BY_INDEX) {
            w.lost("color RGB (written as its color index)");      // a true color of R2004+
        }
    }

    /**
     * Counterpart of {@link #of} for a TC (BitStreamReader#readTrueColor): BS index, BL method and
     * RGB, RC flags. The stored index is written again where the method does not use it; without
     * a record, the color's index. Color and book names are not kept yet: a color read with them
     * cannot be written.
     */
    public static void writeTrueColor(CmColor color, io.dwg.core.io.BitWriter w) {
        CmColor c = color == null ? new CmColor(INDEX_BY_LAYER, 0, (byte) BY_LAYER) : color;
        int method = c.getColorType() & 0xFF;
        int index = c.getColorIndex();
        int rgb = c.getRgb() & 0xFFFFFF;
        if (method == 0) {
            // a color of R2000 or earlier (an index only): the method its index means, the index
            // as the RGB value of an index color, as AutoCAD's R2004 copies of the R2000 samples have them
            method = index == INDEX_BY_LAYER ? BY_LAYER : index == INDEX_BY_BLOCK ? BY_BLOCK : BY_INDEX;
            rgb = method == BY_INDEX ? index : 0;
        }
        long stored = w.peekKept(1, -1);
        if (method == BY_LAYER || method == BY_BLOCK || method == BY_INDEX) {
            index = stored >= 0 ? (int) stored : 0;
        }
        w.writeBitShort(index);
        w.kept(0);
        w.writeBitLong(method << 24 | rgb);
        int flags = (int) w.kept(0);
        if ((flags & 3) != 0) {
            throw new UnsupportedOperationException("color and book names are not kept yet");
        }
        w.writeRawChar(flags);
    }

    public static CmColor of(int[] cmc) {
        if (cmc.length == 1) {
            return CmColor.fromIndex(cmc[0]);
        }
        int method = (cmc[1] >>> 24) & 0xFF;
        int index;
        switch (method) {
            case BY_LAYER: index = INDEX_BY_LAYER; break;
            case BY_BLOCK: index = INDEX_BY_BLOCK; break;
            case BY_INDEX: index = cmc[1] & 0xFF; break;
            default:       index = cmc[0];
        }
        return new CmColor(index, cmc[1] & 0xFFFFFF, (byte) method);
    }
}
