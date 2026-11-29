package io.dwg.entities.concrete;

import io.dwg.core.type.DwgHandleRef;
import io.dwg.entities.DwgObjectType;

/**
 * ACDBDICTIONARYWDFLT (spec §20.4.45): a dictionary with a default entry, such as the plot style
 * name dictionary (its default is the "Normal" placeholder).
 */
public class DwgDictionaryWithDefault extends DwgDictionary {
    private DwgHandleRef defaultEntry;

    @Override
    public DwgObjectType objectType() { return DwgObjectType.ACAD_DICTIONARYWDFLT; }

    /** The default entry, or null. */
    public DwgHandleRef defaultEntry() { return defaultEntry; }

    public void setDefaultEntry(DwgHandleRef h) { this.defaultEntry = h; }
}
