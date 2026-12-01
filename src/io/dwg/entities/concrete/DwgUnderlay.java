package io.dwg.entities.concrete;

import io.dwg.entities.DwgObjectType;

/**
 * UNDERLAY (a class). The specification does not describe its data; the entity keeps its common
 * entity data (layer, color, ...) and its bytes ({@link #rawData()}), and is written into another
 * version as a proxy entity like {@link DwgGenericEntity}.
 */
public class DwgUnderlay extends DwgGenericEntity {

    public DwgUnderlay() {
        super(DwgObjectType.UNDERLAY);
    }

    @Override
    public DwgObjectType objectType() { return DwgObjectType.UNDERLAY; }
}
