package dev.bags156.edgepanel;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Everything the panel shows and how it looks: pages of items, the edge handles and the grid.
 * Plain Java (only org.json) so the format and its validation can be unit tested off the phone.
 */
final class Layout {
    static final String LEFT = "left", RIGHT = "right", BOTH = "both";
    static final int MAX_PAGES = 10, MAX_ITEMS = 512, MAX_FOLDER_ITEMS = 60;
    static final String DEFAULT_COLOR = "#A8C7FA";
    static final String BLACK = "black", DARK = "dark";
    /**
     * Version 2 is the slim, Message Center style handle; 3 the smaller four-across grid; 4 adds page
     * ids and the swipe menu. Layouts saved before a version get its changes once.
     */
    static final int STYLE = 4;
    /** The swipe menu's slots: straight in (also a quick swipe or a tap), up and down. */
    static final int STRAIGHT = 0, UP = 1, DOWN = 2, SLOTS = 3;
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,40}");
    static final Pattern COMPONENT = Pattern.compile("[\\p{L}\\p{N}_.$]+/[\\p{L}\\p{N}_.$]+");
    private static final Pattern NUMBER = Pattern.compile("[0-9+*#(),;. \\-]{1,64}");
    private static final Pattern COLOR = Pattern.compile("#[0-9A-Fa-f]{6}");

    String edge = RIGHT;
    /** The accent: the handle, the chosen tab and the panel's button. */
    String handleColor = DEFAULT_COLOR;
    int handleOpacity = 80;    // percent
    int handleWidth = 5;       // dp, the bar's thickness
    int handleHeight = 64;     // dp, the bar's length
    int handlePosition = 50;   // percent of the screen height, measured to the handle's middle
    boolean hideInFullscreen;
    boolean hideWithKeyboard;
    boolean haptics = true;
    int columns = 4;
    int iconSize = 44;         // dp: four across and six down shows 24 apps at once
    boolean labels = true;
    String background = BLACK;
    boolean autoStart = true;
    final List<Page> pages = new ArrayList<>();
    /** Swipe in, drag to one of these and let go. Off: a swipe opens the straight-in choice. */
    boolean menu = true;
    final Choice[] choices = {Choice.none(), Choice.none(), Choice.none()};

    static final class Page {
        /** Stays the same when the page is renamed or moved, so the swipe menu can point at it. */
        String id;
        String name;
        final List<Item> items = new ArrayList<>();
        Page(String name) { this(newId(), name); }
        Page(String id, String name) { this.id = id; this.name = name; }
    }

    static String newId() { return "p" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    /** One of the swipe menu's choices. */
    static final class Choice {
        static final String NONE = "none", PAGE = "page", ALL_APPS = "allApps", APP = "app", TOOL = "tool";
        final String type;
        String page;       // page: its id
        String component;  // app
        String tool;       // tool

        Choice(String type) { this.type = type; }

        static Choice none() { return new Choice(NONE); }
        static Choice page(Page page) { Choice choice = new Choice(PAGE); choice.page = page.id; return choice; }
        static Choice app(String component) { Choice choice = new Choice(APP); choice.component = component; return choice; }
        static Choice tool(String id) { Choice choice = new Choice(TOOL); choice.tool = id; return choice; }

        boolean isNone() { return NONE.equals(type); }

        JSONObject toJson() throws JSONException {
            JSONObject json = new JSONObject().put("type", type);
            if (PAGE.equals(type)) json.put("page", page);
            if (APP.equals(type)) json.put("component", component);
            if (TOOL.equals(type)) json.put("tool", tool);
            return json;
        }

        static Choice fromJson(Object value) throws JSONException {
            if (!(value instanceof JSONObject)) throw invalid("swipe menu choice");
            JSONObject json = (JSONObject) value;
            Choice choice = new Choice(text(json, "type", 20));
            switch (choice.type) {
                case NONE: case ALL_APPS: break;
                case PAGE:
                    choice.page = text(json, "page", 40);
                    if (!ID.matcher(choice.page).matches()) throw invalid("page id");
                    break;
                case APP: choice.component = component(json, "component"); break;
                case TOOL:
                    choice.tool = text(json, "tool", 40);
                    if (Tools.find(choice.tool) == null) throw invalid("quick tool");
                    break;
                default: throw invalid("swipe menu choice");
            }
            return choice;
        }
    }

    int pageIndex(String id) {
        for (int i = 0; i < pages.size(); i++) if (pages.get(i).id.equals(id)) return i;
        return -1;
    }

    /** How many of the menu's slots hold something; with one or none the handle just opens straight in. */
    int menuChoices() {
        int count = 0;
        for (Choice choice : choices) if (!choice.isNone()) count++;
        return count;
    }

    /**
     * Points choices at pages that still exist: a deleted page's choice goes back to the first page
     * (straight in) or to nothing (up and down).
     */
    void repairMenu() {
        for (int slot = 0; slot < SLOTS; slot++) {
            Choice choice = choices[slot];
            boolean broken = choice.isNone() ? slot == STRAIGHT
                    : Choice.PAGE.equals(choice.type) && pageIndex(choice.page) < 0;
            if (broken) choices[slot] = slot == STRAIGHT ? Choice.page(pages.get(0)) : Choice.none();
        }
    }

    static final class Item {
        static final String APP = "app", PAIR = "pair", CONTACT = "contact", WEB = "web",
                SHORTCUT = "shortcut", TOOL = "tool", FOLDER = "folder", WIDGET = "widget";
        static final String DIAL = "dial", CALL = "call", MESSAGE = "message";

        final String type;
        String component;   // app, and the first app of a pair
        String second;      // pair
        boolean popup;      // app: open in a pop-up window
        String label;       // contact, web, shortcut, folder, widget
        String number;      // contact
        String action = DIAL; // contact
        String url;         // web
        String intent;      // shortcut, as an intent: URI
        String icon;        // shortcut, Base64 PNG; contact, its photo as Base64 JPEG
        String tool;        // tool
        int widgetId = -1;  // widget
        String provider;    // widget
        int height = 180;   // widget, dp
        final List<Item> items = new ArrayList<>(); // folder

        Item(String type) { this.type = type; }

        static Item app(String component) { Item item = new Item(APP); item.component = component; return item; }
        static Item tool(String id) { Item item = new Item(TOOL); item.tool = id; return item; }

        String packageName() {
            String value = component != null ? component : provider;
            if (value == null) return null;
            int slash = value.indexOf('/');
            return slash < 0 ? null : value.substring(0, slash);
        }

        /** Folders hold apps, pairs, contacts, links, shortcuts and tools; not other folders or widgets. */
        boolean fitsInFolder() { return !FOLDER.equals(type) && !WIDGET.equals(type); }

        JSONObject toJson(boolean includeWidgets) throws JSONException {
            JSONObject json = new JSONObject().put("type", type);
            switch (type) {
                case APP:
                    json.put("component", component);
                    if (popup) json.put("popup", true);
                    break;
                case PAIR: json.put("component", component).put("second", second); break;
                case CONTACT:
                    json.put("label", label).put("number", number).put("action", action);
                    if (icon != null) json.put("icon", icon);
                    break;
                case WEB: json.put("label", label).put("url", url); break;
                case SHORTCUT:
                    json.put("label", label).put("intent", intent);
                    if (icon != null) json.put("icon", icon);
                    break;
                case TOOL: json.put("tool", tool); break;
                case FOLDER:
                    JSONArray children = new JSONArray();
                    for (Item child : items) children.put(child.toJson(includeWidgets));
                    json.put("label", label).put("items", children);
                    break;
                case WIDGET:
                    if (!includeWidgets) return null;
                    json.put("label", label).put("provider", provider).put("widgetId", widgetId).put("height", height);
                    break;
                default: throw new IllegalStateException("Unknown item type " + type);
            }
            return json;
        }

        /** Returns null for a widget when widgets are not allowed (backups never carry them). */
        static Item fromJson(Object value, boolean inFolder, boolean allowWidgets) throws JSONException {
            if (!(value instanceof JSONObject)) throw invalid("panel item");
            JSONObject json = (JSONObject) value;
            String type = text(json, "type", 20);
            Item item = new Item(type);
            switch (type) {
                case APP:
                    item.component = component(json, "component");
                    item.popup = flag(json, "popup", false);
                    break;
                case PAIR:
                    item.component = component(json, "component");
                    item.second = component(json, "second");
                    break;
                case CONTACT:
                    item.label = text(json, "label", 100);
                    item.number = text(json, "number", 64);
                    if (!NUMBER.matcher(item.number).matches()) throw invalid("phone number");
                    item.action = json.has("action") ? text(json, "action", 10) : DIAL;
                    if (!DIAL.equals(item.action) && !CALL.equals(item.action) && !MESSAGE.equals(item.action)) {
                        throw invalid("contact action");
                    }
                    item.icon = picture(json, "contact photo");
                    break;
                case WEB:
                    item.label = text(json, "label", 100);
                    item.url = text(json, "url", 2048);
                    if (!isWebAddress(item.url)) throw invalid("web address");
                    break;
                case SHORTCUT:
                    item.label = text(json, "label", 100);
                    item.intent = text(json, "intent", 4096);
                    item.icon = picture(json, "shortcut icon");
                    break;
                case TOOL:
                    item.tool = text(json, "tool", 40);
                    if (Tools.find(item.tool) == null) throw invalid("quick tool");
                    break;
                case FOLDER:
                    if (inFolder) throw invalid("folder inside a folder");
                    item.label = text(json, "label", 100);
                    JSONArray children = json.getJSONArray("items");
                    if (children.length() > MAX_FOLDER_ITEMS) throw invalid("folder size");
                    for (int i = 0; i < children.length(); i++) {
                        Item child = fromJson(children.get(i), true, allowWidgets);
                        if (child != null) item.items.add(child);
                    }
                    break;
                case WIDGET:
                    if (inFolder) throw invalid("widget inside a folder");
                    if (!allowWidgets) return null;
                    item.label = text(json, "label", 100);
                    item.provider = component(json, "provider");
                    item.widgetId = number(json, "widgetId", 0, Integer.MAX_VALUE, -1);
                    item.height = number(json, "height", 40, 600, 180);
                    if (item.widgetId < 0) throw invalid("widget");
                    break;
                default: throw invalid("panel item type");
            }
            return item;
        }
    }

    /** An optional picture stored as Base64, or null. */
    private static String picture(JSONObject json, String what) throws JSONException {
        if (!json.has("icon")) return null;
        String value = text(json, "icon", 65536);
        try { Base64.getDecoder().decode(value); }
        catch (IllegalArgumentException error) { throw invalid(what); }
        return value;
    }

    static boolean isWebAddress(String url) {
        String lower = url.toLowerCase(Locale.ROOT);
        return (lower.startsWith("https://") || lower.startsWith("http://")) && url.length() > lower.indexOf("//") + 2
                && !url.matches(".*\\s.*");
    }

    /** A new layout with one empty page. */
    static Layout empty() {
        Layout layout = new Layout();
        layout.pages.add(new Page("Apps"));
        layout.repairMenu();
        return layout;
    }

    /** What a new install starts with: Apps, Widgets and Contacts pages, one swipe direction each. */
    static Layout starter() {
        Layout layout = empty();
        layout.addMenuPages();
        return layout;
    }

    /**
     * Adds Widgets and Contacts pages (unless pages with those names exist) and points the swipe menu
     * at the first page (straight in), Widgets (up) and Contacts (down).
     */
    private void addMenuPages() {
        Page widgets = pageNamed("Widgets"), contacts = pageNamed("Contacts");
        if (widgets == null && pages.size() < MAX_PAGES) pages.add(widgets = new Page("Widgets"));
        if (contacts == null && pages.size() < MAX_PAGES) pages.add(contacts = new Page("Contacts"));
        choices[STRAIGHT] = Choice.page(pages.get(0));
        choices[UP] = widgets != null && widgets != pages.get(0) ? Choice.page(widgets) : Choice.none();
        choices[DOWN] = contacts != null && contacts != pages.get(0) ? Choice.page(contacts) : Choice.none();
    }

    private Page pageNamed(String name) {
        for (Page page : pages) if (page.name.trim().equalsIgnoreCase(name)) return page;
        return null;
    }

    /** Version 1 kept an ordered list of launcher components and a left/right choice. Order is kept exactly. */
    static Layout fromPins(List<String> pins, boolean right) {
        Layout layout = empty();
        layout.edge = right ? RIGHT : LEFT;
        for (String pin : new LinkedHashSet<>(pins)) {
            if (pin == null || pin.length() > 512 || !COMPONENT.matcher(pin).matches()) {
                throw new IllegalArgumentException("Backup contains an invalid app entry");
            }
            layout.pages.get(0).items.add(Item.app(pin));
        }
        return layout;
    }

    JSONObject toJson(boolean includeWidgets) throws JSONException {
        JSONObject handle = new JSONObject().put("color", handleColor).put("opacity", handleOpacity)
                .put("width", handleWidth).put("height", handleHeight).put("position", handlePosition)
                .put("hideInFullscreen", hideInFullscreen).put("hideWithKeyboard", hideWithKeyboard)
                .put("haptics", haptics);
        JSONObject panel = new JSONObject().put("columns", columns).put("iconSize", iconSize).put("labels", labels)
                .put("background", background);
        JSONArray pageArray = new JSONArray();
        for (Page page : pages) {
            JSONArray items = new JSONArray();
            for (Item item : page.items) {
                JSONObject json = item.toJson(includeWidgets);
                if (json != null) items.put(json);
            }
            pageArray.put(new JSONObject().put("id", page.id).put("name", page.name).put("items", items));
        }
        JSONArray choiceArray = new JSONArray();
        for (Choice choice : choices) choiceArray.put(choice.toJson());
        JSONObject swipeMenu = new JSONObject().put("on", menu).put("choices", choiceArray);
        return new JSONObject().put("style", STYLE).put("edge", edge).put("autoStart", autoStart)
                .put("handle", handle).put("panel", panel).put("menu", swipeMenu).put("pages", pageArray);
    }

    static Layout fromJson(JSONObject json, boolean allowWidgets) throws JSONException {
        Layout layout = new Layout();
        layout.edge = json.has("edge") ? text(json, "edge", 10) : RIGHT;
        if (!LEFT.equals(layout.edge) && !RIGHT.equals(layout.edge) && !BOTH.equals(layout.edge)) {
            throw invalid("edge setting");
        }
        layout.autoStart = flag(json, "autoStart", true);
        if (json.has("handle")) {
            JSONObject handle = object(json, "handle");
            layout.handleColor = handle.has("color") ? text(handle, "color", 7) : DEFAULT_COLOR;
            if (!COLOR.matcher(layout.handleColor).matches()) throw invalid("handle color");
            layout.handleOpacity = number(handle, "opacity", 0, 100, 80);
            layout.handleWidth = number(handle, "width", 3, 40, 5);
            layout.handleHeight = number(handle, "height", 32, 320, 64);
            layout.handlePosition = number(handle, "position", 5, 95, 50);
            layout.hideInFullscreen = flag(handle, "hideInFullscreen", false);
            layout.hideWithKeyboard = flag(handle, "hideWithKeyboard", false);
            layout.haptics = flag(handle, "haptics", true);
        }
        if (json.has("panel")) {
            JSONObject panel = object(json, "panel");
            layout.columns = number(panel, "columns", 1, 5, 4);
            layout.iconSize = number(panel, "iconSize", 32, 72, 44);
            layout.labels = flag(panel, "labels", true);
            layout.background = panel.has("background") ? text(panel, "background", 10) : BLACK;
            if (!BLACK.equals(layout.background) && !DARK.equals(layout.background)) throw invalid("panel background");
        }
        int style = number(json, "style", 1, 99, 1);
        if (style < 2) {
            // Saved by 0.4.0: anything still at that version's defaults moves to the new, slimmer look.
            if (layout.handleWidth == 14 && layout.handleHeight == 112) { layout.handleWidth = 5; layout.handleHeight = 64; }
            if ("#93C5FD".equalsIgnoreCase(layout.handleColor)) layout.handleColor = DEFAULT_COLOR;
            if (layout.handleOpacity == 100) layout.handleOpacity = 80;
        }
        if (style < 3) {
            // 0.5.0's three big icons across were too big: move to four across with smaller icons.
            if (layout.columns == 3) layout.columns = 4;
            if (layout.iconSize > 44) layout.iconSize = 44;
        }
        JSONArray pageArray = json.getJSONArray("pages");
        if (pageArray.length() > MAX_PAGES) throw invalid("number of pages");
        for (int p = 0; p < pageArray.length(); p++) {
            if (!(pageArray.get(p) instanceof JSONObject)) throw invalid("page");
            JSONObject pageJson = pageArray.getJSONObject(p);
            // Pages saved before version 4 have no id; numbering them keeps loading predictable.
            String id = pageJson.has("id") ? text(pageJson, "id", 40) : "p" + (p + 1);
            if (!ID.matcher(id).matches()) throw invalid("page id");
            if (layout.pageIndex(id) >= 0) id = newId();
            Page page = new Page(id, text(pageJson, "name", 40));
            JSONArray items = pageJson.getJSONArray("items");
            if (items.length() > MAX_ITEMS) throw invalid("number of items");
            for (int i = 0; i < items.length(); i++) {
                Item item = Item.fromJson(items.get(i), false, allowWidgets);
                if (item != null) page.items.add(item);
            }
            layout.pages.add(page);
        }
        if (layout.pages.isEmpty()) layout.pages.add(new Page("Apps"));
        if (json.has("menu")) {
            JSONObject swipeMenu = object(json, "menu");
            layout.menu = flag(swipeMenu, "on", true);
            JSONArray choiceArray = swipeMenu.getJSONArray("choices");
            if (choiceArray.length() > SLOTS) throw invalid("swipe menu");
            for (int i = 0; i < choiceArray.length(); i++) layout.choices[i] = Choice.fromJson(choiceArray.get(i));
        } else if (style < 4) {
            layout.addMenuPages();
        }
        layout.repairMenu();
        return layout;
    }

    Layout copy() {
        try { return fromJson(toJson(true), true); }
        catch (JSONException error) { throw new IllegalStateException(error); }
    }

    Set<Integer> widgetIds() {
        Set<Integer> ids = new LinkedHashSet<>();
        for (Page page : pages) for (Item item : page.items) if (Item.WIDGET.equals(item.type)) ids.add(item.widgetId);
        return ids;
    }

    int itemCount() {
        int count = 0;
        for (Page page : pages) count += page.items.size();
        return count;
    }

    boolean usesTool(int needs) {
        for (Page page : pages) for (Item item : page.items) {
            if (needsTool(item, needs)) return true;
            for (Item child : item.items) if (needsTool(child, needs)) return true;
        }
        return false;
    }

    private static boolean needsTool(Item item, int needs) {
        Tools.Tool tool = Item.TOOL.equals(item.type) ? Tools.find(item.tool) : null;
        return tool != null && tool.needs == needs;
    }

    private static IllegalArgumentException invalid(String what) {
        return new IllegalArgumentException("Layout contains an invalid " + what);
    }

    private static String text(JSONObject json, String key, int max) throws JSONException {
        Object value = json.get(key);
        if (!(value instanceof String) || ((String) value).trim().isEmpty() || ((String) value).length() > max) {
            throw invalid(key);
        }
        return (String) value;
    }

    private static String component(JSONObject json, String key) throws JSONException {
        String value = text(json, key, 512);
        if (!COMPONENT.matcher(value).matches()) throw invalid("app entry");
        return value;
    }

    private static JSONObject object(JSONObject json, String key) throws JSONException {
        Object value = json.get(key);
        if (!(value instanceof JSONObject)) throw invalid(key);
        return (JSONObject) value;
    }

    private static int number(JSONObject json, String key, int min, int max, int fallback) throws JSONException {
        if (!json.has(key)) return fallback;
        Object value = json.get(key);
        if (!(value instanceof Number)) throw invalid(key);
        double number = ((Number) value).doubleValue();
        if (number != Math.rint(number) || number < min || number > max) throw invalid(key);
        return (int) number;
    }

    private static boolean flag(JSONObject json, String key, boolean fallback) throws JSONException {
        if (!json.has(key)) return fallback;
        Object value = json.get(key);
        if (!(value instanceof Boolean)) throw invalid(key);
        return (Boolean) value;
    }
}
