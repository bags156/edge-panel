package dev.bags156.edgepanel;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.app.StatusBarManager;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.PowerManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import org.json.JSONException;

/** Settings, in Message Center's style: grouped rows, bottom sheets, and a live preview of the panel. */
public final class MainActivity extends Activity {
    static final String RESTART = "dev.bags156.edgepanel.RESTART";
    /** Turns the panel on and opens it over whatever is underneath. */
    static final String SHOW = "dev.bags156.edgepanel.SHOW_PANEL";
    /** Opens settings at a page, by its id: the panel's Edit button sends the page that's showing. */
    static final String EDIT_PAGE = "dev.bags156.edgepanel.EDIT_PAGE";
    /** Debug builds only: a sample layout, for emulator screenshots. */
    static final String DEMO = "dev.bags156.edgepanel.DEMO";
    /** Debug builds only: runs "Apps from a screenshot" on files/shot.png, for emulator checks. */
    static final String TEST_IMPORT = "dev.bags156.edgepanel.TEST_IMPORT";
    private static final int NOTIFY_PERMISSION = 10, CALL_PERMISSION = 11, CONTACTS_PERMISSION = 12;
    private static final int EXPORT = 20, IMPORT = 21, CONTACT = 22, SHORTCUT = 23, BIND_WIDGET = 24, CONFIGURE_WIDGET = 25, SCREENSHOT = 26;
    private static final int HOME = 0, PAGE = 1, FOLDER = 2, LOOK = 3;

    private PanelPreferences prefs;
    private Layout layout;
    private LinearLayout body;
    private ScrollView scroller;
    private FrameLayout stage;
    private int stagePage;
    private final PanelView.State stageState = new PanelView.State();
    private String shownScreen;
    private int screen = HOME, pageIndex, folderIndex = -1, importPage;
    private String pendingExport;
    private int pendingWidget = -1;
    /** Where on the page the new widget goes in place of its app, or -1 to add it at the end. */
    private int pendingReplace = -1;
    private boolean restartRequested, showRequested, testImport;
    private String openPageId;
    private BackCallbacks back;
    private final ExecutorService fileWork = Executors.newSingleThreadExecutor();
    private final ExecutorService iconWork = Executors.newSingleThreadExecutor();
    private final Map<String, Drawable> icons = new HashMap<>();
    private final Map<String, Drawable> listIcons = new ConcurrentHashMap<>();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = new PanelPreferences(this);
        if (state != null) {
            pendingExport = state.getString("pending_export");
            pendingWidget = state.getInt("pending_widget", -1);
            pendingReplace = state.getInt("pending_replace", -1);
            screen = state.getInt("screen", HOME);
            pageIndex = state.getInt("page", 0);
            folderIndex = state.getInt("folder", -1);
            importPage = state.getInt("import_page", 0);
        } else {
            take(getIntent());
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        take(intent);
    }

    private void take(Intent intent) {
        String action = intent == null ? null : intent.getAction();
        if (RESTART.equals(action)) restartRequested = true;
        if (SHOW.equals(action)) showRequested = true;
        boolean debug = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        if (DEMO.equals(action) && debug) seedDemo();
        if (TEST_IMPORT.equals(action) && debug) testImport = true;
        if (intent != null && intent.getStringExtra(EDIT_PAGE) != null) openPageId = intent.getStringExtra(EDIT_PAGE);
        // Debug builds: open straight to a screen, for emulator screenshots.
        String open = debug && intent != null ? intent.getStringExtra("screen") : null;
        if ("look".equals(open)) screen = LOOK;
        if ("page".equals(open)) { screen = PAGE; pageIndex = intent.getIntExtra("page", 0); }
    }

    @Override public void onResume() {
        super.onResume();
        render();
        fillContactPhotos(false);
        if (restartRequested) {
            restartRequested = false;
            turnOn(false);
        }
        if (showRequested) {
            showRequested = false;
            turnOn(true);
            moveTaskToBack(true);
        } else if (prefs.enabled() && !keepsRunning() && !prefs.askedToKeepRunning()) {
            // Once: without this, the phone's battery saver is quick to close the panel.
            prefs.setAskedToKeepRunning();
            askToKeepRunning();
        }
        if (testImport) {
            testImport = false;
            importPage = 0;
            diagnose = true;
            findAppsIn(Uri.fromFile(new java.io.File(getFilesDir(), "shot.png")));
        }
    }

    // ---- Screens ------------------------------------------------------------------------------

    private void render() {
        reload();
        if (openPageId != null) {
            int index = layout.pageIndex(openPageId);
            if (index >= 0) { screen = PAGE; pageIndex = index; folderIndex = -1; }
            openPageId = null;
        }
        if (pageIndex >= layout.pages.size()) {
            pageIndex = 0;
            if (screen == PAGE || screen == FOLDER) screen = HOME;
        }
        if (screen == FOLDER && openFolder() == null) screen = PAGE;
        String key = screen + ":" + pageIndex + ":" + folderIndex;
        int keepScroll = key.equals(shownScreen) && scroller != null ? scroller.getScrollY() : 0;
        shownScreen = key;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Style.BLACK);
        root.setOnApplyWindowInsetsListener(this::padForSystemBars);
        if (screen != HOME) {
            String title = screen == LOOK ? "Handle and panel" : screen == FOLDER ? openFolder().label : layout.pages.get(pageIndex).name;
            root.addView(topBar(title));
        }
        stage = null;
        if (screen == LOOK) {
            // The preview stays in view while the controls below it scroll.
            root.addView(previewStage(0, 290), stageParams());
        }
        scroller = new ScrollView(this);
        scroller.setVerticalScrollBarEnabled(false);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), screen == HOME ? dp(20) : dp(4), dp(16), dp(36));
        scroller.addView(body);
        root.addView(scroller, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);
        root.requestApplyInsets();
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
            android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime()
                    | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
        } else {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
        }
        return insets;
    }

    private void renderHome() {
        TextView title = Style.text(this, "Edge Panel", 30, Style.INK, true);
        title.setPadding(dp(4), 0, 0, 0);
        body.addView(title);
        TextView tagline = Style.text(this, "Your apps, one swipe away.", 15, Style.MUTED, false);
        tagline.setPadding(dp(4), dp(2), 0, dp(14));
        body.addView(tagline);

        boolean permission = Settings.canDrawOverlays(this);
        boolean on = prefs.enabled() && OverlayService.running;
        LinearLayout status = group(null);
        if (!permission) {
            row(status, R.drawable.ic_side, Style.RED, "Allow showing over other apps",
                    "Edge Panel needs this for the handle and the panel.", "", this::askOverlayPermission);
        }
        String side = Layout.BOTH.equals(layout.edge) ? "either edge" : "the " + layout.edge + " edge";
        toggle(status, R.drawable.ic_power, Style.GREEN, "Edge Panel", on ? "On · swipe in from " + side : "Off", on, this::setOn);
        row(status, R.drawable.ic_eye, Style.PURPLE, "Show the panel", "Opens it now, so you can see your changes.", null,
                () -> turnOn(true));
        boolean keeps = keepsRunning();
        row(status, R.drawable.ic_battery, Style.GREEN, "Keep running",
                keeps ? "Battery saver leaves Edge Panel alone. On OnePlus, locking it in recent apps helps too."
                        : "Lets the panel keep going after you close the app, and come back if it's closed.",
                keeps ? "Allowed" : "Allow", this::askToKeepRunning);
        row(status, R.drawable.ic_side, Style.AMBER, "Hide for a minute",
                "For when a site or app says to close overlays. Adds a Quick Settings tile; the notification has it too.",
                null, this::addTile);

        label("Preview");
        body.addView(previewStage(0, 340), stageParams());

        LinearLayout pages = group("Your panel");
        for (int i = 0; i < layout.pages.size(); i++) {
            Layout.Page page = layout.pages.get(i);
            final int index = i;
            row(pages, PanelView.pageSymbol(page), Style.BLUE, page.name, count(page.items.size()), "",
                    () -> { pageIndex = index; screen = PAGE; render(); });
        }
        row(pages, R.drawable.ic_image, Style.TEAL, "Add apps from a screenshot",
                "Pick a screenshot, like one of the Panels app, and Edge Panel finds those apps.", null, () -> {
                    if (layout.pages.size() == 1) importScreenshot(0);
                    else choosePage("Add them to", this::importScreenshot);
                });
        if (layout.pages.size() < Layout.MAX_PAGES) {
            row(pages, R.drawable.ic_add, Style.GRAY, "Add a page", null, null, () -> askText("New page", "", "Page name", 40, name -> {
                layout.pages.add(new Layout.Page(name));
                pageIndex = layout.pages.size() - 1;
                screen = PAGE;
                save();
            }));
        }

        LinearLayout look = group("Look");
        colorRow(look);
        row(look, R.drawable.ic_sliders, Style.PURPLE, "Handle and panel", "Side, size, position, columns and background.", "",
                () -> { screen = LOOK; render(); });

        LinearLayout behavior = group("Behavior");
        toggle(behavior, R.drawable.ic_rotate, Style.GREEN, "Start after a restart or update",
                "Only if it was on. On ColorOS, also allow auto launch in battery settings.", layout.autoStart,
                value -> { layout.autoStart = value; persist(); });
        toggle(behavior, R.drawable.ic_fullscreen, Style.ORANGE, "Hide in full-screen apps", "Videos and games. Experimental.",
                layout.hideInFullscreen, value -> { layout.hideInFullscreen = value; persist(); });
        toggle(behavior, R.drawable.ic_keyboard, Style.ORANGE, "Hide while typing", "Experimental.",
                layout.hideWithKeyboard, value -> { layout.hideWithKeyboard = value; persist(); });
        row(behavior, R.drawable.ic_side, Style.ORANGE, "Hide in these apps", hideInSummary(),
                !layout.hideIn.isEmpty() && !PanelAccessibility.enabled(this) ? "Needs Accessibility" : "",
                this::chooseHideIn);
        toggle(behavior, R.drawable.ic_vibrate, Style.PINK, "Vibrate when it opens", null,
                layout.haptics, value -> { layout.haptics = value; persist(); });

        LinearLayout permissions = group("Permissions");
        row(permissions, R.drawable.ic_accessibility, Style.BLUE, "Accessibility",
                "For the Home, Back, Recent apps, Screenshot and Lock tools, and to hide the handle in apps you choose. Reads nothing on screen.",
                PanelAccessibility.enabled(this) ? "On" : "Off", () -> tryStart(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        row(permissions, R.drawable.ic_sliders, Style.AMBER, "Modify system settings", "For the Brightness and Auto-rotate tools.",
                Settings.System.canWrite(this) ? "Allowed" : "Off",
                () -> tryStart(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + getPackageName()))));
        row(permissions, R.drawable.ic_battery, Style.GREEN, "Battery and auto launch",
                "If the handle disappears, allow background activity here.", "",
                () -> tryStart(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))));

        row(permissions, R.drawable.ic_person, Style.GREEN, "Contact photos",
                "Shows the photos of contacts you add to the panel. Reads nothing else.",
                canReadContacts() ? "On" : "Off", this::askContactPhotos);

        LinearLayout backup = group("Backup");
        row(backup, R.drawable.ic_upload, Style.BLUE, "Back up layout", "Save your pages and look to a file.", null, () -> {
            try {
                pendingExport = new SettingsBackup(layout).encode();
                if (!tryStartForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/json").putExtra(Intent.EXTRA_TITLE, "EdgePanel-settings.json"), EXPORT)) {
                    toast("No file picker is available on this phone");
                }
            } catch (JSONException | IllegalArgumentException error) {
                showFileError(error);
            }
        });
        row(backup, R.drawable.ic_download, Style.BLUE, "Restore layout", "From a backup file. Widgets aren't included.", null,
                () -> {
                    if (!tryStartForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                            .putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"application/json", "text/plain", "application/octet-stream"}), IMPORT)) {
                        toast("No file picker is available on this phone");
                    }
                });

        String error = prefs.values.getString("last_error", null);
        if (error != null) {
            LinearLayout problem = group("Last problem");
            row(problem, R.drawable.ic_info, Style.RED, error, null, "Clear",
                    () -> { prefs.values.edit().remove("last_error").apply(); render(); });
        }
        TextView help = Style.text(this, "Swipe in from the handle, or tap it. Hold the handle to drag it somewhere else. "
                + "Long-press an app in the panel to open it in a pop-up window.", 13, Style.MUTED, false);
        help.setPadding(dp(4), dp(18), dp(4), 0);
        body.addView(help);
    }

    private void renderPage() {
        Layout.Page page = layout.pages.get(pageIndex);
        body.addView(previewStage(pageIndex, 280), stageParams());
        LinearLayout items = group("On this page · tap one to change it");
        itemRows(items, page.items, false);
        if (!canReadContacts() && hasContactWithoutPhoto(page.items)) {
            row(items, R.drawable.ic_person, Style.GREEN, "Show contact photos", "Lets Edge Panel read your contacts' photos.", null,
                    this::askContactPhotos);
        }
        if (isWidgetPage()) {
            // Apps on a widgets page show as icons; say how to swap them for their widgets.
            List<String> apps = new ArrayList<>();
            for (Layout.Item item : page.items) {
                if (Layout.Item.APP.equals(item.type) && !widgetsOf(item.packageName()).isEmpty()) apps.add(describe(item));
            }
            if (!apps.isEmpty()) {
                String names = apps.size() == 1 ? apps.get(0) : String.join(", ", apps.subList(0, apps.size() - 1)) + " and " + apps.get(apps.size() - 1);
                note(items, names + (apps.size() == 1 ? " is an app" : " are apps") + " here, so " + (apps.size() == 1 ? "it shows" : "they show")
                        + " as an icon. Tap one and choose Use its widget instead.");
            }
        }
        LinearLayout add = group("Add");
        addRows(add, page.items, false);
        LinearLayout manage = group("Page");
        row(manage, R.drawable.ic_text, Style.GRAY, "Rename", null, null,
                () -> askText("Rename page", page.name, "Page name", 40, name -> { page.name = name; save(); }));
        if (pageIndex > 0) row(manage, R.drawable.ic_up, Style.GRAY, "Move earlier", null, null, () -> movePage(-1));
        if (pageIndex < layout.pages.size() - 1) row(manage, R.drawable.ic_down, Style.GRAY, "Move later", null, null, () -> movePage(1));
        if (layout.pages.size() > 1) {
            dangerRow(manage, "Delete page", () -> confirm("Delete " + page.name + "?",
                    "Its " + count(page.items.size()) + " will be removed from the panel.", "Delete", () -> {
                        layout.pages.remove(pageIndex);
                        pageIndex = 0;
                        screen = HOME;
                        save();
                    }));
        }
    }

    private void renderFolder() {
        Layout.Item folder = openFolder();
        LinearLayout items = group("In this folder · tap one to change it");
        itemRows(items, folder.items, true);
        LinearLayout add = group("Add");
        addRows(add, folder.items, true);
        LinearLayout manage = group("Folder");
        row(manage, R.drawable.ic_text, Style.GRAY, "Rename", null, null,
                () -> askText("Rename folder", folder.label, "Folder name", 100, name -> { folder.label = name; save(); }));
        dangerRow(manage, "Delete folder", () -> confirm("Delete " + folder.label + "?",
                "The folder and its " + count(folder.items.size()) + " will be removed.", "Delete", () -> {
                    layout.pages.get(pageIndex).items.remove(folderIndex);
                    folderIndex = -1;
                    screen = PAGE;
                    save();
                }));
    }

    private void renderLook() {
        LinearLayout color = group("Color");
        colorRow(color);
        row(color, R.drawable.ic_palette, Style.PINK, "Custom color", "Any color, as a hex code like #7DD3FC.", layout.handleColor,
                () -> askText("Custom color", layout.handleColor, "#RRGGBB", 7, value -> {
                    String hex = value.startsWith("#") ? value : "#" + value;
                    if (!hex.matches("#[0-9A-Fa-f]{6}")) { toast("Use six hex digits, like #7DD3FC"); return; }
                    layout.handleColor = hex.toUpperCase(Locale.ROOT);
                    save();
                }));

        LinearLayout handle = group("Handle");
        segmented(handle, "Side", new String[] {"Left", "Right", "Both"}, new String[] {Layout.LEFT, Layout.RIGHT, Layout.BOTH},
                layout.edge, value -> { layout.edge = value; save(); });
        slider(handle, "Thickness", " dp", 3, 16, layout.handleWidth, value -> layout.handleWidth = value);
        slider(handle, "Length", " dp", 32, 200, layout.handleHeight, value -> layout.handleHeight = value);
        slider(handle, "Opacity", "%", 0, 100, layout.handleOpacity, value -> layout.handleOpacity = value);
        slider(handle, "Position from the top", "%", 5, 95, layout.handlePosition, value -> layout.handlePosition = value);
        note(handle, "You can also hold the handle and drag it. At 0% opacity it's invisible but still works.");

        LinearLayout panel = group("Panel");
        segmented(panel, "Columns", new String[] {"1", "2", "3", "4", "5"}, new String[] {"1", "2", "3", "4", "5"},
                String.valueOf(layout.columns), value -> { layout.columns = Integer.parseInt(value); save(); });
        slider(panel, "Icon size", " dp", 32, 72, layout.iconSize, value -> layout.iconSize = value);
        toggle(panel, 0, 0, "Names under icons", null, layout.labels, value -> { layout.labels = value; persist(); refreshStage(); });
        segmented(panel, "Background", new String[] {"Black", "Dark gray"}, new String[] {Layout.BLACK, Layout.DARK},
                layout.background, value -> { layout.background = value; save(); });

        LinearLayout reset = group(null);
        row(reset, R.drawable.ic_rotate, Style.GRAY, "Reset to defaults", "Color, handle and panel look. Your apps stay.", null, () -> {
            Layout defaults = new Layout();
            layout.edge = defaults.edge;
            layout.handleColor = defaults.handleColor;
            layout.handleOpacity = defaults.handleOpacity;
            layout.handleWidth = defaults.handleWidth;
            layout.handleHeight = defaults.handleHeight;
            layout.handlePosition = defaults.handlePosition;
            layout.columns = defaults.columns;
            layout.iconSize = defaults.iconSize;
            layout.labels = defaults.labels;
            layout.background = defaults.background;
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
        persist();
        render();
    }

    /**
     * Reads the saved layout, but keeps the one in memory when nothing else has changed it. Open
     * sheets hold on to its pages and folders, so replacing it under them (when the screen came back
     * after a photo picker or another app, say) made their Save change a copy that was never stored.
     */
    private void reload() {
        String stored = prefs.values.getString(PanelPreferences.LAYOUT, null);
        if (layout != null && stored != null && stored.equals(loadedLayout)) return;
        layout = prefs.layout();
        loadedLayout = prefs.values.getString(PanelPreferences.LAYOUT, null);
    }

    private void persist() {
        prefs.save(layout);
        loadedLayout = prefs.values.getString(PanelPreferences.LAYOUT, null);
    }

    private void movePage(int delta) {
        int destination = pageIndex + delta;
        if (destination < 0 || destination >= layout.pages.size()) return;
        Collections.swap(layout.pages, pageIndex, destination);
        pageIndex = destination;
        save();
    }

    // ---- Live preview -------------------------------------------------------------------------

    /**
     * The panel and handle as they'll look, updated as you change things: at their real size where
     * they fit, side by side in the middle, with a tall panel fading out past {@code heightDp}.
     */
    private View previewStage(int page, int heightDp) {
        stage = new FrameLayout(this);
        stagePage = page;
        stageState.page = page;
        stageState.folder = -1;
        stage.setTag(heightDp);
        stage.setContentDescription("Preview of your panel");
        stage.post(this::refreshStage);
        return stage;
    }

    private LinearLayout.LayoutParams stageParams() {
        // Starts at its tallest so nothing jumps; refreshStage then fits it to the panel.
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp((Integer) stage.getTag()));
        at.setMargins(screen == LOOK ? dp(16) : 0, dp(6), screen == LOOK ? dp(16) : 0, dp(6));
        return at;
    }

    private void refreshStage() {
        if (stage == null || stage.getWidth() == 0) return;
        stage.removeAllViews();
        int width = stage.getWidth(), most = dp((Integer) stage.getTag());
        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int screenHeight = getResources().getDisplayMetrics().heightPixels;
        String preview = "This is a preview. Tap Show the panel to try it.";
        PanelView.Host host = new PanelView.Host() {
            @Override public void activate(Layout.Item item, int index, boolean alternate) {
                if (Layout.Item.FOLDER.equals(item.type)) { stageState.folder = index; refreshStage(); }
                else toast(preview);
            }
            @Override public void edit() { if (screen != PAGE) { pageIndex = stageState.page; screen = PAGE; render(); } }
            @Override public void showPage(int index) { stageState.page = index; stageState.folder = -1; refreshStage(); }
            @Override public void openFolder(int index) { stageState.folder = index; refreshStage(); }
            @Override public String toolLabel(Tools.Tool tool) { return tool.label; }
            @Override public View widget(Layout.Item item, int w) { return null; }
            @Override public View brightness() { return null; }
        };
        LinearLayout card = PanelView.build(this, layout, stageState, screenWidth, Math.round(screenHeight * 0.68f), host, icons);
        int cardWidth = PanelView.cardWidth(this, layout, stageState, screenWidth);
        card.measure(View.MeasureSpec.makeMeasureSpec(cardWidth, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int cardHeight = card.getMeasuredHeight();

        // The panel with its handle beside it (both sides for "Both"), centred, at real size
        // unless that's wider than the screen allows.
        boolean onRight = !Layout.LEFT.equals(layout.edge), onLeft = !Layout.RIGHT.equals(layout.edge);
        int beside = dp(18), handles = (onRight ? 1 : 0) + (onLeft ? 1 : 0);
        float scale = Math.min(1f, (width - dp(16) - handles * beside) / (float) cardWidth);
        int shownWidth = Math.round(cardWidth * scale), shownHeight = Math.round(cardHeight * scale);
        int height = Math.min(most, shownHeight);
        ViewGroup.LayoutParams size = stage.getLayoutParams();
        if (size != null && size.height != height) {
            size.height = height;
            stage.setLayoutParams(size);
        }
        int left = (width - shownWidth - handles * beside) / 2 + (onLeft ? beside : 0);
        FrameLayout.LayoutParams cardAt = new FrameLayout.LayoutParams(cardWidth, cardHeight, Gravity.TOP | Gravity.START);
        cardAt.leftMargin = left;
        card.setPivotX(0);
        card.setPivotY(0);
        card.setScaleX(scale);
        card.setScaleY(scale);
        stage.addView(card, cardAt);
        // The handles, at the same scale, higher or lower as they're set.
        int handleCenter = Math.round(height * layout.handlePosition / 100f);
        for (boolean side : new boolean[] {true, false}) {
            if (side ? !onRight : !onLeft) continue;
            View bar = PanelView.bar(this, layout, side);
            int barWidth = Math.max(dp(2), Math.round(dp(layout.handleWidth) * scale));
            int barHeight = Math.min(height, Math.round(dp(layout.handleHeight) * scale));
            FrameLayout.LayoutParams barAt = new FrameLayout.LayoutParams(barWidth, barHeight, Gravity.TOP | Gravity.START);
            barAt.topMargin = Math.max(0, Math.min(height - barHeight, handleCenter - barHeight / 2));
            barAt.leftMargin = side ? left + shownWidth + beside - barWidth - dp(4) : left - beside + dp(4);
            stage.addView(bar, barAt);
        }
        if (shownHeight > height) {
            // Too tall to show whole: the rest fades into the page.
            View fade = new View(this);
            fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0x00000000, Style.BLACK}));
            stage.addView(fade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64), Gravity.BOTTOM));
        }
    }

    private String hideInSummary() {
        if (layout.hideIn.isEmpty()) return "Like Brave, which won't take a tap on a site's permission prompt while the handle shows.";
        Map<String, String> names = new HashMap<>();
        for (AppCatalog.Entry entry : AppCatalog.load(this)) names.put(entry.component, entry.label);
        List<String> shown = new ArrayList<>();
        for (String app : layout.hideIn) {
            String name = names.get(app);
            shown.add(name != null ? name : app.substring(0, app.indexOf('/')));
        }
        return TextUtils.join(", ", shown);
    }

    /** Picks the apps the handle steps aside in; they need the accessibility service to be noticed. */
    private void chooseHideIn() {
        List<String> chosen = new ArrayList<>(layout.hideIn);
        appPicker("Hide in these apps", "The handle steps aside while one of these is in front, and comes back when you leave. "
                + "This uses Accessibility, which tells Edge Panel which app is in front and nothing else.", chosen, chosen, picked -> {
            layout.hideIn.clear();
            for (String app : picked) if (layout.hideIn.size() < Layout.MAX_HIDE_IN) layout.hideIn.add(app);
            persist();
            render();
            if (!layout.hideIn.isEmpty() && !PanelAccessibility.enabled(this)) {
                toast("Turn on Accessibility for Edge Panel so it can tell when those apps are open.");
                tryStart(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            }
        });
    }

    /** Whether Edge Panel is exempt from battery optimization ("Don't optimize" / "Unrestricted"). */
    private boolean keepsRunning() {
        PowerManager power = getSystemService(PowerManager.class);
        return power != null && power.isIgnoringBatteryOptimizations(getPackageName());
    }

    /** Asks Android to exempt Edge Panel from battery optimization, or opens that list if it already is. */
    @android.annotation.SuppressLint("BatteryLife") // the whole app is a service that has to stay on
    private void askToKeepRunning() {
        if (keepsRunning()) {
            tryStart(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            return;
        }
        if (!tryStart(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())))) {
            tryStart(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    /** Offers to put the hide-for-a-minute tile in Quick Settings (Android 13+), or says how. */
    private void addTile() {
        if (Build.VERSION.SDK_INT >= 33) {
            StatusBarManager bar = getSystemService(StatusBarManager.class);
            if (bar != null) {
                bar.requestAddTileService(new ComponentName(this, HandleTile.class), getString(R.string.app_name),
                        Icon.createWithResource(this, R.drawable.ic_side), getMainExecutor(), result -> {
                            if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
                                toast("It's already in Quick Settings. Tap it to hide the handle for a minute.");
                            }
                        });
                return;
            }
        }
        toast("Open Quick Settings, tap the pencil, and drag in the Edge Panel tile.");
    }

    // ---- Items --------------------------------------------------------------------------------

    private void itemRows(LinearLayout group, List<Layout.Item> items, boolean inFolder) {
        if (items.isEmpty()) {
            TextView empty = Style.text(this, inFolder ? "Nothing in this folder yet. Add something below."
                    : "Nothing on this page yet. Add apps below.", 15, Style.MUTED, false);
            empty.setPadding(dp(16), dp(18), dp(16), dp(18));
            group.addView(empty);
            return;
        }
        PanelView.Host labels = new PanelView.Host() {
            @Override public void activate(Layout.Item item, int index, boolean alternate) { }
            @Override public void edit() { }
            @Override public void showPage(int page) { }
            @Override public void openFolder(int index) { }
            @Override public String toolLabel(Tools.Tool tool) { return tool.label; }
            @Override public View widget(Layout.Item item, int width) { return null; }
            @Override public View brightness() { return null; }
        };
        for (int i = 0; i < items.size(); i++) {
            Layout.Item item = items.get(i);
            final int index = i;
            boolean widget = Layout.Item.WIDGET.equals(item.type);
            PanelView.Visual visual = widget ? null : PanelView.visual(this, layout, item, labels, icons);
            LinearLayout line = new LinearLayout(this);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setPadding(dp(14), dp(10), dp(14), dp(10));
            line.setMinimumHeight(dp(60));
            line.setBackground(Style.pressable(0, 0));
            ImageView icon = new ImageView(this);
            if (visual != null) icon.setImageDrawable(visual.icon);
            else chip(icon, widget ? R.drawable.ic_widget : R.drawable.ic_info, widget ? Style.TEAL : Style.GRAY);
            line.addView(icon, new LinearLayout.LayoutParams(dp(32), dp(32)));
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(dp(14), 0, dp(4), 0);
            TextView name = Style.text(this, describe(item), 16, visual == null && !widget ? Style.MUTED : Style.INK, false);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(name);
            TextView kind = Style.text(this, kind(item), 13, Style.MUTED, false);
            kind.setPadding(0, dp(2), 0, 0);
            kind.setSingleLine(true);
            kind.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(kind);
            line.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            line.addView(Style.text(this, "›", 18, Style.MUTED, false));
            line.setContentDescription(describe(item) + ", " + kind(item));
            line.setOnClickListener(v -> itemSheet(items, index, inFolder));
            add(group, line, true);
        }
    }

    private String describe(Layout.Item item) {
        PackageManager packages = getPackageManager();
        switch (item.type) {
            case Layout.Item.APP: return AppCatalog.label(packages, item.component);
            case Layout.Item.PAIR: return AppCatalog.label(packages, item.component) + " + " + AppCatalog.label(packages, item.second);
            case Layout.Item.TOOL: {
                Tools.Tool tool = Tools.find(item.tool);
                return tool == null ? item.tool : tool.label;
            }
            default: return item.label;
        }
    }

    private String kind(Layout.Item item) {
        switch (item.type) {
            case Layout.Item.APP: return item.popup ? "App · opens in a pop-up" : "App";
            case Layout.Item.PAIR: return "App pair · split screen";
            case Layout.Item.CONTACT:
                return "Contact · " + (Layout.Item.CALL.equals(item.action) ? "calls right away"
                        : Layout.Item.MESSAGE.equals(item.action) ? "starts a text" : "opens the dialer");
            case Layout.Item.WEB: return "Link · " + item.url.replaceFirst("(?i)^https?://", "");
            case Layout.Item.SHORTCUT: return "App shortcut";
            case Layout.Item.TOOL: return "Quick tool";
            case Layout.Item.FOLDER: return "Folder · " + count(item.items.size());
            case Layout.Item.WIDGET: return "Widget · " + item.height + " dp tall";
            default: return item.type;
        }
    }

    private void itemSheet(List<Layout.Item> items, int index, boolean inFolder) {
        Layout.Item item = items.get(index);
        LinearLayout content = sheetContent(describe(item));
        Dialog[] sheet = new Dialog[1];
        if (Layout.Item.FOLDER.equals(item.type)) {
            sheetRow(content, R.drawable.ic_folder, Style.AMBER, "Open folder", false, sheet,
                    () -> { folderIndex = index; screen = FOLDER; render(); });
        }
        if (index > 0) sheetRow(content, R.drawable.ic_up, Style.GRAY, "Move up", false, sheet, () -> moveItem(items, index, -1));
        if (index < items.size() - 1) sheetRow(content, R.drawable.ic_down, Style.GRAY, "Move down", false, sheet, () -> moveItem(items, index, 1));
        if (Layout.Item.APP.equals(item.type) && !inFolder && !widgetsOf(item.packageName()).isEmpty()) {
            sheetRow(content, R.drawable.ic_widget, Style.TEAL, "Use its widget instead", false, sheet,
                    () -> widgetPicker(item.packageName(), index));
        }
        if (Layout.Item.APP.equals(item.type)) {
            sheetRow(content, R.drawable.ic_window, Style.PURPLE, item.popup ? "Open full screen" : "Open in a pop-up window (experimental)",
                    false, sheet, () -> { item.popup = !item.popup; save(); });
        }
        if (Layout.Item.CONTACT.equals(item.type)) {
            sheetRow(content, R.drawable.ic_person, Style.GREEN, "Change what tapping does", false, sheet, () -> contactSheet(item, false));
        }
        if (Layout.Item.FOLDER.equals(item.type)) {
            sheetRow(content, R.drawable.ic_text, Style.GRAY, "Rename", false, sheet,
                    () -> askText("Rename folder", item.label, "Folder name", 100, name -> { item.label = name; save(); }));
        }
        if (Layout.Item.WIDGET.equals(item.type)) {
            sheetRow(content, R.drawable.ic_widget, Style.TEAL, "Change height", false, sheet, () -> widgetHeightSheet(item));
        }
        List<Layout.Item> pageItems = layout.pages.get(pageIndex).items;
        if (!inFolder && item.fitsInFolder() && hasFolder(pageItems)) {
            sheetRow(content, R.drawable.ic_folder, Style.AMBER, "Move into a folder", false, sheet, () -> moveIntoFolder(pageItems, index));
        }
        if (inFolder) {
            sheetRow(content, R.drawable.ic_up, Style.GRAY, "Move out of the folder", false, sheet, () -> {
                if (!canAdd(pageItems, 1, false)) return;
                items.remove(index);
                pageItems.add(Math.min(folderIndex + 1, pageItems.size()), item);
                save();
            });
        }
        sheetRow(content, R.drawable.ic_delete, Style.RED, "Remove", true, sheet, () -> {
            if (Layout.Item.FOLDER.equals(item.type) && !item.items.isEmpty()) {
                confirm("Remove " + item.label + "?", "The folder and its " + count(item.items.size()) + " will be removed.", "Remove",
                        () -> { items.remove(index); save(); });
            } else {
                items.remove(index);
                save();
            }
        });
        sheet[0] = sheet(content, false);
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
        LinearLayout content = sheetContent("Move into");
        Dialog[] sheet = new Dialog[1];
        for (Layout.Item item : pageItems) {
            if (!Layout.Item.FOLDER.equals(item.type)) continue;
            sheetRow(content, R.drawable.ic_folder, Style.AMBER, item.label, false, sheet, () -> {
                if (!canAdd(item.items, 1, true)) return;
                pageItems.remove(moving);
                item.items.add(moving);
                save();
            });
        }
        sheet[0] = sheet(content, false);
    }

    private boolean canAdd(List<Layout.Item> items, int count, boolean inFolder) {
        int limit = inFolder ? Layout.MAX_FOLDER_ITEMS : Layout.MAX_ITEMS;
        if (items.size() + count <= limit) return true;
        toast("That would be more than " + limit + " items here");
        return false;
    }

    private boolean isWidgetPage() {
        return screen == PAGE && layout.pages.get(pageIndex).name.toLowerCase(Locale.ROOT).contains("widget");
    }

    private void addRows(LinearLayout group, List<Layout.Item> items, boolean inFolder) {
        boolean widgetsFirst = !inFolder && isWidgetPage();
        if (widgetsFirst) {
            row(group, R.drawable.ic_widget, Style.TEAL, "Widget", "Every app's widgets, with previews.", null, () -> widgetPicker(null, -1));
        }
        row(group, R.drawable.ic_apps, Style.BLUE, "Apps", "Choose from everything installed.", null, () -> chooseApps(items));
        if (!inFolder) {
            row(group, R.drawable.ic_image, Style.TEAL, "Apps from a screenshot", "Edge Panel finds the apps in a picture.", null,
                    () -> importScreenshot(pageIndex));
        }
        row(group, R.drawable.ic_toggle, Style.ORANGE, "Quick tools", "Flashlight, Wi-Fi, screenshot, brightness and more.", null,
                () -> toolsSheet(items));
        if (!inFolder) {
            row(group, R.drawable.ic_folder, Style.AMBER, "Folder", null, null, () -> askText("New folder", "", "Folder name", 100, name -> {
                if (!canAdd(items, 1, false)) return;
                Layout.Item folder = new Layout.Item(Layout.Item.FOLDER);
                folder.label = name;
                items.add(folder);
                folderIndex = items.size() - 1;
                screen = FOLDER;
                save();
            }));
        }
        row(group, R.drawable.ic_person, Style.GREEN, "Contact", "Call or text with one tap.", null, () -> {
            if (!canAdd(items, 1, inFolder)) return;
            if (!tryStartForResult(new Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI), CONTACT)) {
                toast("No contacts app is available");
            }
        });
        row(group, R.drawable.ic_link, Style.PURPLE, "Website or link", "Including app links like wa.me/…", null, () -> addWebsite(items));
        row(group, R.drawable.ic_bolt, Style.PINK, "App shortcut", "From apps that offer shortcuts.", null, this::pickShortcut);
        if (!inFolder && !widgetsFirst) {
            row(group, R.drawable.ic_widget, Style.TEAL, "Widget", "Every app's widgets, with previews.", null, () -> widgetPicker(null, -1));
        }
        row(group, R.drawable.ic_pair, Style.GRAY, "App pair", "Two apps side by side. Experimental.", null, () -> pickPair(items));
    }

    // ---- Choosing apps ------------------------------------------------------------------------

    /** Choose which apps are on this page or in this folder: checked ones stay or are added; unchecked ones go. */
    private void chooseApps(List<Layout.Item> items) {
        List<String> present = new ArrayList<>();
        for (Layout.Item item : items) if (Layout.Item.APP.equals(item.type)) present.add(item.component);
        appPicker("Choose apps", null, present, present, picked -> {
            Set<String> catalog = new HashSet<>();
            for (AppCatalog.Entry entry : AppCatalog.load(this)) catalog.add(entry.component);
            Set<String> keep = new HashSet<>(picked);
            List<Layout.Item> updated = new ArrayList<>(items);
            // Pins for apps that aren't installed right now stay until removed on purpose.
            updated.removeIf(item -> Layout.Item.APP.equals(item.type) && catalog.contains(item.component) && !keep.contains(item.component));
            for (String component : picked) if (!present.contains(component)) updated.add(Layout.Item.app(component));
            if (!canAdd(updated, 0, targetIsFolder())) return;
            items.clear();
            items.addAll(updated);
            save();
            toast("Saved: " + picked.size() + (picked.size() == 1 ? " app" : " apps"));
        });
    }

    /**
     * A tall sheet listing every app with its icon, a search box, and check circles. Apps listed in
     * {@code first} come first, in that order; the rest follow alphabetically.
     */
    private void appPicker(String title, String note, List<String> first, List<String> checkedAtStart, Consumer<List<String>> done) {
        List<AppCatalog.Entry> all = AppCatalog.load(this);
        List<AppCatalog.Entry> entries = new ArrayList<>();
        for (String component : first) for (AppCatalog.Entry entry : all) if (entry.component.equals(component)) entries.add(entry);
        for (AppCatalog.Entry entry : all) if (!first.contains(entry.component)) entries.add(entry);
        Set<String> checked = new LinkedHashSet<>(checkedAtStart);
        int accent = Style.accent(layout);

        LinearLayout content = sheetContent(title);
        if (note != null) {
            TextView explain = Style.text(this, note, 14, Style.MUTED, false);
            explain.setPadding(dp(4), 0, dp(4), dp(10));
            content.addView(explain);
        }
        EditText search = field("Search apps");
        content.addView(search);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(list);
        LinearLayout.LayoutParams scrollAt = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        scrollAt.topMargin = dp(8);
        content.addView(scroll, scrollAt);
        TextView count = Style.text(this, "", 13, Style.MUTED, false);
        count.setPadding(dp(4), dp(8), dp(4), dp(8));
        content.addView(count);
        Dialog[] sheet = new Dialog[1];
        content.addView(primaryButton("Save", () -> { sheet[0].dismiss(); done.accept(new ArrayList<>(checked)); }));
        Runnable counted = () -> count.setText(checked.isEmpty() ? "Nothing chosen" : checked.size() + (checked.size() == 1 ? " app chosen" : " apps chosen"));
        Runnable fill = () -> {
            list.removeAllViews();
            String query = search.getText().toString().trim().toLowerCase(Locale.getDefault());
            for (AppCatalog.Entry entry : entries) {
                if (!query.isEmpty() && !entry.label.toLowerCase(Locale.getDefault()).contains(query)) continue;
                LinearLayout line = new LinearLayout(this);
                line.setGravity(Gravity.CENTER_VERTICAL);
                line.setPadding(dp(4), dp(8), dp(4), dp(8));
                line.setMinimumHeight(dp(56));
                line.setBackground(Style.pressable(0, dp(14)));
                ImageView icon = new ImageView(this);
                line.addView(icon, new LinearLayout.LayoutParams(dp(36), dp(36)));
                loadIcon(icon, entry.component);
                TextView name = Style.text(this, entry.label, 16, Style.INK, false);
                name.setPadding(dp(14), 0, dp(8), 0);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.END);
                line.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                ImageView mark = new ImageView(this);
                line.addView(mark, new LinearLayout.LayoutParams(dp(26), dp(26)));
                checkCircle(mark, checked.contains(entry.component), accent);
                line.setContentDescription(entry.label + (checked.contains(entry.component) ? ", chosen" : ""));
                line.setOnClickListener(v -> {
                    if (!checked.remove(entry.component)) checked.add(entry.component);
                    checkCircle(mark, checked.contains(entry.component), accent);
                    counted.run();
                    line.setContentDescription(entry.label + (checked.contains(entry.component) ? ", chosen" : ""));
                });
                list.addView(line);
            }
            if (list.getChildCount() == 0) {
                TextView none = Style.text(this, "No apps match", 15, Style.MUTED, false);
                none.setPadding(dp(4), dp(16), 0, dp(16));
                list.addView(none);
            }
        };
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable text) { fill.run(); }
        });
        fill.run();
        counted.run();
        sheet[0] = sheet(content, true);
    }

    private void checkCircle(ImageView mark, boolean on, int accent) {
        if (on) {
            mark.setImageResource(R.drawable.ic_check);
            mark.setColorFilter(Style.BLACK);
            mark.setBackground(Style.oval(accent));
            mark.setPadding(dp(4), dp(4), dp(4), dp(4));
        } else {
            mark.setImageDrawable(null);
            GradientDrawable ring = Style.oval(0);
            ring.setStroke(dp(2), 0x55ffffff);
            mark.setBackground(ring);
        }
    }

    private void loadIcon(ImageView view, String component) {
        Drawable cached = listIcons.get(component);
        if (cached != null) { view.setImageDrawable(cached); return; }
        iconWork.execute(() -> {
            Drawable icon;
            try {
                icon = getPackageManager().getActivityIcon(ComponentName.unflattenFromString(component));
            } catch (PackageManager.NameNotFoundException | RuntimeException error) {
                return;
            }
            listIcons.put(component, icon);
            runOnUiThread(() -> view.setImageDrawable(icon));
        });
    }

    private void pickPair(List<Layout.Item> items) {
        List<AppCatalog.Entry> entries = AppCatalog.load(this);
        List<String> labels = new ArrayList<>();
        for (AppCatalog.Entry entry : entries) labels.add(entry.label);
        pickOne("First app (top or left)", labels, first -> pickOne("Second app (bottom or right)", labels, second -> {
            if (!canAdd(items, 1, targetIsFolder())) return;
            Layout.Item pair = new Layout.Item(Layout.Item.PAIR);
            pair.component = entries.get(first).component;
            pair.second = entries.get(second).component;
            items.add(pair);
            save();
        }));
    }

    // ---- Apps from a screenshot ---------------------------------------------------------------

    private void importScreenshot(int page) {
        importPage = page;
        Intent pick = Build.VERSION.SDK_INT >= 33 ? new Intent(MediaStore.ACTION_PICK_IMAGES)
                : new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");
        if (!tryStartForResult(pick, SCREENSHOT)
                && !tryStartForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), SCREENSHOT)) {
            toast("No photo picker is available on this phone");
        }
    }

    private boolean diagnose;
    /** The stored layout text that {@link #layout} matches. */
    private String loadedLayout;

    private void findAppsIn(Uri picture) {
        LinearLayout content = sheetContent("Looking for your apps…");
        ProgressBar spinner = new ProgressBar(this);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(Style.accent(layout)));
        content.addView(spinner, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));
        TextView hint = Style.text(this, "Matching app icons on your phone. Nothing leaves it.", 14, Style.MUTED, false);
        hint.setGravity(Gravity.CENTER);
        content.addView(hint);
        Dialog working = sheet(content, false);
        fileWork.execute(() -> {
            List<String> found = new ArrayList<>();
            String problem = null;
            try {
                int[][] size = new int[1][];
                int[] pixels = readScaled(picture, size);
                List<AppCatalog.Entry> entries = AppCatalog.load(this);
                List<IconMatcher.Signature> signatures = new ArrayList<>();
                Bitmap drawn = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(drawn);
                int[] iconPixels = new int[96 * 96];
                for (AppCatalog.Entry entry : entries) {
                    drawn.eraseColor(Color.TRANSPARENT);
                    try {
                        Drawable icon = getPackageManager().getActivityIcon(ComponentName.unflattenFromString(entry.component));
                        icon.setBounds(0, 0, 96, 96);
                        icon.draw(canvas);
                    } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
                        // An app without a drawable icon can't be matched; it stays in the list to pick by hand.
                    }
                    drawn.getPixels(iconPixels, 0, 96, 0, 0, 96, 96);
                    signatures.add(IconMatcher.sign(iconPixels, 96));
                    if (diagnose) saveForDiagnosis(drawn, entry.label);
                }
                long started = System.nanoTime();
                for (IconMatcher.Match match : IconMatcher.find(pixels, size[0][0], size[0][1], signatures)) {
                    found.add(entries.get(match.app).component);
                }
                android.util.Log.i("EdgePanel", "Screenshot matching: " + found.size() + " of " + entries.size() + " apps in "
                        + (System.nanoTime() - started) / 1000000 + " ms: " + found);
            } catch (IOException | RuntimeException error) {
                problem = String.valueOf(error.getMessage());
                android.util.Log.w("EdgePanel", "Screenshot matching failed", error);
            }
            String failed = problem;
            runOnUiThread(() -> {
                working.dismiss();
                if (isFinishing() || isDestroyed()) return;
                if (failed != null && found.isEmpty()) {
                    toast("Couldn't read that picture");
                    return;
                }
                reload();
                int page = Math.min(importPage, layout.pages.size() - 1);
                List<Layout.Item> items = layout.pages.get(page).items;
                Set<String> present = new HashSet<>();
                for (Layout.Item item : items) if (Layout.Item.APP.equals(item.type)) present.add(item.component);
                String note = found.isEmpty()
                        ? "No app icons were found in that picture. You can choose apps here instead."
                        : "Checked in the order they appear in your screenshot. Uncheck any mistakes, add anything missed, then Save.";
                appPicker(found.isEmpty() ? "Choose apps" : "Found " + found.size() + (found.size() == 1 ? " app" : " apps"),
                        note, found, found, picked -> {
                            int added = 0;
                            for (String component : picked) {
                                if (present.contains(component)) continue;
                                if (!canAdd(items, 1, false)) break;
                                items.add(Layout.Item.app(component));
                                added++;
                            }
                            pageIndex = page;
                            screen = PAGE;
                            save();
                            toast(added == 0 ? "Those apps were already on the page" : "Added " + added + (added == 1 ? " app" : " apps"));
                        });
            });
        });
    }

    /** Debug builds: keeps the icon drawings used for matching, so an emulator run can show them. */
    private void saveForDiagnosis(Bitmap icon, String label) {
        java.io.File folder = new java.io.File(getFilesDir(), "icons");
        if (!folder.isDirectory() && !folder.mkdirs()) return;
        try (OutputStream out = new java.io.FileOutputStream(new java.io.File(folder, label.replaceAll("[^A-Za-z0-9]", "") + ".png"))) {
            icon.compress(Bitmap.CompressFormat.PNG, 100, out);
        } catch (IOException ignored) {
            // Only for diagnosis.
        }
    }

    /** Reads a picture at about twice the matcher's working width, then averages it down to that width. */
    private int[] readScaled(Uri picture, int[][] sizeOut) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = getContentResolver().openInputStream(picture)) {
            BitmapFactory.decodeStream(in, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw new IOException("Not a picture");
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 1;
        while (bounds.outWidth / (options.inSampleSize * 2) >= IconMatcher.WORK_WIDTH * 2) options.inSampleSize *= 2;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bitmap;
        try (InputStream in = getContentResolver().openInputStream(picture)) {
            bitmap = BitmapFactory.decodeStream(in, null, options);
        }
        if (bitmap == null) throw new IOException("Not a picture");
        int width = bitmap.getWidth(), height = bitmap.getHeight();
        int[] pixels = new int[width * height];
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
        bitmap.recycle();
        int[] small = IconMatcher.shrink(pixels, width, height, IconMatcher.WORK_WIDTH);
        sizeOut[0] = new int[] {Math.min(width, IconMatcher.WORK_WIDTH), IconMatcher.shrunkHeight(width, height, IconMatcher.WORK_WIDTH)};
        return small;
    }

    // ---- Tools, links, contacts, shortcuts, widgets -------------------------------------------

    private void toolsSheet(List<Layout.Item> items) {
        Set<String> chosen = new LinkedHashSet<>();
        for (Layout.Item item : items) if (Layout.Item.TOOL.equals(item.type)) chosen.add(item.tool);
        Set<String> before = new HashSet<>(chosen);
        int accent = Style.accent(layout);
        LinearLayout content = sheetContent("Quick tools");
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(list);
        content.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        for (Tools.Tool tool : Tools.ALL) {
            LinearLayout line = new LinearLayout(this);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setPadding(dp(4), dp(8), dp(4), dp(8));
            line.setMinimumHeight(dp(56));
            line.setBackground(Style.pressable(0, dp(14)));
            ImageView icon = new ImageView(this);
            icon.setImageDrawable(Icons.symbol(this, tool.symbol, dp(36)));
            line.addView(icon, new LinearLayout.LayoutParams(dp(36), dp(36)));
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(dp(14), 0, dp(8), 0);
            texts.addView(Style.text(this, tool.label, 16, Style.INK, false));
            if (tool.needs != Tools.NO_PERMISSION) {
                texts.addView(Style.text(this, tool.needs == Tools.ACCESSIBILITY ? "Needs Accessibility" : "Needs Modify system settings",
                        13, Style.MUTED, false));
            }
            line.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            ImageView mark = new ImageView(this);
            line.addView(mark, new LinearLayout.LayoutParams(dp(26), dp(26)));
            checkCircle(mark, chosen.contains(tool.id), accent);
            line.setOnClickListener(v -> {
                if (!chosen.remove(tool.id)) chosen.add(tool.id);
                checkCircle(mark, chosen.contains(tool.id), accent);
            });
            line.setContentDescription(tool.label);
            list.addView(line);
        }
        Dialog[] sheet = new Dialog[1];
        LinearLayout.LayoutParams buttonAt = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        buttonAt.topMargin = dp(10);
        content.addView(primaryButton("Save", () -> {
            sheet[0].dismiss();
            List<Layout.Item> updated = new ArrayList<>(items);
            updated.removeIf(item -> Layout.Item.TOOL.equals(item.type) && !chosen.contains(item.tool));
            for (String id : chosen) if (!before.contains(id)) updated.add(Layout.Item.tool(id));
            if (!canAdd(updated, 0, targetIsFolder())) return;
            items.clear();
            items.addAll(updated);
            save();
            offerToolPermissions();
        }), buttonAt);
        sheet[0] = sheet(content, true);
    }

    private void offerToolPermissions() {
        if (layout.usesTool(Tools.ACCESSIBILITY) && !PanelAccessibility.enabled(this)) {
            confirm("Turn on Accessibility?", "Home, Back, Recent apps, Screenshot, Lock screen and similar tools press those buttons "
                    + "through Android's Accessibility service. Edge Panel's service doesn't read your screen. If the switch is greyed out, "
                    + "open Edge Panel's App info, tap ⋮, then Allow restricted settings.", "Open settings",
                    () -> tryStart(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        } else if (layout.usesTool(Tools.SYSTEM_SETTINGS) && !Settings.System.canWrite(this)) {
            confirm("Allow Modify system settings?", "Brightness, Auto brightness and Auto-rotate need permission to change those settings.",
                    "Open settings", () -> tryStart(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + getPackageName()))));
        }
    }

    private void addWebsite(List<Layout.Item> items) {
        LinearLayout content = sheetContent("Website or link");
        EditText name = field("Name");
        EditText address = field("Address, like example.com or wa.me/15551234567");
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        content.addView(name);
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gap.topMargin = dp(10);
        content.addView(address, gap);
        Dialog[] sheet = new Dialog[1];
        LinearLayout.LayoutParams buttonAt = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        buttonAt.topMargin = dp(16);
        content.addView(primaryButton("Add", () -> {
            String url = address.getText().toString().trim();
            if (!url.toLowerCase(Locale.ROOT).matches("https?://.*")) url = "https://" + url;
            if (url.length() > 2048 || !Layout.isWebAddress(url)) { toast("Enter a web address"); return; }
            if (!canAdd(items, 1, targetIsFolder())) return;
            sheet[0].dismiss();
            String label = name.getText().toString().trim();
            if (label.isEmpty()) label = Uri.parse(url).getHost() == null ? url : Uri.parse(url).getHost();
            Layout.Item web = new Layout.Item(Layout.Item.WEB);
            web.label = shorten(label, 100);
            web.url = url;
            items.add(web);
            save();
        }), buttonAt);
        sheet[0] = sheet(content, false);
        keyboardFor(sheet[0], name);
    }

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
                contactSheet(contact, true);
            });
        });
    }

    // ---- Contact photos ------------------------------------------------------------------------

    private boolean canReadContacts() {
        return checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED;
    }

    private static boolean hasContactWithoutPhoto(List<Layout.Item> items) {
        for (Layout.Item item : items) {
            if (Layout.Item.CONTACT.equals(item.type) && item.icon == null) return true;
            if (hasContactWithoutPhoto(item.items)) return true;
        }
        return false;
    }

    private void askContactPhotos() {
        if (canReadContacts()) fillContactPhotos(true);
        else requestPermissions(new String[] {Manifest.permission.READ_CONTACTS}, CONTACTS_PERMISSION);
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request != CONTACTS_PERMISSION) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            fillContactPhotos(true);
        } else if (!shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS)) {
            // Android won't ask again; Contacts has to be turned on in the app's settings.
            toast("Turn on Contacts for Edge Panel to see photos");
            tryStart(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        }
    }

    /** Numbers already looked up this time, so contacts without photos aren't looked up on every visit. */
    private final Set<String> photoLookups = new HashSet<>();

    /**
     * Finds photos for contacts on the panel that don't have one yet, by their phone numbers, and
     * keeps them with the layout so the panel can show them without reading contacts itself.
     */
    private void fillContactPhotos(boolean announce) {
        if (!canReadContacts()) return;
        List<Layout.Item> waiting = new ArrayList<>();
        for (Layout.Page page : layout.pages) collectContacts(page.items, waiting, announce);
        if (waiting.isEmpty()) {
            if (announce) toast("Contact photos are on");
            return;
        }
        List<String> numbers = new ArrayList<>();
        for (Layout.Item item : waiting) { numbers.add(item.number); photoLookups.add(item.number); }
        fileWork.execute(() -> {
            Map<String, String> photos = new HashMap<>();
            for (String number : numbers) {
                if (photos.containsKey(number)) continue;
                photos.put(number, photoFor(number));
            }
            fileResult(() -> {
                int found = 0;
                for (Layout.Item item : waiting) {
                    String photo = photos.get(item.number);
                    if (photo != null && item.icon == null) { item.icon = photo; found++; }
                }
                if (found > 0) save();
                if (announce) toast(found == 0 ? "None of these contacts has a photo" : "Added " + found + (found == 1 ? " photo" : " photos"));
            });
        });
    }

    private void collectContacts(List<Layout.Item> items, List<Layout.Item> into, boolean again) {
        for (Layout.Item item : items) {
            if (Layout.Item.CONTACT.equals(item.type) && item.icon == null && (again || !photoLookups.contains(item.number))) into.add(item);
            collectContacts(item.items, into, again);
        }
    }

    /** A contact's photo by phone number, as Base64 JPEG, or null. */
    private String photoFor(String number) {
        Uri lookup = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number));
        String[] columns = {ContactsContract.PhoneLookup.PHOTO_URI, ContactsContract.PhoneLookup.PHOTO_THUMBNAIL_URI};
        try (Cursor cursor = getContentResolver().query(lookup, columns, null, null, null)) {
            if (cursor == null || !cursor.moveToFirst()) return null;
            for (int column = 0; column < columns.length; column++) {
                String uri = cursor.getString(column);
                if (uri == null) continue;
                try (InputStream in = getContentResolver().openInputStream(Uri.parse(uri))) {
                    android.graphics.Bitmap photo = in == null ? null : BitmapFactory.decodeStream(in);
                    String encoded = Icons.encodePhoto(photo);
                    if (encoded != null) return encoded;
                } catch (IOException | RuntimeException ignored) {
                    // Try the smaller one.
                }
            }
        } catch (RuntimeException error) {
            return null;
        }
        return null;
    }

    private void contactSheet(Layout.Item contact, boolean isNew) {
        LinearLayout content = sheetContent("When you tap " + contact.label);
        Dialog[] sheet = new Dialog[1];
        String[][] choices = {
                {Layout.Item.DIAL, "Open the dialer with the number"},
                {Layout.Item.CALL, "Call right away (asks for phone permission)"},
                {Layout.Item.MESSAGE, "Start a text message"}};
        for (String[] choice : choices) {
            sheetRow(content, R.drawable.ic_person, Style.GREEN, choice[1], false, sheet, () -> {
                contact.action = choice[0];
                if (isNew) {
                    List<Layout.Item> items = target();
                    if (!canAdd(items, 1, targetIsFolder())) return;
                    items.add(contact);
                }
                save();
                if (isNew) fillContactPhotos(false);
                if (Layout.Item.CALL.equals(contact.action)
                        && checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[] {Manifest.permission.CALL_PHONE}, CALL_PERMISSION);
                }
            });
        }
        sheet[0] = sheet(content, false);
    }

    private void pickShortcut() {
        PackageManager packages = getPackageManager();
        List<ResolveInfo> creators = new ArrayList<>(packages.queryIntentActivities(new Intent(Intent.ACTION_CREATE_SHORTCUT), 0));
        if (creators.isEmpty()) {
            toast("No apps on this phone offer shortcuts to other apps");
            return;
        }
        Collator collator = Collator.getInstance();
        creators.sort((a, b) -> collator.compare(shortcutLabel(packages, a), shortcutLabel(packages, b)));
        List<String> labels = new ArrayList<>();
        for (ResolveInfo creator : creators) labels.add(shortcutLabel(packages, creator));
        pickOne("Add an app shortcut", labels, picked -> {
            ActivityInfo info = creators.get(picked).activityInfo;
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

    private void bindWidget(AppWidgetProviderInfo info, int replaceIndex) {
        releasePendingWidget();
        pendingReplace = replaceIndex;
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
        List<Layout.Item> items = layout.pages.get(pageIndex).items;
        if (pendingReplace >= 0 && pendingReplace < items.size() && Layout.Item.APP.equals(items.get(pendingReplace).type)) {
            items.set(pendingReplace, widget);
        } else {
            items.add(widget);
        }
        pendingReplace = -1;
        save();
        toast(widget.label + " widget added");
    }

    private void releasePendingWidget() {
        if (pendingWidget >= 0) PanelPreferences.releaseWidget(this, pendingWidget);
        pendingWidget = -1;
        pendingReplace = -1;
    }

    /** The home screen widgets an app offers, or every app's with null. */
    private List<AppWidgetProviderInfo> widgetsOf(String packageName) {
        List<AppWidgetProviderInfo> result = new ArrayList<>();
        for (AppWidgetProviderInfo info : AppWidgetManager.getInstance(this).getInstalledProvidersForProfile(android.os.Process.myUserHandle())) {
            if ((info.widgetCategory & AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN) == 0) continue;
            if (packageName == null || packageName.equals(info.provider.getPackageName())) result.add(info);
        }
        return result;
    }

    /**
     * Widgets grouped by app, each with its preview and size. Tapping one adds it, or with
     * {@code replaceIndex} swaps the app at that spot on the page for it.
     */
    private void widgetPicker(String onlyPackage, int replaceIndex) {
        if (!canAdd(layout.pages.get(pageIndex).items, replaceIndex >= 0 ? 0 : 1, false)) return;
        PackageManager packages = getPackageManager();
        List<AppWidgetProviderInfo> providers = widgetsOf(onlyPackage);
        if (providers.isEmpty()) {
            toast("No widgets are available");
            return;
        }
        Map<String, String> appNames = new HashMap<>();
        for (AppWidgetProviderInfo info : providers) {
            String pkg = info.provider.getPackageName();
            if (appNames.containsKey(pkg)) continue;
            try { appNames.put(pkg, packages.getApplicationLabel(packages.getApplicationInfo(pkg, 0)).toString()); }
            catch (PackageManager.NameNotFoundException error) { appNames.put(pkg, pkg); }
        }
        java.text.Collator collator = java.text.Collator.getInstance();
        providers.sort((a, b) -> {
            int byApp = collator.compare(appNames.get(a.provider.getPackageName()), appNames.get(b.provider.getPackageName()));
            return byApp != 0 ? byApp : collator.compare(a.loadLabel(packages), b.loadLabel(packages));
        });

        String title = onlyPackage == null ? "Add a widget" : appNames.get(onlyPackage) + " widgets";
        LinearLayout content = sheetContent(title);
        EditText search = onlyPackage == null ? field("Search apps and widgets") : null;
        if (search != null) content.addView(search);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(list);
        LinearLayout.LayoutParams scrollAt = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        scrollAt.topMargin = dp(8);
        content.addView(scroll, scrollAt);
        Dialog[] sheet = new Dialog[1];
        int density = getResources().getDisplayMetrics().densityDpi;
        Runnable fill = () -> {
            list.removeAllViews();
            String query = search == null ? "" : search.getText().toString().trim().toLowerCase(Locale.getDefault());
            String lastApp = null;
            for (AppWidgetProviderInfo info : providers) {
                String pkg = info.provider.getPackageName();
                String app = appNames.get(pkg), name = info.loadLabel(packages);
                if (!query.isEmpty() && !(app + " " + name).toLowerCase(Locale.getDefault()).contains(query)) continue;
                if (!pkg.equals(lastApp)) {
                    lastApp = pkg;
                    LinearLayout header = new LinearLayout(this);
                    header.setGravity(Gravity.CENTER_VERTICAL);
                    header.setPadding(dp(4), dp(14), dp(4), dp(6));
                    ImageView appIcon = new ImageView(this);
                    try { appIcon.setImageDrawable(packages.getApplicationIcon(pkg)); } catch (PackageManager.NameNotFoundException ignored) { }
                    header.addView(appIcon, new LinearLayout.LayoutParams(dp(24), dp(24)));
                    TextView appName = Style.text(this, app, 14, Style.MUTED, true);
                    appName.setPadding(dp(10), 0, 0, 0);
                    header.addView(appName);
                    list.addView(header);
                }
                LinearLayout card = new LinearLayout(this);
                card.setGravity(Gravity.CENTER_VERTICAL);
                card.setPadding(dp(10), dp(10), dp(10), dp(10));
                card.setBackground(Style.pressable(0xff26262a, dp(16)));
                ImageView preview = new ImageView(this);
                preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
                preview.setBackground(Style.shape(0xff121214, dp(12)));
                preview.setPadding(dp(6), dp(6), dp(6), dp(6));
                card.addView(preview, new LinearLayout.LayoutParams(dp(112), dp(80)));
                iconWork.execute(() -> {
                    Drawable picture = null;
                    try { picture = info.loadPreviewImage(this, density); } catch (RuntimeException ignored) { }
                    if (picture == null) {
                        try { picture = info.loadIcon(this, density); } catch (RuntimeException ignored) { }
                    }
                    Drawable shown = picture;
                    if (shown != null) runOnUiThread(() -> preview.setImageDrawable(shown));
                });
                LinearLayout texts = new LinearLayout(this);
                texts.setOrientation(LinearLayout.VERTICAL);
                texts.setPadding(dp(14), 0, dp(4), 0);
                texts.addView(Style.text(this, name, 16, Style.INK, false));
                String detail = cells(info);
                if (Build.VERSION.SDK_INT >= 31) {
                    CharSequence description = info.loadDescription(this);
                    if (description != null && description.length() > 0) detail += " · " + description;
                }
                TextView sub = Style.text(this, detail, 13, Style.MUTED, false);
                sub.setMaxLines(2);
                sub.setEllipsize(TextUtils.TruncateAt.END);
                texts.addView(sub);
                card.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                card.setContentDescription(app + ", " + name + ", " + cells(info));
                card.setOnClickListener(v -> {
                    sheet[0].dismiss();
                    bindWidget(info, replaceIndex);
                });
                LinearLayout.LayoutParams cardAt = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                cardAt.bottomMargin = dp(8);
                list.addView(card, cardAt);
            }
            if (list.getChildCount() == 0) {
                TextView none = Style.text(this, "No widgets match", 15, Style.MUTED, false);
                none.setPadding(dp(4), dp(16), 0, dp(16));
                list.addView(none);
            }
        };
        if (search != null) {
            search.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
                @Override public void onTextChanged(CharSequence text, int start, int before, int count) { }
                @Override public void afterTextChanged(Editable text) { fill.run(); }
            });
        }
        fill.run();
        sheet[0] = sheet(content, true);
    }

    /** A widget's size in home screen cells, such as "4 × 2". */
    private String cells(AppWidgetProviderInfo info) {
        int across = 0, down = 0;
        if (Build.VERSION.SDK_INT >= 31) { across = info.targetCellWidth; down = info.targetCellHeight; }
        float density = getResources().getDisplayMetrics().density;
        if (across <= 0) across = Math.max(1, Math.round((info.minWidth / density + 30) / 70f));
        if (down <= 0) down = Math.max(1, Math.round((info.minHeight / density + 30) / 70f));
        return across + " × " + down;
    }

    private void widgetHeightSheet(Layout.Item widget) {
        LinearLayout content = sheetContent("Widget height");
        Dialog[] sheet = new Dialog[1];
        String[] names = {"Small (120 dp)", "Medium (180 dp)", "Large (260 dp)", "Extra large (360 dp)"};
        int[] heights = {120, 180, 260, 360};
        for (int i = 0; i < names.length; i++) {
            final int height = heights[i];
            sheetRow(content, R.drawable.ic_widget, Style.TEAL, names[i] + (widget.height == height ? "  ✓" : ""), false, sheet,
                    () -> { widget.height = height; save(); });
        }
        sheet[0] = sheet(content, false);
    }

    // ---- Turning the panel on and off ---------------------------------------------------------

    private void setOn(boolean on) {
        if (on) {
            turnOn(false);
        } else {
            prefs.setEnabled(false);
            stopService(new Intent(this, OverlayService.class));
            scroller.postDelayed(() -> { if (!isFinishing() && !isDestroyed()) render(); }, 300);
        }
    }

    private void askOverlayPermission() {
        if (!tryStart(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())))) {
            tryStart(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    /** Turns the panel on (from this visible screen, as Android requires) and, if asked, opens it right away. */
    private void turnOn(boolean openNow) {
        if (!Settings.canDrawOverlays(this)) {
            toast("First allow Edge Panel to show over other apps");
            askOverlayPermission();
            return;
        }
        prefs.setEnabled(true);
        try {
            Intent start = new Intent(this, OverlayService.class);
            if (openNow) start.setAction(OverlayService.OPEN);
            startForegroundService(start);
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, NOTIFY_PERMISSION);
            }
            if (scroller != null) scroller.postDelayed(() -> { if (!isFinishing() && !isDestroyed()) render(); }, 400);
        } catch (RuntimeException e) {
            prefs.setEnabled(false);
            prefs.recordError(e.getClass().getSimpleName() + ": " + e.getMessage());
            render();
        }
    }

    /** Debug builds: a believable layout from the apps on this device, for emulator screenshots. */
    private void seedDemo() {
        List<AppCatalog.Entry> entries = AppCatalog.load(this);
        Layout demo = Layout.starter(); // Apps, Widgets (empty) and Contacts
        Layout.Page apps = demo.pages.get(0);
        Layout.Item sam = new Layout.Item(Layout.Item.CONTACT);
        sam.label = "Sam";
        sam.number = "555 0100";
        // A made-up photo, to check that contact photos show in the panel.
        android.graphics.Bitmap face = android.graphics.Bitmap.createBitmap(200, 200, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas paint = new android.graphics.Canvas(face);
        paint.drawColor(0xff2f6f4f);
        android.graphics.Paint brush = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        brush.setColor(0xfff4c7a1);
        paint.drawCircle(100, 82, 42, brush);
        paint.drawCircle(100, 210, 80, brush);
        sam.icon = Icons.encodePhoto(face);
        demo.pages.get(2).items.add(sam);
        for (int i = 0; i < Math.min(8, entries.size()); i++) apps.items.add(Layout.Item.app(entries.get(i).component));
        if (entries.size() > 10) {
            Layout.Item folder = new Layout.Item(Layout.Item.FOLDER);
            folder.label = "More";
            for (int i = 8; i < Math.min(12, entries.size()); i++) folder.items.add(Layout.Item.app(entries.get(i).component));
            apps.items.add(folder);
        }
        Layout.Page tools = new Layout.Page("Tools");
        for (String id : new String[] {"flashlight", "wifi", "volume", "screenshot", "rotation", "settings"}) tools.items.add(Layout.Item.tool(id));
        demo.pages.add(tools);
        prefs.save(demo);
    }

    // ---- Files --------------------------------------------------------------------------------

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        reload();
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
        } else if (request == SCREENSHOT && data.getData() != null) {
            findAppsIn(data.getData());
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
        confirm("Restore this layout?", count(restored.itemCount()) + " on " + pages + (pages == 1 ? " page" : " pages") + ", on " + edge
                + ". This replaces your current layout. Backups don't include widgets, so add those again afterwards. "
                + "The panel turns off until you turn it back on.", "Restore", () -> {
                    prefs.setEnabled(false);
                    stopService(new Intent(this, OverlayService.class));
                    fileWork.execute(() -> {
                        boolean saved = prefs.restore(restored);
                        fileResult(() -> {
                            screen = HOME;
                            render();
                            toast(saved ? "Layout restored. Turn Edge Panel on when ready." : "Could not finish saving. Check your layout.");
                        });
                    });
                });
    }

    private void fileResult(Runnable action) {
        runOnUiThread(() -> { if (!isFinishing() && !isDestroyed()) action.run(); });
    }

    private void showFileError(Exception error) {
        confirm("Backup or restore failed", error instanceof JSONException ? "This file is not a valid Edge Panel settings backup."
                : error.getMessage() == null ? "Could not access this file" : error.getMessage(), null, null);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("pending_export", pendingExport);
        state.putInt("pending_widget", pendingWidget);
        state.putInt("screen", screen);
        state.putInt("pending_replace", pendingReplace);
        state.putInt("page", pageIndex);
        state.putInt("folder", folderIndex);
        state.putInt("import_page", importPage);
    }

    @Override protected void onDestroy() {
        if (back != null && Build.VERSION.SDK_INT >= 33) back.unregister();
        fileWork.shutdown();
        iconWork.shutdown();
        super.onDestroy();
    }

    // ---- Building blocks, as in Message Center's settings -------------------------------------

    private void label(String title) {
        TextView view = Style.caps(this, title, 11, Style.MUTED);
        view.setPadding(dp(16), dp(22), dp(16), dp(10));
        body.addView(view);
    }

    /** A rounded card that holds a set of rows, with an optional heading above it. */
    private LinearLayout group(String title) {
        if (title != null) label(title);
        LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setBackground(Style.outlined(this, dp(18), Style.LINE));
        group.setClipToOutline(true);
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        at.topMargin = title == null ? dp(8) : 0;
        body.addView(group, at);
        return group;
    }

    private void add(LinearLayout group, View row, boolean indented) {
        if (group.getChildCount() > 0) {
            View line = new View(this);
            line.setBackgroundColor(Style.RULE);
            LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2));
            at.setMarginStart(indented ? dp(60) : dp(16));
            group.addView(line, at);
        }
        group.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** A row's icon: a plain white line drawing (red only for deleting), no colored tile. */
    private void chip(ImageView view, int icon, int color) {
        view.setImageResource(icon);
        view.setColorFilter(color == Style.RED ? Style.DANGER : Style.TEXT);
        view.setBackground(null);
        view.setPadding(dp(5), dp(5), dp(5), dp(5));
    }

    private LinearLayout line(int icon, int color, String title, String sub) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(12), dp(14), dp(12));
        row.setMinimumHeight(dp(62));
        if (icon != 0) {
            ImageView chip = new ImageView(this);
            chip(chip, icon, color);
            row.addView(chip, new LinearLayout.LayoutParams(dp(32), dp(32)));
        }
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(icon != 0 ? dp(14) : dp(2), 0, dp(4), 0);
        texts.setTag("texts");
        TextView name = Style.text(this, title, 16, Style.INK, false);
        name.setMaxLines(4);
        name.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(name);
        if (sub != null) {
            TextView under = Style.text(this, sub, 13, Style.MUTED, false);
            under.setPadding(0, dp(2), 0, 0);
            texts.addView(under);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return row;
    }

    private TextView titleOf(LinearLayout row) {
        return (TextView) ((LinearLayout) row.findViewWithTag("texts")).getChildAt(0);
    }

    /** A setting: a colored icon, its name, a line under it, and its value with a › when tapping it leads somewhere. */
    private void row(LinearLayout group, int icon, int color, String title, String sub, String value, Runnable tap) {
        LinearLayout row = line(icon, color, title, sub);
        if (value != null) {
            TextView shown = Style.text(this, (value.isEmpty() ? "" : value + "  ") + "›", 14, Style.MUTED, false);
            shown.setSingleLine(true);
            shown.setPadding(dp(8), 0, 0, 0);
            row.addView(shown);
        }
        row.setBackground(Style.pressable(0, 0));
        row.setOnClickListener(v -> tap.run());
        row.setContentDescription(title + (value == null || value.isEmpty() ? "" : ": " + value));
        add(group, row, icon != 0);
    }

    private void dangerRow(LinearLayout group, String title, Runnable tap) {
        LinearLayout row = line(R.drawable.ic_delete, Style.RED, title, null);
        titleOf(row).setTextColor(Style.DANGER);
        row.setBackground(Style.pressable(0, 0));
        row.setOnClickListener(v -> tap.run());
        add(group, row, true);
    }

    private void toggle(LinearLayout group, int icon, int color, String title, String sub, boolean on, Consumer<Boolean> change) {
        LinearLayout row = line(icon, color, title, sub);
        Switch control = new Switch(this);
        int accent = Style.accent(layout);
        int[][] states = {{android.R.attr.state_checked}, {}};
        control.setThumbTintList(new ColorStateList(states, new int[] {accent, 0xffb8bcc6}));
        control.setTrackTintList(new ColorStateList(states, new int[] {(accent & 0x00ffffff) | 0x80000000, 0x6098989f}));
        control.setChecked(on);
        control.setContentDescription(title);
        control.setOnCheckedChangeListener((button, value) -> change.accept(value));
        row.addView(control);
        row.setBackground(Style.pressable(0, 0));
        row.setOnClickListener(v -> control.toggle());
        add(group, row, icon != 0);
    }

    private void note(LinearLayout group, String text) {
        TextView view = Style.text(this, text, 13, Style.MUTED, false);
        view.setPadding(dp(16), dp(4), dp(16), dp(14));
        group.addView(view);
    }

    /** The accent color: a row of round swatches, the chosen one ringed and checked. */
    private void colorRow(LinearLayout group) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, 0, 0, dp(14));
        row.addView(line(R.drawable.ic_palette, Style.PINK, "Color", "The handle, the chosen page and the panel's button."));
        LinearLayout swatches = new LinearLayout(this);
        swatches.setGravity(Gravity.CENTER_VERTICAL);
        swatches.setPadding(dp(10), 0, dp(10), 0);
        for (String[] choice : Style.ACCENTS) {
            boolean chosen = choice[0].equalsIgnoreCase(layout.handleColor);
            ImageView swatch = new ImageView(this);
            GradientDrawable circle = Style.oval(Color.parseColor(choice[0]));
            if (chosen) circle.setStroke(dp(3), Color.WHITE);
            swatch.setBackground(circle);
            if (chosen) {
                swatch.setImageResource(R.drawable.ic_check);
                swatch.setColorFilter(Style.BLACK);
                swatch.setPadding(dp(7), dp(7), dp(7), dp(7));
            }
            swatch.setContentDescription(choice[1] + (chosen ? ", chosen" : ""));
            swatch.setOnClickListener(v -> { layout.handleColor = choice[0]; save(); });
            LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(dp(32), dp(32));
            at.setMargins(dp(3), 0, dp(3), 0);
            FrameLayout cell = new FrameLayout(this);
            cell.addView(swatch, new FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER));
            swatches.addView(cell, new LinearLayout.LayoutParams(0, dp(36), 1));
        }
        row.addView(swatches);
        add(group, row, true);
    }

    private void segmented(LinearLayout group, String title, String[] names, String[] values, String current, Consumer<String> change) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(16), dp(12), dp(16), dp(14));
        row.addView(Style.text(this, title, 16, Style.INK, false));
        LinearLayout pills = new LinearLayout(this);
        pills.setPadding(0, dp(10), 0, 0);
        int accent = Style.accent(layout);
        for (int i = 0; i < names.length; i++) {
            boolean on = values[i].equals(current);
            TextView pill = Style.text(this, names[i], 14, on ? accent : Style.MUTED, true);
            pill.setGravity(Gravity.CENTER);
            GradientDrawable look = Style.shape(0, dp(18));
            look.setStroke(Math.max(1, dp(1)), on ? accent : Style.LINE);
            pill.setBackground(look);
            pill.setContentDescription(title + " " + names[i] + (on ? ", chosen" : ""));
            final String value = values[i];
            pill.setOnClickListener(v -> change.accept(value));
            LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(0, dp(36), 1);
            if (i > 0) at.setMarginStart(dp(8));
            pills.addView(pill, at);
        }
        row.addView(pills);
        add(group, row, false);
    }

    /** A slider that updates the preview as it moves and saves when you let go. */
    private void slider(LinearLayout group, String title, String unit, int min, int max, int value, IntConsumer change) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(16), dp(12), dp(10), dp(8));
        LinearLayout top = new LinearLayout(this);
        top.setPadding(0, 0, dp(6), 0);
        top.addView(Style.text(this, title, 16, Style.INK, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView shown = Style.text(this, value + unit, 14, Style.MUTED, false);
        top.addView(shown);
        row.addView(top);
        SeekBar bar = new SeekBar(this);
        int accent = Style.accent(layout);
        bar.setProgressTintList(ColorStateList.valueOf(accent));
        bar.setThumbTintList(ColorStateList.valueOf(accent));
        bar.setMin(min);
        bar.setMax(max);
        bar.setProgress(value);
        bar.setContentDescription(title);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                shown.setText(progress + unit);
                if (!fromUser) return;
                change.accept(progress);
                refreshStage();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) { }
            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                change.accept(seekBar.getProgress());
                persist();
            }
        });
        row.addView(bar);
        add(group, row, false);
    }

    private View topBar(String title) {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(6), dp(6), dp(16), dp(6));
        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_back);
        back.setColorFilter(Style.INK);
        back.setScaleType(ImageView.ScaleType.CENTER);
        back.setContentDescription("Back");
        back.setBackground(Style.pressable(0, dp(24)));
        back.setOnClickListener(v -> goUp());
        bar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView name = Style.text(this, title, 20, Style.INK, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setPadding(dp(6), 0, 0, 0);
        Style.heading(name);
        bar.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return bar;
    }

    private String count(int n) { return n + (n == 1 ? " item" : " items"); }

    // ---- Bottom sheets ------------------------------------------------------------------------

    private LinearLayout sheetContent(String title) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        TextView heading = Style.text(this, title, 20, Style.INK, true);
        heading.setPadding(dp(4), dp(4), dp(4), dp(12));
        content.addView(heading);
        return content;
    }

    /** A sheet that slides up from the bottom, with rounded top corners and a grab bar. */
    @SuppressWarnings("deprecation")
    private Dialog sheet(View content, boolean tall) {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), dp(24));
        GradientDrawable panel = new GradientDrawable();
        panel.setColor(Style.BLACK);
        panel.setStroke(Math.max(1, dp(1)), Style.LINE);
        float r = dp(28);
        panel.setCornerRadii(new float[] {r, r, r, r, 0, 0, 0, 0});
        box.setBackground(panel);
        View grab = new View(this);
        grab.setBackground(Style.shape(Style.MUTED, dp(2)));
        grab.setAlpha(0.45f);
        LinearLayout.LayoutParams grabAt = new LinearLayout.LayoutParams(dp(32), dp(4));
        grabAt.gravity = Gravity.CENTER_HORIZONTAL;
        grabAt.bottomMargin = dp(14);
        box.addView(grab, grabAt);
        box.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                tall ? 0 : ViewGroup.LayoutParams.WRAP_CONTENT, tall ? 1 : 0));
        box.setOnApplyWindowInsetsListener((view, insets) -> {
            int bottom = Build.VERSION.SDK_INT >= 30
                    ? insets.getInsets(WindowInsets.Type.navigationBars() | WindowInsets.Type.ime()).bottom
                    : insets.getSystemWindowInsetBottom();
            view.setPadding(dp(20), dp(10), dp(20), dp(24) + bottom);
            return insets;
        });
        dialog.setContentView(box);
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            int height = tall ? Math.round(getResources().getDisplayMetrics().heightPixels * 0.86f) : ViewGroup.LayoutParams.WRAP_CONTENT;
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, height);
            window.setGravity(Gravity.BOTTOM);
            window.setDimAmount(0.55f);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        return dialog;
    }

    private void sheetRow(LinearLayout content, int icon, int color, String label, boolean red, Dialog[] sheet, Runnable action) {
        LinearLayout row = line(icon, color, label, null);
        row.setPadding(dp(4), dp(8), dp(4), dp(8));
        row.setMinimumHeight(dp(56));
        if (red) titleOf(row).setTextColor(Style.DANGER);
        row.setBackground(Style.pressable(0, dp(14)));
        row.setContentDescription(label);
        row.setOnClickListener(v -> {
            if (sheet[0] != null) sheet[0].dismiss();
            action.run();
        });
        content.addView(row);
    }

    private TextView primaryButton(String label, Runnable action) {
        int accent = Style.accent(layout);
        TextView button = Style.caps(this, label, 13, accent);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(50));
        button.setBackground(Style.pressableOutline(this, dp(25), accent));
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private EditText field(String hint) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setSingleLine(true);
        field.setTextColor(Style.INK);
        field.setHintTextColor(Style.MUTED);
        field.setTextSize(16);
        field.setBackground(Style.outlined(this, dp(16), Style.LINE));
        field.setPadding(dp(16), dp(14), dp(16), dp(14));
        return field;
    }

    private void keyboardFor(Dialog dialog, EditText field) {
        field.requestFocus();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
    }

    private void askText(String title, String initial, String hint, int max, Consumer<String> done) {
        LinearLayout content = sheetContent(title);
        EditText input = field(hint);
        input.setText(initial);
        input.setSelection(initial.length());
        content.addView(input);
        Dialog[] sheet = new Dialog[1];
        LinearLayout.LayoutParams buttonAt = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        buttonAt.topMargin = dp(16);
        content.addView(primaryButton("Save", () -> {
            String value = input.getText().toString().trim();
            if (value.isEmpty()) return;
            sheet[0].dismiss();
            done.accept(shorten(value, max));
        }), buttonAt);
        sheet[0] = sheet(content, false);
        keyboardFor(sheet[0], input);
    }

    /** A message with one action button (or just OK when action is null). */
    private void confirm(String title, String message, String action, Runnable confirmed) {
        LinearLayout content = sheetContent(title);
        TextView text = Style.text(this, message, 15, Style.TEXT, false);
        text.setPadding(dp(4), 0, dp(4), dp(16));
        content.addView(text);
        Dialog[] sheet = new Dialog[1];
        content.addView(primaryButton(action == null ? "OK" : action, () -> {
            sheet[0].dismiss();
            if (confirmed != null) confirmed.run();
        }));
        if (action != null) {
            TextView cancel = Style.text(this, "Cancel", 16, Style.accent(layout), true);
            cancel.setGravity(Gravity.CENTER);
            cancel.setMinHeight(dp(48));
            cancel.setOnClickListener(v -> sheet[0].dismiss());
            content.addView(cancel);
        }
        sheet[0] = sheet(content, false);
    }

    private void choosePage(String title, IntConsumer done) {
        LinearLayout content = sheetContent(title);
        Dialog[] sheet = new Dialog[1];
        for (int i = 0; i < layout.pages.size(); i++) {
            final int index = i;
            sheetRow(content, R.drawable.ic_apps, Style.BLUE, layout.pages.get(i).name, false, sheet, () -> done.accept(index));
        }
        sheet[0] = sheet(content, false);
    }

    /** A searchable list where tapping a row picks it. */
    private void pickOne(String title, List<String> labels, IntConsumer done) {
        LinearLayout content = sheetContent(title);
        EditText search = field("Search");
        content.addView(search);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(list);
        LinearLayout.LayoutParams scrollAt = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        scrollAt.topMargin = dp(8);
        content.addView(scroll, scrollAt);
        Dialog[] sheet = new Dialog[1];
        Runnable fill = () -> {
            list.removeAllViews();
            String query = search.getText().toString().trim().toLowerCase(Locale.getDefault());
            for (int i = 0; i < labels.size(); i++) {
                if (!query.isEmpty() && !labels.get(i).toLowerCase(Locale.getDefault()).contains(query)) continue;
                final int index = i;
                TextView row = Style.text(this, labels.get(i), 16, Style.INK, false);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinHeight(dp(52));
                row.setPadding(dp(8), 0, dp(8), 0);
                row.setBackground(Style.pressable(0, dp(14)));
                row.setOnClickListener(v -> { sheet[0].dismiss(); done.accept(index); });
                list.addView(row);
            }
        };
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable text) { fill.run(); }
        });
        fill.run();
        sheet[0] = sheet(content, true);
    }

    // ---- Small helpers ------------------------------------------------------------------------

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

    private int dp(int value) { return Style.dp(this, value); }
}
