package dev.bags156.edgepanel;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

/**
 * Brings the panel back after a phone restart or an app update, but only if it was running
 * and "Start automatically" is on. Both broadcasts let an app start a foreground service.
 */
public final class StartReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action) && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) return;
        PanelPreferences prefs = new PanelPreferences(context);
        if (!prefs.enabled() || !prefs.layout().autoStart || !Settings.canDrawOverlays(context)) return;
        try {
            context.startForegroundService(new Intent(context, OverlayService.class));
        } catch (RuntimeException error) {
            prefs.recordError("Automatic start was blocked: " + error.getMessage());
            OverlayService.notifyStopped(context);
        }
    }
}
