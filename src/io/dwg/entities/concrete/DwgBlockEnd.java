package io.dwg.entities.concrete;

import io.dwg.entities.AbstractDwgEntity;
import io.dwg.entities.DwgObjectType;

/**
 * ENDBLK (type 0x05, spec §20.4.5): marks the end of a block definition. An entity with only the
 * common entity data, like SEQEND.
 */
public class DwgBlockEnd extends AbstractDwgEntity {

    @Override
    public DwgObjectType objectType() { return DwgObjectType.ENDBLK; }
}
