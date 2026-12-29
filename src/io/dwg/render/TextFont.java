package io.dwg.render;

import java.awt.Font;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.util.Locale;

/** The letters of a text for a text height of 1: Y up, the start of the baseline at the origin. */
abstract class TextFont {

    /** The system font that stands for all fonts that are not found. */
    static final TextFont SYSTEM = new SystemFont(Font.PLAIN);
    private static final TextFont[] STYLED = { SYSTEM, new SystemFont(Font.BOLD), new SystemFont(Font.ITALIC),
            new SystemFont(Font.BOLD | Font.ITALIC) };

    /** The system font, bold or italic. */
    static TextFont system(boolean bold, boolean italic) {
        return STYLED[(bold ? 1 : 0) + (italic ? 2 : 0)];
    }

    /** Where the text ends, in text heights. */
    abstract double width(String s);

    abstract Shape outline(String s);

    /** How far letters reach below the baseline, in text heights. */
    abstract double below();

    /** What a tracking factor adds after each letter, in text heights. */
    double tracking(String letter, double factor) {
        return width(letter) * (factor - 1.0);
    }

    /** Whether the outline is made of pen strokes; else it is an area to fill. */
    abstract boolean isStroked();

    private static final class SystemFont extends TextFont {
        private final Font font;
        private static final FontRenderContext FRC = new FontRenderContext(null, true, true);
        /** height of a capital letter in font units; the text height of a drawing is the capital height */
        /** the average letter of a sans serif font, in text heights */
        private static final double AVERAGE_WIDTH = 0.617;
        private final double capHeight;
        private final double below;

        SystemFont(int style) {
            font = new Font(Font.SANS_SERIF, style, 100);
            capHeight = font.createGlyphVector(FRC, "H").getVisualBounds().getHeight();
            below = font.createGlyphVector(FRC, "g").getVisualBounds().getMaxY() / capHeight;
        }

        @Override
        double width(String s) {
            return s.isEmpty() ? 0.0 : font.createGlyphVector(FRC, s).getLogicalBounds().getWidth() / capHeight;
        }

        @Override
        Shape outline(String s) {
            return AffineTransform.getScaleInstance(1.0 / capHeight, -1.0 / capHeight)
                    .createTransformedShape(font.createGlyphVector(FRC, s).getOutline());
        }

        @Override
        double below() {
            return below;
        }

        @Override
        double tracking(String letter, double factor) {
            return AVERAGE_WIDTH * (factor - 1.0);
        }

        @Override
        boolean isStroked() {
            return false;
        }
    }

    /**
     * A TrueType font. The text height is that of its letter A; the letters it does not have
     * (Hangul in a Latin font) come from another one. What tracking adds is relative to the average
     * width of the letters, not to each one.
     */
    static final class TrueType extends TextFont {
        private static final float SIZE = 1000f;
        private static final FontRenderContext FRC = new FontRenderContext(null, true, true);
        private final Font font;
        private final TextFont others;
        private final double capHeight;
        private final double below;
        private final double averageWidth;

        /**
         * @param averageWidth of the letters, in ems
         * @param others       for the letters the font does not have
         */
        TrueType(Font font, double averageWidth, TextFont others) {
            this.font = font.deriveFont(SIZE);
            this.others = others;
            char a = letter('A');
            double h = a == 0 ? 0.0 : -this.font.createGlyphVector(FRC, String.valueOf(a)).getOutline().getBounds2D().getMinY();
            capHeight = h > 0.0 ? h : 0.7 * SIZE;
            this.averageWidth = averageWidth * SIZE / capHeight;
            char g = letter('g');
            below = g == 0 ? 0.0 : Math.max(0.0, this.font.createGlyphVector(FRC, String.valueOf(g)).getOutline().getBounds2D().getMaxY()) / capHeight;
        }

        /** The code of a letter in the font, 0 if it is not there. Symbol fonts have theirs from F000 on. */
        private char letter(char c) {
            return font.canDisplay(c) ? c : c < 0x100 && font.canDisplay((char) (0xF000 + c)) ? (char) (0xF000 + c) : 0;
        }

        @Override
        double width(String s) {
            return walk(s, null);
        }

        @Override
        Shape outline(String s) {
            Path2D.Double path = new Path2D.Double();
            walk(s, path);
            return path;
        }

        private double walk(String s, Path2D.Double out) {
            double x = 0.0;
            for (int i = 0; i < s.length();) {
                boolean own = letter(s.charAt(i)) != 0;
                StringBuilder run = new StringBuilder();
                int end = i;
                for (; end < s.length() && letter(s.charAt(end)) != 0 == own; end++) {
                    run.append(own ? letter(s.charAt(end)) : s.charAt(end));
                }
                if (own) {
                    java.awt.font.GlyphVector v = font.createGlyphVector(FRC, run.toString());
                    if (out != null) {
                        AffineTransform t = AffineTransform.getTranslateInstance(x, 0.0);
                        t.scale(1.0 / capHeight, -1.0 / capHeight);
                        out.append(v.getOutline().getPathIterator(t), false);
                    }
                    x += v.getLogicalBounds().getWidth() / capHeight;
                } else {
                    if (out != null) {
                        out.append(others.outline(run.toString()).getPathIterator(AffineTransform.getTranslateInstance(x, 0.0)), false);
                    }
                    x += others.width(run.toString());
                }
                i = end;
            }
            return x;
        }

        @Override
        double below() {
            return below;
        }

        @Override
        double tracking(String letter, double factor) {
            return averageWidth > 0.0 ? averageWidth * (factor - 1.0) : super.tracking(letter, factor);
        }

        @Override
        boolean isStroked() {
            return false;
        }
    }

    /** A shape font, with a big font for the characters of a double byte character set if there is one. */
    static final class Shx extends TextFont {
        private final ShxFont font;
        private final ShxFont big;
        private final Charset bigCharset;

        Shx(ShxFont font, ShxFont big, Charset bigCharset) {
            this.font = font;
            this.big = big;
            this.bigCharset = bigCharset;
        }

        @Override
        double below() {
            return font.below() / font.height();
        }

        @Override
        boolean isStroked() {
            return true;
        }

        @Override
        double width(String s) {
            return walk(s, null);
        }

        @Override
        Shape outline(String s) {
            Path2D.Double path = new Path2D.Double();
            walk(s, path);
            return path;
        }

        private double walk(String s, Path2D.Double out) {
            double x = 0.0;
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                double scale = 1.0 / font.height();
                ShxFont.Glyph g = null;
                if (big != null && c >= ' ') {
                    g = big.glyph(bigCode(c));              // also its own space, if it has one
                    if (g != null) {
                        scale = 1.0 / big.height();
                    }
                }
                if (g == null) {
                    g = font.glyph(code(c));
                }
                if (g != null) {
                    if (out != null) {
                        AffineTransform t = AffineTransform.getTranslateInstance(x, 0.0);
                        t.scale(scale, scale);
                        out.append(g.path.getPathIterator(t), false);
                    }
                    x += g.advance * scale;
                } else if (c >= ' ') {
                    // not in the font: the outline of the letter in the system font
                    String letter = String.valueOf(c);
                    if (out != null) {
                        out.append(SYSTEM.outline(letter).getPathIterator(AffineTransform.getTranslateInstance(x, 0.0)), false);
                    }
                    x += SYSTEM.width(letter);
                }
            }
            return x;
        }

        /** The number of a character in the font: Unicode, or in the older kind codes of its own from 127 on. */
        private int code(char c) {
            int[] codes;
            switch (c) {
                case '\u00B0': codes = new int[] { 0xB0, 127 }; break;
                case '\u00B1': codes = new int[] { 0xB1, 128 }; break;
                case '\u00D8':
                case '\u2205': codes = new int[] { 0x2205, 129, 0xD8 }; break;
                default: return c;
            }
            for (int code : codes) {
                if (font.has(code) && (code > 129 || !font.isUnicode())) {
                    return code;
                }
            }
            return c;
        }

        private int bigCode(char c) {
            try {
                ByteBuffer b = bigCharset.newEncoder().onUnmappableCharacter(CodingErrorAction.REPORT)
                        .encode(CharBuffer.wrap(new char[] { c }));
                return b.remaining() == 2 ? (b.get(0) & 0xFF) << 8 | b.get(1) & 0xFF
                        : b.remaining() == 1 ? b.get(0) & 0xFF : 0;
            } catch (CharacterCodingException e) {
                return 0;
            }
        }
    }

    /**
     * The character set the characters of a big font are numbered in. The file does not say it;
     * these are the big fonts in common use, and others are taken to be in that of the drawing.
     */
    static Charset bigFontCharset(String name, Charset ofDrawing) {
        String n = name.toLowerCase(Locale.ROOT);
        String charset = n.matches("wh.*txt|hangul.*|kor.*") ? "x-windows-949"
                : n.matches("gbcbig|hztxt.*|gb.*") ? "GBK"
                : n.matches("chinese.*|tch.*") ? "x-windows-950"
                : n.matches("@?extfont2?|bigfont|jp.*") ? "windows-31j" : null;
        return charset != null && Charset.isSupported(charset) ? Charset.forName(charset) : ofDrawing;
    }
}
