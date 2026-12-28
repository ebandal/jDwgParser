package io.dwg.render.model.entity;

public class Leader extends Entity {
    public int pathType;                        // 0 straight segments, 1 spline
    public double[][] points;                   // WCS
    public double[] endTangent;                 // of a spline path; null = free
    public boolean arrowhead;
    public double arrowSize;                    // 0 = no arrow head is drawn
    public long arrowBlock;                     // BLOCK_HEADER of the arrow head; 0 = closed filled
}
