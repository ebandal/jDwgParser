package io.dwg.render;

import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;

/**
 * Text as outlines, in drawing units with Y up and the baseline start at the origin.
 * The font is given by the caller; without one it is the system font.
 */
final class TextShapes {
    /** distance between the baselines of MTEXT lines, relative to the text height */
    private static final double LINE_SPACING = 5.0 / 3.0;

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

    /**
     * MTEXT paragraph, positioned so that its attachment point is at the origin. What counts is
     * the ink of each line, spaces before it included; the text reaches from the height of the
     * first line to the baseline of the last one, or to the ink below that.
     * @param attachment 1-3 top, 4-6 middle, 7-9 bottom; left, center, right
     * @param rectWidth  width to wrap at, 0 for no wrapping
     */
    static Shape paragraph(TextFont font, String content, double height, double widthFactor, double oblique,
                           int attachment, double rectWidth) {
        List<String> lines = new ArrayList<>();
        for (String line : plainLines(content)) {
            wrap(font, line, height * widthFactor, rectWidth, lines);
        }
        int column = attachment >= 1 && attachment <= 9 ? (attachment - 1) % 3 : 0;
        int row = attachment >= 1 && attachment <= 9 ? (attachment - 1) / 3 : 0;
        double spacing = height * LINE_SPACING;
        Rectangle2D last = ink(font.outline(lines.get(lines.size() - 1)));
        double total = height + (lines.size() - 1) * spacing - (last == null ? 0.0 : Math.min(0.0, last.getMinY()) * height);
        double top = row == 0 ? 0.0 : row == 1 ? total / 2.0 : total;

        Path2D.Double path = new Path2D.Double();
        for (int i = 0; i < lines.size(); i++) {
            String s = lines.get(i);
            if (s.trim().isEmpty()) {
                continue;
            }
            int indent = 0;
            while (s.charAt(indent) == ' ') indent++;
            double before = font.width(s.substring(0, indent));
            s = s.substring(indent);
            Rectangle2D ink = ink(font.outline(s));
            if (ink == null) {
                continue;
            }
            double x = (before - ink.getMinX() - (before + ink.getWidth()) * column / 2.0) * height * widthFactor;
            double y = top - height - i * spacing;
            path.append(AffineTransform.getTranslateInstance(x, y)
                    .createTransformedShape(line(font, s, height, widthFactor, oblique)), false);
        }
        return path;
    }

    /** The bounds of what is drawn (those of a curve, not of its control points), or null for nothing. */
    private static Rectangle2D ink(Shape s) {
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

    /** The width that decides where a line is broken: to the end of the ink, not of the last letter's cell. */
    private static double inkWidth(TextFont font, String s) {
        double full = font.width(s);
        if (full == 0.0) {
            return 0.0;
        }
        Rectangle2D ink = ink(font.outline(s));
        return ink == null ? full : ink.getMaxX() - (s.startsWith(" ") ? 0.0 : ink.getMinX());
    }

    private static void wrap(TextFont font, String line, double size, double rectWidth, List<String> out) {
        if (rectWidth <= 0.0 || inkWidth(font, line) * size <= rectWidth) {
            out.add(line);
            return;
        }
        StringBuilder current = new StringBuilder();
        for (String word : line.split(" ")) {
            String candidate = current.length() == 0 ? word : current + " " + word;
            if (current.length() > 0 && inkWidth(font, candidate) * size > rectWidth) {
                out.add(current.toString());
                current = new StringBuilder(word);
            } else {
                current = new StringBuilder(candidate);
            }
        }
        out.add(current.toString());
    }

    /**
     * The font an MTEXT content starts with: the argument of its first font code ({@code \\f} a
     * TrueType font, {@code \\F} a shape font file) when no text comes before it, else null.
     * The fonts of later codes are not used.
     */
    static String firstFont(String content) {
        for (int i = 0; content != null && i < content.length(); i++) {
            char c = content.charAt(i);
            if (c == '{') {
                continue;
            }
            if (c != '\\' || i + 1 >= content.length() || "fFHWCcTQAp".indexOf(content.charAt(i + 1)) < 0) {
                return null;
            }
            int end = content.indexOf(';', i);
            if (end < 0) {
                return null;
            }
            char code = content.charAt(i + 1);
            if (code == 'f' || code == 'F') {
                String name = content.substring(i + 2, end).split("[|,]", 2)[0];
                return code == 'f' && !name.toLowerCase(java.util.Locale.ROOT).endsWith(".shx") ? name + ".ttf" : name;
            }
            i = end;
        }
        return null;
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
