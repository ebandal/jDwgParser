package io.dwg.render.model;

public class Layer {
    public long handle;
    public String name;
    public int color;           // color index, or Entity.TRUE_COLOR and an RGB value
    public long ltypeHandle;
    public int lineweight = io.dwg.render.model.entity.Entity.LINEWEIGHT_DEFAULT;
    public boolean frozen;
    public boolean off;

    public boolean isLayerZero() {
        return "0".equals(name);
    }

    public boolean isHidden() {
        return frozen || off;
    }
}
