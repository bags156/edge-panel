package dev.bags156.edgepanel;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;

import java.util.HashMap;
import java.util.Map;

/**
 * Optional. Lets quick tools press Home, Back, Recent apps, Screenshot, Lock screen and similar
 * system buttons. Only when there are apps to hide the handle in does it listen for one thing: which
 * app has come to the front. It can't read what is on screen either way.
 */
public final class PanelAccessibility extends AccessibilityService {
    private static volatile PanelAccessibility instance;
    /** Whether a window's class is an activity, by "package/class"; dialogs and popups don't count. */
    private final Map<String, Boolean> activities = new HashMap<>();
    private boolean watching;

    @Override protected void onServiceConnected() {
        instance = this;
        watch(!new PanelPreferences(this).layout().hideIn.isEmpty());
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (!watching || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence app = event.getPackageName(), window = event.getClassName();
        if (app == null || window == null || !isActivity(app.toString(), window.toString())) return;
        OverlayService.inFront(app.toString());
    }

    @Override public void onInterrupt() { }
    @Override public boolean onUnbind(Intent intent) { stopped(); return super.onUnbind(intent); }
    @Override public void onDestroy() { stopped(); super.onDestroy(); }

    private void stopped() {
        instance = null;
        OverlayService.inFront(null);
    }

    /** Starts or stops hearing which app is in front, as the list of apps to hide in fills or empties. */
    static void refresh(Layout layout) {
        PanelAccessibility service = instance;
        if (service != null) service.watch(!layout.hideIn.isEmpty());
    }

    private void watch(boolean on) {
        if (on == watching) return;
        AccessibilityServiceInfo info = getServiceInfo();
        if (info == null) return;
        info.eventTypes = on ? AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED : 0;
        setServiceInfo(info);
        watching = on;
        if (!on) OverlayService.inFront(null);
    }

    private boolean isActivity(String app, String window) {
        String key = app + "/" + window;
        Boolean known = activities.get(key);
        if (known != null) return known;
        boolean activity;
        try {
            getPackageManager().getActivityInfo(new ComponentName(app, window), 0);
            activity = true;
        } catch (PackageManager.NameNotFoundException | RuntimeException error) {
            activity = false;
        }
        if (activities.size() > 300) activities.clear();
        activities.put(key, activity);
        return activity;
    }

    static boolean perform(int action) {
        PanelAccessibility service = instance;
        return service != null && service.performGlobalAction(action);
    }

    static boolean connected() { return instance != null; }

    static boolean enabled(Context context) {
        String services = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (services == null) return false;
        ComponentName self = new ComponentName(context, PanelAccessibility.class);
        for (String entry : services.split(":")) {
            ComponentName name = ComponentName.unflattenFromString(entry);
            if (self.equals(name)) return true;
        }
        return false;
    }
}
