package dev.bags156.edgepanel;

/**
 * Where the swipe menu's bubbles sit and which one a finger is on. Plain Java, so it can be unit
 * tested off the phone.
 */
final class SwipeMath {
    /** No choice yet (the finger hasn't gone far enough), or the swipe was taken back to the edge. */
    static final int NONE = -1, CANCEL = -2;
    /** Bubbles sit this far from where the swipe began, in dp. */
    static final float RADIUS = 112;
    /** The finger picks a bubble once it's this far from where the swipe began, in dp. */
    static final float DECIDE = 52;
    /** After that, bringing it back within this distance of the edge cancels, in dp. */
    static final float CANCEL_WITHIN = 26;

    private SwipeMath() { }

    /** Each slot's direction in degrees from straight in; up is negative. */
    static double angle(int slot) {
        return slot == Layout.UP ? -55 : slot == Layout.DOWN ? 55 : 0;
    }

    /** A bubble's center, in dp from the point on the edge where the swipe began: {inward, down}. */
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

    /** Whether a finger at this spot has gone far enough out that coming back should cancel. */
    static boolean isOut(double inward, double down) {
        return Math.hypot(inward, down) >= DECIDE;
    }
}
