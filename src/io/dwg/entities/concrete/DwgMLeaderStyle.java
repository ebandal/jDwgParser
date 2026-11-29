package io.dwg.entities.concrete;

import io.dwg.entities.AbstractDwgObject;
import io.dwg.entities.DwgNonEntityObject;
import io.dwg.entities.DwgObjectType;

/**
 * MLEADERSTYLE (a class, spec §20.4.87): the style of MULTILEADER entities. All fields are in
 * {@link #values()} under the names of {@code MLeaderStyleObjectReader}; NEWFORMAT tells whether
 * the text angle type and "always align text left" are there (R2010+, or the EED of
 * ACAD_MLEADERVER).
 */
public class DwgMLeaderStyle extends AbstractDwgObject implements DwgNonEntityObject {

    @Override
    public DwgObjectType objectType() { return DwgObjectType.MLEADERSTYLE; }

    @Override
    public boolean isEntity() { return false; }

    /** The style description (DXF 3). */
    public String description() { return value("DESCRIPTION") instanceof String ? (String) value("DESCRIPTION") : ""; }
}
