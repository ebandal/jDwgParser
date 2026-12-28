package io.dwg.render.model.entity;

/** RAY and XLINE (spec §20.4.42, §20.4.43): drawn across the picture, not counted in its extents. */
public class InfiniteLine extends Entity {
    public double[] base;                       // WCS
    public double[] direction;                  // WCS
    public boolean ray;                         // starts at the base point
}
