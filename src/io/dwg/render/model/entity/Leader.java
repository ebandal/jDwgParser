package io.dwg.render.model.entity;

public class Leader extends Entity {
    public int pathType;                        // 0 straight segments, 1 spline
    public double[][] points;                   // WCS
    public double[] endTangent;                 // of a spline path; null = free
    public boolean arrowhead;
    public double arrowSize;                    // 0 = no arrow head is drawn
    public long arrowBlock;                     // BLOCK_HEADER of the arrow head; 0 = closed filled
    public double[] extrusion;                  // of its plane, null = Z
    /** The points as the file has them, when {@link #points} has a hook line too; else null. */
    public double[][] filePoints;
}
