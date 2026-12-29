package io.dwg.render.model.entity;

import java.util.ArrayList;
import java.util.List;

/**
 * REGION, 3DSOLID or BODY drawn by the edges of its ACIS model and the isolines AutoCAD stores
 * with it (spec §20.4.41): each wire is a chain of points, drawn as connected lines in plan view.
 */
public class Wireframe extends Entity {
    public final List<double[][]> wires = new ArrayList<>();    // per wire its points, WCS
    public boolean filled;                      // the area inside instead of the lines
}
