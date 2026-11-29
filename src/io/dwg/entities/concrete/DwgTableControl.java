package io.dwg.entities.concrete;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import io.dwg.core.type.DwgHandleRef;
import io.dwg.entities.AbstractDwgObject;
import io.dwg.entities.DwgObjectType;

/**
 * A table control object (BLOCK_CONTROL, LAYER_CONTROL, ... spec §20.4.51 and the undocumented
 * ones after it): the owner of the records of one symbol table.
 *
 * <p>{@link #entries()} are the records the entry count counts (soft owner references).
 * {@link #defaults()} are the handles after them that it does not count: *MODEL_SPACE and
 * *PAPER_SPACE of the block table, BYLAYER and BYBLOCK of the linetype table (hard owner
 * references), and whatever other handles a control object of a version has there.
 */
public class DwgTableControl extends AbstractDwgObject {
    private final DwgObjectType type;
    private final List<DwgHandleRef> entries = new ArrayList<>();
    private final List<DwgHandleRef> defaults = new ArrayList<>();
    private int defaultCount = -1;

    public DwgTableControl(DwgObjectType type) {
        this.type = type;
    }

    @Override
    public DwgObjectType objectType() { return type; }

    @Override
    public boolean isEntity() { return false; }

    /** The records the entry count counts, in their order. */
    public List<DwgHandleRef> entries() { return Collections.unmodifiableList(entries); }

    /** The handles after the counted records. */
    public List<DwgHandleRef> defaults() { return Collections.unmodifiableList(defaults); }

    public void addEntry(DwgHandleRef handle) { entries.add(handle); }

    public void setEntry(int index, DwgHandleRef handle) { entries.set(index, handle); }

    public void addDefault(DwgHandleRef handle) { defaults.add(handle); }

    /** The count of defaults as stored (DIMSTYLE_CONTROL R2000+), -1 when the file has none. */
    public int defaultCount() { return defaultCount; }

    public void setDefaultCount(int count) { this.defaultCount = count; }
}
