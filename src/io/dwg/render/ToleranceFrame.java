package io.dwg.render;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.dwg.render.model.entity.Compound;
import io.dwg.render.model.entity.Text;
import io.dwg.render.model.entity.Wireframe;

/**
 * The feature control frame of a TOLERANCE (spec §20.4.49): a row of boxes for each line of its
 * text, a box for each field between {@code %%v}; an empty field has none. The insertion point is
 * the middle of the left side of the first row; the rows below touch it. A box leaves half the
 * text height free round its content, whatever DIMGAP is: it is twice the text height high.
 * <p>A letter in the font "gdt" stands for a symbol. The symbols are drawn as lines, in the
 * proportions to the text height that ASME Y14.5 gives them.
 */
final class ToleranceFrame {
    private static final Pattern SYMBOLS = Pattern.compile("\\{?\\\\[Ff]gdt(?:\\|[^;]*)?;([^}\\\\]*)\\}?", Pattern.CASE_INSENSITIVE);
    private static final double SIN60 = Math.sqrt(3) / 2;
    /** Half the way a line of 60 degrees goes sideways over 1.5 text heights. */
    private static final double LEAN = 0.75 / Math.sqrt(3);

    private final Compound out;
    private final double[] origin;
    private final double[] along = new double[3];
    private final double height;
    private final int textColor;
    private final Wireframe symbols = new Wireframe();

    private ToleranceFrame(Compound out, double[] origin, double[] direction, double height, int textColor) {
        this.out = out;
        this.origin = origin;
        double length = Math.hypot(direction[0], direction[1]);
        along[0] = length > 0.0 ? direction[0] / length : 1.0;
        along[1] = length > 0.0 ? direction[1] / length : 0.0;
        this.height = height;
        this.textColor = textColor;
        symbols.color = textColor;
    }

    /** Adds the frame (in {@code frameColor}) and its content (in {@code textColor}) to {@code out}. */
    static void add(Compound out, String text, double[] at, double[] direction, double height,
                    int frameColor, int textColor) {
        ToleranceFrame f = new ToleranceFrame(out, at, direction, height, textColor);
        Wireframe boxes = new Wireframe();
        boxes.color = frameColor;
        double gap = height / 2, half = height, y = 0.0;
        for (String row : text.split("\\r?\\n|\\^J")) {
            double x = 0.0;
            for (String field : row.split("%%[vV]")) {
                double width = f.content(field, x + gap, y);
                if (width > 0.0) {
                    double right = x + width + 2 * gap;
                    boxes.wires.add(new double[][] { f.at(x, y - half), f.at(right, y - half), f.at(right, y + half),
                            f.at(x, y + half), f.at(x, y - half) });
                    x = right;
                }
            }
            y -= 2 * half;
        }
        if (!boxes.wires.isEmpty()) {
            out.parts.add(boxes);
        }
        if (!f.symbols.wires.isEmpty()) {
            out.parts.add(f.symbols);
        }
    }

    /** Draws a field from {@code x} on, its middle at {@code y}. @return its width */
    private double content(String field, double x, double y) {
        double from = x;
        int done = 0;
        for (Matcher m = SYMBOLS.matcher(field); m.find(); done = m.end()) {
            x += text(field.substring(done, m.start()), x, y);
            for (char c : m.group(1).toCharArray()) {
                x += symbol(c, x, y) * height;
            }
        }
        return x + text(field.substring(done), x, y) - from;
    }

    private double text(String s, double x, double y) {
        String plain = String.join(" ", TextShapes.plainLines(s));
        if (plain.trim().isEmpty()) {
            return 0.0;
        }
        Text t = new Text();
        t.insertion = at(x, y - height / 2);
        t.alignment = t.insertion;
        t.extrusion = new double[] { 0.0, 0.0, 1.0 };
        t.rotation = Math.atan2(along[1], along[0]);
        t.height = height;
        t.widthFactor = 1.0;
        t.color = textColor;
        t.text = plain;
        out.parts.add(t);
        return TextShapes.width(TextShapes.plain(plain), height, 1.0);
    }

    private double[] at(double x, double y) {
        return new double[] { origin[0] + along[0] * x - along[1] * y, origin[1] + along[1] * x + along[0] * y,
                origin.length > 2 ? origin[2] : 0.0 };
    }

    // --- symbols, in text heights : x from the left side, y from the middle ---

    private double cx;
    private double cy;

    /** @return the width of the symbol of the letter {@code c} in text heights, 0 when it has none */
    private double symbol(char c, double x, double y) {
        cx = x;
        cy = y;
        switch (Character.toLowerCase(c)) {
            case 'a':                                               // angularity
                line(1.5, -0.5 + SIN60, 0, -0.5, 1.5, -0.5);
                return 1.5;
            case 'b':                                               // perpendicularity
                line(0, -0.75, 2, -0.75);
                line(1, -0.75, 1, 0.75);
                return 2.0;
            case 'c': {                                             // flatness
                double lean = 1 / Math.sqrt(3);
                line(0, -0.5, 1.5, -0.5, 1.5 + lean, 0.5, lean, 0.5, 0, -0.5);
                return 1.5 + lean;
            }
            case 'd':                                               // profile of a surface
                arc(1, -0.5, 1, 0, 180);
                line(0, -0.5, 2, -0.5);
                return 2.0;
            case 'e':                                               // circularity
                circle(0.75, 0.75);
                return 1.5;
            case 'f':                                               // parallelism
                line(0, -0.75, 2 * LEAN, 0.75);
                line(0.6, -0.75, 0.6 + 2 * LEAN, 0.75);
                return 0.6 + 2 * LEAN;
            case 'g':                                               // cylindricity
                line(0, -0.75, 2 * LEAN, 0.75);
                line(2 - 2 * LEAN, -0.75, 2, 0.75);
                circle(1, 0.5);
                return 2.0;
            case 'h':                                               // circular runout
                arrow(0);
                return 1.5;
            case 'i':                                               // symmetry
                line(0, 0, 1.5, 0);
                line(0.45, 0.5, 1.05, 0.5);
                line(0.45, -0.5, 1.05, -0.5);
                return 1.5;
            case 'j':                                               // position
                circle(0.75, 0.5);
                line(0, 0, 1.5, 0);
                line(0.75, -0.75, 0.75, 0.75);
                return 1.5;
            case 'k':                                               // profile of a line
                arc(1, -0.5, 1, 0, 180);
                return 2.0;
            case 'l':                                               // least material condition
                circle(0.75, 0.75);
                line(0.5, 0.4, 0.5, -0.4, 0.95, -0.4);
                return 1.5;
            case 'm':                                               // maximum material condition
                circle(0.75, 0.75);
                line(0.44, -0.4, 0.44, 0.4, 0.75, -0.4, 1.06, 0.4, 1.06, -0.4);
                return 1.5;
            case 'n':                                               // diameter
                circle(0.5, 0.5);
                line(0.5 - LEAN, -0.75, 0.5 + LEAN, 0.75);
                return 1.0;
            case 'o':                                               // square
                line(0, -0.5, 1, -0.5, 1, 0.5, 0, 0.5, 0, -0.5);
                return 1.0;
            case 'p':                                               // projected tolerance zone
                circle(0.75, 0.75);
                line(0.5, -0.4, 0.5, 0.4, 0.83, 0.4);
                arc(0.83, 0.2, 0.2, 90, -90);
                line(0.83, 0, 0.5, 0);
                return 1.5;
            case 'r':                                               // concentricity
                circle(0.75, 0.75);
                circle(0.75, 0.5);
                return 1.5;
            case 's':                                               // regardless of feature size
                circle(0.75, 0.75);
                letterS();
                return 1.5;
            case 't':                                               // total runout
                arrow(0);
                arrow(1.1);
                line(0, -0.75, 1.1, -0.75);
                return 2.6;
            case 'u':                                               // straightness
                line(0, 0, 2, 0);
                return 2.0;
            default:
                return 0.0;
        }
    }

    /** A line of 45 degrees with an open triangle as its head. */
    private void arrow(double x) {
        line(x, -0.75, x + 0.935, 0.185);
        line(x + 1.5, 0.75, x + 0.72, 0.4, x + 1.15, -0.03, x + 1.5, 0.75);
    }

    private void letterS() {
        List<double[]> p = new ArrayList<>();
        addArc(p, 0.75, 0.2, 0.27, 0.2, 30, 270);
        addArc(p, 0.75, -0.2, 0.27, 0.2, 90, -150);
        symbols.wires.add(p.toArray(new double[0][]));
    }

    private void line(double... xy) {
        double[][] wire = new double[xy.length / 2][];
        for (int i = 0; i < wire.length; i++) {
            wire[i] = point(xy[2 * i], xy[2 * i + 1]);
        }
        symbols.wires.add(wire);
    }

    private void circle(double x, double radius) {
        arc(x, 0, radius, 0, 360);
    }

    private void arc(double x, double y, double radius, double from, double to) {
        List<double[]> p = new ArrayList<>();
        addArc(p, x, y, radius, radius, from, to);
        symbols.wires.add(p.toArray(new double[0][]));
    }

    private void addArc(List<double[]> p, double x, double y, double rx, double ry, double from, double to) {
        int n = Math.max(1, (int) Math.ceil(Math.abs(to - from) / 7.5));
        for (int i = 0; i <= n; i++) {
            double t = Math.toRadians(from + (to - from) * i / n);
            p.add(point(x + rx * Math.cos(t), y + ry * Math.sin(t)));
        }
    }

    private double[] point(double x, double y) {
        return at(cx + x * height, cy + y * height);
    }
}
