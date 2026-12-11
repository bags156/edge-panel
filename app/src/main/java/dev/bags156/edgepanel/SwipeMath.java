package dev.bags156.edgepanel;

/**
 * The shape of the swipe menu and which section a finger is in. The menu is a curved band, like
 * "(" on the right edge or ")" on the left: part of a ring whose center sits outside the screen,
 * split along its length into up to three sections (up, straight in, down). Plain Java, so it can
 * be unit tested off the phone. Distances are in dp, measured inward from the edge and down from
 * where the swipe began.
 */
final class SwipeMath {
    /** No choice yet (the finger hasn't gone far enough in), or the swipe was taken back to the edge. */
    static final int NONE = -1, CANCEL = -2;
    /** The ring's center sits this far outside the edge. */
    static final float OFFSET = 176;
    /** The radius of the band's middle line, so its middle is {@code RADIUS - OFFSET} (64 dp) in from the edge. */
    static final float RADIUS = 240;
    /** How thick the band is. */
    static final float THICKNESS = 76;
    /** How far up and down from where the swipe began the band's middle line reaches. */
    static final float HALF_HEIGHT = 150;
    /** The band's half length as an angle around the ring's center, in degrees (about 39). */
    static final double SPAN = Math.toDegrees(Math.asin(HALF_HEIGHT / RADIUS));
    /** The finger picks a section once it's this far in, and cancels by coming back within the second. */
    static final float DECIDE = 30, CANCEL_WITHIN = 14;

    private SwipeMath() { }

    /** A point's angle around the ring's center, in degrees; up is negative. */
    static double angle(double inward, double down) {
        return Math.toDegrees(Math.atan2(down, inward + OFFSET));
    }

    /**
     * The sections, as {start, end} angles for each slot (null for empty slots), in order up,
     * straight in, down. The band is cut into thirds; an empty slot's third goes to its neighbour.
     * The first section starts at -90 and the last ends at 90, so they also cover the band's ends.
     */
    static double[][] sections(boolean[] active) {
        double[][] result = new double[active.length][];
        int[] order = {Layout.UP, Layout.STRAIGHT, Layout.DOWN};
        int previous = -1;
        double start = -90;
        for (int slot : order) {
            if (!active[slot]) continue;
            if (previous >= 0) {
                double split = split(previous, slot);
                result[previous][1] = split;
                start = split;
            }
            result[slot] = new double[] {start, 90};
            previous = slot;
        }
        return result;
    }

    private static double split(int above, int below) {
        if (above == Layout.UP && below == Layout.STRAIGHT) return -SPAN / 3;
        if (above == Layout.STRAIGHT && below == Layout.DOWN) return SPAN / 3;
        return 0; // up and down only
    }

    /**
     * The slot a finger is in. {@code wentOut} says whether it has already been far enough in to
     * pick something, so that bringing it back to the edge cancels.
     */
    static int pick(double inward, double down, boolean[] active, boolean wentOut) {
        if (wentOut && inward < CANCEL_WITHIN) return CANCEL;
        if (inward < DECIDE) return NONE;
        double angle = angle(inward, down);
        double[][] sections = sections(active);
        for (int slot = 0; slot < sections.length; slot++) {
            if (sections[slot] != null && angle >= sections[slot][0] && angle <= sections[slot][1]) return slot;
        }
        return NONE;
    }

    /** Whether a finger at this spot is far enough in that coming back should cancel. */
    static boolean isOut(double inward, double down) {
        return inward >= DECIDE;
    }

    /** The middle of a slot's own third of the band: {inward, down}. */
    static float[] center(int slot) {
        double angle = slot == Layout.UP ? -SPAN * 2 / 3 : slot == Layout.DOWN ? SPAN * 2 / 3 : 0;
        double radians = Math.toRadians(angle);
        return new float[] {(float) (RADIUS * Math.cos(radians) - OFFSET), (float) (RADIUS * Math.sin(radians))};
    }

    /** How far the band bows toward a finger this far in: none until it passes the band's middle, then up to 34 dp. */
    static double bulge(double fingerInward) {
        double past = Math.max(0, fingerInward - (RADIUS - OFFSET));
        return 34 * (1 - Math.exp(-past / 45));
    }

    /**
     * The radius of the band's middle line at an angle: bowed toward the finger (at
     * {@code fingerAngle}, {@code fingerInward} in), easing off within 18 degrees of it.
     */
    static double outline(double angle, double fingerAngle, double fingerInward) {
        double gap = Math.abs(angle - fingerAngle);
        double weight = gap >= 18 ? 0 : Math.pow(Math.cos(Math.toRadians(gap * 90 / 18)), 2);
        return RADIUS + bulge(fingerInward) * weight;
    }
}
