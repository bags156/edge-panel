package dev.bags156.edgepanel;

import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/**
 * A Quick Settings tile that hides the handle for a minute, for when a site or app says to close
 * overlays first (Chrome and Brave asking for a permission, some banking apps). Tap it again to
 * bring the handle back early. When the panel is off, it opens Edge Panel's settings.
 */
public final class HandleTile extends TileService {
    @Override public void onStartListening() { paint(OverlayService.hidden()); }

    @Override public void onClick() {
        if (!OverlayService.running) {
            openSettings();
            return;
        }
        boolean hide = !OverlayService.hidden();
        try {
            startService(new Intent(this, OverlayService.class).setAction(hide ? OverlayService.HIDE : OverlayService.SHOW));
        } catch (RuntimeException error) {
            openSettings();
            return;
        }
        paint(hide);
    }

    private void paint(boolean hidden) {
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean on = OverlayService.running;
        tile.setLabel(getString(R.string.app_name));
        tile.setState(on && !hidden ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        if (Build.VERSION.SDK_INT >= 29) {
            tile.setSubtitle(!on ? "Off" : hidden ? "Hidden for a minute" : "Tap to hide for a minute");
        }
        tile.updateTile();
    }

    // The Intent version is only used below Android 14, where the PendingIntent one doesn't exist.
    @SuppressWarnings("deprecation")
    @SuppressLint("StartActivityAndCollapseDeprecated")
    private void openSettings() {
        Intent intent = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 5, intent, PendingIntent.FLAG_IMMUTABLE));
        } else {
            startActivityAndCollapse(intent);
        }
    }
}
