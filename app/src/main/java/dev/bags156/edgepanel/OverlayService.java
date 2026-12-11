package dev.bags156.edgepanel;

import android.Manifest;
import android.accessibilityservice.AccessibilityService;
import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.ActivityOptions;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.SizeF;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class OverlayService extends Service {
    static volatile boolean running;
    static final String STOP = "STOP";
    private static final String CHANNEL = "edge_panel", ALERTS = "edge_panel_alerts", TAG = "EdgePanel";
    private static final int RUNNING_NOTE = 1, STOPPED_NOTE = 2;

    private WindowManager windows;
    private PanelPreferences prefs;
    private Layout layout;
    private final Handler main = new Handler(Looper.getMainLooper());

    private final List<HandleView> handles = new ArrayList<>();
    private View probe;
    private boolean fullscreen, keyboard;

    private FrameLayout panel;
    private LinearLayout card;
    private boolean panelOnRight, closing, brightnessOpen;
    private int page, folder = -1;
    private BackCallbacks back;

    private boolean foreground, foregroundPending, stopping;
    private AppWidgetHost widgetHost;
    private final Map<String, Drawable> iconCache = new HashMap<>();
    private CameraManager cameras;
    private String torchCamera;
    private boolean torchOn;
    private CameraManager.TorchCallback torch;

    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener = (values, key) -> {
        if (PanelPreferences.LAYOUT.equals(key)) {
            layout = prefs.layout();
            iconCache.clear();
            rebuild();
        }
    };
    private final BroadcastReceiver systemReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) closePanel(false);
            else closePanel(true); // Home or Recent apps was pressed
        }
    };
    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { iconCache.clear(); }
    };

    @SuppressWarnings("deprecation")
    @Override public void onCreate() {
        super.onCreate();
        windows = getSystemService(WindowManager.class);
        prefs = new PanelPreferences(this);
        layout = prefs.layout();
        prefs.values.registerOnSharedPreferenceChangeListener(preferenceListener);
        IntentFilter system = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        system.addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS);
        register(systemReceiver, system);
        IntentFilter packages = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        packages.addAction(Intent.ACTION_PACKAGE_REMOVED);
        packages.addAction(Intent.ACTION_PACKAGE_CHANGED);
        packages.addAction(Intent.ACTION_PACKAGE_REPLACED);
        packages.addDataScheme("package");
        register(packageReceiver, packages);
        try {
            widgetHost = new AppWidgetHost(getApplicationContext(), PanelPreferences.WIDGET_HOST);
            widgetHost.startListening();
        } catch (RuntimeException error) {
            widgetHost = null;
            Log.w(TAG, "Widgets unavailable", error);
        }
        watchTorch();
    }

    private void register(BroadcastReceiver receiver, IntentFilter filter) {
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED);
        else registerReceiver(receiver, filter);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) prefs.setEnabled(false);
        // A sticky restart must not turn a deliberately stopped panel back on.
        if (!prefs.enabled() || !Settings.canDrawOverlays(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        running = true;
        layout = prefs.layout();
        rebuild();
        goForeground();
        return START_STICKY;
    }

    // ---- Foreground service -------------------------------------------------------------------

    private void goForeground() {
        foregroundPending = true;
        boolean shown = handles.isEmpty();
        for (HandleView handle : handles) if (handle.getWindowVisibility() == View.VISIBLE) shown = true;
        if (foreground || stopping || shown) {
            startForegroundNow();
            return;
        }
        // Android 15+ lets an app with "Display over other apps" start a foreground service from the
        // background only while one of its overlays is on screen. After Android restarts the panel,
        // wait until the handle is actually showing.
        for (HandleView handle : handles) handle.onShown = () -> main.post(this::startForegroundNow);
        main.postDelayed(this::startForegroundNow, 2000);
    }

    private void startForegroundNow() {
        if (!foregroundPending) return;
        foregroundPending = false;
        for (HandleView handle : handles) handle.onShown = null;
        try {
            Notification notification = runningNotification();
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(RUNNING_NOTE, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(RUNNING_NOTE, notification);
            }
            foreground = true;
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.cancel(STOPPED_NOTE);
        } catch (RuntimeException error) {
            // Android can refuse when it restarts the panel in the background. Say so instead of crashing.
            Log.w(TAG, "Foreground start refused", error);
            prefs.recordError("Android didn't let the panel restart in the background ("
                    + error.getClass().getSimpleName() + "). Tap Start.");
            notifyStopped(this);
            stopping = true;
            main.post(this::stopSelf);
        }
    }

    private Notification runningNotification() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "Edge Panel service",
                NotificationManager.IMPORTANCE_LOW));
        PendingIntent settings = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, OverlayService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_panel)
                .setContentTitle("Edge Panel is running")
                .setContentText("Swipe the edge handle to open your panel")
                .setContentIntent(settings).setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Stop", stop).build()).build();
    }

    /** Tells the person the panel stopped and gives them a one-tap way back. */
    static void notifyStopped(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null || !manager.areNotificationsEnabled()) return;
        manager.createNotificationChannel(new NotificationChannel(ALERTS, "Panel stopped",
                NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent open = PendingIntent.getActivity(context, 2,
                new Intent(context, MainActivity.class).setAction(MainActivity.RESTART)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        manager.notify(STOPPED_NOTE, new Notification.Builder(context, ALERTS)
                .setSmallIcon(R.drawable.ic_panel)
                .setContentTitle("Edge Panel stopped")
                .setContentText("Tap to turn the edge handle back on.")
                .setContentIntent(open).setAutoCancel(true).build());
    }

    // ---- Edge handles -------------------------------------------------------------------------

    private void rebuild() {
        closePanel(false);
        removeHandles();
        showHandles();
    }

    private void showHandles() {
        if (!Settings.canDrawOverlays(this)) return;
        if (!Layout.LEFT.equals(layout.edge)) addHandle(true);
        if (!Layout.RIGHT.equals(layout.edge)) addHandle(false);
        if (layout.hideInFullscreen || layout.hideWithKeyboard) addProbe();
        updateHandles();
    }

    @SuppressLint({"ClickableViewAccessibility", "RtlHardcoded"})
    private void addHandle(boolean onRight) {
        HandleView grip = new HandleView(this);
        grip.setContentDescription("Open Edge Panel");
        int color = Color.parseColor(layout.handleColor);
        int alpha = Math.round(layout.handleOpacity * 2.55f);
        grip.setBackground(rounded(Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color)),
                Math.min(dp(8), dp(layout.handleWidth) / 2)));
        if (Build.VERSION.SDK_INT >= 29) {
            // Ask Android's back gesture to leave the handle's strip alone (Android allows up to 200 dp per edge).
            grip.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) ->
                    view.setSystemGestureExclusionRects(Collections.singletonList(
                            new Rect(0, 0, view.getWidth(), view.getHeight()))));
        }
        grip.setOnClickListener(v -> openPanel(grip, onRight));
        grip.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private boolean opened;
            @Override public boolean onTouch(View view, MotionEvent event) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    downX = event.getRawX(); downY = event.getRawY(); opened = false;
                } else if (action == MotionEvent.ACTION_MOVE && !opened) {
                    float inward = (event.getRawX() - downX) * (onRight ? -1 : 1);
                    if (inward > dp(24) && inward > Math.abs(event.getRawY() - downY)) {
                        opened = true;
                        openPanel(grip, onRight);
                    }
                } else if (action == MotionEvent.ACTION_UP) {
                    int slop = ViewConfiguration.get(OverlayService.this).getScaledTouchSlop();
                    if (!opened && Math.hypot(event.getRawX() - downX, event.getRawY() - downY) <= slop) view.performClick();
                }
                return true;
            }
        });
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(dp(layout.handleWidth), dp(layout.handleHeight),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        params.gravity = (onRight ? Gravity.RIGHT : Gravity.LEFT) | Gravity.TOP;
        int screenHeight = screen().y;
        int y = Math.round(screenHeight * layout.handlePosition / 100f) - params.height / 2;
        params.y = Math.max(0, Math.min(y, screenHeight - params.height));
        if (Build.VERSION.SDK_INT >= 28) {
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        try {
            windows.addView(grip, params);
            handles.add(grip);
        } catch (RuntimeException error) {
            fail(error);
        }
    }

    /**
     * An invisible, untouchable 1-pixel window that only listens for whether the status bar or keyboard
     * is showing, so the handles can step aside in full-screen apps or while typing.
     */
    @SuppressWarnings("deprecation")
    @SuppressLint("RtlHardcoded")
    private void addProbe() {
        View view = new View(this);
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(1, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSPARENT);
        // A fully transparent window never blocks touches meant for the app underneath (Android 12+).
        params.alpha = 0f;
        params.gravity = Gravity.LEFT | Gravity.TOP;
        if (Build.VERSION.SDK_INT >= 30) {
            view.setOnApplyWindowInsetsListener((v, insets) -> {
                fullscreen = !insets.isVisible(WindowInsets.Type.statusBars());
                keyboard = insets.isVisible(WindowInsets.Type.ime());
                updateHandles();
                return insets;
            });
        } else {
            view.setOnSystemUiVisibilityChangeListener(visibility -> {
                fullscreen = (visibility & View.SYSTEM_UI_FLAG_FULLSCREEN) != 0;
                updateHandles();
            });
        }
        try {
            windows.addView(view, params);
            probe = view;
        } catch (RuntimeException error) {
            Log.w(TAG, "Full-screen detection unavailable", error);
        }
    }

    private void updateHandles() {
        boolean hidden = panel != null || (layout.hideInFullscreen && fullscreen) || (layout.hideWithKeyboard && keyboard);
        for (HandleView handle : handles) handle.setVisibility(hidden ? View.GONE : View.VISIBLE);
    }

    private void removeHandles() {
        for (HandleView handle : handles) remove(handle);
        handles.clear();
        if (probe != null) remove(probe);
        probe = null;
        fullscreen = false;
        keyboard = false;
    }

    // ---- Panel window -------------------------------------------------------------------------

    @SuppressLint("RtlHardcoded")
    private void openPanel(View from, boolean onRight) {
        if (panel != null || getSystemService(KeyguardManager.class).isKeyguardLocked()) return;
        if (layout.haptics) from.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        panelOnRight = onRight;
        folder = -1;
        brightnessOpen = false;
        if (page >= layout.pages.size()) page = 0;

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.argb(90, 0, 0, 0));
        // The panel covers the screen, so a tap outside the card only closes it; it never reaches the app underneath.
        root.setOnClickListener(v -> closePanel(true));
        root.setOnApplyWindowInsetsListener(this::padForSystemBars);
        card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(12), dp(12), dp(12));
        card.setBackground(rounded(Color.rgb(25, 28, 32), dp(28)));
        card.setClickable(true);
        int width = cardWidth(screen().x);
        FrameLayout.LayoutParams placement = new FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT,
                (onRight ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
        placement.leftMargin = dp(6);
        placement.rightMargin = dp(6);
        root.addView(card, placement);
        renderCard();

        root.setFocusableInTouchMode(true);
        root.setOnKeyListener((view, code, event) -> {
            if (code == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
                goBack();
                return true;
            }
            return false;
        });
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {
                view.requestFocus();
                // Android 16+ doesn't send the Back key to apps that target API 36; it calls this instead.
                if (Build.VERSION.SDK_INT >= 33 && panel == view) {
                    back = BackCallbacks.register(view.findOnBackInvokedDispatcher(), OverlayService.this::goBack);
                }
            }
            @Override public void onViewDetachedFromWindow(View view) { }
        });

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        if (Build.VERSION.SDK_INT >= 28) {
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        panel = root;
        try {
            windows.addView(root, params);
        } catch (RuntimeException error) {
            panel = null;
            card = null;
            fail(error);
            return;
        }
        updateHandles();
        // Slide in from the edge. Android's animation scale setting (including "Remove animations") applies.
        card.setTranslationX((width + dp(12)) * (onRight ? 1f : -1f));
        root.setAlpha(0f);
        root.animate().alpha(1f).setDuration(160).start();
        card.animate().translationX(0f).setDuration(200).setInterpolator(new DecelerateInterpolator()).start();
    }

    @SuppressWarnings("deprecation")
    private WindowInsets padForSystemBars(View view, WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= 30) {
            android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
        } else {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
        }
        return insets;
    }

    private void goBack() {
        if (panel == null) return;
        if (folder >= 0) {
            folder = -1;
            renderCard();
        } else {
            closePanel(true);
        }
    }

    private void closePanel(boolean animate) {
        if (panel == null) return;
        FrameLayout root = panel;
        if (!animate || card == null) {
            removePanel(root);
            return;
        }
        if (closing) return;
        closing = true;
        card.animate().translationX((card.getWidth() + dp(12)) * (panelOnRight ? 1f : -1f))
                .setDuration(150).setInterpolator(new AccelerateInterpolator()).start();
        root.animate().alpha(0f).setDuration(150).withEndAction(() -> removePanel(root)).start();
    }

    private void removePanel(FrameLayout root) {
        if (panel != root) return;
        root.animate().cancel();
        if (back != null && Build.VERSION.SDK_INT >= 33) back.unregister();
        back = null;
        panel = null;
        card = null;
        closing = false;
        folder = -1;
        brightnessOpen = false;
        remove(root);
        updateHandles();
    }

    private int cellWidth(int screenWidth) {
        int cell = dp(layout.iconSize + (layout.labels ? 44 : 24));
        int widest = Math.round(screenWidth * 0.92f) - dp(36);
        return Math.max(dp(40), Math.min(cell, widest / layout.columns));
    }

    private int cardWidth(int screenWidth) { return cellWidth(screenWidth) * layout.columns + dp(24); }

    private void renderCard() {
        if (card == null) return;
        card.removeAllViews();
        Point size = screen();
        int cell = cellWidth(size.x);
        if (page >= layout.pages.size()) page = 0;
        Layout.Page current = layout.pages.get(page);
        List<Layout.Item> items;
        boolean inFolder = folder >= 0 && folder < current.items.size()
                && Layout.Item.FOLDER.equals(current.items.get(folder).type);
        if (inFolder) {
            Layout.Item opened = current.items.get(folder);
            card.addView(header("‹  " + opened.label, v -> { folder = -1; renderCard(); }));
            items = opened.items;
        } else {
            folder = -1;
            if (layout.pages.size() > 1) card.addView(tabs());
            items = current.items;
        }
        if (brightnessOpen) card.addView(brightnessSlider());

        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(layout.columns);
        int shown = 0;
        for (int i = 0; i < items.size(); i++) {
            Layout.Item item = items.get(i);
            boolean isWidget = Layout.Item.WIDGET.equals(item.type);
            View view = isWidget ? widget(item, cell * layout.columns) : cell(item, i);
            if (view == null) continue; // an uninstalled app shouldn't stop the others from showing
            GridLayout.LayoutParams params = isWidget
                    ? new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(0, layout.columns))
                    : new GridLayout.LayoutParams();
            params.width = isWidget ? cell * layout.columns : cell;
            params.height = isWidget ? dp(item.height) : ViewGroup.LayoutParams.WRAP_CONTENT;
            grid.addView(view, params);
            shown++;
        }
        if (shown == 0) {
            TextView empty = new TextView(this);
            empty.setText(inFolder ? "This folder is empty" : "Add apps and tools in Edge Panel settings");
            empty.setTextColor(Color.WHITE);
            empty.setPadding(dp(12), dp(24), dp(12), dp(24));
            card.addView(empty);
        } else {
            float share = size.y > size.x ? 0.62f : 0.48f;
            ScrollView scroll = new MaxHeightScrollView(this, Math.round(size.y * share));
            scroll.addView(grid);
            card.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        LinearLayout footer = new LinearLayout(this);
        Button settings = new Button(this);
        settings.setText("Settings");
        settings.setAllCaps(false);
        settings.setOnClickListener(v -> open(new Intent(this, MainActivity.class), null, "Edge Panel settings"));
        Button close = new Button(this);
        close.setText("Close");
        close.setAllCaps(false);
        close.setOnClickListener(v -> closePanel(true));
        footer.addView(settings, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        footer.addView(close, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        card.addView(footer);
    }

    private View tabs() {
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, 0, 0, dp(6));
        for (int i = 0; i < layout.pages.size(); i++) {
            TextView tab = new TextView(this);
            boolean selected = i == page;
            tab.setText(layout.pages.get(i).name);
            tab.setTextColor(selected ? Color.WHITE : Color.rgb(148, 163, 184));
            tab.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
            tab.setPadding(dp(12), dp(6), dp(12), dp(6));
            if (selected) tab.setBackground(rounded(Color.rgb(51, 60, 74), dp(14)));
            final int index = i;
            tab.setOnClickListener(v -> { page = index; folder = -1; renderCard(); });
            row.addView(tab);
        }
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(row);
        return scroll;
    }

    private View header(String text, View.OnClickListener action) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(Color.WHITE);
        view.setTextSize(16);
        view.setTypeface(null, Typeface.BOLD);
        view.setPadding(dp(6), dp(4), dp(6), dp(10));
        view.setOnClickListener(action);
        return view;
    }

    private static final class Visual {
        final String label;
        final Drawable icon;
        Visual(String label, Drawable icon) { this.label = label; this.icon = icon; }
    }

    private View cell(Layout.Item item, int index) {
        Visual visual = visual(item);
        if (visual == null) return null;
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER);
        cell.setPadding(dp(3), dp(8), dp(3), dp(8));
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(visual.icon);
        cell.addView(icon, new LinearLayout.LayoutParams(dp(layout.iconSize), dp(layout.iconSize)));
        if (layout.labels) {
            TextView name = new TextView(this);
            name.setText(visual.label);
            name.setTextColor(Color.WHITE);
            name.setTextSize(13);
            name.setMaxLines(1);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            name.setGravity(Gravity.CENTER);
            name.setPadding(0, dp(6), 0, 0);
            cell.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        cell.setContentDescription(visual.label);
        cell.setFocusable(true);
        cell.setBackgroundResource(android.R.drawable.list_selector_background);
        cell.setOnClickListener(v -> activate(item, index, false));
        if (Layout.Item.APP.equals(item.type)) {
            // Long-press opens an app the other way: in a pop-up window, or full screen if it's set to pop up.
            cell.setOnLongClickListener(v -> { activate(item, index, true); return true; });
        }
        return cell;
    }

    private Visual visual(Layout.Item item) {
        int size = dp(layout.iconSize);
        PackageManager packages = getPackageManager();
        switch (item.type) {
            case Layout.Item.APP: {
                ActivityInfo info = AppCatalog.resolve(packages, item.component);
                return info == null ? null : new Visual(info.loadLabel(packages).toString(), appIcon(info));
            }
            case Layout.Item.PAIR: {
                ActivityInfo first = AppCatalog.resolve(packages, item.component);
                ActivityInfo second = AppCatalog.resolve(packages, item.second);
                if (first == null || second == null) return null;
                return new Visual(first.loadLabel(packages) + " + " + second.loadLabel(packages),
                        Icons.pair(this, appIcon(first), appIcon(second), size));
            }
            case Layout.Item.CONTACT:
            case Layout.Item.WEB:
                return new Visual(item.label, Icons.letters(this, item.label, size));
            case Layout.Item.SHORTCUT: {
                Drawable icon = Icons.decode(getResources(), item.icon);
                return new Visual(item.label, icon != null ? icon : Icons.letters(this, item.label, size));
            }
            case Layout.Item.TOOL: {
                Tools.Tool tool = Tools.find(item.tool);
                return tool == null ? null : new Visual(toolLabel(tool), Icons.symbol(this, tool.symbol, size));
            }
            case Layout.Item.FOLDER: {
                List<Drawable> icons = new ArrayList<>();
                for (Layout.Item child : item.items) {
                    if (icons.size() == 4) break;
                    Visual shown = visual(child);
                    if (shown != null) icons.add(shown.icon);
                }
                return new Visual(item.label, Icons.folder(this, icons, size));
            }
            default:
                return null;
        }
    }

    private Drawable appIcon(ActivityInfo info) {
        String key = info.packageName + "/" + info.name;
        Drawable icon = iconCache.get(key);
        if (icon == null) {
            icon = info.loadIcon(getPackageManager());
            iconCache.put(key, icon);
        }
        Drawable.ConstantState state = icon.getConstantState();
        return state != null ? state.newDrawable(getResources()) : icon;
    }

    private String toolLabel(Tools.Tool tool) {
        ContentResolver resolver = getContentResolver();
        switch (tool.id) {
            case "flashlight":
                return torchOn ? "Flashlight on" : tool.label;
            case "sound_mode": {
                AudioManager audio = getSystemService(AudioManager.class);
                int mode = audio == null ? AudioManager.RINGER_MODE_NORMAL : audio.getRingerMode();
                return mode == AudioManager.RINGER_MODE_NORMAL ? "Ringer on"
                        : mode == AudioManager.RINGER_MODE_VIBRATE ? "Vibrate" : "Silent";
            }
            case "rotation":
                return Settings.System.getInt(resolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
                        ? "Auto-rotate on" : "Rotation locked";
            case "auto_brightness":
                return Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0)
                        == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC ? "Auto brightness on" : "Auto brightness off";
            default:
                return tool.label;
        }
    }

    // ---- Widgets ------------------------------------------------------------------------------

    @SuppressWarnings("deprecation")
    private View widget(Layout.Item item, int width) {
        AppWidgetProviderInfo info = widgetHost == null ? null
                : AppWidgetManager.getInstance(this).getAppWidgetInfo(item.widgetId);
        if (info == null) {
            TextView missing = new TextView(this);
            missing.setText(item.label + " widget is unavailable. Remove it in Edge Panel settings.");
            missing.setTextColor(Color.WHITE);
            missing.setGravity(Gravity.CENTER);
            missing.setPadding(dp(12), dp(12), dp(12), dp(12));
            return missing;
        }
        try {
            Context themed = new ContextThemeWrapper(this, android.R.style.Theme_DeviceDefault);
            AppWidgetHostView view = widgetHost.createView(themed, item.widgetId, info);
            int widthDp = Math.round(width / getResources().getDisplayMetrics().density);
            if (Build.VERSION.SDK_INT >= 31) {
                view.updateAppWidgetSize(new Bundle(), Collections.singletonList(new SizeF(widthDp, item.height)));
                routeWidgetClicks(view);
            } else {
                view.updateAppWidgetSize(null, widthDp, item.height, widthDp, item.height);
            }
            return view;
        } catch (RuntimeException error) {
            Log.w(TAG, "Widget failed", error);
            return null;
        }
    }

    /** Opens what a widget's buttons point to, and closes the panel when that's another screen. */
    @TargetApi(31)
    @SuppressWarnings("deprecation")
    private void routeWidgetClicks(AppWidgetHostView view) {
        view.setInteractionHandler((clicked, pending, response) -> {
            android.util.Pair<Intent, ActivityOptions> launch = response.getLaunchOptions(clicked);
            ActivityOptions options = launch.second != null ? launch.second : ActivityOptions.makeBasic();
            if (Build.VERSION.SDK_INT >= 34) {
                options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
            }
            try {
                pending.send(this, 0, launch.first, null, null, null, options.toBundle());
            } catch (PendingIntent.CanceledException error) {
                return false;
            }
            if (pending.isActivity()) closePanel(false);
            return true;
        });
    }

    // ---- Opening things -----------------------------------------------------------------------

    private void activate(Layout.Item item, int index, boolean alternate) {
        switch (item.type) {
            case Layout.Item.APP: openApp(item.component, item.popup != alternate); break;
            case Layout.Item.PAIR: openPair(item); break;
            case Layout.Item.CONTACT: openContact(item); break;
            case Layout.Item.WEB: open(new Intent(Intent.ACTION_VIEW, Uri.parse(item.url)), null, item.label); break;
            case Layout.Item.SHORTCUT: openShortcut(item); break;
            case Layout.Item.TOOL: runTool(item.tool); break;
            case Layout.Item.FOLDER: folder = index; renderCard(); break;
            default: break;
        }
    }

    private Intent launcherIntent(ActivityInfo info) {
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(new ComponentName(info.packageName, info.name));
    }

    private void openApp(String saved, boolean popup) {
        ActivityInfo info = AppCatalog.resolve(getPackageManager(), saved);
        if (info == null) {
            prefs.recordError("Could not open " + saved + ": not installed or disabled");
            toast("App unavailable. Check it in Edge Panel settings.");
            return;
        }
        Intent intent = launcherIntent(info);
        if (!popup) intent.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        open(intent, popup ? popupOptions() : null, info.loadLabel(getPackageManager()).toString());
    }

    /** Experimental: asks for a floating window. Phones without free-form windows open the app normally. */
    private Bundle popupOptions() {
        Point size = screen();
        int width = Math.round(size.x * 0.86f), height = Math.round(size.y * 0.55f);
        int left = (size.x - width) / 2, top = Math.round(size.y * 0.18f);
        return ActivityOptions.makeBasic().setLaunchBounds(new Rect(left, top, left + width, top + height)).toBundle();
    }

    /** Experimental: opens the first app, then asks Android to place the second one beside it. */
    private void openPair(Layout.Item item) {
        PackageManager packages = getPackageManager();
        ActivityInfo first = AppCatalog.resolve(packages, item.component);
        ActivityInfo second = AppCatalog.resolve(packages, item.second);
        if (first == null || second == null) {
            toast("One of these apps isn't installed");
            return;
        }
        if (!open(launcherIntent(first), null, first.loadLabel(packages).toString())) return;
        main.postDelayed(() -> {
            Intent beside = launcherIntent(second).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
            try {
                startActivity(beside);
            } catch (RuntimeException error) {
                prefs.recordError("Could not open the second app of a pair: " + error.getMessage());
            }
        }, 450);
    }

    @SuppressLint("MissingPermission") // CALL_PHONE is checked right here; without it the dialer opens instead.
    private void openContact(Layout.Item item) {
        Intent intent;
        if (Layout.Item.MESSAGE.equals(item.action)) {
            intent = new Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", item.number, null));
        } else if (Layout.Item.CALL.equals(item.action)
                && checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
            intent = new Intent(Intent.ACTION_CALL, Uri.fromParts("tel", item.number, null));
        } else {
            intent = new Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", item.number, null));
        }
        open(intent, null, item.label);
    }

    private void openShortcut(Layout.Item item) {
        Intent intent;
        try {
            intent = Intent.parseUri(item.intent, Intent.URI_INTENT_SCHEME);
        } catch (URISyntaxException error) {
            toast("This shortcut is damaged. Add it again.");
            return;
        }
        // Shortcuts only open other apps' screens, and never pass along access to files or data.
        intent.setSelector(null);
        intent.removeFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        ComponentName target = intent.getComponent();
        if ((target != null && getPackageName().equals(target.getPackageName())) || getPackageName().equals(intent.getPackage())) {
            toast("This shortcut can't be opened");
            return;
        }
        open(intent, null, item.label);
    }

    private boolean open(Intent intent, Bundle options, String what) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            // Launch while the panel is still on screen, right after the person touched it.
            startActivity(intent, options);
            closePanel(false);
            return true;
        } catch (RuntimeException error) {
            prefs.recordError("Could not open " + what + ": " + error.getMessage());
            toast("Couldn't open " + what);
            return false;
        }
    }

    private void openSetting(String preferred, String fallback, String what) {
        if (preferred != null) {
            try {
                startActivity(new Intent(preferred).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                closePanel(false);
                return;
            } catch (RuntimeException ignored) {
                // Some phones leave out the small settings panels; open the full settings page instead.
            }
        }
        open(new Intent(fallback), null, what);
    }

    // ---- Quick tools --------------------------------------------------------------------------

    @SuppressLint("InlinedApi")
    private void runTool(String id) {
        boolean panels = Build.VERSION.SDK_INT >= 29;
        switch (id) {
            case "flashlight": toggleTorch(); break;
            case "volume": {
                AudioManager audio = getSystemService(AudioManager.class);
                if (audio != null) audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_SAME,
                        AudioManager.FLAG_SHOW_UI);
                closePanel(true);
                break;
            }
            case "sound_mode": cycleRinger(); break;
            case "wifi": openSetting(panels ? Settings.Panel.ACTION_WIFI : null, Settings.ACTION_WIFI_SETTINGS, "Wi-Fi settings"); break;
            case "internet": openSetting(panels ? Settings.Panel.ACTION_INTERNET_CONNECTIVITY : null,
                    Settings.ACTION_WIRELESS_SETTINGS, "Internet settings"); break;
            case "bluetooth": openSetting(null, Settings.ACTION_BLUETOOTH_SETTINGS, "Bluetooth settings"); break;
            case "nfc": openSetting(panels ? Settings.Panel.ACTION_NFC : null, Settings.ACTION_NFC_SETTINGS, "NFC settings"); break;
            case "settings": openSetting(null, Settings.ACTION_SETTINGS, "Settings"); break;
            case "brightness":
                if (canWriteSettings()) { brightnessOpen = !brightnessOpen; renderCard(); }
                break;
            case "auto_brightness":
                if (canWriteSettings()) {
                    toggleSystemSetting(Settings.System.SCREEN_BRIGHTNESS_MODE,
                            Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
                }
                break;
            case "rotation":
                if (canWriteSettings()) toggleSystemSetting(Settings.System.ACCELEROMETER_ROTATION, 1, 0);
                break;
            default: pressSystemButton(id); break;
        }
    }

    private void toggleTorch() {
        if (cameras == null || torchCamera == null) {
            toast("No flashlight available");
            return;
        }
        try {
            cameras.setTorchMode(torchCamera, !torchOn);
            torchOn = !torchOn;
        } catch (CameraAccessException | RuntimeException error) {
            toast("The flashlight is in use by another app");
            return;
        }
        renderCard();
    }

    private void watchTorch() {
        cameras = getSystemService(CameraManager.class);
        if (cameras == null) return;
        try {
            for (String id : cameras.getCameraIdList()) {
                if (Boolean.TRUE.equals(cameras.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE))) {
                    torchCamera = id;
                    break;
                }
            }
        } catch (CameraAccessException | RuntimeException error) {
            torchCamera = null;
        }
        if (torchCamera == null) return;
        torch = new CameraManager.TorchCallback() {
            @Override public void onTorchModeChanged(String cameraId, boolean enabled) {
                if (cameraId.equals(torchCamera)) torchOn = enabled;
            }
        };
        cameras.registerTorchCallback(torch, main);
    }

    private void cycleRinger() {
        AudioManager audio = getSystemService(AudioManager.class);
        if (audio == null) return;
        int next = audio.getRingerMode() == AudioManager.RINGER_MODE_NORMAL
                ? AudioManager.RINGER_MODE_VIBRATE : AudioManager.RINGER_MODE_NORMAL;
        try {
            audio.setRingerMode(next);
        } catch (SecurityException error) {
            toast("Turn off Do Not Disturb first");
            return;
        }
        renderCard();
    }

    private boolean canWriteSettings() {
        if (Settings.System.canWrite(this)) return true;
        toast("Allow Edge Panel to modify system settings to use this tool");
        open(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + getPackageName())),
                null, "the system settings permission");
        return false;
    }

    private void toggleSystemSetting(String key, int on, int off) {
        ContentResolver resolver = getContentResolver();
        int current = Settings.System.getInt(resolver, key, off);
        try {
            Settings.System.putInt(resolver, key, current == on ? off : on);
        } catch (RuntimeException error) {
            toast("Android didn't allow that change");
            return;
        }
        renderCard();
    }

    private View brightnessSlider() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(6), 0, dp(6), dp(8));
        TextView sun = new TextView(this);
        sun.setText("☀️");
        sun.setTextSize(18);
        SeekBar bar = new SeekBar(this);
        bar.setContentDescription("Screen brightness");
        bar.setMax(255);
        bar.setProgress(Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int value, boolean fromUser) {
                if (!fromUser || !Settings.System.canWrite(OverlayService.this)) return;
                ContentResolver resolver = getContentResolver();
                try {
                    Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
                            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
                    Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, Math.max(1, value));
                } catch (RuntimeException ignored) {
                    // Leave brightness as it is if the phone refuses.
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) { }
            @Override public void onStopTrackingTouch(SeekBar seekBar) { }
        });
        row.addView(sun);
        row.addView(bar, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return row;
    }

    @SuppressLint("InlinedApi")
    private void pressSystemButton(String id) {
        int action = switch (id) {
            case "home" -> AccessibilityService.GLOBAL_ACTION_HOME;
            case "back" -> AccessibilityService.GLOBAL_ACTION_BACK;
            case "recents" -> AccessibilityService.GLOBAL_ACTION_RECENTS;
            case "notifications" -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS;
            case "quick_settings" -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS;
            case "power" -> AccessibilityService.GLOBAL_ACTION_POWER_DIALOG;
            case "split_screen" -> AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN;
            case "screenshot" -> AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT;
            case "lock" -> AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN;
            default -> -1;
        };
        if (action < 0) return;
        if (("screenshot".equals(id) || "lock".equals(id)) && Build.VERSION.SDK_INT < 28) {
            toast("This tool needs Android 9 or newer");
            return;
        }
        if (!PanelAccessibility.connected()) {
            toast("Turn on Edge Panel in Accessibility settings to use this tool");
            open(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), null, "Accessibility settings");
            return;
        }
        closePanel(false);
        // Give the panel a moment to leave the screen so it isn't in the screenshot or in the way.
        main.postDelayed(() -> {
            if (!PanelAccessibility.perform(action)) toast("Android didn't run that action");
        }, "screenshot".equals(id) ? 450 : 80);
    }

    // ---- Lifecycle and helpers ----------------------------------------------------------------

    private void fail(RuntimeException error) {
        Log.e(TAG, "Overlay failed", error);
        prefs.recordError(error.getClass().getSimpleName() + ": " + error.getMessage());
        stopping = true;
        // Keep Android's foreground-start promise before stopping, so a failed start never crashes the app.
        if (foregroundPending) startForegroundNow();
        main.post(this::stopSelf);
    }

    private void remove(View view) {
        try { windows.removeView(view); }
        catch (RuntimeException ignored) {
            // Already removed.
        }
    }

    @SuppressWarnings("deprecation")
    private Point screen() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                Rect bounds = windows.getMaximumWindowMetrics().getBounds();
                return new Point(bounds.width(), bounds.height());
            } catch (RuntimeException ignored) {
                // Fall through to the display metrics below.
            }
            DisplayMetrics metrics = getResources().getDisplayMetrics();
            return new Point(metrics.widthPixels, metrics.heightPixels);
        }
        DisplayMetrics metrics = new DisplayMetrics();
        windows.getDefaultDisplay().getRealMetrics(metrics);
        return new Point(metrics.widthPixels, metrics.heightPixels);
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius);
        return drawable;
    }

    private void toast(String text) { Toast.makeText(this, text, Toast.LENGTH_SHORT).show(); }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        iconCache.clear();
        if (running) rebuild();
    }

    @Override public void onDestroy() {
        prefs.values.unregisterOnSharedPreferenceChangeListener(preferenceListener);
        try { unregisterReceiver(systemReceiver); } catch (RuntimeException ignored) { }
        try { unregisterReceiver(packageReceiver); } catch (RuntimeException ignored) { }
        main.removeCallbacksAndMessages(null);
        closePanel(false);
        removeHandles();
        if (widgetHost != null) {
            try { widgetHost.stopListening(); } catch (RuntimeException ignored) { }
        }
        if (cameras != null && torch != null) cameras.unregisterTorchCallback(torch);
        running = false;
        foreground = false;
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    /** The edge handle. Reports when its window is actually on screen. */
    static final class HandleView extends View {
        Runnable onShown;
        HandleView(Context context) { super(context); }
        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            if (visibility == VISIBLE && onShown != null) {
                Runnable shown = onShown;
                onShown = null;
                shown.run();
            }
        }
        @Override public boolean performClick() { return super.performClick(); }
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
}
