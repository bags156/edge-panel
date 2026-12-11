package dev.bags156.edgepanel;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONException;

public final class MainActivity extends Activity {
    private PanelPreferences prefs;
    private LinearLayout body;
    private static final int EXPORT = 20, IMPORT = 21;
    private String pendingExport;
    private final ExecutorService fileWork = Executors.newSingleThreadExecutor();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = new PanelPreferences(this);
        if (state != null) pendingExport = state.getString("pending_export");
    }

    @Override public void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        ScrollView scroll = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(24), dp(24), dp(24), dp(24));
        scroll.addView(body);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            } else {
                view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        setContentView(scroll);
        scroll.requestApplyInsets();
        text("Edge Panel", 30);
        text("Your apps, one swipe away.", 18);
        boolean permission = Settings.canDrawOverlays(this);
        text("Overlay permission: " + (permission ? "granted" : "needed")
                + "\nPanel service: " + (OverlayService.running ? "running" : "stopped"), 15);
        button("1. Allow display over other apps", () -> {
            Intent request = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            try { startActivity(request); }
            catch (android.content.ActivityNotFoundException e) {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            }
        });
        button("2. Choose pinned apps", this::choosePins);
        button("3. Start / restart panel", () -> {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Allow display over other apps first", Toast.LENGTH_LONG).show();
                return;
            }
            prefs.setEnabled(true);
            try {
                startForegroundService(new Intent(this, OverlayService.class));
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 10);
                }
                body.postDelayed(() -> { if (!isFinishing() && !isDestroyed()) render(); }, 400);
            } catch (RuntimeException e) {
                prefs.setEnabled(false);
                prefs.recordError(e.getClass().getSimpleName() + ": " + e.getMessage());
                render();
            }
        });
        button("Stop panel", () -> {
            prefs.setEnabled(false);
            stopService(new Intent(this, OverlayService.class));
            render();
        });
        Switch edge = new Switch(this);
        edge.setText("Use right edge");
        edge.setTextColor(Color.WHITE);
        edge.setPadding(0, dp(16), 0, dp(16));
        edge.setChecked(prefs.right());
        edge.setOnCheckedChangeListener((view, checked) ->
                prefs.values.edit().putBoolean(PanelPreferences.RIGHT, checked).apply());
        body.addView(edge);
        button("Back up pins and edge", () -> {
            try {
                pendingExport = prefs.backup().encode();
                openPicker(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/json").putExtra(Intent.EXTRA_TITLE, "EdgePanel-settings.json"), EXPORT);
            } catch (JSONException | IllegalArgumentException error) {
                showFileError(error);
            }
        });
        button("Restore pins and edge", () -> openPicker(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"application/json", "text/plain", "application/octet-stream"}), IMPORT));
        button("App battery settings", () -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName()))));
        text("Swipe inward from the blue edge handle, or tap it. Tap an app to open it; tap outside or Close to dismiss."
                + "\n\nAfter a phone restart or Force stop, open Edge Panel and tap Start again.", 15);
        text("Pinned apps · tap a name to move or remove", 18);
        List<String> pins = prefs.pins();
        for (int i = 0; i < pins.size(); i++) {
            String component = pins.get(i);
            String label = component;
            try {
                ComponentName name = ComponentName.unflattenFromString(component);
                if (name != null) label = getPackageManager().getActivityInfo(name, 0)
                        .loadLabel(getPackageManager()).toString();
            } catch (PackageManager.NameNotFoundException ignored) {
                label += " (unavailable)";
            }
            final int position = i;
            button((i + 1) + ". " + label, () -> editPin(position));
        }
        String error = prefs.values.getString("last_error", "None recorded");
        text("Last service error\n" + error, 13);
        button("Clear last error", () -> { prefs.values.edit().remove("last_error").apply(); render(); });
    }

    private void openPicker(Intent intent, int request) {
        try { startActivityForResult(intent, request); }
        catch (android.content.ActivityNotFoundException error) {
            Toast.makeText(this, "No file picker is available on this phone", Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (request == EXPORT) {
            String backup = pendingExport;
            pendingExport = null;
            if (backup == null) return;
            fileWork.execute(() -> {
                try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new IOException("Could not create the backup");
                    out.write(backup.getBytes(StandardCharsets.UTF_8));
                    out.flush();
                } catch (IOException | RuntimeException error) {
                    fileResult(() -> showFileError(error));
                    return;
                }
                fileResult(() -> Toast.makeText(this, "Backup saved", Toast.LENGTH_LONG).show());
            });
        } else if (request == IMPORT) {
            fileWork.execute(() -> {
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    SettingsBackup backup = SettingsBackup.read(in);
                    fileResult(() -> confirmRestore(backup));
                } catch (IOException | JSONException | RuntimeException error) {
                    fileResult(() -> showFileError(error));
                }
            });
        }
    }

    private void confirmRestore(SettingsBackup backup) {
        new AlertDialog.Builder(this).setTitle("Restore this layout?")
                .setMessage(backup.pins.size() + " pinned apps on the " + (backup.right ? "right" : "left")
                        + " edge. This replaces your current layout. The panel will stop until you tap Start again.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Restore", (dialog, which) -> {
                    prefs.setEnabled(false);
                    stopService(new Intent(this, OverlayService.class));
                    fileWork.execute(() -> {
                        boolean saved = prefs.restore(backup);
                        fileResult(() -> {
                            render();
                            Toast.makeText(this, saved ? "Layout restored. Tap Start when ready."
                                    : "Could not finish saving. Check your layout before restarting.", Toast.LENGTH_LONG).show();
                        });
                    });
                }).show();
    }

    private void fileResult(Runnable action) {
        runOnUiThread(() -> { if (!isFinishing() && !isDestroyed()) action.run(); });
    }

    private void showFileError(Exception error) {
        new AlertDialog.Builder(this).setTitle("Backup or restore failed")
                .setMessage(error instanceof JSONException ? "This file is not a valid Edge Panel settings backup."
                        : error.getMessage() == null ? "Could not access this file" : error.getMessage())
                .setPositiveButton("OK", null).show();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("pending_export", pendingExport);
    }

    @Override protected void onDestroy() {
        fileWork.shutdown();
        super.onDestroy();
    }

    private void choosePins() {
        List<AppCatalog.Entry> entries = AppCatalog.load(this);
        List<String> selected = new ArrayList<>(prefs.pins());
        String[] labels = new String[entries.size()];
        boolean[] checks = new boolean[entries.size()];
        for (int i = 0; i < entries.size(); i++) {
            labels[i] = entries.get(i).label;
            checks[i] = selected.contains(entries.get(i).component);
        }
        new AlertDialog.Builder(this).setTitle("Pinned apps")
                .setMultiChoiceItems(labels, checks, (dialog, which, checked) -> {
                    String component = entries.get(which).component;
                    selected.remove(component);
                    if (checked) selected.add(component);
                })
                .setPositiveButton("Save", (dialog, which) -> { prefs.savePins(selected); render(); })
                .setNegativeButton("Cancel", null).show();
    }

    private void editPin(int position) {
        new AlertDialog.Builder(this).setTitle("Edit pinned app")
                .setItems(new String[] {"Move up", "Move down", "Remove"}, (dialog, choice) -> {
                    List<String> pins = prefs.pins();
                    if (position >= pins.size()) return;
                    if (choice == 2) pins.remove(position);
                    else {
                        int destination = position + (choice == 0 ? -1 : 1);
                        if (destination < 0 || destination >= pins.size()) return;
                        java.util.Collections.swap(pins, position, destination);
                    }
                    prefs.savePins(pins);
                    render();
                }).show();
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private void text(String value, int size) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextColor(Color.WHITE);
        view.setTextSize(size);
        view.setPadding(0, dp(10), 0, dp(10));
        body.addView(view);
    }
    private void button(String label, Runnable action) {
        Button view = new Button(this);
        view.setText(label);
        view.setAllCaps(false);
        view.setOnClickListener(v -> action.run());
        body.addView(view, new LinearLayout.LayoutParams(-1, -2));
    }
}
