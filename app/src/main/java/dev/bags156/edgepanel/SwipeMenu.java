package dev.bags156.edgepanel;

import android.content.Context;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;
import java.util.Map;

/**
 * The swipe menu: up to three bubbles that fan out from the edge while a finger swipes in from the
 * handle. The handle keeps the touch; this window only draws, so it never takes a tap.
 */
final class SwipeMenu {
    private static final int BUBBLE = 58, BOX = 104; // dp: the circle, and the space for it and its name
    private static final int GLOW = 420; // dp: the soft shade behind the bubbles, so they read over any wallpaper

    private final Context context;
    private final WindowManager windows;
    private final Layout layout;
    private final boolean onRight;
    private final float originY;
    private final int screenWidth;
    private final boolean[] active = new boolean[Layout.SLOTS];
    private final View[] bubbles = new View[Layout.SLOTS];
    private final FrameLayout[] circles = new FrameLayout[Layout.SLOTS];
    private final ImageView[] icons = new ImageView[Layout.SLOTS];
    private final boolean[] tinted = new boolean[Layout.SLOTS];
    private final FrameLayout root;
    private final View glow;
    private int slot = SwipeMath.NONE;
    private boolean wentOut;

    /**
     * @param originY where the swipe began, in screen pixels; moved so all the bubbles fit on screen
     */
    SwipeMenu(Context context, WindowManager windows, Layout layout, boolean onRight, float originY, int screenWidth,
              int screenHeight, int safeTop, int safeBottom, Map<String, Drawable> iconCache) {
        this.context = context;
        this.screenWidth = screenWidth;
        this.windows = windows;
        this.layout = layout;
        this.onRight = onRight;
        float reach = dp(SwipeMath.center(Layout.DOWN)[1] + BUBBLE / 2f + 30);
        this.originY = Math.max(safeTop + reach, Math.min(originY, screenHeight - safeBottom - reach));
        root = new FrameLayout(context) {
            @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
                super.onLayout(changed, left, top, right, bottom);
                place();
            }
        };
        root.setClipChildren(false);
        glow = new View(context);
        GradientDrawable shade = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xa6000000, 0x59000000, 0x00000000});
        shade.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        shade.setGradientRadius(dp(GLOW) / 2f);
        glow.setBackground(shade);
        root.addView(glow, new FrameLayout.LayoutParams(dp(GLOW), dp(GLOW)));
        for (int i = 0; i < Layout.SLOTS; i++) {
            Layout.Choice choice = layout.choices[i];
            active[i] = !choice.isNone();
            if (!active[i]) continue;
            bubbles[i] = bubble(i, choice, iconCache);
            root.addView(bubbles[i], new FrameLayout.LayoutParams(dp(BOX), ViewGroup.LayoutParams.WRAP_CONTENT));
        }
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
        windows.addView(root, params);
        glow.setAlpha(0f);
        glow.animate().alpha(1f).setDuration(160).start();
        int order = 0;
        for (View bubble : bubbles) {
            if (bubble == null) continue;
            bubble.setAlpha(0f);
            bubble.setScaleX(0.6f);
            bubble.setScaleY(0.6f);
            bubble.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(order++ * 25L).setDuration(140).start();
        }
    }

    void dismiss() {
        try { windows.removeView(root); } catch (RuntimeException ignored) { }
    }

    /**
     * Follows the finger (in screen pixels) and lights up the bubble it's heading for. Returns the
     * slot, {@link SwipeMath#NONE} or {@link SwipeMath#CANCEL}.
     */
    int track(float rawX, float rawY, View haptics) {
        double inward = (onRight ? screenWidth - rawX : rawX) / density();
        double down = (rawY - originY) / density();
        if (SwipeMath.isOut(inward, down)) wentOut = true;
        int now = SwipeMath.pick(inward, down, active, wentOut);
        if (now != slot) {
            slot = now;
            for (int i = 0; i < Layout.SLOTS; i++) if (bubbles[i] != null) light(i, i == slot);
            if (now >= 0 && layout.haptics && haptics != null) haptics.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
        return slot;
    }

    int slot() { return slot; }

    private void place() {
        int[] at = new int[2];
        root.getLocationOnScreen(at);
        float edge = onRight ? screenWidth - at[0] : -at[0];
        glow.setX(edge - dp(GLOW) / 2f);
        glow.setY(originY - at[1] - dp(GLOW) / 2f);
        for (int i = 0; i < Layout.SLOTS; i++) {
            if (bubbles[i] == null) continue;
            float[] center = SwipeMath.center(i);
            float x = onRight ? edge - dp(center[0]) : edge + dp(center[0]);
            float y = originY - at[1] + dp(center[1]);
            bubbles[i].setX(x - dp(BOX) / 2f);
            bubbles[i].setY(y - dp(BUBBLE) / 2f);
        }
    }

    private View bubble(int i, Layout.Choice choice, Map<String, Drawable> iconCache) {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setClipChildren(false);
        FrameLayout circle = new FrameLayout(context);
        circles[i] = circle;
        ImageView icon = new ImageView(context);
        icons[i] = icon;
        String name = label(choice);
        Drawable picture = picture(choice, iconCache);
        tinted[i] = picture == null;
        if (picture != null) {
            icon.setImageDrawable(picture);
            circle.addView(icon, new FrameLayout.LayoutParams(dp(BUBBLE - 14), dp(BUBBLE - 14), Gravity.CENTER));
        } else {
            icon.setImageResource(symbol(choice));
            circle.addView(icon, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
        }
        box.addView(circle, new LinearLayout.LayoutParams(dp(BUBBLE), dp(BUBBLE)));
        TextView text = Style.text(context, name, 12, Style.INK, true);
        text.setSingleLine(true);
        text.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.setGravity(Gravity.CENTER);
        text.setPadding(dp(8), dp(2), dp(8), dp(3));
        text.setBackground(Style.shape(0xd9000000, dp(10)));
        text.setShadowLayer(dp(2), 0, 0, Color.BLACK);
        LinearLayout.LayoutParams textAt = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        textAt.topMargin = dp(6);
        box.addView(text, textAt);
        box.setContentDescription(name);
        light(i, false);
        return box;
    }

    private void light(int i, boolean on) {
        int accent = Style.accent(layout);
        GradientDrawable fill = Style.oval(on ? accent : 0xf21c1c1e);
        fill.setStroke(Math.max(1, dp(1)), on ? Style.mix(accent, Color.WHITE, 0.4f, 0xff) : 0x40ffffff);
        circles[i].setBackground(fill);
        if (tinted[i]) icons[i].setColorFilter(on ? Style.BLACK : Style.INK);
        float scale = on ? 1.18f : 1f;
        if (bubbles[i] != null) bubbles[i].animate().scaleX(scale).scaleY(scale).setStartDelay(0).setDuration(90).start();
    }

    /** What a choice is called on its bubble and in settings. */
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
        if (widgets > page.items.size() / 2 || (page.items.isEmpty() && name.contains("widget"))) return R.drawable.ic_widget;
        if (contacts > page.items.size() / 2 || (page.items.isEmpty() && (name.contains("contact") || name.contains("people")))) {
            return R.drawable.ic_person;
        }
        return R.drawable.ic_apps;
    }

    private String label(Layout.Choice choice) { return label(context, layout, choice); }

    private int symbol(Layout.Choice choice) { return symbol(layout, choice); }

    /** An app's own icon, or a quick tool's; null for the ones drawn as a tinted symbol. */
    private Drawable picture(Layout.Choice choice, Map<String, Drawable> iconCache) {
        if (Layout.Choice.APP.equals(choice.type)) {
            ActivityInfo info = AppCatalog.resolve(context.getPackageManager(), choice.component);
            return info == null ? null : PanelView.appIcon(context, info, iconCache);
        }
        if (Layout.Choice.TOOL.equals(choice.type)) {
            Tools.Tool tool = Tools.find(choice.tool);
            return tool == null ? null : Icons.symbol(context, tool.symbol, dp(BUBBLE - 14));
        }
        return null;
    }

    private float density() { return context.getResources().getDisplayMetrics().density; }

    private int dp(float value) { return Style.dp(context, value); }
}
