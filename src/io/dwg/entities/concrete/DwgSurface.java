package io.dwg.entities.concrete;

import io.dwg.entities.DwgObjectType;

/**
 * SURFACE (a class). The specification does not describe its data; the entity keeps its common
 * entity data (layer, color, ...) and its bytes ({@link #rawData()}), and is written into another
 * version as a proxy entity like {@link DwgGenericEntity}.
 */
public class DwgSurface extends DwgGenericEntity {

    public DwgSurface() {
        super(DwgObjectType.SURFACE);
    }

    @Override
    public DwgObjectType objectType() { return DwgObjectType.SURFACE; }
}
