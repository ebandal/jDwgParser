package io.dwg.render;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * The stored wires of an ACIS entity (spec §20.4.41): their transform, as read translation +
 * scale × (x·X + y·Y + z·Z), and their types: 1 a line, 2 a circle and 3 an arc through 3 points.
 */
class WireTransformTest {

    @Test
    void movesRotatesAndScales() {
        // X axis -> (0,1,0), Y axis -> (-1,0,0), Z axis -> (0,0,1), translation (10,20,30), scale 2
        double[] t = {0, 1, 0, -1, 0, 0, 0, 0, 1, 10, 20, 30, 2};
        assertArrayEquals(new double[] {6, 22, 36}, DocumentDrawing.transformed(new double[] {1, 2, 3}, t), 1e-12);
    }

    @Test
    void zeroScaleIsTakenAsOne() {
        double[] t = {1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, 0};
        assertArrayEquals(new double[] {1, 2, 3}, DocumentDrawing.transformed(new double[] {1, 2, 3}, t), 1e-12);
    }

    /** A meridian of a sphere of radius 5 round (1, 2, 3): bottom, side, top. */
    @Test
    void type3IsTheArcThroughItsPoints() {
        double[][] p = DocumentDrawing.wirePoints(3, new double[][] {{1, 2, -2}, {6, 2, 3}, {1, 2, 8}});
        assertEquals(37, p.length, "180 degrees in 5 degree steps");
        assertArrayEquals(new double[] {1, 2, -2}, p[0], 1e-12);
        assertArrayEquals(new double[] {6, 2, 3}, p[18], 1e-12);
        assertArrayEquals(new double[] {1, 2, 8}, p[36], 1e-12);
    }

    @Test
    void type2IsTheFullCircle() {
        double s = Math.sqrt(3) / 2;
        double[][] p = DocumentDrawing.wirePoints(2, new double[][] {{1, 0, 4}, {-0.5, s, 4}, {-0.5, -s, 4}});
        assertEquals(73, p.length);
        for (double[] q : p) {
            assertEquals(1, Math.hypot(q[0], q[1]), 1e-12);
            assertEquals(4, q[2], 1e-12);
        }
        assertArrayEquals(p[0], p[72], 1e-12);
    }

    @Test
    void type1IsKeptAsGiven() {
        double[][] line = {{0, 0, 0}, {1, 1, 1}};
        assertEquals(line, DocumentDrawing.wirePoints(1, line));
    }
}
