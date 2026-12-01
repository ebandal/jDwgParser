package io.dwg.entities.concrete;

import io.dwg.entities.AbstractDwgObject;
import io.dwg.entities.DwgNonEntityObject;
import io.dwg.entities.DwgObjectType;

/**
 * TABLEGEOMETRY (a class, spec §20.4.103): the geometry of a table's cells, in {@link #values()}:
 * ROWCOUNT, COLUMNCOUNT, CELLCOUNT and CELLS, a list of maps (FLAGS, WIDTHWITHGAP, HEIGHTWITHGAP,
 * UNKNOWN (a handle) and CONTENTS, a list of maps of the cell contents' geometry).
 */
public class DwgTableGeometry extends AbstractDwgObject implements DwgNonEntityObject {

    @Override
    public DwgObjectType objectType() { return DwgObjectType.TABLEGEOMETRY; }

    @Override
    public boolean isEntity() { return false; }
}
