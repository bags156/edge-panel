package dev.bags156.edgepanel;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import org.json.JSONException;

public final class MainActivity extends Activity {
    static final String RESTART = "dev.bags156.edgepanel.RESTART";
    private static final int NOTIFY_PERMISSION = 10, CALL_PERMISSION = 11;
    private static final int EXPORT = 20, IMPORT = 21, CONTACT = 22, SHORTCUT = 23, BIND_WIDGET = 24, CONFIGURE_WIDGET = 25;
    private static final int HOME = 0, PAGE = 1, FOLDER = 2, LOOK = 3;
    private static final String[] SWATCHES = {"#93C5FD", "#FFFFFF", "#94A3B8", "#111827", "#86EFAC", "#FCD34D", "#F9A8D4", "#C4B5FD"};

    private PanelPreferences prefs;
    private Layout layout;
    private LinearLayout body;
    private ScrollView scroller;
    private String shownScreen;
    private int screen = HOME, pageIndex, folderIndex = -1;
    private String pendingExport;
    private int pendingWidget = -1;
    private boolean restartRequested;
    private BackCallbacks back;
    private final ExecutorService fileWork = Executors.newSingleThreadExecutor();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = new PanelPreferences(this);
        if (state != null) {
            pendingExport = state.getString("pending_export");
            pendingWidget = state.getInt("pending_widget", -1);
            screen = state.getInt("screen", HOME);
            pageIndex = state.getInt("page", 0);
            folderIndex = state.getInt("folder", -1);
        } else {
            restartRequested = RESTART.equals(getIntent().getAction());
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (RESTART.equals(intent.getAction())) restartRequested = true;
    }

    @Override public void onResume() {
        super.onResume();
        render();
        if (restartRequested) {
            restartRequested = false;
            startPanel();
        }
    }

    // ---- Screens ------------------------------------------------------------------------------

    private void render() {
        layout = prefs.layout();
        if (pageIndex >= layout.pages.size()) {
            pageIndex = 0;
            if (screen == PAGE || screen == FOLDER) screen = HOME;
        }
        if (screen == FOLDER && openFolder() == null) screen = PAGE;
        String key = screen + ":" + pageIndex + ":" + folderIndex;
        int keepScroll = key.equals(shownScreen) && scroller != null ? scroller.getScrollY() : 0;
        shownScreen = key;

        scroller = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(24), dp(24), dp(24), dp(24));
        scroller.addView(body);
        scroller.setOnApplyWindowInsetsListener(this::padForSystemBars);
        setContentView(scroller);
        scroller.requestApplyInsets();
        switch (screen) {
            case PAGE: renderPage(); break;
            case FOLDER: renderFolder(); break;
            case LOOK: renderLook(); break;
            default: renderHome(); break;
        }
        if (keepScroll > 0) scroller.post(() -> scroller.scrollTo(0, keepScroll));
        updateBackHandling();
    }

    @SuppressWarnings("deprecation")
    private WindowInsets padForSystemBars(View view, WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= 30) {
            android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
        } else {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
        }
        return insets;
    }

    private void renderHome() {
        text("Edge Panel", 30);
        text("Your apps, one swipe away.", 18);
        boolean permission = Settings.canDrawOverlays(this);
        text("Overlay permission: " + (permission ? "granted" : "needed")
                + "\nPanel service: " + (OverlayService.running ? "running" : "stopped"), 15);
        button("1. Allow display over other apps", () -> {
            Intent request = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
            if (!tryStart(request)) tryStart(new Intent(Settings.ACTION_SETTINGS));
        });
        button("2. Choose apps for " + layout.pages.get(0).name, () -> { pageIndex = 0; pickApps(layout.pages.get(0).items); });
        button("3. Start / restart panel", this::startPanel);
        button("Stop panel", () -> {
            prefs.setEnabled(false);
            stopService(new Intent(this, OverlayService.class));
            render();
        });

        section("Pages");
        for (int i = 0; i < layout.pages.size(); i++) {
            Layout.Page page = layout.pages.get(i);
            final int index = i;
            button(page.name + " · " + page.items.size() + (page.items.size() == 1 ? " item" : " items"),
                    () -> { pageIndex = index; screen = PAGE; render(); });
        }
        if (layout.pages.size() < Layout.MAX_PAGES) button("+ Add page", () -> askText("New page", "", 40, name -> {
            layout.pages.add(new Layout.Page(name));
            pageIndex = layout.pages.size() - 1;
            screen = PAGE;
            save();
        }));

        section("Look and feel");
        button("Handle, edges and panel size", () -> { screen = LOOK; render(); });

        section("Start automatically");
        toggle("Start after a restart or app update", layout.autoStart, on -> { layout.autoStart = on; prefs.save(layout); });
        text("Only if the panel was running. On OnePlus and other ColorOS phones, also turn on auto launch for "
                + "Edge Panel in its battery settings, or the phone may block this.", 13);

        section("Optional permissions");
        boolean accessibility = PanelAccessibility.enabled(this);
        button("Accessibility: " + (accessibility ? "on" : "off") + " · for the Home, Back, Recent apps, Screenshot and Lock tools",
                () -> tryStart(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        boolean system = Settings.System.canWrite(this);
        button("Modify system settings: " + (system ? "allowed" : "not allowed") + " · for the Brightness and Auto-rotate tools",
                () -> tryStart(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + getPackageName()))));

        section("Backup");
        button("Back up layout", () -> {
            try {
                pendingExport = new SettingsBackup(layout).encode();
                openPicker(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/json").putExtra(Intent.EXTRA_TITLE, "EdgePanel-settings.json"), EXPORT);
            } catch (JSONException | IllegalArgumentException error) {
                showFileError(error);
            }
        });
        button("Restore layout", () -> openPicker(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"application/json", "text/plain", "application/octet-stream"}), IMPORT));
        button("App battery settings", () -> tryStart(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName()))));
        text("Swipe inward from the edge handle, or tap it. Tap outside the panel, press Back or tap Close to dismiss it. "
                + "Long-press an app in the panel to open it in a pop-up window.", 15);
        String error = prefs.values.getString("last_error", "None recorded");
        text("Last service error\n" + error, 13);
        button("Clear last error", () -> { prefs.values.edit().remove("last_error").apply(); render(); });
    }

    private void renderPage() {
        Layout.Page page = layout.pages.get(pageIndex);
        button("‹ All settings", this::goUp);
        text(page.name, 26);
        button("Rename page", () -> askText("Rename page", page.name, 40, name -> { page.name = name; save(); }));
        if (layout.pages.size() > 1) {
            if (pageIndex > 0) button("Move page earlier", () -> movePage(-1));
            if (pageIndex < layout.pages.size() - 1) button("Move page later", () -> movePage(1));
            button("Delete page", () -> new AlertDialog.Builder(this).setTitle("Delete " + page.name + "?")
                    .setMessage("Its " + page.items.size() + " items will be removed from the panel.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete", (dialog, which) -> {
                        layout.pages.remove(pageIndex);
                        pageIndex = 0;
                        screen = HOME;
                        save();
                    }).show());
        }
        section("Items · tap one to change it");
        itemList(page.items, false);
        section("Add to this page");
        addButtons(page.items, false);
    }

    private void renderFolder() {
        Layout.Item folder = openFolder();
        button("‹ Back to " + layout.pages.get(pageIndex).name, this::goUp);
        text(folder.label + " (folder)", 26);
        button("Rename folder", () -> askText("Rename folder", folder.label, 100, name -> { folder.label = name; save(); }));
        section("Items · tap one to change it");
        itemList(folder.items, true);
        section("Add to this folder");
        addButtons(folder.items, true);
    }

    private void renderLook() {
        button("‹ All settings", this::goUp);
        text("Look and feel", 26);

        section("Edges");
        LinearLayout edges = new LinearLayout(this);
        String[][] choices = {{Layout.LEFT, "Left"}, {Layout.RIGHT, "Right"}, {Layout.BOTH, "Both"}};
        for (String[] choice : choices) {
            Button option = new Button(this);
            option.setAllCaps(false);
            option.setText((choice[0].equals(layout.edge) ? "✓ " : "") + choice[1]);
            option.setOnClickListener(v -> { layout.edge = choice[0]; save(); });
            edges.addView(option, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        }
        body.addView(edges);

        section("Handle");
        text("Color", 15);
        LinearLayout swatches = new LinearLayout(this);
        for (String color : SWATCHES) {
            View swatch = new View(this);
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(Color.parseColor(color));
            circle.setStroke(dp(color.equalsIgnoreCase(layout.handleColor) ? 3 : 1),
                    color.equalsIgnoreCase(layout.handleColor) ? Color.WHITE : Color.GRAY);
            swatch.setBackground(circle);
            swatch.setContentDescription("Handle color " + color + (color.equalsIgnoreCase(layout.handleColor) ? ", selected" : ""));
            swatch.setOnClickListener(v -> { layout.handleColor = color; save(); });
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(36), dp(36));
            size.setMargins(0, dp(4), dp(10), dp(4));
            swatches.addView(swatch, size);
        }
        HorizontalScrollView swatchScroll = new HorizontalScrollView(this);
        swatchScroll.addView(swatches);
        body.addView(swatchScroll);
        slider("Opacity", "%", 0, 100, layout.handleOpacity, value -> layout.handleOpacity = value);
        text("At 0% the handle is invisible but still works.", 13);
        slider("Width", " dp", 4, 40, layout.handleWidth, value -> layout.handleWidth = value);
        slider("Height", " dp", 40, 320, layout.handleHeight, value -> layout.handleHeight = value);
        slider("Position from the top", "%", 5, 95, layout.handlePosition, value -> layout.handlePosition = value);
        toggle("Hide in full-screen apps, like videos (experimental)", layout.hideInFullscreen,
                on -> { layout.hideInFullscreen = on; prefs.save(layout); });
        toggle("Hide while the keyboard is open (experimental)", layout.hideWithKeyboard,
                on -> { layout.hideWithKeyboard = on; prefs.save(layout); });
        toggle("Vibrate when the panel opens", layout.haptics, on -> { layout.haptics = on; prefs.save(layout); });

        section("Panel");
        slider("Columns", "", 1, 5, layout.columns, value -> layout.columns = value);
        slider("Icon size", " dp", 32, 72, layout.iconSize, value -> layout.iconSize = value);
        toggle("Show names under icons", layout.labels, on -> { layout.labels = on; prefs.save(layout); });

        button("Reset look to defaults", () -> {
            Layout defaults = new Layout();
            layout.edge = defaults.edge;
            layout.handleColor = defaults.handleColor;
            layout.handleOpacity = defaults.handleOpacity;
            layout.handleWidth = defaults.handleWidth;
            layout.handleHeight = defaults.handleHeight;
            layout.handlePosition = defaults.handlePosition;
            layout.hideInFullscreen = defaults.hideInFullscreen;
            layout.hideWithKeyboard = defaults.hideWithKeyboard;
            layout.haptics = defaults.haptics;
            layout.columns = defaults.columns;
            layout.iconSize = defaults.iconSize;
            layout.labels = defaults.labels;
            save();
        });
    }

    private Layout.Item openFolder() {
        if (pageIndex >= layout.pages.size()) return null;
        List<Layout.Item> items = layout.pages.get(pageIndex).items;
        if (folderIndex < 0 || folderIndex >= items.size()) return null;
        Layout.Item item = items.get(folderIndex);
        return Layout.Item.FOLDER.equals(item.type) ? item : null;
    }

    /** Where new items from a picker or another app's screen go: the open folder, or else the open page. */
    private List<Layout.Item> target() {
        Layout.Item folder = screen == FOLDER ? openFolder() : null;
        if (folder != null) return folder.items;
        return layout.pages.get(Math.min(pageIndex, layout.pages.size() - 1)).items;
    }

    private boolean targetIsFolder() { return screen == FOLDER && openFolder() != null; }

    private void goUp() {
        screen = screen == FOLDER ? PAGE : HOME;
        folderIndex = -1;
        render();
    }

    private void updateBackHandling() {
        if (Build.VERSION.SDK_INT < 33) return;
        boolean wanted = screen != HOME;
        if (wanted && back == null) {
            back = BackCallbacks.register(getOnBackInvokedDispatcher(), this::goUp);
        } else if (!wanted && back != null) {
            back.unregister();
            back = null;
        }
    }

    /** Android 12 and older still send the Back key; newer versions use the callback above. */
    @Override public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK && screen != HOME && !event.isCanceled()) {
            goUp();
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    private void save() {
        prefs.save(layout);
        render();
    }

    private void movePage(int delta) {
        int destination = pageIndex + delta;
        if (destination < 0 || destination >= layout.pages.size()) return;
        Collections.swap(layout.pages, pageIndex, destination);
        pageIndex = destination;
        save();
    }

    // ---- Items --------------------------------------------------------------------------------

    private void itemList(List<Layout.Item> items, boolean inFolder) {
        if (items.isEmpty()) text("Nothing here yet.", 15);
        for (int i = 0; i < items.size(); i++) {
            final int index = i;
            button((i + 1) + ". " + describe(items.get(i)), () -> itemMenu(items, index, inFolder));
        }
    }

    private String describe(Layout.Item item) {
        PackageManager packages = getPackageManager();
        switch (item.type) {
            case Layout.Item.APP: return AppCatalog.label(packages, item.component) + (item.popup ? " · pop-up" : "");
            case Layout.Item.PAIR:
                return AppCatalog.label(packages, item.component) + " + " + AppCatalog.label(packages, item.second) + " · app pair";
            case Layout.Item.CONTACT:
                return item.label + " · " + (Layout.Item.CALL.equals(item.action) ? "call"
                        : Layout.Item.MESSAGE.equals(item.action) ? "text" : "dialer");
            case Layout.Item.WEB: return item.label + " · link";
            case Layout.Item.SHORTCUT: return item.label + " · shortcut";
            case Layout.Item.TOOL: {
                Tools.Tool tool = Tools.find(item.tool);
                return (tool == null ? item.tool : tool.label) + " · tool";
            }
            case Layout.Item.FOLDER: return item.label + " · folder, " + item.items.size() + (item.items.size() == 1 ? " item" : " items");
            case Layout.Item.WIDGET: return item.label + " · widget";
            default: return item.type;
        }
    }

    private void itemMenu(List<Layout.Item> items, int index, boolean inFolder) {
        Layout.Item item = items.get(index);
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        if (Layout.Item.FOLDER.equals(item.type)) {
            labels.add("Open folder");
            actions.add(() -> { folderIndex = index; screen = FOLDER; render(); });
        }
        if (index > 0) { labels.add("Move up"); actions.add(() -> moveItem(items, index, -1)); }
        if (index < items.size() - 1) { labels.add("Move down"); actions.add(() -> moveItem(items, index, 1)); }
        if (Layout.Item.APP.equals(item.type)) {
            labels.add(item.popup ? "Open full screen instead of a pop-up" : "Open in a pop-up window (experimental)");
            actions.add(() -> { item.popup = !item.popup; save(); });
        }
        if (Layout.Item.CONTACT.equals(item.type)) {
            labels.add("Change what tapping does");
            actions.add(() -> chooseContactAction(item, false));
        }
        if (Layout.Item.FOLDER.equals(item.type)) {
            labels.add("Rename folder");
            actions.add(() -> askText("Rename folder", item.label, 100, name -> { item.label = name; save(); }));
        }
        if (Layout.Item.WIDGET.equals(item.type)) {
            labels.add("Change height");
            actions.add(() -> chooseWidgetHeight(item));
        }
        List<Layout.Item> pageItems = layout.pages.get(pageIndex).items;
        if (!inFolder && item.fitsInFolder() && hasFolder(pageItems)) {
            labels.add("Move into a folder");
            actions.add(() -> moveIntoFolder(pageItems, index));
        }
        if (inFolder) {
            labels.add("Move out of the folder");
            actions.add(() -> {
                if (!canAdd(pageItems, 1, false)) return;
                items.remove(index);
                pageItems.add(Math.min(folderIndex + 1, pageItems.size()), item);
                save();
            });
        }
        labels.add("Remove");
        actions.add(() -> {
            if (Layout.Item.FOLDER.equals(item.type) && !item.items.isEmpty()) {
                new AlertDialog.Builder(this).setTitle("Remove " + item.label + "?")
                        .setMessage("The folder and its " + item.items.size() + " items will be removed.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Remove", (dialog, which) -> { items.remove(index); save(); }).show();
            } else {
                items.remove(index);
                save();
            }
        });
        new AlertDialog.Builder(this).setTitle(describe(item))
                .setItems(labels.toArray(new String[0]), (dialog, which) -> actions.get(which).run()).show();
    }

    private void moveItem(List<Layout.Item> items, int index, int delta) {
        int destination = index + delta;
        if (destination < 0 || destination >= items.size()) return;
        Collections.swap(items, index, destination);
        save();
    }

    private boolean hasFolder(List<Layout.Item> items) {
        for (Layout.Item item : items) if (Layout.Item.FOLDER.equals(item.type)) return true;
        return false;
    }

    private void moveIntoFolder(List<Layout.Item> pageItems, int index) {
        Layout.Item moving = pageItems.get(index);
        List<Layout.Item> folders = new ArrayList<>();
        for (Layout.Item item : pageItems) if (Layout.Item.FOLDER.equals(item.type)) folders.add(item);
        String[] names = new String[folders.size()];
        for (int i = 0; i < names.length; i++) names[i] = folders.get(i).label;
        new AlertDialog.Builder(this).setTitle("Move into").setItems(names, (dialog, which) -> {
            Layout.Item folder = folders.get(which);
            if (!canAdd(folder.items, 1, true)) return;
            pageItems.remove(moving);
            folder.items.add(moving);
            save();
        }).show();
    }

    private boolean canAdd(List<Layout.Item> items, int count, boolean inFolder) {
        int limit = inFolder ? Layout.MAX_FOLDER_ITEMS : Layout.MAX_ITEMS;
        if (items.size() + count <= limit) return true;
        toast("That would be more than " + limit + " items here");
        return false;
    }

    private void addButtons(List<Layout.Item> items, boolean inFolder) {
        button("+ Apps", () -> pickApps(items));
        button("+ App pair (experimental split screen)", () -> pickPair(items));
        button("+ Contact", () -> {
            if (!canAdd(items, 1, inFolder)) return;
            if (!tryStartForResult(new Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI), CONTACT)) {
                toast("No contacts app is available");
            }
        });
        button("+ Website or app link", () -> addWebsite(items));
        button("+ App shortcut", this::pickShortcut);
        button("+ Quick tools", () -> pickTools(items));
        if (!inFolder) {
            button("+ Folder", () -> askText("New folder", "", 100, name -> {
                if (!canAdd(items, 1, false)) return;
                Layout.Item folder = new Layout.Item(Layout.Item.FOLDER);
                folder.label = name;
                items.add(folder);
                folderIndex = items.size() - 1;
                screen = FOLDER;
                save();
            }));
            button("+ Widget", this::pickWidget);
        }
    }

    private void pickApps(List<Layout.Item> items) {
        List<AppCatalog.Entry> entries = AppCatalog.load(this);
        List<String> labels = new ArrayList<>();
        Set<String> catalog = new HashSet<>();
        Set<Integer> already = new LinkedHashSet<>();
        Set<String> present = new HashSet<>();
        for (Layout.Item item : items) if (Layout.Item.APP.equals(item.type)) present.add(item.component);
        for (int i = 0; i < entries.size(); i++) {
            labels.add(entries.get(i).label);
            catalog.add(entries.get(i).component);
            if (present.contains(entries.get(i).component)) already.add(i);
        }
        searchable("Choose apps", labels, true, already, picked -> {
            Set<String> keep = new HashSet<>();
            for (int index : picked) keep.add(entries.get(index).component);
            List<Layout.Item> updated = new ArrayList<>(items);
            // Unchecking removes an app. Pins for apps that aren't installed right now stay until removed on purpose.
            updated.removeIf(item -> Layout.Item.APP.equals(item.type) && catalog.contains(item.component)
                    && !keep.contains(item.component));
            for (int index : picked) {
                String component = entries.get(index).component;
                if (!present.contains(component)) updated.add(Layout.Item.app(component));
            }
            if (!canAdd(updated, 0, items != layout.pages.get(pageIndex).items)) return;
            items.clear();
            items.addAll(updated);
            save();
        });
    }

    private void pickPair(List<Layout.Item> items) {
        List<AppCatalog.Entry> entries = AppCatalog.load(this);
        List<String> labels = new ArrayList<>();
        for (AppCatalog.Entry entry : entries) labels.add(entry.label);
        searchable("First app (top or left)", labels, false, Collections.emptySet(), first ->
                searchable("Second app (bottom or right)", labels, false, Collections.emptySet(), second -> {
                    if (!canAdd(items, 1, items != layout.pages.get(pageIndex).items)) return;
                    Layout.Item pair = new Layout.Item(Layout.Item.PAIR);
                    pair.component = entries.get(first.get(0)).component;
                    pair.second = entries.get(second.get(0)).component;
                    items.add(pair);
                    save();
                }));
    }

    private void addWebsite(List<Layout.Item> items) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        EditText name = new EditText(this);
        name.setHint("Name");
        name.setSingleLine(true);
        EditText address = new EditText(this);
        address.setHint("Address, like example.com or wa.me/15551234567");
        address.setSingleLine(true);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        box.addView(name);
        box.addView(address);
        new AlertDialog.Builder(this).setTitle("Add a website or app link").setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Add", (dialog, which) -> {
                    String url = address.getText().toString().trim();
                    if (!url.toLowerCase(Locale.ROOT).matches("https?://.*")) url = "https://" + url;
                    if (url.length() > 2048 || !Layout.isWebAddress(url)) {
                        toast("Enter a web address");
                        return;
                    }
                    if (!canAdd(items, 1, targetIsFolder())) return;
                    String label = name.getText().toString().trim();
                    if (label.isEmpty()) label = Uri.parse(url).getHost() == null ? url : Uri.parse(url).getHost();
                    Layout.Item web = new Layout.Item(Layout.Item.WEB);
                    web.label = shorten(label, 100);
                    web.url = url;
                    items.add(web);
                    save();
                }).show();
    }

    private void pickTools(List<Layout.Item> items) {
        List<Tools.Tool> tools = Tools.ALL;
        String[] labels = new String[tools.size()];
        boolean[] checked = new boolean[tools.size()];
        Set<String> present = new HashSet<>();
        for (Layout.Item item : items) if (Layout.Item.TOOL.equals(item.type)) present.add(item.tool);
        for (int i = 0; i < tools.size(); i++) {
            Tools.Tool tool = tools.get(i);
            labels[i] = tool.label + (tool.needs == Tools.ACCESSIBILITY ? " (needs Accessibility)"
                    : tool.needs == Tools.SYSTEM_SETTINGS ? " (needs Modify system settings)" : "");
            checked[i] = present.contains(tool.id);
        }
        new AlertDialog.Builder(this).setTitle("Quick tools")
                .setMultiChoiceItems(labels, checked, (dialog, which, on) -> checked[which] = on)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (dialog, which) -> {
                    Set<String> keep = new HashSet<>();
                    for (int i = 0; i < tools.size(); i++) if (checked[i]) keep.add(tools.get(i).id);
                    List<Layout.Item> updated = new ArrayList<>(items);
                    updated.removeIf(item -> Layout.Item.TOOL.equals(item.type) && !keep.contains(item.tool));
                    for (Tools.Tool tool : tools) {
                        if (keep.contains(tool.id) && !present.contains(tool.id)) updated.add(Layout.Item.tool(tool.id));
                    }
                    if (!canAdd(updated, 0, targetIsFolder())) return;
                    items.clear();
                    items.addAll(updated);
                    save();
                    offerToolPermissions();
                }).show();
    }

    private void offerToolPermissions() {
        if (layout.usesTool(Tools.ACCESSIBILITY) && !PanelAccessibility.enabled(this)) {
            new AlertDialog.Builder(this).setTitle("Turn on Accessibility?")
                    .setMessage("Home, Back, Recent apps, Screenshot, Lock screen and similar tools press those buttons "
                            + "through Android's Accessibility service. Edge Panel's service doesn't read your screen. "
                            + "If the switch is greyed out, open Edge Panel's App info, tap ⋮, then Allow restricted settings.")
                    .setNegativeButton("Not now", null)
                    .setPositiveButton("Open settings", (dialog, which) -> tryStart(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))
                    .show();
        } else if (layout.usesTool(Tools.SYSTEM_SETTINGS) && !Settings.System.canWrite(this)) {
            new AlertDialog.Builder(this).setTitle("Allow Modify system settings?")
                    .setMessage("Brightness, Auto brightness and Auto-rotate need permission to change those settings.")
                    .setNegativeButton("Not now", null)
                    .setPositiveButton("Open settings", (dialog, which) -> tryStart(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                            Uri.parse("package:" + getPackageName()))))
                    .show();
        }
    }

    // ---- Contacts -----------------------------------------------------------------------------

    private void readContact(Uri uri) {
        if (uri == null) return;
        fileWork.execute(() -> {
            String name = null, number = null;
            String[] columns = {ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER};
            try (Cursor cursor = getContentResolver().query(uri, columns, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    name = cursor.getString(0);
                    number = cursor.getString(1);
                }
            } catch (RuntimeException error) {
                number = null;
            }
            String digits = number == null ? "" : number.replaceAll("[^0-9+*#(),;. \\-]", "").trim();
            String label = name == null || name.trim().isEmpty() ? digits : name.trim();
            fileResult(() -> {
                if (digits.isEmpty() || digits.length() > 64) {
                    toast("That contact has no phone number Edge Panel can use");
                    return;
                }
                Layout.Item contact = new Layout.Item(Layout.Item.CONTACT);
                contact.label = shorten(label, 100);
                contact.number = digits;
                chooseContactAction(contact, true);
            });
        });
    }

    private void chooseContactAction(Layout.Item contact, boolean isNew) {
        String[] choices = {"Open the dialer with the number", "Call right away (asks for phone permission)", "Start a text message"};
        String[] actions = {Layout.Item.DIAL, Layout.Item.CALL, Layout.Item.MESSAGE};
        new AlertDialog.Builder(this).setTitle(contact.label)
                .setItems(choices, (dialog, which) -> {
                    contact.action = actions[which];
                    if (isNew) {
                        List<Layout.Item> items = target();
                        if (!canAdd(items, 1, targetIsFolder())) return;
                        items.add(contact);
                    }
                    save();
                    if (Layout.Item.CALL.equals(contact.action)
                            && checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(new String[] {Manifest.permission.CALL_PHONE}, CALL_PERMISSION);
                    }
                }).show();
    }

    // ---- App shortcuts ------------------------------------------------------------------------

    private void pickShortcut() {
        PackageManager packages = getPackageManager();
        List<ResolveInfo> creators = new ArrayList<>(packages.queryIntentActivities(new Intent(Intent.ACTION_CREATE_SHORTCUT), 0));
        if (creators.isEmpty()) {
            toast("No apps on this phone offer shortcuts to other apps");
            return;
        }
        Collator collator = Collator.getInstance();
        List<String> labels = new ArrayList<>();
        creators.sort((a, b) -> collator.compare(shortcutLabel(packages, a), shortcutLabel(packages, b)));
        for (ResolveInfo creator : creators) labels.add(shortcutLabel(packages, creator));
        searchable("Add an app shortcut", labels, false, Collections.emptySet(), picked -> {
            ActivityInfo info = creators.get(picked.get(0)).activityInfo;
            Intent ask = new Intent(Intent.ACTION_CREATE_SHORTCUT).setComponent(new ComponentName(info.packageName, info.name));
            if (!tryStartForResult(ask, SHORTCUT)) toast("That app didn't open its shortcut screen");
        });
    }

    private String shortcutLabel(PackageManager packages, ResolveInfo creator) {
        String shortcut = creator.loadLabel(packages).toString();
        String app = creator.activityInfo.applicationInfo.loadLabel(packages).toString();
        return shortcut.equals(app) ? shortcut : shortcut + " (" + app + ")";
    }

    @SuppressWarnings("deprecation")
    private void addShortcut(Intent data) {
        Intent target = data.getParcelableExtra(Intent.EXTRA_SHORTCUT_INTENT);
        if (target == null) {
            toast(data.hasExtra(LauncherApps.EXTRA_PIN_ITEM_REQUEST)
                    ? "That app only gives this shortcut to your home screen app, so Edge Panel can't add it"
                    : "That app didn't return a shortcut");
            return;
        }
        String uri = target.toUri(Intent.URI_INTENT_SCHEME);
        if (uri.length() > 4096) {
            toast("That shortcut is too long to save");
            return;
        }
        Drawable icon = null;
        Bitmap bitmap = data.getParcelableExtra(Intent.EXTRA_SHORTCUT_ICON);
        if (bitmap != null) {
            icon = new BitmapDrawable(getResources(), bitmap);
        } else {
            Intent.ShortcutIconResource resource = data.getParcelableExtra(Intent.EXTRA_SHORTCUT_ICON_RESOURCE);
            if (resource != null) {
                try {
                    Resources resources = getPackageManager().getResourcesForApplication(resource.packageName);
                    int id = resources.getIdentifier(resource.resourceName, null, null);
                    if (id != 0) icon = resources.getDrawable(id, null);
                } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
                    // A letter icon is drawn instead.
                }
            }
        }
        String name = data.getStringExtra(Intent.EXTRA_SHORTCUT_NAME);
        Layout.Item shortcut = new Layout.Item(Layout.Item.SHORTCUT);
        shortcut.label = shorten(name == null || name.trim().isEmpty() ? "Shortcut" : name.trim(), 100);
        shortcut.intent = uri;
        shortcut.icon = Icons.encode(icon);
        List<Layout.Item> items = target();
        if (!canAdd(items, 1, targetIsFolder())) return;
        items.add(shortcut);
        save();
    }

    // ---- Widgets ------------------------------------------------------------------------------

    private void pickWidget() {
        if (!canAdd(layout.pages.get(pageIndex).items, 1, false)) return;
        AppWidgetManager manager = AppWidgetManager.getInstance(this);
        PackageManager packages = getPackageManager();
        List<AppWidgetProviderInfo> providers = new ArrayList<>();
        for (AppWidgetProviderInfo info : manager.getInstalledProvidersForProfile(android.os.Process.myUserHandle())) {
            if ((info.widgetCategory & AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN) != 0) providers.add(info);
        }
        if (providers.isEmpty()) {
            toast("No widgets are available");
            return;
        }
        Collator collator = Collator.getInstance();
        providers.sort((a, b) -> collator.compare(widgetLabel(packages, a), widgetLabel(packages, b)));
        List<String> labels = new ArrayList<>();
        for (AppWidgetProviderInfo info : providers) labels.add(widgetLabel(packages, info));
        searchable("Add a widget", labels, false, Collections.emptySet(), picked -> bindWidget(providers.get(picked.get(0))));
    }

    private String widgetLabel(PackageManager packages, AppWidgetProviderInfo info) {
        String widget = info.loadLabel(packages);
        try {
            String app = packages.getApplicationLabel(packages.getApplicationInfo(info.provider.getPackageName(), 0)).toString();
            return widget.equals(app) ? widget : widget + " (" + app + ")";
        } catch (PackageManager.NameNotFoundException error) {
            return widget;
        }
    }

    private void bindWidget(AppWidgetProviderInfo info) {
        releasePendingWidget();
        int id = new AppWidgetHost(getApplicationContext(), PanelPreferences.WIDGET_HOST).allocateAppWidgetId();
        pendingWidget = id;
        if (AppWidgetManager.getInstance(this).bindAppWidgetIdIfAllowed(id, info.provider)) {
            configureWidget();
            return;
        }
        // Android asks the person once whether Edge Panel may show this app's widgets.
        Intent ask = new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider);
        if (!tryStartForResult(ask, BIND_WIDGET)) {
            releasePendingWidget();
            toast("This phone didn't allow adding the widget");
        }
    }

    private void configureWidget() {
        if (pendingWidget < 0) return;
        AppWidgetProviderInfo info = AppWidgetManager.getInstance(this).getAppWidgetInfo(pendingWidget);
        if (info == null) {
            releasePendingWidget();
            toast("The widget couldn't be added");
            return;
        }
        if (info.configure != null) {
            try {
                new AppWidgetHost(getApplicationContext(), PanelPreferences.WIDGET_HOST)
                        .startAppWidgetConfigureActivityForResult(this, pendingWidget, 0, CONFIGURE_WIDGET, null);
                return;
            } catch (RuntimeException error) {
                // Some widgets still work without their setup screen; add it anyway.
            }
        }
        addWidget();
    }

    private void addWidget() {
        if (pendingWidget < 0) return;
        AppWidgetProviderInfo info = AppWidgetManager.getInstance(this).getAppWidgetInfo(pendingWidget);
        if (info == null) {
            releasePendingWidget();
            return;
        }
        Layout.Item widget = new Layout.Item(Layout.Item.WIDGET);
        widget.widgetId = pendingWidget;
        widget.provider = info.provider.flattenToString();
        widget.label = shorten(info.loadLabel(getPackageManager()), 100);
        int minimum = Math.round(info.minHeight / getResources().getDisplayMetrics().density);
        widget.height = Math.max(60, Math.min(400, minimum + 24));
        pendingWidget = -1;
        layout.pages.get(pageIndex).items.add(widget);
        save();
    }

    private void releasePendingWidget() {
        if (pendingWidget >= 0) PanelPreferences.releaseWidget(this, pendingWidget);
        pendingWidget = -1;
    }

    private void chooseWidgetHeight(Layout.Item widget) {
        String[] names = {"Small (120 dp)", "Medium (180 dp)", "Large (260 dp)", "Extra large (360 dp)"};
        int[] heights = {120, 180, 260, 360};
        new AlertDialog.Builder(this).setTitle("Widget height")
                .setItems(names, (dialog, which) -> { widget.height = heights[which]; save(); }).show();
    }

    // ---- Panel service ------------------------------------------------------------------------

    private void startPanel() {
        if (!Settings.canDrawOverlays(this)) {
            toast("Allow display over other apps first");
            return;
        }
        prefs.setEnabled(true);
        try {
            startForegroundService(new Intent(this, OverlayService.class));
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, NOTIFY_PERMISSION);
            }
            body.postDelayed(() -> { if (!isFinishing() && !isDestroyed()) render(); }, 400);
        } catch (RuntimeException e) {
            prefs.setEnabled(false);
            prefs.recordError(e.getClass().getSimpleName() + ": " + e.getMessage());
            render();
        }
    }

    // ---- Backup and other screens -------------------------------------------------------------

    private void openPicker(Intent intent, int request) {
        if (!tryStartForResult(intent, request)) toast("No file picker is available on this phone");
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        layout = prefs.layout();
        if (request == BIND_WIDGET) {
            if (result == RESULT_OK) configureWidget(); else releasePendingWidget();
            return;
        }
        if (request == CONFIGURE_WIDGET) {
            if (result == RESULT_OK) addWidget(); else releasePendingWidget();
            return;
        }
        if (result != RESULT_OK || data == null) return;
        if (request == CONTACT) {
            readContact(data.getData());
        } else if (request == SHORTCUT) {
            addShortcut(data);
        } else if (request == EXPORT && data.getData() != null) {
            Uri uri = data.getData();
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
                fileResult(() -> toast("Backup saved"));
            });
        } else if (request == IMPORT && data.getData() != null) {
            Uri uri = data.getData();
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
        Layout restored = backup.layout;
        String edge = Layout.BOTH.equals(restored.edge) ? "both edges" : "the " + restored.edge + " edge";
        int pages = restored.pages.size();
        new AlertDialog.Builder(this).setTitle("Restore this layout?")
                .setMessage(restored.itemCount() + " items on " + pages + (pages == 1 ? " page" : " pages") + ", on " + edge
                        + ". This replaces your current layout. Backups don't include widgets, so add those again afterwards. "
                        + "The panel will stop until you tap Start again.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Restore", (dialog, which) -> {
                    prefs.setEnabled(false);
                    stopService(new Intent(this, OverlayService.class));
                    fileWork.execute(() -> {
                        boolean saved = prefs.restore(restored);
                        fileResult(() -> {
                            screen = HOME;
                            render();
                            toast(saved ? "Layout restored. Tap Start when ready."
                                    : "Could not finish saving. Check your layout before restarting.");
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
        state.putInt("pending_widget", pendingWidget);
        state.putInt("screen", screen);
        state.putInt("page", pageIndex);
        state.putInt("folder", folderIndex);
    }

    @Override protected void onDestroy() {
        if (back != null && Build.VERSION.SDK_INT >= 33) back.unregister();
        fileWork.shutdown();
        super.onDestroy();
    }

    // ---- Small building blocks ----------------------------------------------------------------

    private interface Picked { void done(List<Integer> indexes); }

    /** A list dialog with a search box. Multiple choice returns the checked rows in the order they were chosen. */
    private void searchable(String title, List<String> labels, boolean multiple, Set<Integer> initiallyChecked, Picked done) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        EditText search = new EditText(this);
        search.setHint("Search");
        search.setSingleLine(true);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        box.addView(search);
        box.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(360)));
        Set<Integer> checked = new LinkedHashSet<>(initiallyChecked);
        AlertDialog[] dialog = new AlertDialog[1];
        Runnable fill = () -> {
            list.removeAllViews();
            String query = search.getText().toString().trim().toLowerCase(Locale.getDefault());
            for (int i = 0; i < labels.size(); i++) {
                if (!query.isEmpty() && !labels.get(i).toLowerCase(Locale.getDefault()).contains(query)) continue;
                final int index = i;
                if (multiple) {
                    CheckBox row = new CheckBox(this);
                    row.setText(labels.get(i));
                    row.setMinHeight(dp(48));
                    row.setChecked(checked.contains(i));
                    row.setOnCheckedChangeListener((view, on) -> { if (on) checked.add(index); else checked.remove(index); });
                    list.addView(row);
                } else {
                    TextView row = new TextView(this);
                    row.setText(labels.get(i));
                    row.setTextSize(16);
                    row.setTextColor(Color.WHITE);
                    row.setMinHeight(dp(48));
                    row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                    row.setOnClickListener(view -> {
                        if (dialog[0] != null) dialog[0].dismiss();
                        done.done(Collections.singletonList(index));
                    });
                    list.addView(row);
                }
            }
            if (list.getChildCount() == 0) {
                TextView none = new TextView(this);
                none.setText("No matches");
                none.setPadding(0, dp(12), 0, dp(12));
                list.addView(none);
            }
        };
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable text) { fill.run(); }
        });
        fill.run();
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle(title).setView(box).setNegativeButton("Cancel", null);
        if (multiple) builder.setPositiveButton("Save", (d, which) -> done.done(new ArrayList<>(checked)));
        dialog[0] = builder.show();
    }

    private void askText(String title, String initial, int max, Consumer<String> done) {
        EditText input = new EditText(this);
        input.setText(initial);
        input.setSingleLine(true);
        input.setSelection(initial.length());
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(20), dp(8), dp(20), 0);
        wrap.addView(input);
        new AlertDialog.Builder(this).setTitle(title).setView(wrap)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (dialog, which) -> {
                    String value = input.getText().toString().trim();
                    if (!value.isEmpty()) done.accept(shorten(value, max));
                }).show();
    }

    private void slider(String name, String unit, int min, int max, int value, IntConsumer change) {
        TextView label = text(name + ": " + value + unit, 15);
        SeekBar bar = new SeekBar(this);
        bar.setMin(min);
        bar.setMax(max);
        bar.setProgress(value);
        bar.setContentDescription(name);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                label.setText(name + ": " + progress + unit);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) { }
            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                change.accept(seekBar.getProgress());
                prefs.save(layout);
            }
        });
        body.addView(bar);
    }

    private void toggle(String label, boolean value, Consumer<Boolean> change) {
        Switch view = new Switch(this);
        view.setText(label);
        view.setTextColor(Color.WHITE);
        view.setPadding(0, dp(12), 0, dp(12));
        view.setChecked(value);
        view.setOnCheckedChangeListener((button, on) -> change.accept(on));
        body.addView(view);
    }

    private boolean tryStart(Intent intent) {
        try {
            startActivity(intent);
            return true;
        } catch (RuntimeException error) {
            return false;
        }
    }

    private boolean tryStartForResult(Intent intent, int request) {
        try {
            startActivityForResult(intent, request);
            return true;
        } catch (RuntimeException error) {
            return false;
        }
    }

    private static String shorten(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    private void toast(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private TextView text(String value, int size) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextColor(Color.WHITE);
        view.setTextSize(size);
        view.setPadding(0, dp(10), 0, dp(10));
        body.addView(view);
        return view;
    }

    private void section(String title) {
        TextView view = text(title, 18);
        view.setPadding(0, dp(24), 0, dp(6));
        view.setTypeface(null, android.graphics.Typeface.BOLD);
    }

    private void button(String label, Runnable action) {
        Button view = new Button(this);
        view.setText(label);
        view.setAllCaps(false);
        view.setOnClickListener(v -> action.run());
        body.addView(view, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }
}
