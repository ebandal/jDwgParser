package io.dwg.render;

import java.awt.Shape;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.util.ArrayList;
import java.util.List;

/**
 * Cuts lines into the dashes of a linetype (spec §20.4.58). The pattern is aligned so that a line
 * starts and ends with at least half of its first dash; a line too short for one pattern is continuous.
 */
final class Dashes {

    /** A turn sharper than this is a corner, where the pattern starts anew; curves turn less from piece to piece. */
    private static final double CORNER = Math.cos(Math.toRadians(20));

    private Dashes() {
    }

    /** Called where a dash or gap ends. */
    interface Ends {
        /** @param k which element of the pattern; {@code (dx, dy)} is the direction of the line, of any length */
        void at(int k, double x, double y, double dx, double dy);
    }

    /**
     * @param dashes  &gt; 0 dash, &lt; 0 gap, 0 dot
     * @param scale   from the units of {@code dashes} to those of {@code line}
     * @param through whether the pattern goes on round corners
     * @return the dashes, or {@code line} itself when they repeat within less than {@code minPattern}
     *         or more than {@code maxRepeats} times
     */
    static Shape apply(Shape line, double[] dashes, double scale, boolean through, double minPattern, int maxRepeats) {
        return apply(line, line, dashes, scale, through, false, minPattern, maxRepeats, null);
    }

    /**
     * @param along the line in the pieces and directions the pattern is laid in
     * @param round whether the line has no ends: the pattern is stretched to fit it a whole number of
     *              times, at least twice (settled on the samples)
     */
    static Shape apply(Shape line, Shape along, double[] dashes, double scale, boolean through, boolean round,
            double minPattern, int maxRepeats, Ends ends) {
        double pattern = 0.0;
        for (double d : dashes) {
            pattern += Math.abs(d) * scale;
        }
        if (!(pattern >= minPattern) || Double.isInfinite(pattern)) {
            return line;
        }
        List<List<double[]>> runs = runs(along, through);
        double total = 0.0;
        for (List<double[]> run : runs) {
            total += length(run);
        }
        if (!(total / pattern <= maxRepeats)) {
            return line;
        }
        Path2D.Double out = new Path2D.Double();
        for (List<double[]> run : runs) {
            double fit = round ? length(run) / pattern : 0.0;
            fit = fit < 1.0 ? 1.0 : fit / Math.max(2.0, Math.rint(fit));
            cut(run, dashes, scale * fit, pattern * fit, round, out, ends);
        }
        return out;
    }

    /** The pieces of the line the pattern is laid along, one by one. */
    private static List<List<double[]>> runs(Shape line, boolean through) {
        List<List<double[]>> runs = new ArrayList<>();
        List<double[]> run = null;
        double[] c = new double[6];
        double[] start = null;
        for (PathIterator it = line.getPathIterator(null, 0.1); !it.isDone(); it.next()) {
            int type = it.currentSegment(c);
            if (type == PathIterator.SEG_MOVETO) {
                start = new double[] { c[0], c[1] };
                run = new ArrayList<>();
                run.add(start);
                runs.add(run);
                continue;
            }
            double[] p = type == PathIterator.SEG_CLOSE ? start : new double[] { c[0], c[1] };
            double[] last = run.get(run.size() - 1);
            double dx = p[0] - last[0], dy = p[1] - last[1];
            double length = Math.hypot(dx, dy);
            if (length == 0.0) {
                continue;
            }
            if (!through && run.size() > 1) {
                double[] before = run.get(run.size() - 2);
                double ex = last[0] - before[0], ey = last[1] - before[1];
                if (dx * ex + dy * ey < CORNER * length * Math.hypot(ex, ey)) {
                    run = new ArrayList<>();
                    run.add(last);
                    runs.add(run);
                }
            }
            run.add(p);
        }
        return runs;
    }

    private static double length(List<double[]> run) {
        double sum = 0.0;
        for (int i = 1; i < run.size(); i++) {
            sum += Math.hypot(run.get(i)[0] - run.get(i - 1)[0], run.get(i)[1] - run.get(i - 1)[1]);
        }
        return sum;
    }

    private static void cut(List<double[]> run, double[] dashes, double scale, double pattern, boolean round,
            Path2D.Double out, Ends ends) {
        double total = length(run);
        double first = Math.max(dashes[0], 0.0) * scale;
        double repeats = Math.floor(total / pattern + 1e-6);
        double left = repeats < 1 ? total : round ? first : (total - repeats * pattern + first) / 2;     // of the first dash
        double remaining = repeats * dashes.length;             // the last dash goes on to the end of the line
        int k = 0;
        boolean pen = repeats < 1 || dashes[0] > 0.0;
        double[] at = run.get(0);
        boolean dots = repeats >= 1 && dashes[0] == 0.0;    // a line that starts with a dot has one at both ends
        out.moveTo(at[0], at[1]);
        if (dots) {
            out.lineTo(at[0], at[1]);
        }
        for (int i = 1; i < run.size(); i++) {
            double[] to = run.get(i);
            double length = Math.hypot(to[0] - at[0], to[1] - at[1]);
            double done = 0.0;
            while (remaining > 0 && length - done > left) {
                remaining--;
                done += left;
                double x = at[0] + (to[0] - at[0]) * done / length, y = at[1] + (to[1] - at[1]) * done / length;
                if (pen) {
                    out.lineTo(x, y);
                }
                if (ends != null) {
                    ends.at(k, x, y, to[0] - at[0], to[1] - at[1]);
                }
                k = (k + 1) % dashes.length;
                pen = remaining == 0 ? dashes[0] > 0.0 : dashes[k] >= 0.0;
                left = Math.abs(dashes[k]) * scale;
                if (pen) {
                    out.moveTo(x, y);
                    if (left == 0.0) {
                        out.lineTo(x, y);       // a dot
                    }
                }
            }
            left -= length - done;
            if (pen) {
                out.lineTo(to[0], to[1]);
            }
            at = to;
        }
        if (dots && !round) {
            out.moveTo(at[0], at[1]);
            out.lineTo(at[0], at[1]);
        }
    }
}
