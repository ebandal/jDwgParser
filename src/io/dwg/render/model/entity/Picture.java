package io.dwg.render.model.entity;

/**
 * IMAGE (spec §20.4.80). The parts are its outline and the path of its file, which stands for the
 * picture when the file is not found.
 */
public class Picture extends Compound {
    /** The lower left corner, and the vectors of one pixel, WCS. */
    public double[] origin;
    public double[] u;
    public double[] v;
    /** In pixels. */
    public double width;
    public double height;
    /** The clip boundary in pixels, y down from the upper left pixel, whose center is (0, 0); null for none. */
    public double[][] clip;
    /** Whether the inside of the boundary is left out instead of the outside. */
    public boolean clipInverted;
    /** As it is in the file, empty when it has none. */
    public String path = "";
    public boolean loaded = true;
    public boolean shown = true;
    /** Whether it is shown when it is not aligned with the axes of the output. */
    public boolean shownTurned = true;
    /** Whether what lies behind is seen through its transparent pixels. */
    public boolean transparent;
    /** 0 to 100. */
    public int brightness = 50;
    public int contrast = 50;
    public int fade;
    public boolean frame = true;

    /** The outline of a picture of this size in pixels: the boundary, or the edges without one. */
    public Wireframe outline(double width, double height) {
        double[][] pixels = clip != null ? clip : new double[][] { { -0.5, -0.5 }, { width - 0.5, -0.5 },
                { width - 0.5, height - 0.5 }, { -0.5, height - 0.5 } };
        double[][] wire = new double[pixels.length + 1][];
        for (int i = 0; i < wire.length; i++) {
            double[] p = pixels[i % pixels.length];
            double x = p[0] + 0.5, y = height - (p[1] + 0.5);
            wire[i] = new double[] { origin[0] + u[0] * x + v[0] * y, origin[1] + u[1] * x + v[1] * y,
                    origin[2] + u[2] * x + v[2] * y };
        }
        Wireframe e = new Wireframe();
        e.wires.add(wire);
        return e;
    }
}
