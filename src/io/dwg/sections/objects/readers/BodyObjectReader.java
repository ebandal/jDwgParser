package io.dwg.sections.objects.readers;

import io.dwg.entities.DwgObjectType;

/** BODY, spec §20.4.41; see {@link AcisReader}. */
public class BodyObjectReader extends AcisReader {

    @Override
    public int objectType() { return DwgObjectType.BODY.typeCode(); }

    /**
     * The specification gives every R2007+ ACIS entity a history handle; the two R2007 BODYs of
     * the samples have none, like the REGIONs: read with it, their handles run past the end of
     * the object; without it they end exactly.
     */
    @Override
    protected boolean hasHistoryHandle() { return false; }
}
