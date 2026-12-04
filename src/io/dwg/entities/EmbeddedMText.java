package io.dwg.entities;

import io.dwg.core.type.DwgHandleRef;

/**
 * The MTEXT embedded in a multi-line R2018+ ATTRIB or ATTDEF (spec §20.4.4: attribute type 2 or
 * 4, then all fields of an MTEXT from the entity mode on, then the annotative data). The fields
 * are kept as read, in two runs of bits around the text (the text of an R2007+ object is in its
 * string stream), so that the attribute can be written again in the version it came from; the
 * model does not interpret them. Not yet checked against a file: no sample has one.
 */
public final class EmbeddedMText {

    private final int attributeType;
    private final byte[] before;
    private final long beforeBits;
    private final String text;
    private final byte[] after;
    private final long afterBits;
    private final boolean annotative;
    private final DwgHandleRef application;

    /**
     * @param attributeType 2 (ATTRIB) or 4 (ATTDEF)
     * @param before        the bits from the entity mode up to the text, most significant bit first
     * @param after         the bits after the text up to the end of the annotative data
     * @param annotative    whether there was annotative data (and so the registered application handle)
     */
    public EmbeddedMText(int attributeType, byte[] before, long beforeBits, String text, byte[] after,
            long afterBits, boolean annotative, DwgHandleRef application) {
        this.attributeType = attributeType;
        this.before = before.clone();
        this.beforeBits = beforeBits;
        this.text = text;
        this.after = after.clone();
        this.afterBits = afterBits;
        this.annotative = annotative;
        this.application = application;
    }

    public int attributeType() { return attributeType; }

    public byte[] before() { return before.clone(); }

    public long beforeBits() { return beforeBits; }

    /** The text of the embedded MTEXT (with its format codes). */
    public String text() { return text; }

    public byte[] after() { return after.clone(); }

    public long afterBits() { return afterBits; }

    public boolean annotative() { return annotative; }

    /** The registered application handle of the annotative data, or null. */
    public DwgHandleRef application() { return application; }

    /** This with the registered application handle {@code application}. */
    public EmbeddedMText withApplication(DwgHandleRef application) {
        return new EmbeddedMText(attributeType, before, beforeBits, text, after, afterBits, annotative, application);
    }
}
