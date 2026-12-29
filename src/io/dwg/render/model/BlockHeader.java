package io.dwg.render.model;

public class BlockHeader {
    public long handle;
    public String name;
    public boolean anonymous;
    public boolean xref;
    /** The path of the drawing an xref is, when it is to be drawn; its one entity is then the text of the path. */
    public String xrefPath;
    public double[] basePoint;

    /** The block of a layout. The number other programs show after the name is not always stored. */
    public boolean isPaperSpace() {
        return "*PAPER_SPACE".equalsIgnoreCase(name);
    }

    public boolean isModelSpace() {
        return "*MODEL_SPACE".equalsIgnoreCase(name);
    }
}
