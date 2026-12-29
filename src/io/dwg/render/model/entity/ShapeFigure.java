package io.dwg.render.model.entity;

/** SHAPE (spec §20.4.37): a figure of a shape file. */
public class ShapeFigure extends Entity {
    /** OCS */
    public double[] insertion;
    public double[] extrusion;
    public double scale = 1.0;
    public double rotation;
    public double widthFactor = 1.0;
    public double oblique;
    /** The number of the shape in the file of its STYLE. */
    public int number;
    public long styleHandle;
}
