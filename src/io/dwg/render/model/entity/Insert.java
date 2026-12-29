package io.dwg.render.model.entity;

import java.util.ArrayList;
import java.util.List;

/** Block reference. */
public class Insert extends Entity {
    public double[] insertion;                  // OCS
    public double[] scale = { 1.0, 1.0, 1.0 };
    public double rotation;                     // radians
    public double[] extrusion;
    public boolean hasAttribs;
    public long blockHandle;                    // BLOCK_HEADER
    public int columnCount = 1;                 // MINSERT grid
    public int rowCount = 1;
    public double columnSpacing;
    public double rowSpacing;
    public List<Text> attribs = new ArrayList<>();
    public double[][] clip;                     // the boundary its content is clipped to (XCLIP), in block coordinates, or null
    public boolean clipInverted;                // what is inside the boundary is hidden, not what is outside
    public boolean table;                       // ACAD_TABLE
}
