package dev.bags156.edgepanel;

import android.content.Context;
import android.content.pm.ActivityInfo;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.WindowManager;
import java.util.Locale;
import java.util.Map;

/**
 * The swipe menu: the handle grows into a curve of up to three black pills with thin outlines,
 * each with its name in small capitals along the curve. They unfurl with a bounce; the one the
 * swipe is heading for springs out with its outline and name in the accent; letting go sends a
 * thin ring out of it while the rest tuck away.
 * The handle keeps the touch; this window only draws.
 */
final class SwipeMenu {
    private final Context context;
    private final WindowManager windows;
    private final Layout layout;
    private final boolean onRight;
    private final int screenWidth;
    private final float originY, startY;
    private final boolean[] active = new boolean[Layout.SLOTS];
    private final double[][] sections;
    private final String[] labels = new String[Layout.SLOTS];
    private final Notch notch;
    private int slot = SwipeMath.NONE;
    private boolean wentOut, leaving;
    /** Where the finger is, in dp: in from the edge and down from where it began. */
    private double fingerInward, fingerDown;

    /** A spring: everything on the menu moves on these, so it bounces and settles instead of sliding. */
    static final class Spring {
        float value, velocity, target;
        final float stiffness, damping;

        Spring(float stiffness, float damping) { this.stiffness = stiffness; this.damping = damping; }

        /** Moves on by {@code seconds}; returns whether it's still moving. */
        boolean step(float seconds) {
            float acceleration = stiffness * (target - value) - damping * velocity;
            velocity += acceleration * seconds;
            value += velocity * seconds;
            if (Math.abs(target - value) < 0.002f && Math.abs(velocity) < 0.02f) {
                value = target;
                velocity = 0;
                return false;
            }
            return true;
        }
    }

    // Per section: how far it has unfurled from the edge, and how far it pops out when chosen.
    private final Spring[] appear = new Spring[Layout.SLOTS], lift = new Spring[Layout.SLOTS];
    private final long[] appearAt = new long[Layout.SLOTS];
    /** The whole band leans a little after the finger, as if on elastic. */
    private final Spring leanDown = new Spring(170, 16), leanIn = new Spring(170, 16);
    private long leftAt, lastFrame;
    private int plucked = SwipeMath.NONE;

    /**
     * @param originY where the swipe began, in screen pixels; moved so the whole menu fits on screen
     */
    SwipeMenu(Context context, WindowManager windows, Layout layout, boolean onRight, float originY, int screenWidth,
              int screenHeight, int safeTop, int safeBottom, Map<String, Drawable> iconCache, PanelView.Host host) {
        this.context = context;
        this.windows = windows;
        this.layout = layout;
        this.onRight = onRight;
        this.screenWidth = screenWidth;
        float reach = dp(SwipeMath.HALF_HEIGHT + SwipeMath.THICKNESS / 2 + 24);
        this.startY = originY;
        this.originY = Math.max(safeTop + reach, Math.min(originY, screenHeight - safeBottom - reach));
        long now = SystemClock.uptimeMillis();
        for (int i = 0; i < Layout.SLOTS; i++) {
            appear[i] = new Spring(520, 19);
            lift[i] = new Spring(640, 17);
            Layout.Choice choice = layout.choices[i];
            active[i] = !choice.isNone();
            if (!active[i]) continue;
            labels[i] = label(context, layout, choice);
            // The middle unfurls first, then up, then down, like a fan opening.
            appearAt[i] = now + (i == Layout.STRAIGHT ? 0 : i == Layout.UP ? 45 : 90);
        }
        sections = SwipeMath.bandSections(active);
        notch = new Notch(context);
    }

    @android.annotation.SuppressLint("RtlHardcoded") // the physical edge, whatever the language
    void show() {
        // Only as big as the band (and its bounce and glow), and touchable: Android draws other
        // apps' untouchable overlays at 80% opacity at most, which let the screen behind show
        // through. The finger stays with the handle, which the swipe started on.
        int width = dp(SwipeMath.RADIUS + SwipeMath.THICKNESS / 2 + 60 - SwipeMath.OFFSET);
        int height = dp(2 * (SwipeMath.HALF_HEIGHT + SwipeMath.THICKNESS / 2 + 60));
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(width, height,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | (onRight ? Gravity.RIGHT : Gravity.LEFT);
        params.y = Math.round(originY - height / 2f);
        if (Build.VERSION.SDK_INT >= 28) {
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        params.setTitle("Edge Panel swipe menu");
        windows.addView(notch, params);
        notch.postInvalidateOnAnimation();
    }

    /** Tucks the band back into the edge with a wobble; for when the menu goes without opening anything. */
    void dismiss() { leave(SwipeMath.NONE, null); }

    /**
     * Sends the menu off. The chosen section (if any) pops out and bursts into a few sparks while the
     * rest tuck back into the edge; then the window goes.
     */
    void leave(int chosen, View haptics) {
        if (leaving) return;
        leaving = true;
        leftAt = SystemClock.uptimeMillis();
        plucked = chosen;
        for (int i = 0; i < Layout.SLOTS; i++) {
            appearAt[i] = Math.min(appearAt[i], leftAt);
            if (i == chosen) { appear[i].target = 1f; lift[i].target = 2.6f; continue; }
            appear[i].target = 0f;
            lift[i].target = 0f;
        }
        if (chosen >= 0 && haptics != null && layout.haptics) {
            haptics.performHapticFeedback(Build.VERSION.SDK_INT >= 30 ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.VIRTUAL_KEY);
        }
        notch.postInvalidateOnAnimation();
        notch.postDelayed(() -> {
            try { windows.removeView(notch); } catch (RuntimeException ignored) { }
        }, 300);
    }

    /**
     * Follows the finger (in screen pixels) and lights the section it's heading for.
     * Returns the slot, {@link SwipeMath#NONE} or {@link SwipeMath#CANCEL}.
     */
    int track(float rawX, float rawY, View haptics) {
        double inward = (onRight ? screenWidth - rawX : rawX) / density();
        double down = (rawY - startY) / density(); // from where the finger began, even if the band moved to fit
        fingerInward = inward;
        fingerDown = down;
        if (SwipeMath.isOut(inward, down)) wentOut = true;
        int now = SwipeMath.pick(inward, down, active, wentOut);
        if (now != slot) {
            slot = now;
            if (now >= 0 && layout.haptics && haptics != null) haptics.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
        notch.postInvalidateOnAnimation();
        return slot;
    }

    int slot() { return slot; }

    /**
     * The drawing: a curve of rounded pills, "(" on the right edge or ")" on the left, one per
     * choice. Each has a little depth (a soft shadow, a gentle gradient, a light top edge) and shows
     * a preview of what it opens. The pills unfurl one after another with a bounce, the one being
     * chosen springs out glowing in the accent while its picture hops and wobbles, and the rest
     * lean back.
     */
    private final class Notch extends View {
        private static final float GAP = 6, LIFT = 9, GROW = 6; // dp
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint spark = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Path piece = new Path(), line = new Path();
        private final int[] at = new int[2];
        private float edgeX, oy, across, along, shiftIn, shiftDown;

        Notch(Context context) {
            super(context);
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(Math.max(1, dp(1)));
            text.setTextSize(dp(11.5f));
            text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            text.setTextAlign(Paint.Align.CENTER);
            text.setLetterSpacing(0.18f);
        }

        @Override protected void onDraw(Canvas canvas) {
            long now = SystemClock.uptimeMillis();
            float seconds = lastFrame == 0 ? 0.016f : Math.min(0.032f, (now - lastFrame) / 1000f);
            lastFrame = now;
            boolean moving = step(now, seconds);

            getLocationOnScreen(at);
            edgeX = onRight ? screenWidth - at[0] : -at[0];
            oy = originY - at[1];
            shiftIn = leanIn.value;
            shiftDown = leanDown.value;
            double span = SwipeMath.SPAN, gap = Math.toDegrees(GAP / 2 / SwipeMath.RADIUS);
            int accent = Style.accent(layout);
            float leftFor = leaving ? (now - leftAt) / 1000f : 0f;
            // Draw the chosen pill last, so it sits on top as it pops out.
            for (int pass = 0; pass < 2; pass++) {
                for (int i = 0; i < Layout.SLOTS; i++) {
                    int chosen = leaving ? plucked : slot;
                    if (sections[i] == null || (i == chosen) != (pass == 1)) continue;
                    float shown = appear[i].value;
                    if (shown <= 0.01f) continue;
                    across = shown;
                    along = 0.6f + 0.4f * Math.min(1.2f, shown);
                    float pop = lift[i].value;
                    float fade = leaving && i == plucked ? Math.max(0f, 1f - leftFor / 0.22f) : 1f;
                    if (fade <= 0f) continue;
                    double from = Math.max(-span, sections[i][0] + gap), to = Math.min(span, sections[i][1] - gap);
                    double middleLine = SwipeMath.RADIUS + LIFT * pop;
                    double half = SwipeMath.THICKNESS / 2 + GROW / 2 * Math.max(-0.5f, pop);
                    pill(from, to, middleLine, half);
                    float on = Math.max(0f, Math.min(1f, pop));
                    // Black, with a thin outline; the chosen one's outline and word turn the accent.
                    fill.setColor(0xff000000);
                    fill.setAlpha(Math.round(255 * fade));
                    canvas.drawPath(piece, fill);
                    edge.setStrokeWidth(dp(1) + dp(0.6f) * on);
                    edge.setColor(blend(0xff5a5a5f, accent, on));
                    edge.setAlpha(Math.round(255 * fade));
                    canvas.drawPath(piece, edge);

                    // The word, in small capitals along the curve, reading downward like a book's spine.
                    int alpha = Math.round(255 * fade * Math.min(1f, Math.max(0f, (shown - 0.5f) / 0.5f)));
                    text.setTextSize(dp(11.5f) * (1f + 0.08f * Math.max(0f, pop)));
                    text.setColor(blend(0xffe8e8ea, accent, on));
                    text.setAlpha(alpha);
                    double length = Math.toRadians(to - from) * middleLine;
                    String word = TextUtils.ellipsize(labels[i].toUpperCase(Locale.getDefault()), text,
                            dp((float) length - 16), TextUtils.TruncateAt.END).toString();
                    line.reset();
                    line.moveTo(px(from, middleLine), py(from, middleLine));
                    for (double a = from; a < to; a += 1.5) line.lineTo(px(a, middleLine), py(a, middleLine));
                    line.lineTo(px(to, middleLine), py(to, middleLine));
                    // Centred along the curve (Android centres text on a path for a centred paint), and
                    // across it by half a capital letter's height.
                    canvas.drawTextOnPath(word, line, 0, text.getTextSize() * 0.35f, text);
                    double middle = (from + to) / 2;
                    float cx = px(middle, middleLine), cy = py(middle, middleLine);
                    if (leaving && i == plucked) sparks(canvas, cx, cy, leftFor, accent);
                }
            }
            if (moving || (leaving && leftFor < 0.3f)) postInvalidateOnAnimation();
        }

        /** Moves every spring on; returns whether anything is still moving. */
        private boolean step(long now, float seconds) {
            boolean moving = false;
            for (int i = 0; i < Layout.SLOTS; i++) {
                if (!active[i]) continue;
                if (!leaving && now >= appearAt[i]) appear[i].target = 1f;
                if (!leaving) {
                    // The chosen pill pops out; the others lean back a touch to make room.
                    lift[i].target = i == slot ? 1f : slot >= 0 ? -0.35f : 0f;
                }
                if (now < appearAt[i]) moving = true;
                moving |= appear[i].step(seconds);
                moving |= lift[i].step(seconds);
            }
            if (!leaving) {
                leanDown.target = (float) Math.max(-12, Math.min(12, fingerDown * 0.12));
                leanIn.target = (float) Math.max(-4, Math.min(8, (fingerInward - 64) * 0.08));
            } else {
                leanDown.target = 0;
                leanIn.target = 0;
            }
            moving |= leanDown.step(seconds);
            moving |= leanIn.step(seconds);
            return moving;
        }

        /** A single thin ring that opens out of the chosen pill as it goes. */
        private void sparks(Canvas canvas, float cx, float cy, float seconds, int accent) {
            float t = Math.min(1f, seconds / 0.3f), ease = 1f - (1f - t) * (1f - t);
            int alpha = Math.round(220 * (1f - t));
            if (alpha <= 0) return;
            spark.setStyle(Paint.Style.STROKE);
            spark.setStrokeWidth(Math.max(1, dp(1.5f) * (1f - t)));
            spark.setColor(accent);
            spark.setAlpha(alpha);
            canvas.drawCircle(cx, cy, dp(24) + dp(48) * ease, spark);
        }

        /**
         * A pill along the ring between two angles: round at both ends, so its straight part runs
         * from half its thickness after {@code from} to half its thickness before {@code to}.
         */
        private void pill(double from, double to, double middleLine, double half) {
            piece.reset();
            double capAngle = Math.toDegrees(half / middleLine);
            double start = from + capAngle, end = to - capAngle;
            if (end < start) start = end = (from + to) / 2;
            double outer = middleLine + half, inner = middleLine - half;
            piece.moveTo(px(start, outer), py(start, outer));
            for (double a = start; a < end; a += 1.5) piece.lineTo(px(a, outer), py(a, outer));
            piece.lineTo(px(end, outer), py(end, outer));
            cap(end, middleLine, half, true);
            for (double a = end; a > start; a -= 1.5) piece.lineTo(px(a, inner), py(a, inner));
            piece.lineTo(px(start, inner), py(start, inner));
            cap(start, middleLine, half, false);
            piece.close();
        }

        /** A round end, from one side of the pill to the other around the end of its middle line. */
        private void cap(double angle, double middleLine, double half, boolean bottom) {
            double radians = Math.toRadians(angle);
            double cu = middleLine * Math.cos(radians) - SwipeMath.OFFSET, cv = middleLine * Math.sin(radians);
            double ru = Math.cos(radians), rv = Math.sin(radians);   // outward from the ring's center
            double tu = -Math.sin(radians), tv = Math.cos(radians);  // along the band, downward
            if (!bottom) { tu = -tu; tv = -tv; }
            for (int k = 0; k <= 16; k++) {
                double t = Math.PI * (bottom ? k : 16 - k) / 16;
                piece.lineTo(x(cu + half * (Math.cos(t) * ru + Math.sin(t) * tu)), y(cv + half * (Math.cos(t) * rv + Math.sin(t) * tv)));
            }
        }

        /** Screen x and y of a point on the ring at an angle and radius (dp). */
        private float px(double angle, double r) { return x(r * Math.cos(Math.toRadians(angle)) - SwipeMath.OFFSET); }

        private float py(double angle, double r) { return y(r * Math.sin(Math.toRadians(angle))); }

        /** From dp inward of the edge to the view's x, on whichever edge the handle is. */
        private float x(double inward) {
            float pixels = dp((float) inward) * across + dp(shiftIn) * Math.min(1f, across);
            return onRight ? edgeX - pixels : edgeX + pixels;
        }

        private float y(double down) { return oy + dp((float) down) * along + dp(shiftDown); }

        private int blend(int from, int to, float share) {
            share = Math.max(0f, Math.min(1f, share));
            int r = Math.round(((from >> 16) & 0xff) * (1 - share) + ((to >> 16) & 0xff) * share);
            int g = Math.round(((from >> 8) & 0xff) * (1 - share) + ((to >> 8) & 0xff) * share);
            int b = Math.round((from & 0xff) * (1 - share) + (to & 0xff) * share);
            return 0xff000000 | (r << 16) | (g << 8) | b;
        }
    }

    /** What a choice is called on the menu and in settings. */
    static String label(Context context, Layout layout, Layout.Choice choice) {
        switch (choice.type) {
            case Layout.Choice.PAGE: {
                int index = layout.pageIndex(choice.page);
                return index < 0 ? "Missing page" : layout.pages.get(index).name;
            }
            case Layout.Choice.ALL_APPS: return "All apps";
            case Layout.Choice.APP: {
                ActivityInfo info = AppCatalog.resolve(context.getPackageManager(), choice.component);
                return info == null ? "Missing app" : info.loadLabel(context.getPackageManager()).toString();
            }
            case Layout.Choice.TOOL: {
                Tools.Tool tool = Tools.find(choice.tool);
                return tool == null ? "Quick tool" : tool.label;
            }
            default: return "Nothing";
        }
    }

    /** An icon for pages and All apps, by what they're likely to hold. */
    static int symbol(Layout layout, Layout.Choice choice) {
        if (Layout.Choice.ALL_APPS.equals(choice.type)) return R.drawable.ic_search;
        if (!Layout.Choice.PAGE.equals(choice.type)) return R.drawable.ic_apps;
        int index = layout.pageIndex(choice.page);
        if (index < 0) return R.drawable.ic_apps;
        Layout.Page page = layout.pages.get(index);
        int widgets = 0, contacts = 0;
        for (Layout.Item item : page.items) {
            if (Layout.Item.WIDGET.equals(item.type)) widgets++;
            if (Layout.Item.CONTACT.equals(item.type)) contacts++;
        }
        String name = page.name.toLowerCase(Locale.ROOT);
        if (widgets > page.items.size() / 2 || name.contains("widget")) return R.drawable.ic_widget;
        if (contacts > page.items.size() / 2 || name.contains("contact") || name.contains("people")) return R.drawable.ic_person;
        return R.drawable.ic_apps;
    }

    private float density() { return context.getResources().getDisplayMetrics().density; }

    private int dp(float value) { return Style.dp(context, value); }
}
