package dev.bags156.edgepanel;

import org.junit.Test;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.*;

public class SettingsBackupTest {
    /** A version 1 file exactly as Edge Panel 0.2 and 0.3 wrote it. */
    private String version1(boolean right, String... pins) throws Exception {
        return new JSONObject().put("format", "dev.bags156.edgepanel.settings").put("version", 1)
                .put("edge", right ? "right" : "left").put("pins", new JSONArray(Arrays.asList(pins))).toString(2);
    }

    private static List<String> components(Layout layout) {
        List<String> result = new ArrayList<>();
        for (Layout.Item item : layout.pages.get(0).items) result.add(item.component);
        return result;
    }

    private String example() throws Exception {
        return SettingsBackup.fromPins(Arrays.asList("com.example/com.example.Main", "org.test/.Home"), false).encode();
    }

    @Test public void roundTripKeepsOrderAndEdge() throws Exception {
        SettingsBackup result = SettingsBackup.read(new ByteArrayInputStream(example().getBytes(StandardCharsets.UTF_8)));
        assertEquals(Arrays.asList("com.example/com.example.Main", "org.test/.Home"), components(result.layout));
        assertEquals(Layout.LEFT, result.layout.edge);
        JSONObject encoded = new JSONObject(result.encode());
        assertFalse(encoded.has("enabled"));
        assertEquals(2, encoded.getInt("version"));
    }

    @Test public void version1BackupsStillRestoreInOrder() throws Exception {
        SettingsBackup result = SettingsBackup.decode(version1(true, "b.app/.Second", "a.app/.First", "c.app/.Third"));
        assertEquals(Arrays.asList("b.app/.Second", "a.app/.First", "c.app/.Third"), components(result.layout));
        assertEquals(Layout.RIGHT, result.layout.edge);
        assertEquals(1, result.layout.pages.size());
    }

    @Test public void duplicatePinsKeepTheirFirstPosition() {
        SettingsBackup result = SettingsBackup.fromPins(Arrays.asList("a.b/.One", "a.b/.Two", "a.b/.One"), true);
        assertEquals(Arrays.asList("a.b/.One", "a.b/.Two"), components(result.layout));
    }

    @Test public void unicodeActivityNamesSurviveBackup() throws Exception {
        SettingsBackup original = SettingsBackup.fromPins(Collections.singletonList("org.example/.Écran"), true);
        assertEquals(components(original.layout), components(SettingsBackup.decode(original.encode()).layout));
    }

    @Test public void emptyBackupCanClearPinsDeliberately() throws Exception {
        SettingsBackup empty = SettingsBackup.fromPins(Collections.emptyList(), true);
        assertTrue(SettingsBackup.decode(empty.encode()).layout.pages.get(0).items.isEmpty());
    }

    @Test public void rejectsForeignAndUnsupportedBackups() throws Exception {
        JSONObject object = new JSONObject(example());
        object.put("format", "another.app");
        assertThrows(IllegalArgumentException.class, () -> SettingsBackup.decode(object.toString()));
        object.put("format", "dev.bags156.edgepanel.settings").put("version", 3);
        assertThrows(IllegalArgumentException.class, () -> SettingsBackup.decode(object.toString()));
        object.put("version", "2");
        assertThrows(IllegalArgumentException.class, () -> SettingsBackup.decode(object.toString()));
    }

    @Test public void rejectsBadEdgeAndAppEntries() throws Exception {
        JSONObject v1 = new JSONObject(version1(true, "a.b/.Main")).put("edge", "middle");
        assertThrows(IllegalArgumentException.class, () -> SettingsBackup.decode(v1.toString()));
        v1.put("edge", "left").getJSONArray("pins").put(0, 123);
        assertThrows(IllegalArgumentException.class, () -> SettingsBackup.decode(v1.toString()));
        assertThrows(IllegalArgumentException.class, () -> SettingsBackup.fromPins(Collections.singletonList("https://example.org"), true));
        JSONObject v2 = new JSONObject(example());
        v2.getJSONObject("layout").put("edge", "middle");
        assertThrows(IllegalArgumentException.class, () -> SettingsBackup.decode(v2.toString()));
        v2.getJSONObject("layout").put("edge", "both").getJSONArray("pages").getJSONObject(0)
                .getJSONArray("items").getJSONObject(0).put("component", "not a component");
        assertThrows(IllegalArgumentException.class, () -> SettingsBackup.decode(v2.toString()));
    }

    @Test public void rejectsTrailingContentAndMalformedJson() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> SettingsBackup.decode(example() + " {}"));
        assertThrows(Exception.class, () -> SettingsBackup.decode("{broken"));
    }

    @Test public void boundedReaderRejectsOversizeAndInvalidUtf8() {
        assertThrows(IOException.class, () -> SettingsBackup.read(new ByteArrayInputStream(new byte[SettingsBackup.MAX_BYTES + 1])));
        assertThrows(IOException.class, () -> SettingsBackup.read(new ByteArrayInputStream(new byte[] {(byte) 0xc3, 0x28})));
    }

    @Test public void refusesUnboundedPinCollections() {
        assertThrows(IllegalArgumentException.class, () -> SettingsBackup.fromPins(Collections.nCopies(513, "a.b/.Main"), true));
    }

    @Test public void backupsLeaveWidgetsOutButKeepEverythingElse() throws Exception {
        Layout layout = Layout.empty();
        Layout.Item widget = new Layout.Item(Layout.Item.WIDGET);
        widget.label = "Clock";
        widget.provider = "com.clock/.Widget";
        widget.widgetId = 7;
        layout.pages.get(0).items.add(Layout.Item.app("a.b/.Main"));
        layout.pages.get(0).items.add(widget);
        layout.pages.get(0).items.add(Layout.Item.tool("flashlight"));
        Layout restored = SettingsBackup.decode(new SettingsBackup(layout).encode()).layout;
        assertEquals(2, restored.pages.get(0).items.size());
        assertEquals(Layout.Item.APP, restored.pages.get(0).items.get(0).type);
        assertEquals(Layout.Item.TOOL, restored.pages.get(0).items.get(1).type);
        assertTrue(restored.widgetIds().isEmpty());
    }
}
