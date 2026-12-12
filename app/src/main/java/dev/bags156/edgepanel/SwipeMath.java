package dev.bags156.edgepanel;

/**
 * The shape of the swipe menu and which choice a swipe picks. The menu is a curved band, like
 * "(" on the right edge or ")" on the left: part of a ring whose center sits outside the screen,
 * split along its length into up to three equal pills (up, straight in, down). A swipe picks by the
 * direction it heads from where it began, so it can go straight for a choice at an angle. Plain Java, so it can
 * be unit tested off the phone. Distances are in dp, measured inward from the edge and down from
 * where the swipe began.
 */
final class SwipeMath {
    /** No choice yet (the finger hasn't gone far enough), or the swipe was taken back to where it began. */
    static final int NONE = -1, CANCEL = -2;
    /** The ring's center sits this far outside the edge. */
    static final float OFFSET = 176;
    /** The radius of the band's middle line, so its middle is {@code RADIUS - OFFSET} (64 dp) in from the edge. */
    static final float RADIUS = 240;
    /** How thick the band is. */
    static final float THICKNESS = 56;
    /** How far up and down from where the swipe began the band's middle line reaches. */
    static final float HALF_HEIGHT = 126;
    /** The band's half length as an angle around the ring's center, in degrees (about 32). */
    static final double SPAN = Math.toDegrees(Math.asin(HALF_HEIGHT / RADIUS));
    /** A swipe aimed more than this far up or down from straight in (degrees) picks up or down. */
    static final double TILT = 30;
    /** A choice is made once the finger is this far from where it began; coming back within the second cancels. */
    static final float DECIDE = 36, CANCEL_WITHIN = 24;
    /** It has to have moved at least this far in, too, so a slide along the edge doesn't count. */
    static final float INWARD = 6;
    /** The space between the pills on the band. */
    static final float GAP = 6;

    private SwipeMath() { }

    /** The direction from where the swipe began, in degrees from straight in; up is negative. */
    static double direction(double inward, double down) {
        return Math.toDegrees(Math.atan2(down, Math.max(inward, 0)));
    }

    /**
     * The choices by direction, as {start, end} in degrees for each slot (null for empty slots),
     * in order up, straight in, down. The first starts at -90 and the last ends at 90; an empty
     * slot's directions go to its neighbour.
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
        if (above == Layout.UP && below == Layout.STRAIGHT) return -TILT;
        if (above == Layout.STRAIGHT && below == Layout.DOWN) return TILT;
        return 0; // up and down only
    }

    /**
     * How the band is shared out between the choices, as {start, end} angles around the ring's
     * center for each slot (null for empty slots), in order up, straight in, down. Each border is
     * the middle of a {@link #GAP}, and the pills either side of the gaps come out the same length.
     * The first starts at -90 and the last ends at 90; the band itself stops at ±{@link #SPAN}.
     * This is only how they're drawn: a swipe still picks by its direction ({@link #sections}).
     */
    static double[][] bandSections(boolean[] active) {
        double[][] result = new double[active.length][];
        int[] order = {Layout.UP, Layout.STRAIGHT, Layout.DOWN};
        int count = 0;
        for (int slot : order) if (active[slot]) count++;
        if (count == 0) return result;
        double gap = gapAngle();
        double piece = (2 * SPAN - (count - 1) * 2 * gap) / count;
        int index = 0;
        for (int slot : order) {
            if (!active[slot]) continue;
            double start = index == 0 ? -90 : -SPAN + index * (piece + 2 * gap) - gap;
            double end = index == count - 1 ? 90 : -SPAN + (index + 1) * (piece + 2 * gap) - gap;
            result[slot] = new double[] {start, end};
            index++;
        }
        return result;
    }

    /** Half a {@link #GAP}, as an angle around the ring's center in degrees. */
    static double gapAngle() {
        return Math.toDegrees(GAP / 2 / RADIUS);
    }

    /**
     * The slot a swipe picks, by the direction it has gone from where it began: {@code inward}
     * from the edge and {@code down} from the start, in dp. {@code wentOut} says whether it has
     * already gone far enough to pick, so that coming back cancels.
     */
    static int pick(double inward, double down, boolean[] active, boolean wentOut) {
        double distance = Math.hypot(Math.max(inward, 0), down);
        if (wentOut && distance < CANCEL_WITHIN) return CANCEL;
        if (!isOut(inward, down)) return NONE;
        double direction = direction(inward, down);
        double[][] sections = sections(active);
        for (int slot = 0; slot < sections.length; slot++) {
            if (sections[slot] != null && direction >= sections[slot][0] && direction <= sections[slot][1]) return slot;
        }
        return NONE;
    }

    /** Whether a swipe has gone far enough, and far enough in, to pick something. */
    static boolean isOut(double inward, double down) {
        return inward >= INWARD && Math.hypot(inward, down) >= DECIDE;
    }

    /** The middle of a slot's section on the band's middle line, with every slot in use: {inward, down}. */
    static float[] center(int slot) {
        double[] section = bandSections(new boolean[] {true, true, true})[slot];
        double angle = (Math.max(-SPAN, section[0]) + Math.min(SPAN, section[1])) / 2;
        double radians = Math.toRadians(angle);
        return new float[] {(float) (RADIUS * Math.cos(radians) - OFFSET), (float) (RADIUS * Math.sin(radians))};
    }
}
