package dev.bags156.edgepanel;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.OvershootInterpolator;
import java.util.Locale;
import java.util.Map;

/**
 * The swipe menu: the handle grows into a curved band split into up to three sections. The one
 * the swipe is heading for lights up and pops out; letting go opens it.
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
    private final Drawable[] icons = new Drawable[Layout.SLOTS];
    private final boolean[] tinted = new boolean[Layout.SLOTS];
    private final Notch notch;
    private int slot = SwipeMath.NONE;
    private boolean wentOut, gone;
    private float grow;

    /**
     * @param originY where the swipe began, in screen pixels; moved so the whole menu fits on screen
     */
    SwipeMenu(Context context, WindowManager windows, Layout layout, boolean onRight, float originY, int screenWidth,
              int screenHeight, int safeTop, int safeBottom, Map<String, Drawable> iconCache) {
        this.context = context;
        this.windows = windows;
        this.layout = layout;
        this.onRight = onRight;
        this.screenWidth = screenWidth;
        float reach = dp(SwipeMath.HALF_HEIGHT + SwipeMath.THICKNESS / 2 + 24);
        this.startY = originY;
        this.originY = Math.max(safeTop + reach, Math.min(originY, screenHeight - safeBottom - reach));
        for (int i = 0; i < Layout.SLOTS; i++) {
            Layout.Choice choice = layout.choices[i];
            active[i] = !choice.isNone();
            if (!active[i]) continue;
            labels[i] = label(context, layout, choice);
            icons[i] = picture(choice, iconCache);
            tinted[i] = icons[i] == null;
            if (tinted[i]) icons[i] = context.getDrawable(symbol(layout, choice)).mutate();
        }
        sections = SwipeMath.bandSections(active);
        notch = new Notch(context);
    }

    @android.annotation.SuppressLint("RtlHardcoded") // the physical edge, whatever the language
    void show() {
        // Only as big as the band, and touchable: Android draws other apps' untouchable overlays
        // at 80% opacity at most, which let the screen behind show through. The finger stays with
        // the handle, which the swipe started on, so this window never takes it.
        int width = dp(SwipeMath.RADIUS + SwipeMath.THICKNESS / 2 + 24 - SwipeMath.OFFSET);
        int height = dp(2 * (SwipeMath.HALF_HEIGHT + SwipeMath.THICKNESS / 2 + 30));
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
        ValueAnimator out = ValueAnimator.ofFloat(0f, 1f);
        out.setDuration(220);
        out.setInterpolator(new OvershootInterpolator(1.1f));
        out.addUpdateListener(animation -> {
            if (gone) return;
            grow = (float) animation.getAnimatedValue();
            notch.invalidate();
        });
        out.start();
    }

    /** Draws back into the edge, then goes. */
    void dismiss() {
        gone = true;
        ValueAnimator in = ValueAnimator.ofFloat(grow, 0f);
        in.setDuration(110);
        in.addUpdateListener(animation -> { grow = (float) animation.getAnimatedValue(); notch.invalidate(); });
        in.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                try { windows.removeView(notch); } catch (RuntimeException ignored) { }
            }
        });
        in.start();
    }

    /**
     * Follows the finger (in screen pixels), stretches toward it and lights the section it's in.
     * Returns the slot, {@link SwipeMath#NONE} or {@link SwipeMath#CANCEL}.
     */
    int track(float rawX, float rawY, View haptics) {
        double inward = (onRight ? screenWidth - rawX : rawX) / density();
        double down = (rawY - startY) / density(); // from where the finger began, even if the band moved to fit
        if (SwipeMath.isOut(inward, down)) wentOut = true;
        int now = SwipeMath.pick(inward, down, active, wentOut);
        if (now != slot) {
            slot = now;
            if (now >= 0 && layout.haptics && haptics != null) haptics.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
        notch.invalidate();
        return slot;
    }

    int slot() { return slot; }

    /**
     * The drawing: a curved band, "(" on the right edge or ")" on the left, in separate solid
     * sections with small gaps. The section the finger is in pops out toward it and grows a little.
     */
    private final class Notch extends View {
        private static final float GAP = 4, LIFT = 8, GROW = 6, ROUND = 7; // dp
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Path piece = new Path();
        private final float[] lift = new float[Layout.SLOTS];
        private final int[] at = new int[2];
        private float edgeX, oy, across, along;

        Notch(Context context) {
            super(context);
            android.graphics.CornerPathEffect corners = new android.graphics.CornerPathEffect(dp(ROUND));
            fill.setPathEffect(corners);
            rim.setPathEffect(corners);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(Math.max(1, dp(1)));
            halo.setPathEffect(corners);
            halo.setStyle(Paint.Style.STROKE);
            halo.setStrokeJoin(Paint.Join.ROUND);
            halo.setStrokeWidth(dp(12));
            halo.setColor(0x40000000);
            text.setTextSize(dp(12));
            text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            text.setTextAlign(Paint.Align.CENTER);
        }

        @Override protected void onDraw(Canvas canvas) {
            if (grow <= 0.01f) return;
            getLocationOnScreen(at);
            edgeX = onRight ? screenWidth - at[0] : -at[0];
            oy = originY - at[1];
            // Growing out of the handle: it starts as a short line on the edge and bows out.
            across = grow;
            along = 0.55f + 0.45f * Math.min(1f, grow);
            // The chosen section eases out; the others ease back.
            boolean moving = false;
            for (int i = 0; i < Layout.SLOTS; i++) {
                float target = i == slot ? 1f : 0f;
                lift[i] += (target - lift[i]) * 0.35f;
                if (Math.abs(target - lift[i]) > 0.01f) moving = true; else lift[i] = target;
            }
            double span = SwipeMath.SPAN, gap = Math.toDegrees(GAP / SwipeMath.RADIUS) / 2;
            int accent = Style.accent(layout);
            int alpha = Math.round(255 * Math.min(1f, Math.max(0f, (grow - 0.45f) / 0.55f)));
            // Draw the chosen section last, so it sits on top as it grows.
            for (int pass = 0; pass < 2; pass++) {
                for (int i = 0; i < Layout.SLOTS; i++) {
                    if (sections[i] == null || (i == slot) != (pass == 1)) continue;
                    double from = Math.max(-span, sections[i][0] + (sections[i][0] <= -90 ? 0 : gap));
                    double to = Math.min(span, sections[i][1] - (sections[i][1] >= 90 ? 0 : gap));
                    double middleLine = SwipeMath.RADIUS + LIFT * lift[i];
                    double half = SwipeMath.THICKNESS / 2 + GROW / 2 * lift[i];
                    section(from, to, middleLine, half, from <= -span, to >= span);
                    canvas.drawPath(piece, halo);
                    boolean on = lift[i] > 0.5f;
                    fill.setColor(blend(0xff2a2a2e, accent, lift[i]));
                    canvas.drawPath(piece, fill);
                    rim.setColor(on ? Style.mix(accent, 0xffffffff, 0.45f, 0xff) : 0x66ffffff);
                    canvas.drawPath(piece, rim);

                    // The icon and name, in the middle of the section.
                    double middle = (Math.max(-span, sections[i][0]) + Math.min(span, sections[i][1])) / 2;
                    float cx = px(middle, middleLine), cy = py(middle, middleLine);
                    int size = dp(tinted[i] ? 24 : 28);
                    Drawable icon = icons[i];
                    icon.setBounds(Math.round(cx - size / 2f), Math.round(cy - size + dp(3)), Math.round(cx + size / 2f), Math.round(cy + dp(3)));
                    if (tinted[i]) icon.setTint(on ? Style.BLACK : Style.INK);
                    icon.setAlpha(alpha);
                    icon.draw(canvas);
                    text.setColor(on ? Style.BLACK : Style.INK);
                    text.setAlpha(alpha);
                    CharSequence name = TextUtils.ellipsize(labels[i], text, dp(SwipeMath.THICKNESS - 8), TextUtils.TruncateAt.END);
                    canvas.drawText(name, 0, name.length(), cx, cy + dp(18), text);
                }
            }
            if (moving) postInvalidateOnAnimation();
        }

        /**
         * One section of the band between two angles: its outer curve, its far end, the inner curve
         * back, and its near end. The band's own ends are round; ends between sections are straight.
         */
        private void section(double from, double to, double middleLine, double half, boolean roundStart, boolean roundEnd) {
            piece.reset();
            double outer = middleLine + half, inner = middleLine - half;
            piece.moveTo(px(from, outer), py(from, outer));
            for (double a = from; a < to; a += 1.5) piece.lineTo(px(a, outer), py(a, outer));
            piece.lineTo(px(to, outer), py(to, outer));
            if (roundEnd) cap(to, middleLine, half, true); else piece.lineTo(px(to, inner), py(to, inner));
            for (double a = to; a > from; a -= 1.5) piece.lineTo(px(a, inner), py(a, inner));
            piece.lineTo(px(from, inner), py(from, inner));
            if (roundStart) cap(from, middleLine, half, false);
            piece.close();
        }

        /** A round end, from one curve to the other around the end of the middle line. */
        private void cap(double angle, double middleLine, double half, boolean bottom) {
            double radians = Math.toRadians(angle);
            double cu = middleLine * Math.cos(radians) - SwipeMath.OFFSET, cv = middleLine * Math.sin(radians);
            double ru = Math.cos(radians), rv = Math.sin(radians);   // outward from the ring's center
            double tu = -Math.sin(radians), tv = Math.cos(radians);  // along the band, downward
            if (!bottom) { tu = -tu; tv = -tv; }
            for (int k = 0; k <= 12; k++) {
                double t = Math.PI * (bottom ? k : 12 - k) / 12;
                piece.lineTo(x(cu + half * (Math.cos(t) * ru + Math.sin(t) * tu)), y(cv + half * (Math.cos(t) * rv + Math.sin(t) * tv)));
            }
        }

        /** Screen x and y of a point on the ring at an angle and radius (dp). */
        private float px(double angle, double r) { return x(r * Math.cos(Math.toRadians(angle)) - SwipeMath.OFFSET); }

        private float py(double angle, double r) { return y(r * Math.sin(Math.toRadians(angle))); }

        /** From dp inward of the edge to the view's x, on whichever edge the handle is. */
        private float x(double inward) {
            float pixels = dp((float) inward) * across;
            return onRight ? edgeX - pixels : edgeX + pixels;
        }

        private float y(double down) { return oy + dp((float) down) * along; }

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

    /** An app's own icon, or a quick tool's; null for the ones drawn as a tinted symbol. */
    private Drawable picture(Layout.Choice choice, Map<String, Drawable> iconCache) {
        if (Layout.Choice.APP.equals(choice.type)) {
            ActivityInfo info = AppCatalog.resolve(context.getPackageManager(), choice.component);
            Drawable icon = info == null ? null : PanelView.appIcon(context, info, iconCache);
            if (icon == null) return null;
            // A copy, so fading it here doesn't fade the same icon in the panel.
            Drawable.ConstantState state = icon.getConstantState();
            return state != null ? state.newDrawable().mutate() : icon;
        }
        if (Layout.Choice.TOOL.equals(choice.type)) {
            Tools.Tool tool = Tools.find(choice.tool);
            return tool == null ? null : Icons.symbol(context, tool.symbol, dp(30));
        }
        return null;
    }

    private float density() { return context.getResources().getDisplayMetrics().density; }

    private int dp(float value) { return Style.dp(context, value); }
}
