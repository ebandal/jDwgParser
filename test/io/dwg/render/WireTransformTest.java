package io.dwg.render;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.junit.jupiter.api.Test;

/** The transform of an ACIS wire (spec §20.4.41), as read: translation + scale × (x·X + y·Y + z·Z). */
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
}
