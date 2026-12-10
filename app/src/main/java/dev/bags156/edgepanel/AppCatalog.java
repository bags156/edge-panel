package dev.bags156.edgepanel;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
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
}
