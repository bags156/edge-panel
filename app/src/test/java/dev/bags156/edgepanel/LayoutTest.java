package dev.bags156.edgepanel;

import org.junit.Test;
import org.json.JSONObject;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import static org.junit.Assert.*;

public class LayoutTest {
    private static Layout full() {
        Layout layout = Layout.empty();
        layout.edge = Layout.BOTH;
        layout.handleColor = "#FCD34D";
        layout.handleOpacity = 0;
        layout.handleWidth = 20;
        layout.handleHeight = 200;
        layout.handlePosition = 30;
        layout.hideInFullscreen = true;
        layout.hideWithKeyboard = true;
        layout.haptics = false;
        layout.columns = 4;
        layout.iconSize = 48;
        layout.labels = false;
        layout.background = Layout.DARK;
        layout.autoStart = false;
        Layout.Page apps = layout.pages.get(0);
        Layout.Item popup = Layout.Item.app("com.example/.Main");
        popup.popup = true;
        apps.items.add(popup);
        Layout.Item pair = new Layout.Item(Layout.Item.PAIR);
        pair.component = "com.a/.A";
        pair.second = "com.b/.B";
        apps.items.add(pair);
        Layout.Item contact = new Layout.Item(Layout.Item.CONTACT);
        contact.label = "Hannah";
        contact.number = "+1 (555) 010-2030";
        contact.action = Layout.Item.CALL;
        apps.items.add(contact);
        Layout.Item web = new Layout.Item(Layout.Item.WEB);
        web.label = "News";
        web.url = "https://example.org/news";
        apps.items.add(web);
        Layout.Item shortcut = new Layout.Item(Layout.Item.SHORTCUT);
        shortcut.label = "Directions home";
        shortcut.intent = "intent:#Intent;action=android.intent.action.VIEW;end";
        shortcut.icon = "iVBORw0KGgo=";
        apps.items.add(shortcut);
        Layout.Item folder = new Layout.Item(Layout.Item.FOLDER);
        folder.label = "Work";
        folder.items.add(Layout.Item.app("com.mail/.Inbox"));
        folder.items.add(Layout.Item.tool("screenshot"));
        apps.items.add(folder);
        Layout.Item widget = new Layout.Item(Layout.Item.WIDGET);
        widget.label = "Clock";
        widget.provider = "com.clock/com.clock.Widget$Provider";
        widget.widgetId = 42;
        widget.height = 260;
        apps.items.add(widget);
        Layout.Page tools = new Layout.Page("Tools");
        tools.items.add(Layout.Item.tool("flashlight"));
        layout.pages.add(tools);
        return layout;
    }

    @Test public void everySettingAndItemSurvivesSaving() throws Exception {
        Layout original = full();
        String saved = original.toJson(true).toString();
        Layout loaded = Layout.fromJson(new JSONObject(saved), true);
        assertEquals(saved, loaded.toJson(true).toString());
        assertEquals(Layout.BOTH, loaded.edge);
        assertFalse(loaded.autoStart);
        assertEquals(2, loaded.pages.size());
        assertEquals(7, loaded.pages.get(0).items.size());
        assertTrue(loaded.pages.get(0).items.get(0).popup);
        assertEquals(Layout.Item.CALL, loaded.pages.get(0).items.get(2).action);
        assertEquals(2, loaded.pages.get(0).items.get(5).items.size());
        assertEquals(new HashSet<>(Arrays.asList(42)), loaded.widgetIds());
    }

    @Test public void missingSettingsUseDefaults() throws Exception {
        Layout loaded = Layout.fromJson(new JSONObject().put("pages", new org.json.JSONArray()), true);
        assertEquals(Layout.RIGHT, loaded.edge);
        assertEquals(4, loaded.columns);
        assertEquals(44, loaded.iconSize);
        assertEquals(5, loaded.handleWidth);
        assertEquals(Layout.BLACK, loaded.background);
        assertTrue(loaded.autoStart);
        // Saved before version 4: Widgets and Contacts pages join after Apps.
        assertEquals(java.util.Arrays.asList("Apps", "Widgets", "Contacts"), names(loaded));
    }

    @Test public void layoutsFrom051GetWidgetsAndContactsPagesOnce() throws Exception {
        JSONObject old = new JSONObject().put("style", 3).put("pages", new org.json.JSONArray()
                .put(new JSONObject().put("name", "Apps").put("items", new org.json.JSONArray()
                        .put(new JSONObject().put("type", "app").put("component", "a.b/.Main"))))
                .put(new JSONObject().put("name", "contacts").put("items", new org.json.JSONArray())));
        Layout moved = Layout.fromJson(old, true);
        assertEquals(java.util.Arrays.asList("Apps", "contacts", "Widgets"), names(moved));
        assertEquals("p1", moved.pages.get(0).id);
        assertEquals(1, moved.pages.get(0).items.size());
        // Saved again, it stays as it is: no more pages are added.
        Layout again = Layout.fromJson(moved.toJson(true), true);
        assertEquals(names(moved), names(again));
        assertEquals(moved.toJson(true).toString(), again.toJson(true).toString());
    }

    @Test public void appsToHideInAreSavedAndMatchedByPackage() throws Exception {
        Layout layout = Layout.starter();
        layout.hideIn.add("com.brave.browser/com.google.android.apps.chrome.Main");
        Layout loaded = Layout.fromJson(layout.toJson(true), true);
        assertEquals(layout.hideIn, loaded.hideIn);
        assertTrue(loaded.hidesIn("com.brave.browser"));
        assertFalse(loaded.hidesIn("com.brave"));
        assertFalse(loaded.hidesIn(null));
        // Layouts saved before 0.12 have no list: nothing is hidden in.
        JSONObject older = layout.toJson(true);
        older.getJSONObject("handle").remove("hideIn");
        assertTrue(Layout.fromJson(older, true).hideIn.isEmpty());
        JSONObject bad = layout.toJson(true);
        bad.getJSONObject("handle").put("hideIn", new org.json.JSONArray().put("not an app"));
        try {
            Layout.fromJson(bad, true);
            fail("a bad entry should be refused");
        } catch (IllegalArgumentException expected) { }
    }

    @Test public void aSavedSwipeMenuIsLeftBehind() throws Exception {
        // As 0.6 to 0.9 saved it: the pages and look load as they were, and the menu is gone once saved.
        JSONObject json = Layout.starter().toJson(true);
        json.put("menu", new JSONObject().put("on", true).put("choices", new org.json.JSONArray()
                .put(new JSONObject().put("type", "page").put("page", "p1"))
                .put(new JSONObject().put("type", "tool").put("tool", "flashlight"))
                .put(new JSONObject().put("type", "none"))));
        json.getJSONArray("pages").getJSONObject(0).getJSONArray("items")
                .put(new JSONObject().put("type", "app").put("component", "a.b/.Main"));
        Layout loaded = Layout.fromJson(json, true);
        assertEquals(java.util.Arrays.asList("Apps", "Widgets", "Contacts"), names(loaded));
        assertEquals("a.b/.Main", loaded.pages.get(0).items.get(0).component);
        assertFalse(loaded.toJson(true).has("menu"));
    }

    private static java.util.List<String> names(Layout layout) {
        java.util.List<String> names = new java.util.ArrayList<>();
        for (Layout.Page page : layout.pages) names.add(page.name);
        return names;
    }

    @Test public void layoutsFrom040MoveToTheNewLookOnlyWhereUnchanged() throws Exception {
        JSONObject old = full().toJson(true);
        old.remove("style");
        old.getJSONObject("handle").put("width", 14).put("height", 112).put("color", "#93C5FD").put("opacity", 100);
        old.getJSONObject("panel").put("iconSize", 56).remove("background");
        Layout moved = Layout.fromJson(old, true);
        assertEquals(5, moved.handleWidth);
        assertEquals(64, moved.handleHeight);
        assertEquals(Layout.DEFAULT_COLOR, moved.handleColor);
        assertEquals(80, moved.handleOpacity);
        assertEquals(44, moved.iconSize);
        assertEquals(Layout.BLACK, moved.background);
        JSONObject chosen = full().toJson(true);
        chosen.remove("style");
        Layout kept = Layout.fromJson(chosen, true);
        assertEquals(20, kept.handleWidth);
        assertEquals("#FCD34D", kept.handleColor);
        assertEquals(0, kept.handleOpacity);
        assertEquals(44, kept.iconSize); // every icon bigger than 44 dp shrinks, chosen or not
        assertEquals(4, kept.columns);
        assertEquals(Layout.STYLE, kept.toJson(true).getInt("style"));
    }

    @Test public void layoutsFrom050FitTwentyFourApps() throws Exception {
        JSONObject old = full().toJson(true).put("style", 2);
        old.getJSONObject("panel").put("columns", 3).put("iconSize", 52);
        Layout moved = Layout.fromJson(old, true);
        assertEquals(4, moved.columns);
        assertEquals(44, moved.iconSize);
        JSONObject chosen = full().toJson(true).put("style", 2);
        chosen.getJSONObject("panel").put("columns", 5).put("iconSize", 40);
        Layout kept = Layout.fromJson(chosen, true);
        assertEquals(5, kept.columns);
        assertEquals(40, kept.iconSize);
        JSONObject current = full().toJson(true);
        current.getJSONObject("panel").put("columns", 3).put("iconSize", 60);
        Layout same = Layout.fromJson(current, true);
        assertEquals(3, same.columns);
        assertEquals(60, same.iconSize);
    }

    @Test public void pinsFromVersion1KeepTheirOrder() {
        Layout layout = Layout.fromPins(Arrays.asList("z.app/.Z", "a.app/.A", "m.app/.M"), false);
        assertEquals(Layout.LEFT, layout.edge);
        assertEquals("z.app/.Z", layout.pages.get(0).items.get(0).component);
        assertEquals("a.app/.A", layout.pages.get(0).items.get(1).component);
        assertEquals("m.app/.M", layout.pages.get(0).items.get(2).component);
    }

    @Test public void rejectsOutOfRangeAppearance() throws Exception {
        for (String[] bad : new String[][] {{"columns", "9"}, {"iconSize", "10"}}) {
            JSONObject json = full().toJson(true);
            json.getJSONObject("panel").put(bad[0], Integer.parseInt(bad[1]));
            assertThrows(IllegalArgumentException.class, () -> Layout.fromJson(json, true));
        }
        JSONObject color = full().toJson(true);
        color.getJSONObject("handle").put("color", "blue");
        assertThrows(IllegalArgumentException.class, () -> Layout.fromJson(color, true));
        JSONObject opacity = full().toJson(true);
        opacity.getJSONObject("handle").put("opacity", 100.5);
        assertThrows(IllegalArgumentException.class, () -> Layout.fromJson(opacity, true));
    }

    @Test public void rejectsUnsafeOrMalformedItems() throws Exception {
        String[][] cases = {
                {"web", "url", "javascript:alert(1)"},
                {"web", "url", "https://exa mple.org"},
                {"contact", "number", "call me"},
                {"tool", "tool", "self_destruct"},
                {"contact", "action", "video"},
        };
        for (String[] bad : cases) {
            JSONObject json = full().toJson(true);
            org.json.JSONArray pages = json.getJSONArray("pages");
            int changed = 0;
            for (int p = 0; p < pages.length(); p++) changed += replace(pages.getJSONObject(p).getJSONArray("items"), bad);
            assertTrue(bad[2], changed > 0);
            assertThrows(bad[2], IllegalArgumentException.class, () -> Layout.fromJson(json, true));
        }
    }

    /** Sets one field on every item of a type, including inside folders. Returns how many changed. */
    private static int replace(org.json.JSONArray items, String[] bad) throws Exception {
        int changed = 0;
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            if (bad[0].equals(item.getString("type"))) { item.put(bad[1], bad[2]); changed++; }
            if (item.has("items")) changed += replace(item.getJSONArray("items"), bad);
        }
        return changed;
    }

    @Test public void foldersCannotHoldFoldersOrWidgets() throws Exception {
        JSONObject json = full().toJson(true);
        org.json.JSONArray items = json.getJSONArray("pages").getJSONObject(0).getJSONArray("items");
        JSONObject folder = items.getJSONObject(5);
        folder.getJSONArray("items").put(new JSONObject(folder.toString()));
        assertThrows(IllegalArgumentException.class, () -> Layout.fromJson(json, true));
        JSONObject widgetInside = full().toJson(true);
        org.json.JSONArray pageItems = widgetInside.getJSONArray("pages").getJSONObject(0).getJSONArray("items");
        pageItems.getJSONObject(5).getJSONArray("items").put(pageItems.getJSONObject(6));
        assertThrows(IllegalArgumentException.class, () -> Layout.fromJson(widgetInside, true));
    }

    @Test public void limitsPagesAndItems() throws Exception {
        JSONObject json = full().toJson(true);
        org.json.JSONArray pages = json.getJSONArray("pages");
        while (pages.length() <= Layout.MAX_PAGES) pages.put(new JSONObject().put("name", "More").put("items", new org.json.JSONArray()));
        assertThrows(IllegalArgumentException.class, () -> Layout.fromJson(json, true));
    }

    @Test public void toolIdsAreUnique() {
        Set<String> ids = new HashSet<>();
        for (Tools.Tool tool : Tools.ALL) assertTrue(tool.id, ids.add(tool.id));
        assertNotNull(Tools.find("flashlight"));
        assertNull(Tools.find("missing"));
    }

    @Test public void countsToolPermissions() {
        Layout layout = full();
        assertTrue(layout.usesTool(Tools.ACCESSIBILITY)); // screenshot, inside a folder
        assertFalse(layout.usesTool(Tools.SYSTEM_SETTINGS));
    }

    @Test public void webAddressesMustBeHttp() {
        assertTrue(Layout.isWebAddress("https://wa.me/15551234567"));
        assertTrue(Layout.isWebAddress("HTTP://example.org"));
        assertFalse(Layout.isWebAddress("https://"));
        assertFalse(Layout.isWebAddress("file:///sdcard/secret"));
        assertFalse(Layout.isWebAddress("intent://evil#Intent;end"));
    }

    @Test public void swipingUpForRecentAppsWorksOnlyOnPagesOfApps() {
        java.util.List<Layout.Item> items = new java.util.ArrayList<>();
        assertFalse("an empty page", Layout.isAppPage(items));
        Layout.Item contact = new Layout.Item(Layout.Item.CONTACT);
        items.add(contact);
        assertFalse("only contacts", Layout.isAppPage(items));
        items.add(Layout.Item.app("com.example/.Main"));
        assertTrue("apps and contacts", Layout.isAppPage(items));
        items.add(new Layout.Item(Layout.Item.WIDGET));
        assertFalse("a widget scrolls up and down itself", Layout.isAppPage(items));
    }
}
