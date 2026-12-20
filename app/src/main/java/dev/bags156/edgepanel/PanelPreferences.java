package dev.bags156.edgepanel;

import android.appwidget.AppWidgetHost;
import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Small, local-only settings store. The whole layout is one JSON value so it changes all at once. */
final class PanelPreferences {
    static final String LAYOUT = "layout";
    /** Version 1 keys. Read once to carry an existing layout over; never written again. */
    static final String PINS = "pins", RIGHT = "right";
    /** Must match between the settings screen (which binds widgets) and the service (which shows them). */
    static final int WIDGET_HOST = 0x45504E4C;

    final SharedPreferences values;
    private final Context context;

    PanelPreferences(Context context) {
        this.context = context.getApplicationContext();
        values = context.getSharedPreferences("panel", Context.MODE_PRIVATE);
    }

    Layout layout() {
        String saved = values.getString(LAYOUT, null);
        if (saved != null) {
            try {
                return Layout.fromJson(new JSONObject(saved), true);
            } catch (JSONException | RuntimeException error) {
                // Keep a copy of the damaged value for diagnosis before anything replaces it.
                if (!values.contains("layout_damaged")) values.edit().putString("layout_damaged", saved).apply();
                recordError("Saved layout could not be read: " + error.getMessage());
                return Layout.empty();
            }
        }
        // First start after updating from version 1: keep the pinned apps in their saved order.
        // With none, this is a new install: start with the Apps, Widgets and Contacts pages.
        List<String> pins = legacyPins();
        Layout migrated = pins.isEmpty() ? Layout.starter() : Layout.fromPins(pins, values.getBoolean(RIGHT, true));
        write(migrated, false);
        return migrated;
    }

    private List<String> legacyPins() {
        List<String> result = new ArrayList<>();
        try {
            JSONArray json = new JSONArray(values.getString(PINS, "[]"));
            for (int i = 0; i < json.length(); i++) {
                String pin = json.optString(i, null);
                if (pin != null && pin.length() <= 512 && Layout.COMPONENT.matcher(pin).matches()) result.add(pin);
            }
        } catch (JSONException ignored) {
            // Damaged version 1 settings stay in place for diagnosis; start with an empty page.
        }
        return result;
    }

    void save(Layout layout) {
        Set<Integer> before = currentWidgetIds();
        write(layout, false);
        releaseRemovedWidgets(before, layout);
    }

    /** Applies a restored layout in one commit. Restore never enables an overlay. */
    boolean restore(Layout layout) {
        Set<Integer> before = currentWidgetIds();
        boolean saved = write(layout, true);
        if (saved) releaseRemovedWidgets(before, layout);
        return saved;
    }

    private boolean write(Layout layout, boolean disable) {
        try {
            SharedPreferences.Editor editor = values.edit().putString(LAYOUT, layout.toJson(true).toString());
            if (disable) return editor.putBoolean("enabled", false).commit();
            editor.apply();
            return true;
        } catch (JSONException error) {
            recordError("Could not save the layout: " + error.getMessage());
            return false;
        }
    }

    private Set<Integer> currentWidgetIds() {
        String saved = values.getString(LAYOUT, null);
        try {
            return saved == null ? new java.util.HashSet<>() : Layout.fromJson(new JSONObject(saved), true).widgetIds();
        } catch (JSONException | RuntimeException error) {
            return new java.util.HashSet<>();
        }
    }

    private void releaseRemovedWidgets(Set<Integer> before, Layout after) {
        before.removeAll(after.widgetIds());
        for (int id : before) releaseWidget(context, id);
    }

    static void releaseWidget(Context context, int id) {
        try { new AppWidgetHost(context.getApplicationContext(), WIDGET_HOST).deleteAppWidgetId(id); }
        catch (RuntimeException ignored) {
            // The widget may already be gone; nothing else depends on its ID.
        }
    }

    boolean enabled() { return values.getBoolean("enabled", false); }
    /** Whether settings has already offered to let Edge Panel keep running (asked once, then a row). */
    boolean askedToKeepRunning() { return values.getBoolean("askedToKeepRunning", false); }
    void setAskedToKeepRunning() { values.edit().putBoolean("askedToKeepRunning", true).apply(); }
    void setEnabled(boolean enabled) { values.edit().putBoolean("enabled", enabled).apply(); }

    void recordError(String detail) {
        values.edit().putString("last_error", detail).apply();
    }
}
