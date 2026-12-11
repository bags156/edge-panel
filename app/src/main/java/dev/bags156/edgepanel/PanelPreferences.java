package dev.bags156.edgepanel;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/** Small, local-only settings store. Pins are exact launcher components, in order. */
final class PanelPreferences {
    static final String PINS = "pins";
    static final String RIGHT = "right";
    final SharedPreferences values;

    PanelPreferences(Context context) {
        values = context.getSharedPreferences("panel", Context.MODE_PRIVATE);
    }

    List<String> pins() {
        List<String> result = new ArrayList<>();
        try {
            JSONArray json = new JSONArray(values.getString(PINS, "[]"));
            for (int i = 0; i < json.length(); i++) result.add(json.getString(i));
        } catch (JSONException ignored) {
            // Keep the original value for diagnosis; do not overwrite damaged settings.
        }
        return new ArrayList<>(new LinkedHashSet<>(result));
    }

    void savePins(List<String> pins) {
        values.edit().putString(PINS, new JSONArray(new LinkedHashSet<>(pins)).toString()).apply();
    }

    SettingsBackup backup() { return new SettingsBackup(pins(), right()); }

    boolean restore(SettingsBackup backup) {
        // A single editor applies the complete layout together. Restore never enables an overlay.
        return values.edit().putString(PINS, new JSONArray(backup.pins).toString())
                .putBoolean(RIGHT, backup.right).putBoolean("enabled", false).commit();
    }

    boolean right() { return values.getBoolean(RIGHT, true); }
    boolean enabled() { return values.getBoolean("enabled", false); }
    void setEnabled(boolean enabled) { values.edit().putBoolean("enabled", enabled).apply(); }

    void recordError(String detail) {
        values.edit().putString("last_error", detail).apply();
    }
}
