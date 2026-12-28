package io.dwg.render.model.entity;

import io.dwg.render.model.DwgObject;

/** Common entity data (DWG specification, "Common entity format"). */
public abstract class Entity {
    public static final int MODE_OWNED = 0;         // owner handle is in the handle stream (inside a block)
    public static final int MODE_PAPER_SPACE = 1;
    public static final int MODE_MODEL_SPACE = 2;

    public static final int COLOR_BYBLOCK = 0;
    public static final int COLOR_BYLAYER = 256;

    /** With this bit, a color is not an index: the low 24 bits are its RGB value. */
    public static final int TRUE_COLOR = 1 << 24;

    public DwgObject object;
    public long handle;
    public int entMode;
    public int numReactors;
    public boolean noLinks;
    public int color;               // color index; 0 = BYBLOCK, 256 = BYLAYER
    public double ltypeScale;
    public int ltypeFlags;          // 0 = BYLAYER, 1 = BYBLOCK, 2 = continuous, 3 = ltypeHandle
    public long ltypeHandle;
    public int plotstyleFlags;
    public boolean invisible;
    public int lineweight;

    public long ownerHandle;        // BLOCK_HEADER (or parent entity) when entMode is MODE_OWNED, else 0
    public long layerHandle;

    public boolean inModelSpace() {
        return entMode == MODE_MODEL_SPACE;
    }
}
