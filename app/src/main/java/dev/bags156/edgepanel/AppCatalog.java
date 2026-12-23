package dev.bags156.edgepanel;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import java.text.Collator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

final class AppCatalog {
    static final class Entry {
        final String component;
        final String label;
        Entry(String component, String label) { this.component = component; this.label = label; }
    }

    static List<Entry> load(Context context) {
        Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        LinkedHashMap<String, Entry> entries = new LinkedHashMap<>();
        for (ResolveInfo info : context.getPackageManager().queryIntentActivities(intent, 0)) {
            if (info.activityInfo.packageName.equals(context.getPackageName())) continue;
            String component = new ComponentName(info.activityInfo.packageName,
                    info.activityInfo.name).flattenToString();
            entries.put(component, new Entry(component,
                    info.loadLabel(context.getPackageManager()).toString()));
        }
        List<Entry> result = new ArrayList<>(entries.values());
        Collator collator = Collator.getInstance();
        result.sort((a, b) -> collator.compare(a.label, b.label));
        return result;
    }

    /**
     * Launchable apps, the most recently installed first (by when each was first installed, so an
     * update doesn't move an app up), up to {@code limit}. Apps that came with the phone usually carry the
     * date the phone was made, so they end up last.
     */
    static List<Entry> recent(Context context, int limit) {
        PackageManager packages = context.getPackageManager();
        List<Entry> apps = load(context);
        java.util.Map<String, Long> installed = new java.util.HashMap<>();
        for (Entry entry : apps) {
            String app = entry.component.substring(0, entry.component.indexOf('/'));
            if (installed.containsKey(app)) continue;
            long when = 0;
            try {
                when = packages.getPackageInfo(app, 0).firstInstallTime;
            } catch (PackageManager.NameNotFoundException ignored) {
                // Just uninstalled; it sorts last.
            }
            installed.put(app, when);
        }
        apps.sort((a, b) -> Long.compare(installed.get(b.component.substring(0, b.component.indexOf('/'))),
                installed.get(a.component.substring(0, a.component.indexOf('/')))));
        return apps.size() > limit ? new ArrayList<>(apps.subList(0, limit)) : apps;
    }

    /**
     * The screen to open for a pinned app. If an update renamed or disabled the pinned launcher
     * activity, falls back to the app's current main screen so the pin keeps working.
     * Returns null when the app isn't installed or has no launchable screen.
     */
    static ActivityInfo resolve(PackageManager packages, String saved) {
        ComponentName component = saved == null ? null : ComponentName.unflattenFromString(saved);
        if (component == null) return null;
        try {
            ActivityInfo info = packages.getActivityInfo(component, 0);
            if (info.enabled && info.applicationInfo.enabled && info.exported) return info;
        } catch (PackageManager.NameNotFoundException ignored) {
            // Renamed, disabled or uninstalled; try the app's current main screen below.
        }
        Intent main = packages.getLaunchIntentForPackage(component.getPackageName());
        if (main == null || main.getComponent() == null) return null;
        try {
            ActivityInfo info = packages.getActivityInfo(main.getComponent(), 0);
            return info.applicationInfo.enabled ? info : null;
        } catch (PackageManager.NameNotFoundException error) {
            return null;
        }
    }

    static String label(PackageManager packages, String saved) {
        ActivityInfo info = resolve(packages, saved);
        if (info != null) return info.loadLabel(packages).toString();
        ComponentName component = saved == null ? null : ComponentName.unflattenFromString(saved);
        return (component == null ? String.valueOf(saved) : component.getPackageName()) + " (not installed)";
    }
}
