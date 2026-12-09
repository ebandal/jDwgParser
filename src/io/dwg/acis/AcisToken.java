package io.dwg.acis;

/**
 * One data field of an ACIS record, read from SAT text or SAB bytes.
 *
 * <p>Source: "SAT Save File Format", ACIS 7.0 manual chapter 2 (Spatial, 2001) for pointers,
 * subtype braces and terminators; the other SAB tags were settled on the sample files
 * (see {@link AcisReader}).
 */
public final class AcisToken {

    public enum Kind {
        /** Index of another record, -1 for none (SAT {@code $n}, SAB tag 12). */
        POINTER,
        /** Integer, also a plain SAT number without fraction or exponent. */
        INT,
        DOUBLE,
        /** SAB enumeration value (tag 0x15), such as the closure of a B-spline. */
        ENUM,
        /** SAB logical: tag 0x0a for the second value ("reversed"), 0x0b for the first ("forward"). */
        LOGICAL,
        /** Identifier: a record name part, a subtype name or a SAT keyword such as "forward". */
        WORD,
        STRING,
        /** Three coordinates in one SAB field (tags 0x13 position, 0x14 vector). */
        TRIPLE,
        /** Start of a subtype (SAT &#123;, SAB tag 15). */
        OPEN,
        /** End of a subtype (SAT &#125;, SAB tag 16). */
        CLOSE
    }

    public final Kind kind;
    private final double number;
    private final String text;
    private final double[] triple;

    private AcisToken(Kind kind, double number, String text, double[] triple) {
        this.kind = kind;
        this.number = number;
        this.text = text;
        this.triple = triple;
    }

    static AcisToken pointer(int index) { return new AcisToken(Kind.POINTER, index, null, null); }
    static AcisToken integer(long value) { return new AcisToken(Kind.INT, value, null, null); }
    static AcisToken real(double value) { return new AcisToken(Kind.DOUBLE, value, null, null); }
    static AcisToken enumeration(long value) { return new AcisToken(Kind.ENUM, value, null, null); }
    static AcisToken logical(boolean value) { return new AcisToken(Kind.LOGICAL, value ? 1 : 0, null, null); }
    static AcisToken word(String value) { return new AcisToken(Kind.WORD, 0, value, null); }
    static AcisToken string(String value) { return new AcisToken(Kind.STRING, 0, value, null); }
    static AcisToken triple(double x, double y, double z) {
        return new AcisToken(Kind.TRIPLE, 0, null, new double[] { x, y, z });
    }
    static final AcisToken OPEN = new AcisToken(Kind.OPEN, 0, null, null);
    static final AcisToken CLOSE = new AcisToken(Kind.CLOSE, 0, null, null);

    /** A plain number: INT, DOUBLE or ENUM. */
    public boolean isNumber() {
        return kind == Kind.INT || kind == Kind.DOUBLE || kind == Kind.ENUM;
    }

    public double number() { return number; }

    public int pointer() { return (int) number; }

    public String text() { return text; }

    public double[] triple() { return triple.clone(); }

    public boolean isWord(String w) { return kind == Kind.WORD && text.equals(w); }

    /**
     * A sense field reads "reversed": a SAB logical 0x0a, the SAT keyword, or the integer 1 that
     * SAT files before version 1.5 (LOGIO_VERSION) write.
     */
    public boolean isReversed() {
        switch (kind) {
        case LOGICAL:
        case INT:
            return number != 0;
        case WORD:
            return text.equals("reversed");
        default:
            return false;
        }
    }

    @Override
    public String toString() {
        switch (kind) {
        case POINTER: return "$" + pointer();
        case INT: return Long.toString((long) number);
        case ENUM: return "e" + (long) number;
        case LOGICAL: return number != 0 ? "T" : "F";
        case WORD: return text;
        case STRING: return "\"" + text + "\"";
        case TRIPLE: return "(" + triple[0] + " " + triple[1] + " " + triple[2] + ")";
        case OPEN: return "{";
        case CLOSE: return "}";
        default: return Double.toString(number);
        }
    }
}
