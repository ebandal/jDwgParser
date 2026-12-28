package io.dwg.render.model.entity;

import java.util.ArrayList;
import java.util.List;

/** POLYLINE (polygon mesh): a grid of m rows of n vertices. */
public class PolygonMesh extends Entity {
    public int m;
    public int n;
    public boolean mClosed;
    public boolean nClosed;
    /** A smooth surface was fitted: its vertices are drawn, not the control points. */
    public boolean smooth;
    public List<double[]> vertices = new ArrayList<>();     // WCS, row by row
}
