package io.dwg.render.model.entity;

/** Any DIMENSION type. Its picture is the content of an anonymous block, in OCS at the elevation. */
public class Dimension extends Entity {
    public long blockHandle;                    // BLOCK_HEADER
    public double[] extrusion;                  // null = Z
    public double elevation;
}
