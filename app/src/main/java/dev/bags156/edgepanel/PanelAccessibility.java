package dev.bags156.edgepanel;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;

/**
 * Optional. Lets quick tools press Home, Back, Recent apps, Screenshot, Lock screen and similar
 * system buttons. It subscribes to no events and cannot read what is on screen.
 */
public final class PanelAccessibility extends AccessibilityService {
    private static volatile PanelAccessibility instance;

    @Override protected void onServiceConnected() { instance = this; }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
    @Override public void onInterrupt() { }
    @Override public boolean onUnbind(Intent intent) { instance = null; return super.onUnbind(intent); }
    @Override public void onDestroy() { instance = null; super.onDestroy(); }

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
