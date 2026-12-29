package io.dwg.render.model;

import java.util.ArrayList;
import java.util.List;

import io.dwg.render.model.entity.Entity;

/** A layout: a sheet of paper with its own entities and with viewports that show the model space. */
public class Layout {
    public String name;
    public int tabOrder;
    /** The BLOCK_HEADER of its entities. */
    public long blockHandle;
    /** The sheet in the coordinates of the layout, {x0, y0, x1, y1}; null when the drawing does not say. */
    public double[] sheet;
    /** Millimetres per unit of the sheet: 1 or 25.4; 0 when the drawing does not say. */
    public double millimetres;
    /** Whether the viewports are drawn before the entities of the paper space, whatever their order. */
    public boolean viewportsFirst = true;
    /** In drawing order. The viewport that is the paper space itself is left out. */
    public List<Entity> entities = new ArrayList<>();
}
