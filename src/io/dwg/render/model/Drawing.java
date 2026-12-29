package io.dwg.render.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.dwg.render.model.entity.Entity;

/** Decoded content of a drawing, as far as the decoders support it. */
public class Drawing {
    public List<Entity> modelSpace = new ArrayList<>();
    /** BLOCK_HEADER handle -> block */
    public Map<Long, BlockHeader> blocks = new HashMap<>();
    /** BLOCK_HEADER handle -> entities owned by the block, in file order */
    public Map<Long, List<Entity>> blockEntities = new HashMap<>();
    /** LAYER handle -> layer */
    public Map<Long, Layer> layers = new HashMap<>();

    /** LTYPE handle -> its dashes (> 0 dash, < 0 gap, 0 dot); a continuous one is not here */
    public Map<Long, double[]> linetypes = new HashMap<>();
    /** STYLE handle -> text style */
    public Map<Long, TextStyle> textStyles = new HashMap<>();
    /** The code page of the drawing (header of the file), for big fonts. */
    public int codePage;
    /** The factor of all linetypes (header variable LTSCALE). */
    public double linetypeScale = 1.0;
    /** Whether the drawing shows its lineweights (header variable LWDISPLAY). */
    public boolean lineweightsShown;
    public int entityCount;         // all entities in the file, supported or not
    public int decodedCount;        // entities of supported types decoded
    public int failedCount;         // entities or table records that failed to decode

    /** The paper of the model space layout in millimetres, 0 when the drawing does not say. */
    public double paperWidth;
    public double paperHeight;

    /** The layouts in the order of their tabs, without the model space. */
    public List<Layout> layouts = new ArrayList<>();
    /** Whether the dashes in a viewport are as long as those on the paper (header variable PSLTSCALE). */
    public boolean paperLinetypeScale = true;

    /** The layout of that name (upper and lower case count the same), or null. */
    public Layout layout(String name) {
        for (Layout l : layouts) {
            if (l.name.equalsIgnoreCase(name)) {
                return l;
            }
        }
        return null;
    }

    public List<Entity> entitiesOf(long blockHandle) {
        List<Entity> list = blockEntities.get(blockHandle);
        return list == null ? Collections.emptyList() : list;
    }
}
