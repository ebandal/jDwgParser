package io.dwg.render.model;

/** A STYLE record: the fonts of texts. */
public class TextStyle {
    public String fontFile = "";
    public String bigFontFile = "";
    /** The TrueType font, when the style names it: its family and style. */
    public String fontFamily = "";
    public boolean bold;
    public boolean italic;
    /** The width factor and the slant (radians) of an MTEXT; a TEXT has its own. */
    public double widthFactor = 1.0;
    public double oblique;
    /** The height all texts of the style have, 0 when each has its own. */
    public double fixedHeight;
}
