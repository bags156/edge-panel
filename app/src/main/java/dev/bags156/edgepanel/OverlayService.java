package dev.bags156.edgepanel;

import android.annotation.SuppressLint;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public final class OverlayService extends Service {
    static volatile boolean running;
    private static final String CHANNEL = "edge_panel";
    private WindowManager windows;
    private PanelPreferences prefs;
    private View handle;
    private View panel;
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener = (values, key) -> {
        if (PanelPreferences.PINS.equals(key) || PanelPreferences.RIGHT.equals(key)) {
            hidePanel();
            removeHandle();
            showHandle();
        }
    };
    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { hidePanel(); }
    };

    @Override public void onCreate() {
        super.onCreate();
        windows = getSystemService(WindowManager.class);
        prefs = new PanelPreferences(this);
        prefs.values.registerOnSharedPreferenceChangeListener(preferenceListener);
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenReceiver, filter, RECEIVER_NOT_EXPORTED);
        else registerReceiver(screenReceiver, filter);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "STOP".equals(intent.getAction())) prefs.setEnabled(false);
        // A sticky restart must not turn a deliberately stopped panel back on.
        if (!prefs.enabled() || !Settings.canDrawOverlays(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "Edge Panel service",
                NotificationManager.IMPORTANCE_LOW));
        PendingIntent settings = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, OverlayService.class).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_panel)
                .setContentTitle("Edge Panel is running")
                .setContentText("Swipe the edge handle to open your apps")
                .setContentIntent(settings).setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Stop", stop).build()).build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(1, notification);
        running = true;
        hidePanel();
        removeHandle();
        showHandle();
        return START_STICKY;
    }

    @SuppressLint("ClickableViewAccessibility")
    private void showHandle() {
        if (handle != null || !Settings.canDrawOverlays(this)) return;
        View grip = new View(this);
        grip.setContentDescription("Open pinned apps");
        grip.setBackground(background(Color.rgb(147, 197, 253), 8));
        if (Build.VERSION.SDK_INT >= 29) {
            grip.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                    view.setSystemGestureExclusionRects(java.util.Collections.singletonList(
                            new Rect(0, 0, view.getWidth(), view.getHeight()))));
        }
        grip.setOnClickListener(v -> showPanel());
        grip.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private boolean opened;
            @Override public boolean onTouch(View view, MotionEvent event) {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    downX = event.getRawX(); downY = event.getRawY(); opened = false;
                    return true;
                }
                if (event.getActionMasked() == MotionEvent.ACTION_MOVE && !opened) {
                    float inward = (event.getRawX() - downX) * (prefs.right() ? -1 : 1);
                    if (inward > dp(24) && inward > Math.abs(event.getRawY() - downY)) {
                        opened = true;
                        showPanel();
                    }
                    return true;
                }
                if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                    int slop = ViewConfiguration.get(OverlayService.this).getScaledTouchSlop();
                    if (!opened && Math.hypot(event.getRawX() - downX, event.getRawY() - downY) <= slop) view.performClick();
                    return true;
                }
                return true;
            }
        });
        WindowManager.LayoutParams params = layout(dp(14), dp(112),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL);
        handle = grip;
        try { windows.addView(handle, params); }
        catch (RuntimeException e) { handle = null; fail(e); }
    }

    @SuppressLint("ClickableViewAccessibility")
    private void showPanel() {
        if (panel != null || getSystemService(KeyguardManager.class).isKeyguardLocked()) return;
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(12), dp(12), dp(12), dp(12));
        content.setBackground(background(Color.rgb(25, 28, 32), 28));
        content.setFocusableInTouchMode(true);
        content.setOnKeyListener((view, code, event) -> {
            if (code == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) { hidePanel(); return true; }
            return false;
        });
        content.setOnTouchListener((view, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_OUTSIDE) { hidePanel(); return true; }
            return false;
        });
        ScrollView scroll = new ScrollView(this);
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(3);
        grid.setAlignmentMode(GridLayout.ALIGN_BOUNDS);
        int cellWidth = Math.min(dp(100), (getResources().getDisplayMetrics().widthPixels - dp(48)) / 3);
        int available = 0;
        for (String saved : prefs.pins()) {
            ComponentName component = ComponentName.unflattenFromString(saved);
            if (component == null) continue;
            try {
                android.content.pm.ActivityInfo info = getPackageManager().getActivityInfo(component, 0);
                if (!info.enabled || !info.applicationInfo.enabled || !info.exported) continue;
                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER);
                cell.setPadding(dp(3), dp(8), dp(3), dp(8));
                String label = info.loadLabel(getPackageManager()).toString();
                ImageView icon = new ImageView(this);
                icon.setImageDrawable(info.loadIcon(getPackageManager()));
                cell.addView(icon, new LinearLayout.LayoutParams(dp(56), dp(56)));
                TextView name = new TextView(this);
                name.setText(label); name.setTextColor(Color.WHITE); name.setTextSize(13);
                name.setMaxLines(1); name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                name.setGravity(Gravity.CENTER); name.setPadding(0, dp(6), 0, 0);
                cell.addView(name, new LinearLayout.LayoutParams(-1, -2));
                cell.setContentDescription(label);
                cell.setFocusable(true);
                cell.setBackgroundResource(android.R.drawable.list_selector_background);
                cell.setOnClickListener(v -> launch(component));
                grid.addView(cell, new GridLayout.LayoutParams(new android.view.ViewGroup.LayoutParams(cellWidth, dp(100))));
                available++;
            } catch (PackageManager.NameNotFoundException ignored) {
                // An uninstalled app should not prevent the other pins from opening.
            }
        }
        if (available == 0) {
            TextView empty = new TextView(this);
            empty.setText("Choose pinned apps in Settings"); empty.setTextColor(Color.WHITE);
            empty.setPadding(dp(12), dp(24), dp(12), dp(24));
            content.addView(empty);
        }
        scroll.addView(grid);
        int maxHeight = Math.round(getResources().getDisplayMetrics().heightPixels * 0.68f);
        content.addView(scroll, new LinearLayout.LayoutParams(-1, Math.min(maxHeight, ((available + 2) / 3) * dp(100))));
        LinearLayout footer = new LinearLayout(this);
        Button settings = new Button(this);
        settings.setText("Settings"); settings.setAllCaps(false);
        settings.setOnClickListener(v -> {
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            hidePanel();
        });
        Button close = new Button(this);
        close.setText("Close"); close.setAllCaps(false); close.setOnClickListener(v -> hidePanel());
        footer.addView(settings, new LinearLayout.LayoutParams(0, -2, 1));
        footer.addView(close, new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(footer);
        WindowManager.LayoutParams params = layout(cellWidth * 3 + dp(24), -2,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        | WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        params.dimAmount = 0.35f;
        panel = content;
        try {
            windows.addView(panel, params);
            handle.setVisibility(View.GONE);
            content.requestFocus();
        } catch (RuntimeException e) { panel = null; fail(e); }
    }

    private void launch(ComponentName component) {
        try {
            // Launch while our user-interacted overlay is still visible.
            startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
            hidePanel();
        } catch (RuntimeException e) {
            prefs.recordError("Could not open " + component.flattenToShortString() + ": " + e.getMessage());
            Toast.makeText(this, "App unavailable. Check its pin in Settings.", Toast.LENGTH_LONG).show();
        }
    }

    private WindowManager.LayoutParams layout(int width, int height, int flags) {
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(width, height,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT);
        params.gravity = (prefs.right() ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL;
        return params;
    }

    private GradientDrawable background(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color); drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private void fail(RuntimeException error) {
        Log.e("EdgePanel", "Overlay failed", error);
        prefs.recordError(error.getClass().getSimpleName() + ": " + error.getMessage());
        stopSelf();
    }

    private void hidePanel() {
        if (panel != null) { windows.removeView(panel); panel = null; }
        if (handle != null) handle.setVisibility(View.VISIBLE);
    }
    private void removeHandle() {
        if (handle != null) { windows.removeView(handle); handle = null; }
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        hidePanel(); removeHandle(); showHandle();
    }

    @Override public void onDestroy() {
        prefs.values.unregisterOnSharedPreferenceChangeListener(preferenceListener);
        unregisterReceiver(screenReceiver);
        hidePanel(); removeHandle(); running = false;
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
