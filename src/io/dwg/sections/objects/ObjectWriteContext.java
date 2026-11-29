package io.dwg.sections.objects;

import java.nio.charset.Charset;
import java.util.Map;

/**
 * What writing one object needs besides the object: the document's application names (the EED
 * refers to applications by their APPID handle) and the drawing's code page, and the places in
 * the data that are filled in once what follows them is written.
 */
public final class ObjectWriteContext {

    /** APPID handle of each application name, for the EED. */
    final Map<String, Long> applications;
    /** The drawing's code page number (the header's DWGCODEPAGE), stored with EED strings. */
    final int codePage;
    final Charset charset;

    /** Bit position of the RL object size in bits (R2000–R2007), -1 when there is none. */
    long bitSizeAt = -1;
    /** Whether the common entity data was written (the handle stream then has the entity handles). */
    boolean entity;
    /** R13-R2000: the Nolinks flag written; without it the previous and next entity follow the handles. */
    boolean noLinks;

    /** Handles a type's data refers to, in the order its handle stream holds them (see {@link #handleSlots()}). */
    private final java.util.List<Long> handleSlots = new java.util.ArrayList<>();

    /**
     * The handles collected while the data of the object is written, for types whose handle
     * stream holds the handles of their data in the order the data mentions them (the
     * counterpart of {@code ObjectHeaderData.handleSlots}). Cleared for each object.
     */
    public java.util.List<Long> handleSlots() { return handleSlots; }

    public ObjectWriteContext(Map<String, Long> applications, int codePage, Charset charset) {
        this.applications = applications;
        this.codePage = codePage;
        this.charset = charset;
    }
}
