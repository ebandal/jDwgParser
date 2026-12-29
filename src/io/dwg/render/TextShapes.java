package io.dwg.render;

import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.awt.geom.Rectangle2D;
import java.util.List;

/**
 * Text as outlines, in drawing units with Y up and the baseline start at the origin.
 * The font is given by the caller; without one it is the system font.
 */
final class TextShapes {
    private TextShapes() {
    }

    static double width(String s, double height, double widthFactor) {
        return TextFont.SYSTEM.width(s) * height * widthFactor;
    }

    /** One line of text; oblique is the slant angle in radians. */
    static Shape line(TextFont font, String s, double height, double widthFactor, double oblique) {
        AffineTransform at = new AffineTransform(height * widthFactor, 0.0, height * Math.tan(oblique), height, 0.0, 0.0);
        return at.createTransformedShape(font.outline(s));
    }

    /**
     * Single line TEXT, positioned so that its alignment point is at the origin: with a shape font
     * by the strokes it has, with another one by the widths of its letters.
     * @param hAlign 0 left, 1 center, 2 right, 3 aligned, 4 middle, 5 fit
     * @param vAlign 0 baseline, 1 bottom, 2 middle, 3 top
     */
    static Shape aligned(TextFont font, String s, double height, double widthFactor, double oblique, int hAlign, int vAlign) {
        Rectangle2D ink = hAlign == 0 ? null : ink(font.outline(s));
        double from = 0.0, to = hAlign == 0 ? 0.0 : font.width(s);
        if (ink != null && font.isStroked()) {
            from = ink.getMinX();
            to = ink.getMaxX();
        }
        double ax = (hAlign == 1 || hAlign == 4 ? (from + to) / 2.0 : hAlign == 2 ? to : 0.0) * height * widthFactor;
        double ay = vAlign == 3 ? height : vAlign == 2 ? height / 2.0 : vAlign == 1 ? -font.below() * height : 0.0;
        if (hAlign == 4 && vAlign == 0) {
            ay = (ink == null ? 0.5 : ink.getCenterY()) * height;
        }
        Path2D.Double path = new Path2D.Double(line(font, s, height, widthFactor, oblique));
        path.transform(AffineTransform.getTranslateInstance(-ax, -ay));
        return path;
    }

    /** The bounds of what is drawn (those of a curve, not of its control points), or null for nothing. */
    static Rectangle2D ink(Shape s) {
        double[] p = new double[6];
        double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
        for (PathIterator it = s.getPathIterator(null, 0.002); !it.isDone(); it.next()) {
            if (it.currentSegment(p) != PathIterator.SEG_CLOSE) {
                x0 = Math.min(x0, p[0]);
                y0 = Math.min(y0, p[1]);
                x1 = Math.max(x1, p[0]);
                y1 = Math.max(y1, p[1]);
            }
        }
        return x0 > x1 ? null : new Rectangle2D.Double(x0, y0, x1 - x0, y1 - y0);
    }

    /** Single line text without its control codes ({@link io.dwg.api.PlainText#ofText}). */
    static String plain(String s) {
        return io.dwg.api.PlainText.ofText(s);
    }

    /** Lines of an MTEXT content without its formatting codes ({@link io.dwg.api.PlainText#linesOfMText}). */
    static List<String> plainLines(String s) {
        return io.dwg.api.PlainText.linesOfMText(s);
    }
}
