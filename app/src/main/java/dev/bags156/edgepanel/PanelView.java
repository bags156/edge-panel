package dev.bags156.edgepanel;

import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Builds the panel card in Message Center's side panel style. The overlay service shows it over
 * other apps; the settings screen shows the same card as a live preview.
 */
final class PanelView {
    /** What the card's taps do, and live details only the running panel knows. */
    interface Host {
        void activate(Layout.Item item, int index, boolean alternate);
        void edit();
        void showPage(int page);
        /** Opens a folder by its index on the page, or goes back to the page with -1. */
        void openFolder(int index);
        String toolLabel(Tools.Tool tool);
        /** A widget's live view, or null to show a placeholder. */
        View widget(Layout.Item item, int width);
        /** The brightness slider, or null where it can't work. */
        View brightness();
        /** Shows the apps you installed most recently, newest first, or goes back to the page. */
        void showRecent(boolean on);
        /** The apps installed most recently, ready to show, or null while they're being gathered. */
        List<RecentApps.App> recentApps();
    }

    /** Which page and folder are showing, whether it's every app A to Z, and whether the brightness slider is open. */
    static final class State {
        int page, folder = -1;
        boolean brightness;
        /** Whether the recently installed apps are showing (swipe up on a page; down or Back to leave). */
        boolean recent;
        /** Which side the next page slides in from: 1 the right, -1 the left, 0 no slide. */
        int slide;
        /** Which way the next view rises: 1 up from below, -1 down from above, 0 not at all. */
        int rise;
    }

    static int cellWidth(Context c, Layout layout, int screenWidth) {
        int cell = Style.dp(c, layout.iconSize + (layout.labels ? 24 : 14));
        int widest = Math.min(Style.dp(c, 440), screenWidth - Style.dp(c, 48)) - Style.dp(c, 12);
        return Math.max(Style.dp(c, 40), Math.min(cell, widest / layout.columns));
    }

    static int cardWidth(Context c, Layout layout, int screenWidth) {
        int grid = cellWidth(c, layout, screenWidth) * layout.columns + Style.dp(c, 12);
        return Math.max(grid, Math.min(Style.dp(c, 216), screenWidth - Style.dp(c, 48)));
    }

    /** Wider on a page with widgets: most are laid out for about 320 dp or more. */
    static int cardWidth(Context c, Layout layout, State state, int screenWidth) {
        int width = cardWidth(c, layout, screenWidth);
        if (state.recent || state.folder >= 0 || state.page >= layout.pages.size()) return width;
        for (Layout.Item item : layout.pages.get(state.page).items) {
            if (Layout.Item.WIDGET.equals(item.type)) {
                return Math.max(width, Math.min(Style.dp(c, 360), screenWidth - Style.dp(c, 28)));
            }
        }
        return width;
    }

    static LinearLayout build(Context c, Layout layout, State state, int screenWidth, int maxGridHeight,
                              Host host, Map<String, Drawable> icons) {
        int accent = Style.accent(layout);
        Card card = new Card(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(c, 6), dp(c, 6), dp(c, 6), dp(c, 10));
        GradientDrawable look = Style.shape(Style.background(layout), dp(c, 24));
        look.setStroke(Math.max(1, dp(c, 1)), Style.LINE);
        card.setBackground(look);
        card.setClipToOutline(true); // a page sliding in or out stays inside the rounded card
        card.setClickable(true); // taps between icons stay in the panel instead of closing it
        card.setFocusable(View.NOT_FOCUSABLE);
        card.setDefaultFocusHighlightEnabled(false);

        if (state.page >= layout.pages.size()) state.page = 0;
        Layout.Page page = layout.pages.get(state.page);
        Layout.Item folder = !state.recent && state.folder >= 0 && state.folder < page.items.size()
                && Layout.Item.FOLDER.equals(page.items.get(state.folder).type) ? page.items.get(state.folder) : null;
        if (folder == null) state.folder = -1;

        // Header: a back arrow in a folder, the title or the page tabs, then a small pencil. Tapping
        // outside the panel or Back closes it.
        LinearLayout top = new LinearLayout(c);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setMinimumHeight(dp(c, 44));
        top.setPadding(0, 0, 0, dp(c, 4));
        if (state.recent) {
            top.addView(control(c, R.drawable.ic_back, "Back to " + page.name, () -> { state.rise = -1; host.showRecent(false); }),
                    new LinearLayout.LayoutParams(dp(c, 44), dp(c, 44)));
            top.addView(title(c, "Recently installed"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        } else if (folder != null) {
            top.addView(control(c, R.drawable.ic_back, "Back to " + page.name, () -> host.openFolder(-1)),
                    new LinearLayout.LayoutParams(dp(c, 44), dp(c, 44)));
            top.addView(title(c, folder.label), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        } else if (layout.pages.size() > 1) {
            // The tabs get what's left of the header. If they don't fit they tighten up, and if
            // there are still too many, the ones past the edge fade out rather than being cut off.
            int room = cardWidth(c, layout, state, screenWidth) - dp(c, 12) - dp(c, CONTROL_WIDTH_DP);
            LinearLayout tabs = tabRow(c, layout, state, host, accent, false);
            if (widthOf(tabs) > room) tabs = tabRow(c, layout, state, host, accent, true);
            HorizontalScrollView scroll = new HorizontalScrollView(c);
            scroll.setHorizontalScrollBarEnabled(false);
            scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
            scroll.addView(tabs);
            if (widthOf(tabs) > room) {
                scroll.setHorizontalFadingEdgeEnabled(true);
                scroll.setFadingEdgeLength(dp(c, 28));
                View showing = tabs.getChildAt(state.page);
                // Keeps the page that's showing in view (scrollTo stops at either end).
                scroll.post(() -> scroll.scrollTo(showing.getLeft() + showing.getWidth() / 2 - scroll.getWidth() / 2, 0));
            }
            top.addView(scroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        } else {
            TextView title = title(c, page.name);
            title.setPadding(dp(c, 14), 0, 0, 0);
            top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        ImageView pencil = control(c, R.drawable.ic_edit, "Edit panel", host::edit);
        int inset = dp(c, (CONTROL_WIDTH_DP - 19) / 2f);
        pencil.setScaleType(ImageView.ScaleType.FIT_CENTER);
        pencil.setPadding(inset, 0, inset, 0); // a 19 dp pencil in a finger-sized target
        top.addView(pencil, new LinearLayout.LayoutParams(dp(c, CONTROL_WIDTH_DP), dp(c, 44)));
        card.addView(top);

        if (state.brightness) {
            View slider = host.brightness();
            if (slider != null) card.addView(slider);
        }

        List<Layout.Item> items = folder != null ? folder.items : page.items;
        // The recently installed apps come with their names and icons already loaded (in the
        // background), so showing them doesn't hold up the swipe.
        List<RecentApps.App> recent = state.recent ? host.recentApps() : null;
        if (state.recent) {
            items = new ArrayList<>();
            if (recent != null) for (RecentApps.App app : recent) items.add(Layout.Item.app(app.component));
        }
        int cell = cellWidth(c, layout, screenWidth);
        int wide = cardWidth(c, layout, state, screenWidth) - dp(c, 12);
        GridLayout grid = new GridLayout(c);
        grid.setColumnCount(layout.columns);
        int shown = 0;
        for (int i = 0; i < items.size(); i++) {
            Layout.Item item = items.get(i);
            boolean isWidget = Layout.Item.WIDGET.equals(item.type);
            View view = isWidget ? widget(c, layout, item, wide, host)
                    : recent != null ? cell(c, layout, item, i, host, new Visual(recent.get(i).label, copy(c, recent.get(i).icon)))
                    : cell(c, layout, item, i, host, icons);
            if (view == null) continue; // an uninstalled app shouldn't stop the others from showing
            GridLayout.LayoutParams params = isWidget
                    ? new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(0, layout.columns))
                    : new GridLayout.LayoutParams();
            params.width = isWidget ? wide : cell;
            params.height = isWidget ? dp(c, item.height) : ViewGroup.LayoutParams.WRAP_CONTENT;
            if (isWidget) params.setMargins(0, dp(c, 4), 0, dp(c, 4));
            grid.addView(view, params);
            shown++;
        }
        View body;
        if (shown == 0) {
            TextView empty = Style.text(c, state.recent ? (recent == null ? "Finding your newest apps…" : "No apps to show.") : folder != null ? "This folder is empty."
                    : "Nothing on " + page.name + " yet.\nTap the pencil to add apps, widgets or contacts.", 14, Style.MUTED, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(c, 18), dp(c, 22), dp(c, 18), dp(c, 22));
            card.addView(empty);
            body = empty;
        } else {
            ScrollView scroll = new MaxHeightScrollView(c, maxGridHeight);
            scroll.setVerticalScrollBarEnabled(false);
            FrameLayout center = new FrameLayout(c);
            center.addView(grid, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));
            scroll.addView(center);
            card.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            body = scroll;
        }

        // Swipe sideways across a page to turn to the next one or back; not in a folder, or with the
        // brightness slider open (that slider is swiped sideways itself).
        if (folder == null && !state.recent && !state.brightness && layout.pages.size() > 1) {
            final int at = state.page;
            Runnable previous = at > 0 ? () -> { state.slide = -1; host.showPage(at - 1); } : null;
            Runnable next = at < layout.pages.size() - 1 ? () -> { state.slide = 1; host.showPage(at + 1); } : null;
            card.pages(body, previous, next);
        }
        // Swipe up at the bottom of a page for the apps installed most recently; down at the top of
        // that list (or Back) to return. Only on pages of apps: not on pages with widgets, which
        // scroll and are swiped up and down themselves.
        if (state.recent) {
            card.lifts(body, null, () -> { state.rise = -1; host.showRecent(false); });
        } else if (folder == null && !state.brightness && Layout.isAppPage(page.items)) {
            card.lifts(body, () -> { state.rise = 1; host.showRecent(true); }, null);
        }
        if (state.slide != 0) {
            body.setTranslationX(state.slide * dp(c, 64));
            body.setAlpha(0f);
            body.animate().translationX(0).alpha(1f).setDuration(220).setInterpolator(new DecelerateInterpolator(1.6f)).start();
            state.slide = 0;
        }
        if (state.rise != 0) {
            body.setTranslationY(state.rise * dp(c, 72));
            body.setAlpha(0f);
            body.animate().translationY(0).alpha(1f).setDuration(240).setInterpolator(new DecelerateInterpolator(1.6f)).start();
            state.rise = 0;
        }
        return card;
    }

    /**
     * The handle: a slim rounded bar in a wider, invisible touch strip, a couple of pixels in
     * from the edge, in your accent color.
     */
    static View bar(Context c, Layout layout, boolean onRight) {
        View bar = new View(c);
        int accent = Style.accent(layout);
        int alpha = Math.round(layout.handleOpacity * 2.55f);
        bar.setBackground(Style.shape(Color.argb(alpha, Color.red(accent), Color.green(accent), Color.blue(accent)),
                dp(c, layout.handleWidth) / 2f));
        return bar;
    }

    static int touchWidth(Context c, Layout layout) { return Math.max(dp(c, 22), dp(c, layout.handleWidth) + dp(c, 14)); }

    static int touchHeight(Context c, Layout layout) { return dp(c, layout.handleHeight) + dp(c, 48); }

    static FrameLayout.LayoutParams barPlacement(Context c, Layout layout, boolean onRight) {
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(dp(c, layout.handleWidth), dp(c, layout.handleHeight),
                Gravity.CENTER_VERTICAL | (onRight ? Gravity.END : Gravity.START));
        at.setMarginStart(onRight ? 0 : dp(c, 2));
        at.setMarginEnd(onRight ? dp(c, 2) : 0);
        return at;
    }

    private static TextView title(Context c, String text) {
        TextView title = Style.text(c, text, 14, Style.INK, true);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        Style.heading(title);
        return title;
    }

    /** The header's pencil is this wide, in dp. */
    private static final int CONTROL_WIDTH_DP = 40;

    /** The page tabs in a row, or tighter ({@code compact}) when they wouldn't fit. */
    private static LinearLayout tabRow(Context c, Layout layout, State state, Host host, int accent, boolean compact) {
        LinearLayout tabs = new LinearLayout(c);
        tabs.setPadding(dp(c, compact ? 6 : 8), 0, dp(c, 2), 0);
        for (int i = 0; i < layout.pages.size(); i++) {
            final int index = i;
            TextView tab = tab(c, layout.pages.get(i).name, i == state.page, accent, compact);
            tab.setOnClickListener(v -> {
                state.slide = Integer.compare(index, state.page);
                host.showPage(index);
            });
            tabs.addView(tab, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(c, 40)));
        }
        return tabs;
    }

    private static int widthOf(View view) {
        view.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        return view.getMeasuredWidth();
    }

    /**
     * A page tab: the page's name, in white with a short accent line under it for the page that's
     * showing and in gray for the others, all the same weight so nothing shifts when it changes.
     */
    private static TextView tab(Context c, String name, boolean on, int accent, boolean compact) {
        TextView tab = Style.text(c, name, compact ? 12.5f : 14, on ? Style.INK : Style.MUTED, true);
        int side = dp(c, compact ? 6 : 8);
        tab.setGravity(Gravity.CENTER);
        tab.setPadding(side, 0, side, 0);
        tab.setSingleLine(true);
        if (on) tab.setBackground(new Underline(accent, side, dp(c, 2.5f), dp(c, 5)));
        tab.setForeground(Style.pressable(0, dp(c, 12)));
        tab.setSelected(on);
        tab.setContentDescription(name + (on ? ", showing" : ""));
        return tab;
    }

    /** A short rounded line along the bottom of a view, as wide as its text. */
    static final class Underline extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bar = new RectF();
        private final int inset, thickness, lift;

        Underline(int color, int inset, int thickness, int lift) {
            paint.setColor(color);
            this.inset = inset;
            this.thickness = thickness;
            this.lift = lift;
        }

        @Override public void draw(Canvas canvas) {
            android.graphics.Rect bounds = getBounds();
            bar.set(bounds.left + inset, bounds.bottom - lift - thickness, bounds.right - inset, bounds.bottom - lift);
            canvas.drawRoundRect(bar, thickness / 2f, thickness / 2f, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static ImageView control(Context c, int icon, String label, Runnable action) {
        ImageView view = new ImageView(c);
        view.setImageResource(icon);
        view.setColorFilter(Style.MUTED);
        view.setScaleType(ImageView.ScaleType.CENTER);
        view.setContentDescription(label);
        view.setBackground(Style.pressable(0, dp(c, 22)));
        view.setOnClickListener(v -> action.run());
        return view;
    }

    static final class Visual {
        final String label;
        final Drawable icon;
        Visual(String label, Drawable icon) { this.label = label; this.icon = icon; }
    }

    private static View cell(Context c, Layout layout, Layout.Item item, int index, Host host, Map<String, Drawable> icons) {
        Visual visual = visual(c, layout, item, host, icons);
        return visual == null ? null : cell(c, layout, item, index, host, visual);
    }

    private static View cell(Context c, Layout layout, Layout.Item item, int index, Host host, Visual visual) {
        LinearLayout cell = new LinearLayout(c);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(dp(c, 2), dp(c, 6), dp(c, 2), dp(c, 4));
        cell.setBackground(Style.pressable(0, dp(c, 16)));
        ImageView icon = new ImageView(c);
        icon.setImageDrawable(visual.icon);
        cell.addView(icon, new LinearLayout.LayoutParams(dp(c, layout.iconSize), dp(c, layout.iconSize)));
        if (layout.labels) {
            TextView name = Style.text(c, visual.label, 11, Style.TEXT, false);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            name.setGravity(Gravity.CENTER);
            name.setPadding(0, dp(c, 4), 0, 0);
            cell.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        cell.setContentDescription(visual.label);
        cell.setOnClickListener(v -> host.activate(item, index, false));
        if (Layout.Item.APP.equals(item.type)) {
            // Long-press opens an app the other way: in a pop-up window, or full screen if it's set to pop up.
            cell.setOnLongClickListener(v -> { host.activate(item, index, true); return true; });
        }
        return cell;
    }

    private static View widget(Context c, Layout layout, Layout.Item item, int width, Host host) {
        View live = host.widget(item, width);
        if (live != null) return live;
        TextView placeholder = Style.text(c, item.label, 14, Style.MUTED, true);
        placeholder.setGravity(Gravity.CENTER);
        placeholder.setBackground(Style.shape(0x14ffffff, dp(c, 16)));
        return placeholder;
    }

    static Visual visual(Context c, Layout layout, Layout.Item item, Host host, Map<String, Drawable> icons) {
        int size = dp(c, layout.iconSize);
        PackageManager packages = c.getPackageManager();
        switch (item.type) {
            case Layout.Item.APP: {
                ActivityInfo info = AppCatalog.resolve(packages, item.component);
                return info == null ? null : new Visual(info.loadLabel(packages).toString(), appIcon(c, info, icons));
            }
            case Layout.Item.PAIR: {
                ActivityInfo first = AppCatalog.resolve(packages, item.component);
                ActivityInfo second = AppCatalog.resolve(packages, item.second);
                if (first == null || second == null) return null;
                return new Visual(first.loadLabel(packages) + " + " + second.loadLabel(packages),
                        Icons.pair(c, appIcon(c, first, icons), appIcon(c, second, icons), size));
            }
            case Layout.Item.CONTACT: {
                Drawable photo = Icons.photo(c.getResources(), item.icon, size);
                return new Visual(item.label, photo != null ? photo : Icons.letters(c, item.label, size));
            }
            case Layout.Item.WEB:
                return new Visual(item.label, Icons.letters(c, item.label, size));
            case Layout.Item.SHORTCUT: {
                Drawable icon = Icons.decode(c.getResources(), item.icon);
                return new Visual(item.label, icon != null ? icon : Icons.letters(c, item.label, size));
            }
            case Layout.Item.TOOL: {
                Tools.Tool tool = Tools.find(item.tool);
                return tool == null ? null : new Visual(host.toolLabel(tool), Icons.symbol(c, tool.symbol, size));
            }
            case Layout.Item.FOLDER: {
                List<Drawable> inside = new ArrayList<>();
                for (Layout.Item child : item.items) {
                    if (inside.size() == 4) break;
                    Visual shown = visual(c, layout, child, host, icons);
                    if (shown != null) inside.add(shown.icon);
                }
                return new Visual(item.label, Icons.folder(c, inside, size));
            }
            default:
                return null;
        }
    }

    /** An app's icon, loaded once and shared through the cache (each view gets its own copy). */
    static Drawable appIcon(Context c, ActivityInfo info, Map<String, Drawable> icons) {
        String key = info.packageName + "/" + info.name;
        Drawable icon = icons.get(key);
        if (icon == null) {
            icon = info.loadIcon(c.getPackageManager());
            icons.put(key, icon);
        }
        return copy(c, icon);
    }

    /** Each view gets its own copy of a shared icon. */
    static Drawable copy(Context c, Drawable icon) {
        Drawable.ConstantState state = icon.getConstantState();
        return state != null ? state.newDrawable(c.getResources()) : icon;
    }

    /** A line symbol for a page, by what it's likely to hold: widgets, people or apps. */
    static int pageSymbol(Layout.Page page) {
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

    private static int dp(Context c, float value) { return Style.dp(c, value); }

    /**
     * The card. A sideways swipe across it drags the page along under your finger and, let go far
     * enough or flicked, turns to the next page (swiping left) or the one before (swiping right).
     * At the first or last page it gives a little and springs back.
     */
    static final class Card extends LinearLayout {
        private final int slop, turnAt, flingAt;
        private View body;
        private Runnable previous, next, up, down;
        private float downX, downY;
        private boolean inBody, swiping;
        /** -1 while a swipe up is being followed, 1 while a swipe down is, 0 otherwise. */
        private int lifting;
        private VelocityTracker velocity;

        Card(Context context) {
            super(context);
            ViewConfiguration config = ViewConfiguration.get(context);
            slop = config.getScaledTouchSlop();
            turnAt = Style.dp(context, 56);
            flingAt = config.getScaledMinimumFlingVelocity() * 4;
        }

        /** What follows the finger, and what a swipe each way does (null where there's no page that way). */
        void pages(View body, Runnable previous, Runnable next) {
            this.body = body;
            this.previous = previous;
            this.next = next;
        }

        /** What a swipe up (at the bottom of the page) or down (at the top) does; null for nothing. */
        void lifts(View body, Runnable up, Runnable down) {
            this.body = body;
            this.up = up;
            this.down = down;
        }

        private boolean turns() { return body != null && (previous != null || next != null || up != null || down != null); }

        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            // Taps, long presses and scrolling up and down still reach the icons and widgets.
            return turns() && watch(event);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            // A swipe that starts between icons lands here rather than on a child.
            if (turns() && (watch(event) || swiping || lifting != 0)) return true;
            return super.onTouchEvent(event);
        }

        /** Follows one touch; true once it has turned into a swipe the card handles. */
        private boolean watch(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getRawX();
                    downY = event.getRawY();
                    swiping = false;
                    lifting = 0;
                    // Sideways only from the page itself: the header's tabs scroll sideways on their own.
                    // Up and down work from the header too.
                    inBody = event.getY() >= body.getTop();
                    if (velocity != null) velocity.recycle();
                    velocity = VelocityTracker.obtain();
                    velocity.addMovement(event);
                    return false;
                case MotionEvent.ACTION_MOVE: {
                    if (velocity != null) velocity.addMovement(event);
                    float dx = event.getRawX() - downX, dy = event.getRawY() - downY;
                    if (!swiping && lifting == 0) {
                        if (inBody && (previous != null || next != null) && Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                            swiping = true;
                            downX += Math.signum(dx) * slop; // start following from here, without a jump
                        } else if (Math.abs(dy) > slop && Math.abs(dy) > Math.abs(dx) * 1.5f) {
                            // Up only once the page can't scroll further down; down only at its top.
                            if (dy < 0 && up != null && !body.canScrollVertically(1)) lifting = -1;
                            else if (dy > 0 && down != null && !body.canScrollVertically(-1)) lifting = 1;
                            if (lifting != 0) downY += Math.signum(dy) * slop;
                        }
                        if (swiping || lifting != 0) {
                            body.animate().cancel();
                            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                        }
                    }
                    if (swiping) follow(event.getRawX() - downX);
                    if (lifting != 0) followUp(event.getRawY() - downY);
                    return swiping || lifting != 0;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    boolean was = swiping, lifted = lifting != 0;
                    swiping = false;
                    float speedX = 0, speedY = 0;
                    if (velocity != null) {
                        velocity.addMovement(event);
                        velocity.computeCurrentVelocity(1000);
                        speedX = velocity.getXVelocity();
                        speedY = velocity.getYVelocity();
                        velocity.recycle();
                        velocity = null;
                    }
                    boolean letGo = event.getActionMasked() == MotionEvent.ACTION_UP;
                    if (was) settle(event.getRawX() - downX, speedX, letGo);
                    if (lifted) settleUp(event.getRawY() - downY, speedY, letGo);
                    lifting = 0;
                    return was || lifted;
                }
                default:
                    return swiping || lifting != 0;
            }
        }

        private void follow(float dx) {
            boolean open = dx < 0 ? next != null : previous != null;
            float shift = dx * (open ? 0.9f : 0.22f);
            body.setTranslationX(shift);
            body.setAlpha(1f - Math.min(0.5f, Math.abs(shift) / Math.max(1, getWidth())));
        }

        private void followUp(float dy) {
            // Only the way it was going: it gives, rather than following all the way.
            float shift = lifting < 0 ? Math.min(0, dy) * 0.4f : Math.max(0, dy) * 0.4f;
            body.setTranslationY(shift);
            body.setAlpha(1f - Math.min(0.4f, Math.abs(shift) / Math.max(1, getHeight())));
        }

        private void settle(float dx, float speed, boolean letGo) {
            Runnable turn = null;
            if (letGo && (Math.abs(dx) > turnAt || (Math.abs(speed) > flingAt && Math.signum(speed) == Math.signum(dx)))) {
                turn = dx < 0 ? next : previous;
            }
            if (turn != null) {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                post(turn); // the page is rebuilt, so not in the middle of handling this touch
            } else {
                body.animate().translationX(0).alpha(1f).setDuration(260).setInterpolator(new OvershootInterpolator(1.4f)).start();
            }
        }

        private void settleUp(float dy, float speed, boolean letGo) {
            boolean far = lifting < 0 ? dy < -turnAt : dy > turnAt;
            boolean flung = lifting < 0 ? speed < -flingAt : speed > flingAt;
            Runnable go = letGo && (far || flung) ? (lifting < 0 ? up : down) : null;
            if (go != null) {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                post(go);
            } else {
                body.animate().translationY(0).alpha(1f).setDuration(260).setInterpolator(new OvershootInterpolator(1.4f)).start();
            }
        }
    }

    /** A scroll view that grows with its content up to a limit, then scrolls. */
    static final class MaxHeightScrollView extends ScrollView {
        private final int maxHeight;
        MaxHeightScrollView(Context context, int maxHeight) { super(context); this.maxHeight = maxHeight; }
        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int mode = MeasureSpec.getMode(heightSpec);
            int limit = mode == MeasureSpec.UNSPECIFIED ? maxHeight : Math.min(MeasureSpec.getSize(heightSpec), maxHeight);
            super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST));
        }
    }

    private PanelView() {}
}
