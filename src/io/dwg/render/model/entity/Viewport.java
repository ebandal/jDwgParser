package io.dwg.render.model.entity;

import java.util.HashSet;
import java.util.Set;

/** VIEWPORT (spec §20.4.38): a window in a layout that shows the model space. */
public class Viewport extends Entity {
    /** The window in the layout. */
    public double[] center;
    public double width;
    public double height;
    /** The point of the model the view looks at, and the direction from there to the viewer (WCS). */
    public double[] target = { 0.0, 0.0, 0.0 };
    public double[] direction = { 0.0, 0.0, 1.0 };
    public double twist;
    /** The middle of the window in the plane of the view, from the target, and how much of it is seen upwards. */
    public double[] viewCenter = { 0.0, 0.0 };
    public double viewHeight;
    public boolean on = true;
    /** Whether the view is a perspective, seen from {@link #target} + {@link #direction} through a lens of so many millimetres. */
    public boolean perspective;
    public double lens;
    /** Whether the model is shown shaded or with hidden lines removed. */
    public boolean shaded;
    /** The LAYERs frozen in this viewport. */
    public Set<Long> frozenLayers = new HashSet<>();
    /** The entity in the layout that is the edge of the window, 0 for a rectangle. */
    public long clipHandle;
    public Entity clip;

    /** Whether the model is seen from above. */
    public boolean isPlan() {
        return !(perspective && lens > 0.0) && direction[2] > 0.0 && Math.hypot(direction[0], direction[1]) <= 1e-9 * direction[2];
    }
}
