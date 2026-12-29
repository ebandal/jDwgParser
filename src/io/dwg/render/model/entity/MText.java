package io.dwg.render.model.entity;

public class MText extends Entity {
    public double[] insertion;                  // WCS
    public double[] extrusion;
    public double[] xAxis;                      // WCS direction of the text
    public double rectWidth;
    public long styleHandle;
    public double height;
    public int attachment;                      // 1-3 top, 4-6 middle, 7-9 bottom; left, center, right
    public static final int SIDEWAYS = 3;
    public int direction;                       // SIDEWAYS: each line right of the one before, else below it
    public int spacingStyle;                    // 2 exactly, else lines are at least that far apart
    public double spacingFactor = 1.0;
    public static final int BACKGROUND = 1;
    public static final int BACKGROUND_WINDOW = 2;      // in the color of the drawing's background
    public static final int FRAME = 0x10;
    public int backgroundFlags;
    public double backgroundScale = 1.5;        // the gap round the text is (this - 1) text heights
    public int backgroundColor;
    public String text;                         // with formatting codes
}
