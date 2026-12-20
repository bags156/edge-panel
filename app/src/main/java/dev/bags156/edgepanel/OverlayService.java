package dev.bags156.edgepanel;

import android.Manifest;
import android.accessibilityservice.AccessibilityService;
import android.annotation.SuppressLint;
import android.app.ActivityOptions;
import android.app.AlarmManager;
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
import android.content.IntentSender;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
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
import android.os.Parcel;
import android.os.SystemClock;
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
import android.widget.AdapterView;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RemoteViews;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The edge handle and the panel, over other apps. Styled like Message Center's side panel: a slim
 * bar on the edge (swipe in or tap; hold and drag to move it), and a floating black card that
 * slides out beside it over a light backdrop.
 */
public final class OverlayService extends Service implements PanelView.Host {
    static volatile boolean running;
    static final String STOP = "STOP";
    /** Opens the panel right away (from settings' "Show the panel"). */
    static final String OPEN = "dev.bags156.edgepanel.OPEN_PANEL";
    /** Hides the handle for a minute, or brings it back early (the Quick Settings tile and the notification). */
    static final String HIDE = "dev.bags156.edgepanel.HIDE_HANDLE", SHOW = "dev.bags156.edgepanel.SHOW_HANDLE";
    /** Sent by the restart alarm: starts the panel if it was closed, and does nothing if it's running. */
    static final String RESTART = "dev.bags156.edgepanel.RESTART";
    /** How often the restart alarm checks on the panel, in case it was closed without warning. */
    private static final long CHECK_EVERY = 30 * 60_000L;
    private static final long HIDE_FOR = 60_000;
    /**
     * Until when the handle is hidden (uptime). Chrome, Brave and some banking apps refuse a tap
     * while another app's window is on screen, even one the size of the handle, so it steps aside.
     */
    static volatile long hiddenUntil;

    static boolean hidden() { return SystemClock.uptimeMillis() < hiddenUntil; }

    private static volatile OverlayService instance;
    /** The app in front, as the accessibility service last heard (package), or null if unknown. */
    private String front;

    /** Called with the app that has come to the front, so the handle can step aside in chosen apps. */
    static void inFront(String app) {
        OverlayService service = instance;
        if (service != null) service.main.post(() -> {
            if (java.util.Objects.equals(service.front, app)) return;
            service.front = app;
            service.updateHandles();
        });
    }

    private final Runnable reshow = this::reshowHandles;

    private void reshowHandles() {
        hiddenUntil = 0;
        if (running && handles.isEmpty()) showHandles();
        refreshNotification();
    }
    private static final String CHANNEL = "edge_panel", ALERTS = "edge_panel_alerts", TAG = "EdgePanel";
    private static final int RUNNING_NOTE = 1, STOPPED_NOTE = 2;

    private WindowManager windows;
    private PanelPreferences prefs;
    private Layout layout;
    private final Handler main = new Handler(Looper.getMainLooper());

    private final List<HandleView> handles = new ArrayList<>();
    private View probe;
    private boolean fullscreen, keyboard;

    private View backdrop;
    private FrameLayout panel;
    private boolean panelOnRight;
    private int handleCenterY;
    private final PanelView.State state = new PanelView.State();
    private BackCallbacks back;

    private boolean foreground, foregroundPending, stopping;
    private Context themed;
    /** When Android last took a swipe on the handle as its Back gesture (and the panel opened anyway). */
    private long swipeTakenAt;
    private AppWidgetHost widgetHost;
    /** Whether widget updates are coming in: only while the panel is open, to save battery. */
    private boolean listening;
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
        @Override public void onReceive(Context context, Intent intent) { closePanel(); } // screen off, Home or Recent apps
    };
    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { iconCache.clear(); }
    };

    @SuppressWarnings("deprecation")
    @Override public void onCreate() {
        super.onCreate();
        instance = this;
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
            // Not listening yet: widgets get their updates only while the panel is open.
            widgetHost = new WidgetHost(getApplicationContext());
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
        String action = intent == null ? null : intent.getAction();
        if (STOP.equals(action)) prefs.setEnabled(false);
        // A sticky restart or the restart alarm must not turn a deliberately stopped panel back on.
        if (!prefs.enabled() || !Settings.canDrawOverlays(this)) {
            cancelRestart(this);
            if (RESTART.equals(action)) {
                // Started as a foreground service by the alarm: keep that promise before stopping.
                foregroundPending = true;
                startForegroundNow();
            }
            stopSelf();
            return START_NOT_STICKY;
        }
        scheduleRestart(this, CHECK_EVERY);
        if (RESTART.equals(action) && running && !handles.isEmpty()) {
            goForeground(); // already running: keep the foreground promise and carry on
            return START_STICKY;
        }
        running = true;
        if (HIDE.equals(action)) {
            hiddenUntil = SystemClock.uptimeMillis() + HIDE_FOR;
            main.removeCallbacks(reshow);
            main.postDelayed(reshow, HIDE_FOR);
        } else if ((SHOW.equals(action) || OPEN.equals(action)) && hiddenUntil != 0) {
            hiddenUntil = 0;
            main.removeCallbacks(reshow);
        }
        if (!OPEN.equals(action) || handles.isEmpty()) {
            layout = prefs.layout();
            rebuild();
        }
        goForeground();
        if (OPEN.equals(action)) main.postDelayed(() -> openPanel(null, !Layout.LEFT.equals(layout.edge)), 200);
        return START_STICKY;
    }

    // ---- Staying on ------------------------------------------------------------------------------

    /**
     * Closing Edge Panel's settings from recent apps can take the whole app with it on some phones
     * (OnePlus, for one). Ask to be started again in a moment; if nothing was closed, it's a no-op.
     */
    @Override public void onTaskRemoved(Intent rootIntent) {
        if (running && prefs.enabled()) scheduleRestart(this, 1500);
        super.onTaskRemoved(rootIntent);
    }

    /**
     * Has Android start the panel again after a delay (one alarm: a new time replaces the old). An
     * exact alarm may start a foreground service even when Edge Panel isn't on screen.
     */
    static void scheduleRestart(Context context, long delay) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        if (alarms == null) return;
        long at = SystemClock.elapsedRealtime() + delay;
        try {
            if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, restartIntent(context));
            } else {
                alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, restartIntent(context));
            }
        } catch (RuntimeException error) {
            Log.w(TAG, "Couldn't schedule a restart", error);
        }
    }

    static void cancelRestart(Context context) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        if (alarms != null) alarms.cancel(restartIntent(context));
    }

    private static PendingIntent restartIntent(Context context) {
        return PendingIntent.getForegroundService(context, 6, new Intent(context, OverlayService.class).setAction(RESTART),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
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
        boolean hidden = hidden();
        PendingIntent toggle = PendingIntent.getService(this, 4,
                new Intent(this, OverlayService.class).setAction(hidden ? SHOW : HIDE),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_side)
                .setContentTitle("Edge Panel is on")
                .setContentText(hidden ? "The handle is hidden for a minute" : "Swipe in from the handle to open your panel")
                .setContentIntent(settings).setOngoing(true)
                .addAction(new Notification.Action.Builder(null, hidden ? "Show now" : "Hide for a minute", toggle).build())
                .addAction(new Notification.Action.Builder(null, "Turn off", stop).build()).build();
    }

    private void refreshNotification() {
        if (!foreground) return;
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(RUNNING_NOTE, runningNotification());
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
                .setSmallIcon(R.drawable.ic_side)
                .setContentTitle("Edge Panel stopped")
                .setContentText("Tap to turn the edge handle back on.")
                .setContentIntent(open).setAutoCancel(true).build());
    }

    // ---- Edge handles -------------------------------------------------------------------------

    private void rebuild() {
        closePanel();
        removeHandles();
        showHandles();
        PanelAccessibility.refresh(layout);
    }

    private void showHandles() {
        if (!Settings.canDrawOverlays(this) || hidden()) return;
        if (!Layout.LEFT.equals(layout.edge)) addHandle(true);
        if (!Layout.RIGHT.equals(layout.edge)) addHandle(false);
        if (layout.hideInFullscreen || layout.hideWithKeyboard) addProbe();
        updateHandles();
    }

    @SuppressLint({"ClickableViewAccessibility", "RtlHardcoded"})
    private void addHandle(boolean onRight) {
        HandleView root = new HandleView(this);
        root.addView(PanelView.bar(this, layout, onRight), PanelView.barPlacement(this, layout, onRight));
        root.setContentDescription("Edge Panel. Swipe in or tap to open; hold and drag to move.");
        if (Build.VERSION.SDK_INT >= 29) {
            // Keep this short stretch of the edge for the panel, not Android's Back swipe (Android allows up to 200 dp per edge).
            root.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) ->
                    view.setSystemGestureExclusionRects(Collections.singletonList(new Rect(0, 0, view.getWidth(), view.getHeight()))));
        }
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(PanelView.touchWidth(this, layout),
                PanelView.touchHeight(this, layout), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        params.gravity = (onRight ? Gravity.RIGHT : Gravity.LEFT) | Gravity.TOP;
        int screenHeight = screen().y;
        params.y = clampHandle(Math.round(screenHeight * layout.handlePosition / 100f) - params.height / 2, params.height, screenHeight);
        if (Build.VERSION.SDK_INT >= 28) {
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        params.setTitle("Edge Panel handle");
        root.setOnClickListener(v -> openFirstPage(root, onRight));
        root.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY, inward, across;
            private int startY;
            private boolean opened, dragging, moved;
            private final Runnable hold = () -> {
                dragging = true;
                root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                root.animate().scaleX(1.25f).setDuration(120).start();
            };
            @Override public boolean onTouch(View view, MotionEvent event) {
                int slop = ViewConfiguration.get(OverlayService.this).getScaledTouchSlop();
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getRawX(); downY = event.getRawY(); startY = params.y;
                        opened = false; dragging = false; moved = false; inward = 0; across = 0;
                        main.postDelayed(hold, ViewConfiguration.getLongPressTimeout());
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (dragging) {
                            params.y = clampHandle(startY + Math.round(event.getRawY() - downY), params.height, screen().y);
                            try { windows.updateViewLayout(root, params); } catch (RuntimeException ignored) { }
                            return true;
                        }
                        if (Math.hypot(event.getRawX() - downX, event.getRawY() - downY) > slop) {
                            moved = true;
                            main.removeCallbacks(hold);
                        }
                        inward = (event.getRawX() - downX) * (onRight ? -1 : 1);
                        across = Math.abs(event.getRawY() - downY);
                        // Open early, before Android's Back swipe would take over a longer swipe. A swipe
                        // at an angle counts too, up to about 70 degrees.
                        if (!opened && Math.hypot(inward, across) > slop && inward > slop / 2f && inward >= across * 0.36f) {
                            opened = true;
                            openFirstPage(root, onRight);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        main.removeCallbacks(hold);
                        if (dragging) {
                            root.animate().scaleX(1f).setDuration(120).start();
                            // Remember where it was left, as a share of the screen height.
                            int center = params.y + params.height / 2;
                            layout.handlePosition = Math.max(5, Math.min(95, Math.round(center * 100f / screen().y)));
                            prefs.save(layout);
                        } else if (event.getActionMasked() == MotionEvent.ACTION_UP && !opened && !moved) {
                            view.performClick();
                        } else if (event.getActionMasked() == MotionEvent.ACTION_CANCEL && opened) {
                            // The panel opened, then Android took the rest of the swipe for its Back
                            // gesture: don't let that Back close the panel straight away.
                            swipeTakenAt = SystemClock.uptimeMillis();
                        } else if (event.getActionMasked() == MotionEvent.ACTION_CANCEL && !opened
                                && inward >= 0 && across <= Math.max(slop, inward)) {
                            // Android took this swipe for its own Back gesture: some phones (OnePlus among
                            // them) don't leave the handle's stretch of edge alone. Open anyway, and
                            // don't let the Back that the swipe ends in close the panel straight away.
                            swipeTakenAt = SystemClock.uptimeMillis();
                            openFirstPage(root, onRight);
                        }
                        return true;
                    default:
                        return true;
                }
            }
        });
        try {
            windows.addView(root, params);
            handles.add(root);
        } catch (RuntimeException error) {
            fail(error);
        }
    }

    private int clampHandle(int y, int height, int screenHeight) {
        return Math.max(0, Math.min(y, screenHeight - height));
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
        boolean hidden = panel != null || (layout.hideInFullscreen && fullscreen) || (layout.hideWithKeyboard && keyboard)
                || layout.hidesIn(front);
        for (HandleView handle : handles) handle.setVisibility(hidden ? View.INVISIBLE : View.VISIBLE);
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

    /** What a tap or a swipe on the handle does: opens the panel at the first page, Apps. */
    private void openFirstPage(View from, boolean onRight) {
        if (panel != null) return;
        state.page = 0;
        openPanel(from, onRight);
    }

    @SuppressLint({"ClickableViewAccessibility", "RtlHardcoded"})
    private void openPanel(View from, boolean onRight) {
        if (panel != null || getSystemService(KeyguardManager.class).isKeyguardLocked()) return;
        if (layout.haptics && from != null) from.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        panelOnRight = onRight;
        state.folder = -1;
        state.brightness = false;
        listenToWidgets(true);
        Point size = screen();
        handleCenterY = from != null && from.getLayoutParams() instanceof WindowManager.LayoutParams
                ? ((WindowManager.LayoutParams) from.getLayoutParams()).y + from.getHeight() / 2
                : Math.round(size.y * layout.handlePosition / 100f);

        // A see-through layer behind the panel: a tap there only closes the panel, never the app underneath.
        View shade = new View(this);
        shade.setBackgroundColor(0x26000000);
        shade.setContentDescription("Close panel");
        shade.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) closePanel();
            return true;
        });
        WindowManager.LayoutParams shadeParams = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        if (Build.VERSION.SDK_INT >= 28) {
            shadeParams.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        shadeParams.windowAnimations = R.style.Backdrop;
        shadeParams.setTitle("Edge Panel backdrop");

        FrameLayout root = new FrameLayout(this);
        root.setOnTouchListener((view, event) -> {
            if (event.getActionMasked() != MotionEvent.ACTION_OUTSIDE) return false;
            closePanel();
            return true;
        });
        root.setFocusableInTouchMode(true);
        root.setOnKeyListener((view, code, event) -> {
            if (code == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
                goBack();
                return true;
            }
            return false;
        });
        root.setDefaultFocusHighlightEnabled(false); // focused only to hear Back; nothing to highlight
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
        panel = root;
        int width = PanelView.cardWidth(this, layout, state, size.x);
        root.addView(PanelView.build(ui(), layout, state, size.x, maxGridHeight(size), this, iconCache),
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(width, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                // Not touch-modal: a focusable window otherwise takes every touch on the screen, so a tap
                // beside the panel never reached the backdrop that closes it. Outside touches are also
                // reported to the panel, in case the backdrop can't be shown.
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT);
        params.gravity = (onRight ? Gravity.RIGHT : Gravity.LEFT) | Gravity.TOP;
        params.x = dp(10);
        params.height = measure(root, width);
        params.y = placeY(params.height, size.y);
        params.windowAnimations = onRight ? R.style.PanelRight : R.style.PanelLeft;
        params.setTitle("Edge Panel");
        try {
            windows.addView(shade, shadeParams);
            backdrop = shade;
            windows.addView(root, params);
        } catch (RuntimeException error) {
            panel = null;
            if (backdrop != null) remove(backdrop);
            backdrop = null;
            fail(error);
            return;
        }
        updateHandles();
    }

    /**
     * The panel's views use the app's dark theme. A service otherwise gets the light default, whose
     * focus highlight (12% black) covered the whole panel after a key press, such as Back, had taken
     * the phone out of touch mode.
     */
    private Context ui() {
        if (themed == null) themed = new ContextThemeWrapper(this, R.style.AppTheme);
        return themed;
    }

    private int maxGridHeight(Point size) {
        // Tall enough for six rows (24 apps four across) before the grid scrolls.
        return Math.round(size.y * (size.y > size.x ? 0.68f : 0.5f));
    }

    private int measure(View root, int width) {
        Rect safe = safeInsets();
        int limit = screen().y - safe.top - safe.bottom - dp(32);
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(limit, View.MeasureSpec.AT_MOST));
        return Math.min(root.getMeasuredHeight(), limit);
    }

    /** Beside the handle, centered on it where there's room, always inside the status and navigation bars. */
    private int placeY(int height, int screenHeight) {
        Rect safe = safeInsets();
        int top = safe.top + dp(8), bottom = screenHeight - safe.bottom - dp(8);
        return Math.max(top, Math.min(handleCenterY - height / 2, bottom - height));
    }

    /** Shows the panel's new page or folder, growing or shrinking from the top as Message Center's panel does. */
    private void rerender() {
        if (panel == null) return;
        Point size = screen();
        panel.removeAllViews();
        panel.addView(PanelView.build(ui(), layout, state, size.x, maxGridHeight(size), this, iconCache),
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        WindowManager.LayoutParams params = (WindowManager.LayoutParams) panel.getLayoutParams();
        params.width = PanelView.cardWidth(this, layout, state, size.x);
        params.height = measure(panel, params.width);
        Rect safe = safeInsets();
        params.y = Math.max(safe.top + dp(8), Math.min(params.y, size.y - safe.bottom - dp(8) - params.height));
        try { windows.updateViewLayout(panel, params); } catch (RuntimeException ignored) { }
    }

    private void goBack() {
        if (panel == null) return;
        if (SystemClock.uptimeMillis() - swipeTakenAt < 2000) {
            swipeTakenAt = 0; // the Back from the swipe that opened the panel
            return;
        }
        if (state.folder >= 0) openFolder(-1);
        else closePanel();
    }

    private void closePanel() {
        if (back != null && Build.VERSION.SDK_INT >= 33) back.unregister();
        back = null;
        // Android slides the panel back out and fades the backdrop as they're removed.
        if (panel != null) remove(panel);
        if (backdrop != null) remove(backdrop);
        panel = null;
        backdrop = null;
        state.folder = -1;
        state.brightness = false;
        listenToWidgets(false);
        updateHandles();
    }

    /**
     * Starts or stops hearing widget updates. A widget made while not listening still shows its
     * latest look (createView fetches it), and starting to listen brings in anything newer.
     */
    private void listenToWidgets(boolean on) {
        if (widgetHost == null || listening == on) return;
        try {
            if (on) widgetHost.startListening();
            else widgetHost.stopListening();
            listening = on;
        } catch (RuntimeException error) {
            Log.w(TAG, "Widget listening " + (on ? "start" : "stop") + " failed", error);
        }
    }

    // ---- What the panel's taps do -------------------------------------------------------------


    /** Opens settings at the page that's showing, so what you add lands there. */
    @Override public void edit() {
        Intent intent = new Intent(this, MainActivity.class);
        if (state.page < layout.pages.size()) intent.putExtra(MainActivity.EDIT_PAGE, layout.pages.get(state.page).id);
        open(intent, null, "Edge Panel settings");
    }

    @Override public void showPage(int page) {
        state.page = page;
        state.folder = -1;
        rerender();
    }

    @Override public void openFolder(int index) {
        state.folder = index;
        rerender();
    }

    @Override public String toolLabel(Tools.Tool tool) {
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
    @Override public View widget(Layout.Item item, int width) {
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
            AppWidgetHostView view = widgetHost.createView(new WidgetContext(), item.widgetId, info);
            int widthDp = Math.round(width / getResources().getDisplayMetrics().density);
            if (Build.VERSION.SDK_INT >= 31) {
                view.updateAppWidgetSize(new Bundle(), Collections.singletonList(new SizeF(widthDp, item.height)));
            } else {
                view.updateAppWidgetSize(null, widthDp, item.height, widthDp, item.height);
            }
            return view;
        } catch (RuntimeException error) {
            Log.w(TAG, "Widget failed", error);
            return null;
        }
    }

    /**
     * The context widgets are shown in. A tap on a widget is sent through here, the way Android's
     * own widget code does it, so the panel can close when the tap opens an app, as it does for an
     * app icon. A widget's own buttons (play, a checkbox, next day) leave the panel open.
     */
    private final class WidgetContext extends ContextThemeWrapper {
        WidgetContext() { super(OverlayService.this, android.R.style.Theme_DeviceDefault); }

        @Override public void startIntentSender(IntentSender intent, Intent fillInIntent, int flagsMask, int flagsValues,
                                                int extraFlags) throws IntentSender.SendIntentException {
            super.startIntentSender(intent, fillInIntent, flagsMask, flagsValues, extraFlags);
            afterWidgetTap(intent, fillInIntent);
        }

        @Override public void startIntentSender(IntentSender intent, Intent fillInIntent, int flagsMask, int flagsValues,
                                                int extraFlags, Bundle options) throws IntentSender.SendIntentException {
            super.startIntentSender(intent, fillInIntent, flagsMask, flagsValues, extraFlags, options);
            afterWidgetTap(intent, fillInIntent);
        }
    }

    /** The widget part last touched, to tell a checkmark from a row; see {@link #changesInPlace}. */
    private View widgetTouched;

    /** Widgets made by this host note what a finger lands on before the widget handles the tap. */
    private final class WidgetHost extends AppWidgetHost {
        WidgetHost(Context context) { super(context, PanelPreferences.WIDGET_HOST); }

        @Override protected AppWidgetHostView onCreateView(Context context, int appWidgetId, AppWidgetProviderInfo appWidget) {
            return new AppWidgetHostView(context) {
                @Override public boolean onInterceptTouchEvent(MotionEvent event) {
                    if (event.getActionMasked() == MotionEvent.ACTION_DOWN) widgetTouched = tappable(this, event.getX(), event.getY());
                    return super.onInterceptTouchEvent(event);
                }
            };
        }
    }

    /** The innermost view under a point (in the group's coordinates) that does something when tapped. */
    private static View tappable(ViewGroup group, float x, float y) {
        View found = group.hasOnClickListeners() ? group : null;
        for (int i = group.getChildCount() - 1; i >= 0; i--) {
            View child = group.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE) continue;
            float cx = x + group.getScrollX() - child.getLeft() - child.getTranslationX();
            float cy = y + group.getScrollY() - child.getTop() - child.getTranslationY();
            if (cx < 0 || cy < 0 || cx >= child.getWidth() || cy >= child.getHeight()) continue;
            View inner = child instanceof ViewGroup ? tappable((ViewGroup) child, cx, cy) : null;
            if (inner != null) return inner;
            if (child.hasOnClickListeners() || child instanceof CompoundButton) return child;
            return found;
        }
        return found;
    }

    private void afterWidgetTap(IntentSender sent, Intent fillIn) {
        View touched = widgetTouched;
        widgetTouched = null;
        if (!changesInPlace(touched, fillIn) && opensAnApp(sent)) main.post(this::closePanel);
    }

    /**
     * Whether a widget tap changes something in the widget rather than opening its app, so the panel
     * should stay: a switch or checkbox, or a small button inside the widget's list, like the circle
     * that marks a task done. Task and to-do widgets often send those through their app too, so
     * opening an app alone doesn't tell them apart. Rows, titles and other buttons still close it.
     */
    private boolean changesInPlace(View touched, Intent fillIn) {
        if (Build.VERSION.SDK_INT >= 31 && fillIn != null && fillIn.hasExtra(RemoteViews.EXTRA_CHECKED)) return true;
        if (touched == null) return false;
        if (touched instanceof CompoundButton) return true;
        int small = Style.dp(this, 56);
        if (touched.getWidth() > small || touched.getHeight() > small) return false;
        for (android.view.ViewParent parent = touched.getParent(); parent instanceof View; parent = parent.getParent()) {
            if (parent instanceof AdapterView) return true;
            if (parent instanceof AppWidgetHostView) break;
        }
        return false;
    }

    /** Whether what a widget sent opens an activity; on Android 11 and older, assumed so. */
    private static boolean opensAnApp(IntentSender sent) {
        if (Build.VERSION.SDK_INT < 31 || sent == null) return true;
        Parcel parcel = Parcel.obtain();
        try {
            // An IntentSender and a PendingIntent are the same thing underneath; this reads one as the other.
            IntentSender.writeIntentSenderOrNullToParcel(sent, parcel);
            parcel.setDataPosition(0);
            PendingIntent pending = PendingIntent.readPendingIntentOrNullFromParcel(parcel);
            return pending == null || pending.isActivity();
        } catch (RuntimeException error) {
            return true;
        } finally {
            parcel.recycle();
        }
    }

    // ---- Opening things -----------------------------------------------------------------------

    @Override public void activate(Layout.Item item, int index, boolean alternate) {
        switch (item.type) {
            case Layout.Item.APP: openApp(item.component, item.popup != alternate); break;
            case Layout.Item.PAIR: openPair(item); break;
            case Layout.Item.CONTACT: openContact(item); break;
            case Layout.Item.WEB: open(new Intent(Intent.ACTION_VIEW, Uri.parse(item.url)), null, item.label); break;
            case Layout.Item.SHORTCUT: openShortcut(item); break;
            case Layout.Item.TOOL: runTool(item.tool); break;
            case Layout.Item.FOLDER: openFolder(index); break;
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
            closePanel();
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
                closePanel();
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
                closePanel();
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
                if (canWriteSettings()) { state.brightness = !state.brightness; rerender(); }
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
        rerender();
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
        rerender();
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
        rerender();
    }

    @Override public View brightness() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), 0, dp(10), dp(8));
        TextView sun = new TextView(this);
        sun.setText("☀️");
        sun.setTextSize(18);
        SeekBar bar = new SeekBar(this);
        bar.setContentDescription("Screen brightness");
        int accent = Style.accent(layout);
        bar.setProgressTintList(ColorStateList.valueOf(accent));
        bar.setThumbTintList(ColorStateList.valueOf(accent));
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
        closePanel();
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

    /** The status bar, navigation bar and camera cutout, which the panel stays clear of. */
    private Rect safeInsets() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                android.graphics.Insets safe = windows.getMaximumWindowMetrics().getWindowInsets()
                        .getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                return new Rect(safe.left, safe.top, safe.right, safe.bottom);
            } catch (RuntimeException ignored) {
                // Use the usual bar heights below.
            }
        }
        return new Rect(0, dp(32), 0, dp(48));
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
        closePanel();
        removeHandles();
        listenToWidgets(false);
        if (cameras != null && torch != null) cameras.unregisterTorchCallback(torch);
        running = false;
        foreground = false;
        hiddenUntil = 0;
        instance = null;
        if (!prefs.enabled()) cancelRestart(this);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    /** The edge handle's touch strip. Reports when its window is actually on screen. */
    static final class HandleView extends FrameLayout {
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
}
