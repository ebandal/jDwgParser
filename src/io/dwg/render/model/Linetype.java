package io.dwg.render.model;

/** A linetype: its pattern, and the texts and shapes in it (spec §20.4.58). */
public class Linetype {
    /** &gt; 0 dash, &lt; 0 gap, 0 dot. */
    public double[] dashes;
    /** What stands at the end of each dash or gap, null for nothing; null when the linetype has none at all. */
    public Symbol[] symbols;

    public Linetype(double... dashes) {
        this.dashes = dashes;
    }

    /** A text or shape on the line. */
    public static class Symbol {
        /** Null for a shape. */
        public String text;
        /** The number of the shape in the shape file of the style. */
        public int shape;
        public long styleHandle;
        /** From the end of the dash or gap: along the line, and to its left. */
        public double x;
        public double y;
        public double scale = 1.0;
        /** Radians, from the direction of the line, or from the X axis when {@link #absolute}. */
        public double rotation;
        public boolean absolute;
        /** Turned half around where it would be upside down. */
        public boolean upright;
    }
}
