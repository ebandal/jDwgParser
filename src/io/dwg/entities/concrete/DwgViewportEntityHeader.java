package io.dwg.entities.concrete;

import io.dwg.entities.AbstractDwgTableRecord;
import io.dwg.entities.DwgObjectType;

/**
 * VP_ENT_HDR, the viewport entity header table record (type 71, spec §20.4.70): one per
 * VIEWPORT entity of R13–R2000 files. Its values: ON (the 1 bit of DXF group 70), and the
 * handles VIEWPORT (the viewport entity) and PREVIOUS (the previous header in the chain).
 */
public class DwgViewportEntityHeader extends AbstractDwgTableRecord {

    @Override
    public DwgObjectType objectType() { return DwgObjectType.VP_ENT_HDR; }
}
