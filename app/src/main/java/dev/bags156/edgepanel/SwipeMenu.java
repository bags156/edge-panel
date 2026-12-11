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
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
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
 * The swipe menu: the handle's notch bows out of the edge as one piece, split into up to three
 * sections, and stretches toward the finger as it moves. The section the finger is in lights up.
 * The handle keeps the touch; this window only draws, so it never takes a tap.
 */
final class SwipeMenu {
    private final Context context;
    private final WindowManager windows;
    private final Layout layout;
    private final boolean onRight;
    private final int screenWidth;
    private final float originY;
    private final boolean[] active = new boolean[Layout.SLOTS];
    private final double[][] sections;
    private final String[] labels = new String[Layout.SLOTS];
    private final Drawable[] icons = new Drawable[Layout.SLOTS];
    private final boolean[] tinted = new boolean[Layout.SLOTS];
    private final Notch notch;
    private int slot = SwipeMath.NONE;
    private boolean wentOut, gone;
    private double fingerAngle, fingerDistance;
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
        float reach = dp(SwipeMath.RADIUS + 40);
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
        sections = SwipeMath.sections(active);
        notch = new Notch(context);
    }

    void show() {
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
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
        double down = (rawY - originY) / density();
        if (SwipeMath.isOut(inward, down)) wentOut = true;
        fingerAngle = Math.toDegrees(Math.atan2(down, Math.max(inward, 1)));
        fingerDistance = Math.hypot(inward, down);
        int now = SwipeMath.pick(inward, down, active, wentOut);
        if (now != slot) {
            slot = now;
            if (now >= 0 && layout.haptics && haptics != null) haptics.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
        notch.invalidate();
        return slot;
    }

    int slot() { return slot; }

    /** The drawing: one shape bowed out of the edge, cut into sections. */
    private final class Notch extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint cut = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Path blob = new Path(), wedge = new Path();
        private final RectF bounds = new RectF();
        private final int[] at = new int[2];

        Notch(Context context) {
            super(context);
            cut.setStyle(Paint.Style.STROKE);
            cut.setStrokeWidth(dp(3));
            cut.setStrokeCap(Paint.Cap.ROUND);
            cut.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(Math.max(1, dp(1)));
            rim.setColor(0x38ffffff);
            halo.setStyle(Paint.Style.STROKE);
            halo.setStrokeJoin(Paint.Join.ROUND);
            halo.setStrokeWidth(dp(16));
            halo.setColor(0x30000000);
            text.setTextSize(dp(12));
            text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            text.setTextAlign(Paint.Align.CENTER);
        }

        @Override protected void onDraw(Canvas canvas) {
            if (grow <= 0.01f) return;
            getLocationOnScreen(at);
            float edgeX = onRight ? screenWidth - at[0] : -at[0];
            float oy = originY - at[1];
            float scale = grow;
            double distance = slot == SwipeMath.CANCEL ? 0 : fingerDistance;

            // The outline: a half circle on the edge, stretched toward the finger, joined to the
            // edge with soft curves so it looks grown out of the handle rather than stuck on.
            blob.reset();
            float fillet = dp(22) * scale;
            float top = dp((float) SwipeMath.outline(-90, fingerAngle, distance)) * scale;
            float bottom = dp((float) SwipeMath.outline(90, fingerAngle, distance)) * scale;
            blob.moveTo(x(edgeX, 0), oy - top - fillet);
            float[] first = point(-74, distance, scale);
            blob.quadTo(x(edgeX, 0), oy - top, x(edgeX, first[0]), oy + first[1]);
            for (int a = -72; a <= 72; a += 3) {
                float[] p = point(a, distance, scale);
                blob.lineTo(x(edgeX, p[0]), oy + p[1]);
            }
            float[] last = point(74, distance, scale);
            blob.lineTo(x(edgeX, last[0]), oy + last[1]);
            blob.quadTo(x(edgeX, 0), oy + bottom, x(edgeX, 0), oy + bottom + fillet);
            blob.close();
            blob.computeBounds(bounds, true);
            bounds.inset(-dp(16), -dp(16));

            // A soft dark halo, so the menu reads on any wallpaper.
            canvas.drawPath(blob, halo);

            int layer = canvas.saveLayer(bounds, null);
            canvas.save();
            canvas.clipPath(blob);
            int accent = Style.accent(layout);
            float far = dp(SwipeMath.RADIUS * 3);
            for (int i = 0; i < Layout.SLOTS; i++) {
                if (sections[i] == null) continue;
                wedge.reset();
                wedge.moveTo(x(edgeX, 0), oy);
                for (double a = sections[i][0] - 1; a <= sections[i][1] + 1; a += 2) {
                    double radians = Math.toRadians(a);
                    wedge.lineTo(x(edgeX, (float) (far * Math.cos(radians))), oy + (float) (far * Math.sin(radians)));
                }
                wedge.close();
                fill.setColor(i == slot ? accent : 0xf0141416);
                canvas.drawPath(wedge, fill);
            }
            canvas.restore();
            rim.setXfermode(null);
            canvas.drawPath(blob, rim);
            // The cuts between sections stop short of the edge, so it stays one piece there.
            for (int i = 0; i < Layout.SLOTS; i++) {
                if (sections[i] == null || sections[i][1] >= 90) continue;
                double radians = Math.toRadians(sections[i][1]);
                float from = dp(30) * scale;
                canvas.drawLine(x(edgeX, (float) (from * Math.cos(radians))), oy + (float) (from * Math.sin(radians)),
                        x(edgeX, (float) (far * Math.cos(radians))), oy + (float) (far * Math.sin(radians)), cut);
            }
            canvas.restoreToCount(layer);

            // Each choice's icon and name, in the middle of its section.
            int alpha = Math.round(255 * Math.min(1f, Math.max(0f, (scale - 0.4f) / 0.6f)));
            for (int i = 0; i < Layout.SLOTS; i++) {
                if (sections[i] == null) continue;
                // Up and down sit a little off the edge, so their names have room.
                double middle = Math.max(-52, Math.min(52, (sections[i][0] + sections[i][1]) / 2));
                double reach = (SwipeMath.outline(middle, fingerAngle, distance) * 0.6 + 10) * scale;
                float cx = x(edgeX, dp((float) (reach * Math.cos(Math.toRadians(middle)))));
                float cy = oy + dp((float) (reach * Math.sin(Math.toRadians(middle))));
                boolean on = i == slot;
                int size = dp(tinted[i] ? 24 : 30);
                Drawable icon = icons[i];
                icon.setBounds(Math.round(cx - size / 2f), Math.round(cy - size + dp(2)), Math.round(cx + size / 2f), Math.round(cy + dp(2)));
                if (tinted[i]) icon.setTint(on ? Style.BLACK : Style.INK);
                icon.setAlpha(alpha);
                icon.draw(canvas);
                text.setColor(on ? Style.BLACK : Style.INK);
                text.setAlpha(alpha);
                CharSequence name = TextUtils.ellipsize(labels[i], text, dp(80), TextUtils.TruncateAt.END);
                canvas.drawText(name, 0, name.length(), cx, cy + dp(17), text);
            }
        }

        /** A point on the outline at an angle, in pixels from where the swipe began: {inward, down}. */
        private float[] point(double angle, double distance, float scale) {
            double r = SwipeMath.outline(angle, fingerAngle, distance) * scale;
            double radians = Math.toRadians(angle);
            return new float[] {dp((float) (r * Math.cos(radians))), dp((float) (r * Math.sin(radians)))};
        }

        /** From pixels inward to the view's x, on whichever edge the handle is. */
        private float x(float edgeX, float inward) {
            return onRight ? edgeX - inward : edgeX + inward;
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
