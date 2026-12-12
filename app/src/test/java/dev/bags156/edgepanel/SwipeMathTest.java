package dev.bags156.edgepanel;

import org.junit.Test;
import static org.junit.Assert.*;

public class SwipeMathTest {
    private static final boolean[] ALL = {true, true, true};

    @Test public void straightInPicksTheMiddle() {
        assertEquals(Layout.STRAIGHT, SwipeMath.pick(110, 0, ALL, true));
        assertEquals(Layout.STRAIGHT, SwipeMath.pick(64, -30, ALL, true)); // a thumb's natural drift is fine
        assertEquals(Layout.STRAIGHT, SwipeMath.pick(64, 30, ALL, true));
    }

    @Test public void swipingAtAnAnglePicksUpOrDownStraightAway() {
        assertEquals(Layout.UP, SwipeMath.pick(30, -30, ALL, true));     // 45 degrees up
        assertEquals(Layout.DOWN, SwipeMath.pick(30, 30, ALL, true));
        assertEquals(Layout.UP, SwipeMath.pick(14, -38, ALL, true));     // steep, but still moving in
        assertEquals(Layout.DOWN, SwipeMath.pick(64, 92, ALL, true));    // straight out, then down along the band
    }

    @Test public void eachSectionsMiddlePicksIt() {
        for (int slot = 0; slot < Layout.SLOTS; slot++) {
            float[] middle = SwipeMath.center(slot);
            assertEquals(slot, SwipeMath.pick(middle[0], middle[1], ALL, true));
        }
    }

    @Test public void nothingIsPickedBeforeTheSwipeGoesFarEnough() {
        assertEquals(SwipeMath.NONE, SwipeMath.pick(20, 10, ALL, false));
        assertFalse(SwipeMath.isOut(20, 10));
        assertTrue(SwipeMath.isOut(80, 0));
        assertFalse(SwipeMath.isOut(2, -80)); // sliding along the edge doesn't pick
    }

    @Test public void comingBackToWhereItBeganCancels() {
        assertEquals(SwipeMath.CANCEL, SwipeMath.pick(10, 0, ALL, true));
        assertEquals(SwipeMath.NONE, SwipeMath.pick(10, 0, ALL, false)); // a swipe that never went out isn't cancelled
        assertNotEquals(SwipeMath.CANCEL, SwipeMath.pick(3, -60, ALL, true));
    }

    @Test public void emptySlotsAreSkipped() {
        boolean[] noUp = {true, false, true};
        assertEquals(Layout.STRAIGHT, SwipeMath.pick(30, -30, noUp, true));
        boolean[] noStraight = {false, true, true};
        assertEquals(Layout.UP, SwipeMath.pick(64, -5, noStraight, true));
        assertEquals(Layout.DOWN, SwipeMath.pick(64, 5, noStraight, true));
    }

    @Test public void thePillsAreAllTheSameLength() {
        boolean[][] cases = {ALL, {true, false, true}, {false, true, true}, {false, false, true}};
        for (boolean[] active : cases) {
            double[][] band = SwipeMath.bandSections(active);
            double first = -1;
            for (int slot = 0; slot < Layout.SLOTS; slot++) {
                if (!active[slot]) { assertNull(band[slot]); continue; }
                double length = drawn(band[slot]);
                if (first < 0) first = length; else assertEquals(first, length, 1e-9);
            }
        }
        double[][] band = SwipeMath.bandSections(ALL);
        assertEquals(-90, band[Layout.UP][0], 0);
        assertEquals(90, band[Layout.DOWN][1], 0);
        assertEquals(band[Layout.UP][1], band[Layout.STRAIGHT][0], 0);
        assertEquals(-band[Layout.STRAIGHT][0], band[Layout.STRAIGHT][1], 1e-9); // straight in sits in the middle
        // Each pill is long enough for a finger, about a third of the band.
        double length = Math.toRadians(drawn(band[Layout.STRAIGHT])) * SwipeMath.RADIUS;
        assertTrue(length > 75 && length < 95);
    }

    /** How long a pill is drawn, in degrees: clipped to the band, less half a gap at each inner border. */
    private static double drawn(double[] section) {
        double gap = SwipeMath.gapAngle();
        double from = Math.max(-SwipeMath.SPAN, section[0] + gap), to = Math.min(SwipeMath.SPAN, section[1] - gap);
        return to - from;
    }

    @Test public void theBandsEndsComeBackToTheEdge() {
        double radians = Math.toRadians(SwipeMath.SPAN);
        double endInward = SwipeMath.RADIUS * Math.cos(radians) - SwipeMath.OFFSET;
        assertTrue(endInward - SwipeMath.THICKNESS / 2 < 4); // the round ends reach the edge
        assertEquals(SwipeMath.HALF_HEIGHT, SwipeMath.RADIUS * Math.sin(radians), 0.01);
    }
}
