package io.dwg.render;

import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

import io.dwg.render.model.entity.Entity;

/**
 * Lays out the content of an MTEXT with its formatting codes: height, width, slant, tracking, color
 * and font of runs, lines under, over and through them, stacked text, and the alignment, indents
 * and tabs of paragraphs. The spec does not describe how lines are placed; the distances were
 * measured on drawings.
 */
final class MTextLayout {

    /** The fonts of the codes {@code \f} and {@code \F}. */
    interface Fonts {
        /** @param shape true for the file of a shape font, with its big font (or ""); else a family name */
        TextFont font(String name, String bigFont, boolean shape, boolean bold, boolean italic);
    }

    /** A part of the text drawn in one color. */
    static final class Piece {
        final Path2D.Double path = new Path2D.Double();
        final boolean stroked;
        /** A color index or RGB color as in {@link Entity#color}, or {@link #OWN_COLOR}. */
        final int color;

        Piece(boolean stroked, int color) {
            this.stroked = stroked;
            this.color = color;
        }
    }

    /** The color of the entity itself. */
    static final int OWN_COLOR = Integer.MIN_VALUE;

    static final int EXACTLY = 2;

    /** distance between the baselines of lines, relative to the text height */
    private static final double LINE_SPACING = 5.0 / 3.0;
    /** what a line of letters takes below its baseline, relative to their height */
    private static final double DESCENT = 1.0 / 3.0;
    /** what a line of letters takes below and above, with a line there */
    private static final double UNDERLINE = -0.2, OVERLINE = 1.2;
    private static final char[] LINES = { 'u', 'o', 'k' };
    /** the gap between lines beside each other, and the width of an empty one, in text heights */
    private static final double SIDE_GAP = 2.0 / 3.0, SIDE_EMPTY = 1.0;
    /** the default distance of tabs, in text heights */
    private static final double TAB = 4.0;
    private static final double[] NO_TABS = {};

    // --- the content ---

    private static final class Format implements Cloneable {
        TextFont font;
        double height;
        double width;
        double oblique;
        double tracking = 1.0;
        int color = OWN_COLOR;
        int align;                          // 0 bottom, 1 center, 2 top
        boolean under, over, strike;

        boolean same(Format o) {
            return font == o.font && height == o.height && width == o.width && oblique == o.oblique && tracking == o.tracking
                    && color == o.color && align == o.align && under == o.under && over == o.over && strike == o.strike;
        }

        Format copy() {
            try {
                return (Format) clone();
            } catch (CloneNotSupportedException e) {
                throw new AssertionError(e);
            }
        }
    }

    private static final class Paragraph implements Cloneable {
        char align;                         // l, c, r, j, d, or 0 for that of the attachment
        double first, left, right;
        double[] tabs = NO_TABS;
        double spacing;                     // a factor, 0 for that of the entity

        Paragraph copy() {
            try {
                return (Paragraph) clone();
            } catch (CloneNotSupportedException e) {
                throw new AssertionError(e);
            }
        }
    }

    private enum Kind { WORD, SPACE, TAB, STACK }

    /** Letters of one format, a stacked text, or the space between. */
    private static final class Atom {
        Kind kind;
        Format f;
        String text;
        String lower;                       // STACK
        char separator;                     // STACK
        double advance;
        Rectangle2D ink;                    // at the pen position 0 on the baseline, or null
        double x;
    }

    private static final class Line {
        final List<Atom> atoms = new ArrayList<>();
        Paragraph paragraph;
        boolean first, last;                // of its paragraph
        double height;                      // for a line without letters
        double inkRight;
        double reference, top, cell, bottom;
    }

    private final Fonts fonts;
    private final double height;
    private final List<Line> paragraphs = new ArrayList<>();
    private Line current;
    private Paragraph paragraph = new Paragraph();
    private Format format;

    private MTextLayout(Fonts fonts, Format start) {
        this.fonts = fonts;
        this.height = start.height;
        this.format = start;
    }

    /**
     * The pieces of the text, positioned so that its attachment point is at the origin. What counts
     * is the ink of each line, spaces before it included; the text reaches from the top of the
     * first line to the baseline of the last one, or to the ink below that.
     * @param attachment    1-3 top, 4-6 middle, 7-9 bottom; left, center, right
     * @param rectWidth     width to wrap at, 0 for no wrapping
     * @param spacingStyle  {@link #EXACTLY}, or else lines are further apart when their text is higher
     */
    static List<Piece> layout(TextFont font, Fonts fonts, String content, double height, double widthFactor, double oblique,
                              int attachment, double rectWidth, int spacingStyle, double spacingFactor) {
        return layout(font, fonts, content, height, widthFactor, oblique, attachment, rectWidth, spacingStyle, spacingFactor, false, null);
    }

    /**
     * @param sideways each line is right of the one before, not below it
     * @param extent if not null, gets the top and the bottom of the text, which can be more than its ink;
     *               of lines beside each other also the left and the right, if it has room for them
     */
    static List<Piece> layout(TextFont font, Fonts fonts, String content, double height, double widthFactor, double oblique,
                              int attachment, double rectWidth, int spacingStyle, double spacingFactor, boolean sideways,
                              double[] extent) {
        Format start = new Format();
        start.font = font;
        start.height = height;
        start.width = widthFactor;
        start.oblique = oblique;
        MTextLayout l = new MTextLayout(fonts, start);
        l.parse(content == null ? "" : content);
        int column = attachment >= 1 && attachment <= 9 ? (attachment - 1) % 3 : 0;
        int row = attachment >= 1 && attachment <= 9 ? (attachment - 1) / 3 : 0;
        double width = Math.max(0.0, rectWidth), factor = spacingFactor > 0.0 ? spacingFactor : 1.0;
        // with a shape font the letters of such a text would stand below each other: not done yet
        return sideways && !font.isStroked() ? l.placeSideways(column, row, width, spacingStyle == EXACTLY, factor, extent)
                : l.place(column, row, width, spacingStyle == EXACTLY, factor, extent);
    }

    private void parse(String s) {
        Deque<Format> groups = new ArrayDeque<>();
        StringBuilder run = new StringBuilder();
        startParagraph();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '{') {
                flush(run);
                groups.push(format.copy());
            } else if (c == '}') {
                flush(run);
                if (!groups.isEmpty()) {
                    format = groups.pop();
                }
            } else if (c == '\n') {
                flush(run);
                startParagraph();
            } else if (c == '\t') {
                flush(run);
                add(Kind.TAB, "");
            } else if (c == '\r') {
                continue;
            } else if (c != '\\' || i + 1 >= s.length()) {
                run.append(c);
            } else {
                char code = s.charAt(++i);
                if (code == '\\' || code == '{' || code == '}') {
                    run.append(code);
                } else if (code == '~') {
                    run.append('\u00A0');
                } else if (code == 'U' && s.startsWith("+", i + 1)) {
                    run.append("\\U");              // read with the %% codes
                } else {
                    flush(run);
                    if ("fFHWCcTQAp".indexOf(code) >= 0) {
                        int end = s.indexOf(';', i);
                        String argument = s.substring(i + 1, end < 0 ? s.length() : end);
                        i = end < 0 ? s.length() : end;
                        apply(code, argument);
                    } else if (code == 'S') {
                        i = stack(s, i + 1);
                    } else {
                        toggle(code);
                    }
                }
            }
        }
        flush(run);
    }

    private void toggle(char code) {
        switch (code) {
        case 'P': case 'X': case 'N': startParagraph(); break;
        case 'L': format.under = true; break;
        case 'l': format.under = false; break;
        case 'O': format.over = true; break;
        case 'o': format.over = false; break;
        case 'K': format.strike = true; break;
        case 'k': format.strike = false; break;
        default: break;
        }
    }

    private void apply(char code, String a) {
        if (code == 'p') {
            readParagraph(a);
            return;
        }
        if (code == 'f' || code == 'F') {
            readFont(code, a);
            return;
        }
        boolean factor = a.endsWith("x") || a.endsWith("X");
        double v = number(factor ? a.substring(0, a.length() - 1) : a);
        if (Double.isNaN(v)) {
            return;
        }
        switch (code) {
        case 'H':
            if (v > 0.0) format.height = factor ? format.height * v : v;
            break;
        case 'W':
            if (v > 0.0) format.width = factor ? format.width * v : v;
            break;
        case 'Q': if (Math.abs(v) < 89.0) format.oblique = Math.toRadians(v); break;
        case 'T': if (v > 0.0) format.tracking = v; break;
        case 'A': format.align = v == 1.0 ? 1 : v == 2.0 ? 2 : 0; break;
        case 'C': if (v >= 0.0 && v <= 256.0) format.color = (int) v; break;
        case 'c': {
            int bgr = (int) (long) v;
            format.color = Entity.TRUE_COLOR | (bgr & 0xFF) << 16 | bgr & 0xFF00 | bgr >> 16 & 0xFF;
            break;
        }
        default: break;
        }
    }

    private void readFont(char code, String a) {
        String[] parts = a.split("\\|");
        String[] files = parts[0].split(",");
        String name = files.length == 0 ? "" : files[0];
        if (name.isEmpty()) {
            return;
        }
        boolean bold = false, italic = false;
        for (int i = 1; i < parts.length; i++) {
            bold |= parts[i].equals("b1");
            italic |= parts[i].equals("i1");
        }
        boolean shape = code == 'F' || name.toLowerCase(Locale.ROOT).endsWith(".shx");
        TextFont font = fonts.font(name, files.length > 1 ? files[1] : "", shape, bold, italic);
        if (font != null) {
            format.font = font;
        }
    }

    /**
     * {@code i} first line indent (from the left one), {@code l} left, {@code r} right, {@code q} alignment,
     * {@code t} tabs, {@code sm} line spacing. The other spacings (se, sa, b, a) are not used.
     */
    private void readParagraph(String a) {
        Paragraph p = paragraph.copy();
        List<Double> tabs = null;
        for (String part : a.split(",")) {
            if (part.startsWith("x")) {
                part = part.substring(1);
            }
            if (part.isEmpty()) {
                continue;
            }
            char c = part.charAt(0);
            String rest = part.substring(1);
            double v = number(rest);
            if (Character.isLetter(c)) {
                if (tabs != null) {
                    p.tabs = sorted(tabs);
                    tabs = null;
                }
                double or0 = Double.isNaN(v) ? 0.0 : v;             // also '*': the default
                switch (c) {
                case 'i': p.first = or0; break;
                case 'l': p.left = or0; break;
                case 'r': p.right = or0; break;
                case 'q': p.align = rest.isEmpty() || rest.charAt(0) == '*' ? 0 : rest.charAt(0); break;
                case 's': p.spacing = rest.startsWith("m") && number(rest.substring(1)) > 0.0 ? number(rest.substring(1)) : 0.0; break;
                case 't':
                    tabs = new ArrayList<>();
                    if (!Double.isNaN(v)) tabs.add(v);
                    break;
                default: break;
                }
            } else if (tabs != null && !Double.isNaN(number(part))) {
                tabs.add(number(part));
            }
        }
        if (tabs != null) {
            p.tabs = sorted(tabs);
        }
        paragraph = p;
        current.paragraph = p;
    }

    private static double[] sorted(List<Double> tabs) {
        double[] t = new double[tabs.size()];
        for (int i = 0; i < t.length; i++) {
            t[i] = tabs.get(i);
        }
        Arrays.sort(t);
        return t;
    }

    /** A number, or NaN. */
    private static double number(String s) {
        try {
            double v = Double.parseDouble(s.trim());
            return Double.isInfinite(v) ? Double.NaN : v;
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /** Reads {@code \S} from after the code on; returns the index of its end. */
    private int stack(String s, int i) {
        StringBuilder upper = new StringBuilder(), lower = null, out = upper;
        char separator = 0;
        for (; i < s.length() && s.charAt(i) != ';'; i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                out.append(s.charAt(++i));
            } else if (lower == null && (c == '^' || c == '/' || c == '#')) {
                separator = c;
                out = lower = new StringBuilder();
            } else {
                out.append(c);
            }
        }
        if (lower == null) {
            words(io.dwg.api.PlainText.ofText(upper.toString()));
            return i;
        }
        Atom a = add(Kind.STACK, io.dwg.api.PlainText.ofText(upper.toString()));
        a.lower = io.dwg.api.PlainText.ofText(lower.toString());
        a.separator = separator;
        return i;
    }

    private void startParagraph() {
        current = new Line();
        current.paragraph = paragraph;
        current.height = format.height;
        paragraphs.add(current);
    }

    private void flush(StringBuilder run) {
        if (run.length() > 0) {
            words(io.dwg.api.PlainText.ofText(run.toString()));
            run.setLength(0);
        }
    }

    private void words(String s) {
        for (int i = 0; i < s.length();) {
            boolean space = s.charAt(i) == ' ';
            int end = i + 1;
            while (end < s.length() && s.charAt(end) == ' ' == space) end++;
            add(space ? Kind.SPACE : Kind.WORD, s.substring(i, end).replace('\u00A0', ' '));
            i = end;
        }
    }

    private Atom add(Kind kind, String text) {
        Atom a = new Atom();
        a.kind = kind;
        a.f = format.copy();
        a.text = text;
        current.atoms.add(a);
        return a;
    }

    // --- measures ---

    private static void measure(Atom a) {
        if (a.kind == Kind.STACK) {
            StackParts s = new StackParts(a);
            a.advance = s.advance;
            a.ink = s.ink;
        } else if (a.kind != Kind.TAB) {
            a.advance = advance(a.f, a.text);
            a.ink = a.kind == Kind.SPACE ? null : TextShapes.ink(outline(a.f, a.text));
        }
    }

    private static double advance(Format f, String s) {
        double w = f.font.width(s);
        for (int i = 0; f.tracking != 1.0 && i < s.length(); i++) {
            w += f.font.tracking(s.substring(i, i + 1), f.tracking);
        }
        return w * f.height * f.width;
    }

    private static Shape outline(Format f, String s) {
        if (f.tracking == 1.0) {
            return TextShapes.line(f.font, s, f.height, f.width, f.oblique);
        }
        Path2D.Double path = new Path2D.Double();
        double x = 0.0;
        for (int i = 0; i < s.length(); i++) {
            String letter = s.substring(i, i + 1);
            path.append(TextShapes.line(f.font, letter, f.height, f.width, f.oblique)
                    .getPathIterator(AffineTransform.getTranslateInstance(x, 0.0)), false);
            x += advance(f, letter);
        }
        return path;
    }

    /** The two texts of a stack and its line, with the baseline of the lower one at 0. */
    private static final class StackParts {
        final Path2D.Double letters = new Path2D.Double();
        final Path2D.Double bar = new Path2D.Double();
        double advance;
        double top;                         // of what is there
        double nominal;                     // with both texts
        Rectangle2D ink;

        StackParts(Atom a) {
            double h = a.f.height;
            Shape up = outline(a.f, a.text), low = outline(a.f, a.lower);
            Rectangle2D u = TextShapes.ink(up), l = TextShapes.ink(low);
            double uw = u == null ? advance(a.f, a.text) : u.getWidth(), lw = l == null ? advance(a.f, a.lower) : l.getWidth();
            // spaces before a text count
            double us = u == null ? 0.0 : leading(a.f, a.text), ls = l == null ? 0.0 : leading(a.f, a.lower);
            if (us > 0.0) us += inkStart(a.f, a.text);
            if (ls > 0.0) ls += inkStart(a.f, a.lower);
            double ue = u == null ? uw : us + advance(a.f, a.text.trim()) - inkStart(a.f, a.text);
            double le = l == null ? lw : ls + advance(a.f, a.lower.trim()) - inkStart(a.f, a.lower);
            uw += us;
            lw += ls;
            if (a.separator == '#') {
                double x = u == null ? 0.0 : uw, gap = h / 3.0;
                put(up, u, us, h);
                put(low, l, x + gap + ls, 0.0);
                bar.moveTo(x + gap / 2.0 - 0.6 * h, h / 6.0);
                bar.lineTo(x + gap / 2.0 + 0.6 * h, h * 11.0 / 6.0);
                advance = x + gap + le;
                nominal = 2.0 * h;
                top = u == null ? h : nominal;
            } else {
                double w = Math.max(uw, lw);
                boolean fraction = a.separator == '/';
                // a text over nothing stands lower, but not in the middle or at the top of the line
                boolean superscript = l == null && u != null;
                double upper = superscript && a.f.align == 0 ? h / 3.0 : h * 4.0 / 3.0;
                put(up, u, us + (fraction ? (w - uw) / 2.0 : 0.0), upper);
                put(low, l, ls + (fraction ? (w - lw) / 2.0 : 0.0), 0.0);
                if (fraction) {
                    bar.moveTo(0.0, h * 7.0 / 6.0);
                    bar.lineTo(w, h * 7.0 / 6.0);
                }
                advance = Math.max(w, uw >= lw ? ue : le);
                nominal = upper + h;
                top = superscript || u == null ? h * 4.0 / 3.0 : nominal;
            }
            ink = TextShapes.ink(letters);
        }

        private static double leading(Format f, String s) {
            int n = 0;
            while (n < s.length() && s.charAt(n) == ' ') n++;
            return n == 0 ? 0.0 : advance(f, s.substring(0, n));
        }

        private static double inkStart(Format f, String s) {
            Rectangle2D ink = TextShapes.ink(outline(f, s.trim()));
            return ink == null ? 0.0 : ink.getMinX();
        }

        private void put(Shape s, Rectangle2D ink, double x, double y) {
            if (ink != null) {
                letters.append(s.getPathIterator(AffineTransform.getTranslateInstance(x - ink.getMinX(), y)), false);
            }
        }
    }

    // --- lines ---

    private List<Piece> place(int column, int row, double rectWidth, boolean exactly, double factor, double[] extent) {
        List<Line> lines = new ArrayList<>();
        for (Line p : paragraphs) {
            for (Atom a : p.atoms) {
                measure(a);
            }
            wrap(p, rectWidth, lines);
        }
        for (Line l : lines) {
            measure(l);
        }
        double[] baseline = new double[lines.size()];
        double y = 0.0;                                     // the top of the line
        for (int i = 0; i < lines.size(); i++) {
            Line l = lines.get(i);
            double f = l.paragraph.spacing > 0.0 ? l.paragraph.spacing : factor;
            if (exactly) {
                // the first line is as far down as the text is high, whatever is in it
                baseline[i] = i == 0 ? -height : baseline[i - 1] - LINE_SPACING * f * height;
            } else {
                baseline[i] = y - l.top;
                y -= l.cell + (LINE_SPACING * f - 1.0 - DESCENT) * height;
            }
        }
        int n = lines.size() - 1;
        double below = -lines.get(n).bottom;
        if (exactly) {
            below = Math.max(below, DESCENT * height);
        } else if (lines.get(n).paragraph.spacing > 0.0) {
            below = Math.max(below, DESCENT * lines.get(n).height);
        }
        double total = below - baseline[n];
        double top = row == 0 ? 0.0 : row == 1 ? total / 2.0 : total;
        if (extent != null) {
            extent[0] = top;
            extent[1] = top - total;
        }
        List<Piece> pieces = new ArrayList<>();
        for (int i = 0; i <= n; i++) {
            Line l = lines.get(i);
            char align = l.paragraph.align != 0 ? l.paragraph.align : column == 1 ? 'c' : column == 2 ? 'r' : 'l';
            double from = left(l, rectWidth), to = rectWidth == 0.0 ? 0.0 : rectWidth - l.paragraph.right, w = l.inkRight - from;
            if ((align == 'j' && !l.last || align == 'd') && rectWidth > 0.0) {
                justify(l, to - l.inkRight);
            }
            double dx = align == 'c' ? (to - from - w) / 2.0 : align == 'r' ? to - from - w : 0.0;
            draw(l, dx - rectWidth * column / 2.0, top + baseline[i], pieces);
        }
        return pieces;
    }

    /**
     * Lines beside each other (drawing direction 3), as the samples have them. The words stay
     * upright and side by side, but count as if they were below each other: what is wrapped at the
     * width of the text is the sum of their heights, a change of the format begins a new row, and
     * the insertion point is at the baseline of a text attached at its top. The alignment and the
     * indents of paragraphs do not count. The extent is that of the words thought below each other,
     * so the letters of the first ones are above it.
     */
    private List<Piece> placeSideways(int column, int row, double rectWidth, boolean exactly, double factor, double[] extent) {
        List<Line> lines = new ArrayList<>();
        for (Line p : paragraphs) {
            for (Atom a : p.atoms) {
                measure(a);
            }
            wrapSideways(p, rectWidth, lines);
        }
        int n = lines.size();
        double[] left = new double[n + 1];
        for (int i = 0; i < n; i++) {
            double f = lines.get(i).paragraph.spacing > 0.0 ? lines.get(i).paragraph.spacing : factor;
            left[i + 1] = left[i] + (exactly ? 2.0 * f * height : f * (sideWidth(lines.get(i)) + SIDE_GAP * height));
        }
        double total = left[n] - SIDE_GAP * height, high = -Double.MAX_VALUE, low = Double.MAX_VALUE;
        List<Piece> pieces = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            List<Line> rows = rows(lines.get(i));
            double depth = 0.0;
            for (Line r : rows) {
                depth += r.height;
            }
            double y = row * depth / 2.0;
            for (Line r : rows) {
                positions(r, 0, 0.0);
                draw(r, left[i] - total * column / 2.0, y, pieces);
                y -= r.height;
            }
            high = Math.max(high, row * depth / 2.0);
            low = Math.min(low, row * depth / 2.0 - Math.max(depth, rectWidth));
        }
        if (extent != null) {
            extent[0] = high;
            extent[1] = low;
            if (extent.length > 2) {
                extent[2] = left[0] - total * column / 2.0;
                extent[3] = extent[2] + total;
            }
        }
        return pieces;
    }

    /** Breaks a paragraph where the words, thought below each other, would be longer than the text. */
    private static void wrapSideways(Line p, double rectWidth, List<Line> out) {
        Line line = next(p, true);
        double used = 0.0;
        for (int i = 0; i < p.atoms.size(); i++) {
            Atom a = p.atoms.get(i);
            boolean gap = a.kind == Kind.SPACE || a.kind == Kind.TAB;
            double size = gap ? a.advance : a.f.height;
            if (!gap && rectWidth > 0.0 && used > 0.0 && used + size > rectWidth) {
                line.height = p.height;
                out.add(line);
                line = next(p, false);
                used = 0.0;
            }
            line.atoms.add(a);
            used += size;
        }
        line.height = p.height;
        line.last = true;
        out.add(line);
    }

    /** The parts of a line with the same format; each is below the one before. */
    private static List<Line> rows(Line l) {
        List<Line> rows = new ArrayList<>();
        Line row = null;
        for (Atom a : l.atoms) {
            if (row == null || !a.f.same(row.atoms.get(0).f)) {
                row = next(l, false);
                row.height = a.f.height;
                rows.add(row);
            }
            row.atoms.add(a);
        }
        if (row == null) {
            rows.add(l);
        }
        return rows;
    }

    /** What a line takes beside others: its widest row. */
    private double sideWidth(Line l) {
        if (l.atoms.isEmpty()) {
            return SIDE_EMPTY * height;
        }
        double widest = 0.0;
        for (Line r : rows(l)) {
            Format f = r.atoms.get(0).f;
            StringBuilder letters = new StringBuilder();
            double width = 0.0;
            int spaces = 0;
            for (Atom a : r.atoms) {
                width += a.advance;
                letters.append(a.text);
                spaces += a.kind == Kind.SPACE ? a.text.length() : 0;
            }
            // for each space the width has one more of the last letters, less a space
            String again = letters.substring(Math.max(0, letters.length() - spaces));
            widest = Math.max(widest, width + advance(f, again) - again.length() * advance(f, " "));
        }
        return widest;
    }

    /** Where a line begins; a text without a width has no indents. */
    private static double left(Line l, double rectWidth) {
        return rectWidth == 0.0 ? 0.0 : l.paragraph.left + (l.first ? l.paragraph.first : 0.0);
    }

    /** Breaks a paragraph at spaces where the ink of a line would be wider than the text. */
    private void wrap(Line p, double rectWidth, List<Line> out) {
        Line line = next(p, true);
        List<Atom> spaces = new ArrayList<>();
        int n = p.atoms.size();
        for (int i = 0; i < n;) {
            Atom a = p.atoms.get(i);
            if (a.kind == Kind.SPACE || a.kind == Kind.TAB) {
                spaces.add(a);
                i++;
                continue;
            }
            int end = i + 1;                                // a word, maybe of several formats
            while (end < n && p.atoms.get(end).kind != Kind.SPACE && p.atoms.get(end).kind != Kind.TAB) end++;
            List<Atom> word = p.atoms.subList(i, end);
            int size = line.atoms.size();
            double inkRight = line.inkRight;
            line.atoms.addAll(spaces);
            line.atoms.addAll(word);
            if (rectWidth > 0.0 && size > 0) {
                positions(line, size, rectWidth);
                if (line.inkRight > rectWidth - p.paragraph.right) {
                    line.atoms.subList(size, line.atoms.size()).clear();
                    line.inkRight = inkRight;
                    line.height = height(line, p.height);
                    out.add(line);
                    line = next(p, false);
                    line.atoms.addAll(word);
                    positions(line, 0, rectWidth);
                }
            } else {
                positions(line, size, rectWidth);
            }
            spaces.clear();
            i = end;
        }
        int size = line.atoms.size();
        line.atoms.addAll(spaces);
        positions(line, size, rectWidth);
        line.last = true;
        line.height = height(line, p.height);
        out.add(line);
    }

    private static double height(Line line, double otherwise) {
        double h = 0.0;
        for (Atom a : line.atoms) {
            h = Math.max(h, a.f.height);
        }
        return h == 0.0 ? otherwise : h;
    }

    private static Line next(Line p, boolean first) {
        Line line = new Line();
        line.paragraph = p.paragraph;
        line.first = first;
        return line;
    }

    /** Sets the places of the atoms of a line from one on; those before have theirs. */
    private void positions(Line line, int from, double rectWidth) {
        double pen = left(line, rectWidth);
        boolean start = true;                               // ink, not the pen, begins here
        double inkRight = pen;
        if (from > 0) {
            Atom before = line.atoms.get(from - 1);
            pen = before.x + before.advance;
            start = false;
            inkRight = line.inkRight;
        }
        for (int i = from; i < line.atoms.size(); i++) {
            Atom a = line.atoms.get(i);
            if (a.kind == Kind.TAB) {
                a.x = pen;
                a.advance = tabAfter(line, pen, rectWidth) - pen;
                pen += a.advance;
                start = true;
                continue;
            }
            if (start && a.ink != null) {
                pen -= a.ink.getMinX();
            }
            start = false;                                  // after spaces the cell of a letter counts
            a.x = pen;
            pen += a.advance;
            if (a.ink != null) {
                inkRight = Math.max(inkRight, a.x + a.ink.getMaxX());
            }
        }
        line.inkRight = inkRight;
    }

    /** The next tab: one of the paragraph, its left indent, or the next multiple of the default distance. */
    private double tabAfter(Line line, double x, double rectWidth) {
        double least = x + 1e-9 * height, next = Double.MAX_VALUE;
        for (double t : line.paragraph.tabs) {
            if (t > least && rectWidth > 0.0) {          // a text without a width has the default ones only
                next = Math.min(next, t);
            }
        }
        if ((rectWidth == 0.0 || line.first && line.paragraph.first < 0.0) && line.paragraph.left > least) {
            next = Math.min(next, line.paragraph.left);
        }
        return next < Double.MAX_VALUE ? next : (Math.floor(least / (TAB * height)) + 1.0) * TAB * height;
    }

    /** Widens the spaces of a line. */
    private static void justify(Line l, double by) {
        int last = l.atoms.size() - 1, spaces = 0, from = 0;
        while (last >= 0 && l.atoms.get(last).kind == Kind.SPACE) last--;
        while (from <= last && l.atoms.get(from).kind == Kind.SPACE) from++;
        for (int i = from; i < last; i++) {
            if (l.atoms.get(i).kind == Kind.TAB) {
                return;
            }
            spaces += l.atoms.get(i).kind == Kind.SPACE ? 1 : 0;
        }
        if (spaces == 0 || !(by > 0.0)) {
            return;
        }
        double shift = 0.0;
        for (int i = from; i < l.atoms.size(); i++) {
            Atom a = l.atoms.get(i);
            a.x += shift;
            if (a.kind == Kind.SPACE && i < last) {
                a.advance += by / spaces;
                shift += by / spaces;
            }
        }
        l.inkRight += by;
    }

    /** The heights of a line, from its baseline. */
    private static void measure(Line l) {
        double text = 0.0, stack = 0.0;
        for (Atom a : l.atoms) {
            if (a.kind == Kind.STACK) {
                stack = Math.max(stack, new StackParts(a).nominal);
            } else {
                text = Math.max(text, a.f.height);
            }
        }
        l.reference = text > 0.0 ? text : stack > 0.0 ? stack : l.height;
        if (l.atoms.isEmpty()) {
            l.top = l.height;
            l.cell = l.height * (1.0 + DESCENT);
            return;
        }
        l.top = -Double.MAX_VALUE;
        for (Atom a : l.atoms) {
            double h = a.f.height, base = base(l, a), top, cell;
            if (a.kind == Kind.STACK) {
                StackParts s = new StackParts(a);
                top = s.top;
                cell = top;
            } else {
                // letters higher than the text height (parentheses, Hangul) move their line down
                top = Math.max(a.f.over ? h * OVERLINE : h, a.ink == null ? 0.0 : a.ink.getMaxY());
                cell = top + h * DESCENT;
            }
            l.top = Math.max(l.top, base + top);
            l.cell = Math.max(l.cell, cell);
            if (a.ink != null) {
                l.bottom = Math.min(l.bottom, base + a.ink.getMinY());
            }
            if (a.f.under && a.kind != Kind.STACK) {
                l.bottom = Math.min(l.bottom, base + h * UNDERLINE);
            }
        }
    }

    /** The baseline of an atom, from that of its line. */
    private static double base(Line l, Atom a) {
        if (a.f.align == 0) {
            return 0.0;
        }
        double size = a.kind == Kind.STACK ? new StackParts(a).nominal : a.f.height;
        return a.f.align == 1 ? (l.reference - size) / 2.0 : l.reference - size;
    }

    private static void draw(Line l, double dx, double dy, List<Piece> out) {
        int last = l.atoms.size() - 1;                      // spaces after it have no line under them
        while (last >= 0 && l.atoms.get(last).kind == Kind.SPACE) last--;
        for (Atom a : l.atoms.subList(0, last + 1)) {
            double x = a.x + dx, y = dy + base(l, a), h = a.f.height;
            AffineTransform at = AffineTransform.getTranslateInstance(x, y);
            if (a.kind == Kind.STACK) {
                StackParts s = new StackParts(a);
                piece(out, a.f.font.isStroked(), a.f.color).append(s.letters.getPathIterator(at), false);
                piece(out, true, a.f.color).append(s.bar.getPathIterator(at), false);
                continue;
            }
            if (a.kind == Kind.WORD) {
                piece(out, a.f.font.isStroked(), a.f.color).append(outline(a.f, a.text).getPathIterator(at), false);
            }
            for (int i = 0; i < 3; i++) {
                if (i == 0 ? a.f.under : i == 1 ? a.f.over : a.f.strike) {
                    double ly = y + h * TextShapes.lineAt(a.f.font, LINES[i]);
                    Path2D.Double p = piece(out, true, a.f.color);
                    p.moveTo(x, ly);
                    p.lineTo(x + a.advance, ly);
                }
            }
        }
        out.removeIf(p -> p.path.getCurrentPoint() == null);
    }

    /** The path of the pieces of one kind and color. */
    private static Path2D.Double piece(List<Piece> pieces, boolean stroked, int color) {
        for (Piece p : pieces) {
            if (p.stroked == stroked && p.color == color) {
                return p.path;
            }
        }
        Piece p = new Piece(stroked, color);
        pieces.add(p);
        return p.path;
    }
}
