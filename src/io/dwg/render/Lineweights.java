package io.dwg.render;

import io.dwg.render.model.entity.Entity;

/**
 * The lineweight byte of entities and layers (spec §20.4.1 and §20.4.54), which the specification
 * does not explain: an index of a width, or 29 by layer, 30 by block, 31 the default width. The
 * widths are those the sample drawings of all lineweights name beside each line.
 */
final class Lineweights {

    /** In hundredths of a millimetre. */
    private static final int[] WIDTHS = {
        0, 5, 9, 13, 15, 18, 20, 25, 30, 35, 40, 50, 53, 60, 70, 80, 90, 100, 106, 120, 140, 158, 200, 211 };
    /** The default width is a setting of the program, not of the drawing; this is the usual one. */
    private static final int DEFAULT = 25;

    private Lineweights() {
    }

    /** The width in millimetres of an index that is not by layer or by block. */
    static double millimetres(int index) {
        return (index >= 0 && index < WIDTHS.length ? WIDTHS[index] : DEFAULT) / 100.0;
    }

    /**
     * The index of a lineweight stored as a number (as a MULTILEADER does): -1 by layer, -2 by
     * block, -3 default (-2 is the only one the samples have), else hundredths of a millimetre.
     */
    static int index(Object value) {
        int v = value instanceof Number ? ((Number) value).intValue() : -2;
        if (v < 0) {
            return v == -1 ? Entity.LINEWEIGHT_BYLAYER : v == -2 ? Entity.LINEWEIGHT_BYBLOCK : Entity.LINEWEIGHT_DEFAULT;
        }
        int i = 0;
        while (i < WIDTHS.length - 1 && WIDTHS[i] < v) {
            i++;
        }
        return i;
    }
}
