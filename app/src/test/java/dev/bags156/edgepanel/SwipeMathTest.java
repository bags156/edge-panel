package dev.bags156.edgepanel;

import org.junit.Test;
import static org.junit.Assert.*;

public class SwipeMathTest {
    private static final boolean[] ALL = {true, true, true};

    @Test public void straightInPicksTheMiddle() {
        assertEquals(Layout.STRAIGHT, SwipeMath.pick(110, 0, ALL, true));
        assertEquals(Layout.STRAIGHT, SwipeMath.pick(110, -30, ALL, true)); // a little drift is fine
        assertEquals(Layout.STRAIGHT, SwipeMath.pick(110, 30, ALL, true));
    }

    @Test public void upAndDownPickTheirBubbles() {
        float[] up = SwipeMath.center(Layout.UP), down = SwipeMath.center(Layout.DOWN);
        assertTrue(up[1] < 0 && down[1] > 0 && up[0] > 0);
        assertEquals(Layout.UP, SwipeMath.pick(up[0], up[1], ALL, true));
        assertEquals(Layout.DOWN, SwipeMath.pick(down[0], down[1], ALL, true));
        // Near the edge but well above or below still counts.
        assertEquals(Layout.UP, SwipeMath.pick(30, -90, ALL, true));
        assertEquals(Layout.DOWN, SwipeMath.pick(30, 90, ALL, true));
    }

    @Test public void nothingIsPickedBeforeTheFingerGoesFarEnough() {
        assertEquals(SwipeMath.NONE, SwipeMath.pick(30, 10, ALL, false));
        assertFalse(SwipeMath.isOut(30, 10));
        assertTrue(SwipeMath.isOut(80, 0));
    }

    @Test public void comingBackToTheEdgeCancels() {
        assertEquals(SwipeMath.CANCEL, SwipeMath.pick(10, 0, ALL, true));
        assertEquals(SwipeMath.NONE, SwipeMath.pick(10, 0, ALL, false)); // a swipe that never went out isn't cancelled
    }

    @Test public void emptySlotsAreSkipped() {
        boolean[] noUp = {true, false, true};
        float[] up = SwipeMath.center(Layout.UP);
        assertEquals(Layout.STRAIGHT, SwipeMath.pick(up[0], up[1], noUp, true));
    }

    @Test public void sectionsCoverTheHalfCircleAndMatchPicking() {
        double[][] all = SwipeMath.sections(ALL);
        assertEquals(-90, all[Layout.UP][0], 0);
        assertEquals(all[Layout.UP][1], all[Layout.STRAIGHT][0], 0);
        assertEquals(all[Layout.STRAIGHT][1], all[Layout.DOWN][0], 0);
        assertEquals(90, all[Layout.DOWN][1], 0);
        // Just either side of a split picks the section it falls in.
        double split = all[Layout.UP][1];
        assertEquals(Layout.UP, SwipeMath.pick(100 * Math.cos(Math.toRadians(split - 2)), 100 * Math.sin(Math.toRadians(split - 2)), ALL, true));
        assertEquals(Layout.STRAIGHT, SwipeMath.pick(100 * Math.cos(Math.toRadians(split + 2)), 100 * Math.sin(Math.toRadians(split + 2)), ALL, true));
        double[][] noDown = SwipeMath.sections(new boolean[] {true, true, false});
        assertNull(noDown[Layout.DOWN]);
        assertEquals(90, noDown[Layout.STRAIGHT][1], 0);
    }

    @Test public void theOutlineStretchesTowardTheFingerOnly() {
        assertEquals(SwipeMath.RADIUS, SwipeMath.outline(0, 0, 20), 0.01); // not out yet: no stretch
        double toward = SwipeMath.outline(-40, -40, 200), away = SwipeMath.outline(50, -40, 200);
        assertTrue(toward > SwipeMath.RADIUS + 30);
        assertEquals(SwipeMath.RADIUS, away, 0.01);
        assertTrue(SwipeMath.bulge(2000) <= 52);
    }
}
