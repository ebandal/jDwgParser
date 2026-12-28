package io.dwg.render.model.entity;

import java.util.ArrayList;
import java.util.List;

/**
 * MULTILEADER (spec §20.4.48, §20.4.86): leader lines, and a text or a block as content. The
 * colors of the parts are color indexes; BYBLOCK stands for the color of the MULTILEADER.
 */
public class MLeader extends Entity {
    public List<Leader> lines = new ArrayList<>();      // each with its own color
    public MText text;                                  // with its own color; null without a text
    public long blockHandle;                            // BLOCK_HEADER; 0 without a block
    public int blockColor;
    /** Block to WCS, 4 x 4 by rows (the translation is in 3, 7 and 11); null when not stored. */
    public double[] blockMatrix;
    public double[] blockLocation;
    public double[] blockScale = { 1.0, 1.0, 1.0 };
    public double blockRotation;
    /** The texts of the block's attributes, in the block's coordinates. */
    public List<Text> blockTexts = new ArrayList<>();
    /** The frame round the text: its distance, or -1 without a frame. */
    public double frameGap = -1;
    /** Where the landing meets the content; the frame reaches it. */
    public double[] contentBase;
}
