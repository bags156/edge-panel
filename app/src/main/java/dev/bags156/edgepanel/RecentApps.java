package dev.bags156.edgepanel;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The apps installed most recently, newest first, with their names and icons. They're gathered on a
 * background thread ahead of time, so swiping up for them doesn't stall the panel. Use from the main thread.
 */
final class RecentApps {
    /** How many apps the list holds. */
    static final int COUNT = 48;

    static final class App {
        final String component;
        final ActivityInfo info;
        final String label;
        final Drawable icon;

        App(String component, ActivityInfo info, String label, Drawable icon) {
            this.component = component;
            this.info = info;
            this.label = label;
            this.icon = icon;
        }
    }

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(work -> {
        Thread thread = new Thread(work, "Edge Panel recent apps");
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private List<App> apps;
    private boolean loading;
    private boolean stale = true;

    RecentApps(Context context) { this.context = context.getApplicationContext(); }

    /** The list, or null while it's still being gathered. */
    List<App> get() { return apps; }

    /** Apps were installed, removed or changed: the list is gathered again next time it's asked for. */
    void forget() { stale = true; }

    /**
     * Gathers the list in the background if it's missing or out of date; {@code done} runs on the main
     * thread once it's ready, only if it differs from the list before (so the panel isn't redrawn for
     * nothing). Does nothing while it's already up to date or being gathered.
     */
    void refresh(Runnable done) {
        if (loading || (apps != null && !stale)) return;
        loading = true;
        stale = false;
        WORKER.execute(() -> {
            long started = System.nanoTime();
            List<App> found;
            try {
                found = gather(context, COUNT);
            } catch (RuntimeException error) {
                Log.w("EdgePanel", "Could not list recent apps", error);
                found = new ArrayList<>();
            }
            Log.i("EdgePanel", "Gathered " + found.size() + " recent apps in "
                    + (System.nanoTime() - started) / 1_000_000 + " ms");
            List<App> ready = found;
            main.post(() -> {
                loading = false;
                boolean changed = !same(apps, ready);
                apps = ready;
                if (changed && done != null) done.run();
            });
        });
    }

    /** Whether two lists show the same apps, with the same names, in the same order. */
    private static boolean same(List<App> before, List<App> after) {
        if (before == null || before.size() != after.size()) return false;
        for (int i = 0; i < after.size(); i++) {
            if (!before.get(i).component.equals(after.get(i).component) || !before.get(i).label.equals(after.get(i).label)) return false;
        }
        return true;
    }

    /**
     * Launchable apps, the most recently installed first (by when each was first installed, so an
     * update doesn't move an app up), up to {@code limit}, with names and icons loaded. Apps that came
     * with the phone usually carry the date the phone was made, so they end up last. Slow: not on the main thread.
     */
    static List<App> gather(Context context, int limit) {
        PackageManager packages = context.getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> found = packages.queryIntentActivities(launcher, 0);
        Map<String, Long> installed = new HashMap<>();
        List<ResolveInfo> screens = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ResolveInfo info : found) {
            String app = info.activityInfo.packageName;
            if (app.equals(context.getPackageName())) continue;
            if (!seen.add(app + "/" + info.activityInfo.name)) continue;
            screens.add(info);
            if (installed.containsKey(app)) continue;
            long when = 0;
            try {
                when = packages.getPackageInfo(app, 0).firstInstallTime;
            } catch (PackageManager.NameNotFoundException ignored) {
                // Just uninstalled; it sorts last.
            }
            installed.put(app, when);
        }
        screens.sort((a, b) -> Long.compare(installed.get(b.activityInfo.packageName),
                installed.get(a.activityInfo.packageName)));
        // Names and icons only for the apps that will show; loading them for every app is what's slow.
        List<App> apps = new ArrayList<>();
        for (ResolveInfo info : screens) {
            if (apps.size() == limit) break;
            ActivityInfo activity = info.activityInfo;
            apps.add(new App(activity.packageName + "/" + activity.name, activity,
                    info.loadLabel(packages).toString(), activity.loadIcon(packages)));
        }
        return apps;
    }
}
