package dev.bags156.edgepanel;

import org.junit.Test;
import static org.junit.Assert.*;

public class SwipeMathTest {
    private static final boolean[] ALL = {true, true, true};

    @Test public void straightInPicksTheMiddle() {
        assertEquals(Layout.STRAIGHT, SwipeMath.pick(110, 0, ALL, true));
        assertEquals(Layout.STRAIGHT, SwipeMath.pick(64, -30, ALL, true)); // a little drift is fine
        assertEquals(Layout.STRAIGHT, SwipeMath.pick(64, 30, ALL, true));
    }

    @Test public void upAndDownPickTheirSections() {
        float[] up = SwipeMath.center(Layout.UP), down = SwipeMath.center(Layout.DOWN);
        assertTrue(up[1] < -80 && down[1] > 80);
        assertTrue(up[0] > SwipeMath.DECIDE && up[0] < SwipeMath.RADIUS - SwipeMath.OFFSET);
        assertEquals(Layout.UP, SwipeMath.pick(up[0], up[1], ALL, true));
        assertEquals(Layout.DOWN, SwipeMath.pick(down[0], down[1], ALL, true));
        // Sliding up or down along the band changes section, as the emulator check does.
        assertEquals(Layout.UP, SwipeMath.pick(64, -92, ALL, true));
        assertEquals(Layout.DOWN, SwipeMath.pick(64, 92, ALL, true));
    }

    @Test public void nothingIsPickedBeforeTheFingerGoesFarEnough() {
        assertEquals(SwipeMath.NONE, SwipeMath.pick(20, 10, ALL, false));
        assertFalse(SwipeMath.isOut(20, 10));
        assertTrue(SwipeMath.isOut(80, 0));
    }

    @Test public void comingBackToTheEdgeCancels() {
        assertEquals(SwipeMath.CANCEL, SwipeMath.pick(10, 0, ALL, true));
        assertEquals(SwipeMath.NONE, SwipeMath.pick(10, 0, ALL, false)); // a swipe that never went in isn't cancelled
    }

    @Test public void emptySlotsAreSkipped() {
        boolean[] noUp = {true, false, true};
        float[] up = SwipeMath.center(Layout.UP);
        assertEquals(Layout.STRAIGHT, SwipeMath.pick(up[0], up[1], noUp, true));
        boolean[] noStraight = {false, true, true};
        assertEquals(Layout.UP, SwipeMath.pick(64, -5, noStraight, true));
        assertEquals(Layout.DOWN, SwipeMath.pick(64, 5, noStraight, true));
    }

    @Test public void sectionsCoverTheBandInThirdsAndMatchPicking() {
        double[][] all = SwipeMath.sections(ALL);
        assertEquals(-90, all[Layout.UP][0], 0);
        assertEquals(-SwipeMath.SPAN / 3, all[Layout.UP][1], 1e-9);
        assertEquals(all[Layout.UP][1], all[Layout.STRAIGHT][0], 0);
        assertEquals(all[Layout.STRAIGHT][1], all[Layout.DOWN][0], 0);
        assertEquals(90, all[Layout.DOWN][1], 0);
        double split = Math.toRadians(all[Layout.UP][1]);
        double r = SwipeMath.RADIUS;
        double before = split - Math.toRadians(1), after = split + Math.toRadians(1);
        assertEquals(Layout.UP, SwipeMath.pick(r * Math.cos(before) - SwipeMath.OFFSET, r * Math.sin(before), ALL, true));
        assertEquals(Layout.STRAIGHT, SwipeMath.pick(r * Math.cos(after) - SwipeMath.OFFSET, r * Math.sin(after), ALL, true));
        double[][] noDown = SwipeMath.sections(new boolean[] {true, true, false});
        assertNull(noDown[Layout.DOWN]);
        assertEquals(90, noDown[Layout.STRAIGHT][1], 0);
    }

    @Test public void theBandBowsTowardTheFingerOnly() {
        assertEquals(SwipeMath.RADIUS, SwipeMath.outline(0, 0, 40), 0.01); // not past the band's middle yet
        double toward = SwipeMath.outline(-10, -10, 200), away = SwipeMath.outline(20, -10, 200);
        assertTrue(toward > SwipeMath.RADIUS + 25);
        assertEquals(SwipeMath.RADIUS, away, 0.01);
        assertTrue(SwipeMath.bulge(2000) <= 34);
    }

    @Test public void theBandsEndsComeBackToTheEdge() {
        double radians = Math.toRadians(SwipeMath.SPAN);
        double endInward = SwipeMath.RADIUS * Math.cos(radians) - SwipeMath.OFFSET;
        assertTrue(endInward < 16);
        assertEquals(SwipeMath.HALF_HEIGHT, SwipeMath.RADIUS * Math.sin(radians), 0.01);
    }
}
