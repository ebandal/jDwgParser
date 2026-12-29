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

    /** Where the lines at a text are, relative to its height. */
    static double lineAt(TextFont font, char code) {
        boolean stroked = font.isStroked();
        return code == 'u' ? stroked ? -0.2 : -0.3 : code == 'o' ? stroked ? 1.2 : 1.25 : 0.5;
    }

    /** With a shape font the lines at a single line text begin and end this much before its letters. */
    private static final double LINE_SHIFT = -0.158;

    /**
     * Single line TEXT with its control codes, positioned so that its alignment point is at the
     * origin: with a shape font by the strokes it has, the lines at it and spaces after it
     * included, with another one by the widths of its letters.
     * @param hAlign 0 left, 1 center, 2 right, 3 aligned, 4 middle, 5 fit
     * @param vAlign 0 baseline, 1 bottom, 2 middle, 3 top
     * @return the letters, and the lines switched by {@code %%u}, {@code %%o} and {@code %%k}
     */
    static Path2D.Double[] aligned(TextFont font, String text, double height, double widthFactor, double oblique, int hAlign, int vAlign) {
        String s = plain(text);
        Path2D.Double lines = lines(font, text);
        Shape strokes = font.outline(s);
        if (font.isStroked() && lines.getCurrentPoint() != null) {
            Path2D.Double all = new Path2D.Double(strokes);
            all.append(lines, false);
            strokes = all;
        }
        Rectangle2D ink = hAlign == 0 ? null : ink(strokes);
        double from = 0.0, to = hAlign == 0 ? 0.0 : font.width(s);
        if (ink != null && font.isStroked()) {
            from = ink.getMinX();
            to = s.endsWith(" ") ? Math.max(ink.getMaxX(), to) : ink.getMaxX();
        }
        double ax = (hAlign == 1 || hAlign == 4 ? (from + to) / 2.0 : hAlign == 2 ? to : 0.0) * height * widthFactor;
        double ay = vAlign == 3 ? height : vAlign == 2 ? height / 2.0 : vAlign == 1 ? -font.below() * height : 0.0;
        if (hAlign == 4 && vAlign == 0) {
            ay = (ink == null ? 0.5 : ink.getCenterY()) * height;
        }
        Path2D.Double letters = new Path2D.Double(line(font, s, height, widthFactor, oblique));
        letters.transform(AffineTransform.getTranslateInstance(-ax, -ay));
        AffineTransform at = AffineTransform.getTranslateInstance(-ax, -ay);
        at.concatenate(new AffineTransform(height * widthFactor, 0.0, height * Math.tan(oblique), height, 0.0, 0.0));
        lines.transform(at);
        return new Path2D.Double[] { letters, lines };
    }

    /** The lines at a single line text of height 1: each code switches one on or off. */
    private static Path2D.Double lines(TextFont font, String text) {
        Path2D.Double path = new Path2D.Double();
        double[] from = { -1.0, -1.0, -1.0 };               // where the line begins, or -1
        String codes = "uok", raw = text == null ? "" : text;
        double shift = font.isStroked() ? LINE_SHIFT : 0.0;
        for (int i = 0; i <= raw.length(); i++) {
            boolean end = i == raw.length();
            int code = -1;
            if (!end) {
                if (!raw.startsWith("%%", i) || i + 2 >= raw.length()) {
                    continue;
                }
                code = codes.indexOf(Character.toLowerCase(raw.charAt(i + 2)));
            }
            for (int k = 0; k < 3; k++) {
                if (k == code || end && from[k] >= 0.0) {
                    double x = font.width(plain(raw.substring(0, i)));
                    if (from[k] < 0.0) {
                        from[k] = x;
                        continue;
                    }
                    if (x > from[k]) {
                        double y = lineAt(font, codes.charAt(k));
                        path.moveTo(from[k] + shift, y);
                        path.lineTo(x + shift, y);
                    }
                    from[k] = -1.0;
                }
            }
            i += end ? 0 : 2;
        }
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
