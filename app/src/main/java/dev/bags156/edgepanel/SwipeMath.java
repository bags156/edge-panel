package dev.bags156.edgepanel;

/**
 * Where the swipe menu's bubbles sit and which one a finger is on. Plain Java, so it can be unit
 * tested off the phone.
 */
final class SwipeMath {
    /** No choice yet (the finger hasn't gone far enough), or the swipe was taken back to the edge. */
    static final int NONE = -1, CANCEL = -2;
    /** The menu reaches this far from where the swipe began, in dp, before it stretches toward the finger. */
    static final float RADIUS = 124;
    /** The finger picks a bubble once it's this far from where the swipe began, in dp. */
    static final float DECIDE = 52;
    /** After that, bringing it back within this distance of the edge cancels, in dp. */
    static final float CANCEL_WITHIN = 26;

    private SwipeMath() { }

    /** Each slot's direction in degrees from straight in; up is negative. */
    static double angle(int slot) {
        return slot == Layout.UP ? -55 : slot == Layout.DOWN ? 55 : 0;
    }

    /** The middle of a choice's direction, at the menu's radius, in dp from where the swipe began: {inward, down}. */
    static float[] center(int slot) {
        double radians = Math.toRadians(angle(slot));
        return new float[] {(float) (RADIUS * Math.cos(radians)), (float) (RADIUS * Math.sin(radians))};
    }

    /**
     * The slot a finger is on. {@code inward} is its distance from the edge and {@code down} its
     * distance below where the swipe began, both in dp; {@code wentOut} says whether it has already
     * been far enough out to pick something. Picks by direction, so the finger needn't land exactly
     * on a bubble.
     */
    static int pick(double inward, double down, boolean[] active, boolean wentOut) {
        if (wentOut && inward < CANCEL_WITHIN) return CANCEL;
        if (Math.hypot(inward, down) < DECIDE) return NONE;
        double angle = Math.toDegrees(Math.atan2(down, Math.max(inward, 1)));
        int best = NONE;
        double closest = Double.MAX_VALUE;
        for (int slot = 0; slot < active.length; slot++) {
            if (!active[slot]) continue;
            double gap = Math.abs(angle - angle(slot));
            if (gap < closest) { closest = gap; best = slot; }
        }
        return best;
    }

    /**
     * The menu's sections, as {start, end} angles in degrees for each slot (null for empty slots).
     * Together they cover the half circle from straight up the edge (-90) to straight down (90),
     * split halfway between neighbouring choices, matching {@link #pick}.
     */
    static double[][] sections(boolean[] active) {
        double[][] result = new double[active.length][];
        int previous = -1;
        double start = -90;
        int[] order = {Layout.UP, Layout.STRAIGHT, Layout.DOWN};
        for (int k = 0; k < order.length; k++) {
            int slot = order[k];
            if (!active[slot]) continue;
            if (previous >= 0) {
                double split = (angle(previous) + angle(slot)) / 2;
                result[previous][1] = split;
                start = split;
            }
            result[slot] = new double[] {start, 90};
            previous = slot;
        }
        return result;
    }

    /** How far the menu bulges toward the finger, in dp: none near the edge, easing off to a limit. */
    static double bulge(double distance) {
        double past = Math.max(0, distance - RADIUS * 0.55);
        return 52 * (1 - Math.exp(-past / 70));
    }

    /**
     * The menu's outline at an angle, in dp from where the swipe began: its radius, stretched toward
     * the finger (at {@code fingerAngle}, {@code fingerDistance} away) and easing off within 60 degrees.
     */
    static double outline(double angle, double fingerAngle, double fingerDistance) {
        double gap = Math.abs(angle - fingerAngle);
        double weight = gap >= 60 ? 0 : Math.pow(Math.cos(Math.toRadians(gap * 90 / 60)), 2);
        return RADIUS + bulge(fingerDistance) * weight;
    }

    /** Whether a finger at this spot has gone far enough out that coming back should cancel. */
    static boolean isOut(double inward, double down) {
        return Math.hypot(inward, down) >= DECIDE;
    }
}
