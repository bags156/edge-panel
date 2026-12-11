package dev.bags156.edgepanel;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.widget.TextView;

/**
 * One look for the panel and the settings, taken from Message Center's side panel: pure black,
 * a hairline edge, soft white text, pill-shaped chips and buttons, and one accent color you choose.
 */
final class Style {
    static final int BLACK = 0xff000000, DARK = 0xff111318;
    /** Settings cards and sheets, and the menu color, as in Message Center's black theme. */
    static final int CARD = 0xff1c1c1e, SHEET = 0xff1c1c1e;
    static final int INK = 0xfff2f2f4, TEXT = 0xffd2d2d7, MUTED = 0xff98989f;
    static final int EDGE = 0x33ffffff, RULE = 0x14ffffff, DANGER = 0xffff6b6b;

    /** Accent choices: Message Center's blue first, then others. */
    static final String[][] ACCENTS = {
            {"#A8C7FA", "Blue"}, {"#86EFAC", "Green"}, {"#5EEAD4", "Teal"}, {"#C4B5FD", "Lavender"},
            {"#F9A8D4", "Pink"}, {"#FCA5A5", "Coral"}, {"#FDBA74", "Orange"}, {"#FCD34D", "Yellow"}, {"#E5E7EB", "White"}};

    /** Colors for the small icon tiles in settings rows. */
    static final int BLUE = 0xff3b82f6, GREEN = 0xff22c55e, PURPLE = 0xff8b5cf6, PINK = 0xffec4899,
            ORANGE = 0xfff97316, TEAL = 0xff14b8a6, GRAY = 0xff6b7280, RED = 0xffef4444, AMBER = 0xfff59e0b;

    static int accent(Layout layout) {
        try { return Color.parseColor(layout.handleColor) | 0xff000000; }
        catch (IllegalArgumentException error) { return Color.parseColor(Layout.DEFAULT_COLOR); }
    }

    static int background(Layout layout) { return Layout.DARK.equals(layout.background) ? DARK : BLACK; }

    /** A color moved part way toward another (white to lighten, black to darken), with this opacity. */
    static int mix(int color, int toward, float share, int alpha) {
        int r = Math.round(Color.red(color) + (Color.red(toward) - Color.red(color)) * share);
        int g = Math.round(Color.green(color) + (Color.green(toward) - Color.green(color)) * share);
        int b = Math.round(Color.blue(color) + (Color.blue(toward) - Color.blue(color)) * share);
        return Color.argb(alpha, r, g, b);
    }

    static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable shape(int color, float radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(radius);
        return shape;
    }

    static GradientDrawable oval(int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.OVAL);
        shape.setColor(color);
        return shape;
    }

    /** A rounded shape that ripples when pressed. A transparent fill keeps only the ripple. */
    static Drawable pressable(int fill, float radius) {
        GradientDrawable mask = shape(0xffffffff, radius);
        return new RippleDrawable(ColorStateList.valueOf(0x22ffffff), fill == 0 ? null : shape(fill, radius), mask);
    }

    static TextView text(Context context, String value, float size, int color, boolean medium) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (medium) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }

    /** Marks a title as a heading for TalkBack (Android 9 and newer). */
    static void heading(android.view.View view) {
        if (android.os.Build.VERSION.SDK_INT >= 28) view.setAccessibilityHeading(true);
    }

    private Style() {}
}
