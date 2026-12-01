package io.dwg.entities.concrete;

import io.dwg.entities.AbstractDwgObject;
import io.dwg.entities.DwgNonEntityObject;
import io.dwg.entities.DwgObjectType;

/**
 * TABLECONTENT (a class, spec §20.4.97): the rows, columns and cells of a table, in {@link #values()}
 * in the form of the table content of an R2010+ ACAD_TABLE (see {@code TableObjectReader}). In older
 * files written by AutoCAD 2008 or later it is the round-trip copy of a table's R2010 data.
 */
public class DwgTableContent extends AbstractDwgObject implements DwgNonEntityObject {

    @Override
    public DwgObjectType objectType() { return DwgObjectType.TABLECONTENT; }

    @Override
    public boolean isEntity() { return false; }
}
