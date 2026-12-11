package dev.bags156.edgepanel;

import org.junit.Test;
import org.json.JSONObject;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

public class SettingsBackupTest {
    private String example() throws Exception {
        return new SettingsBackup(Arrays.asList("com.example/com.example.Main", "org.test/.Home"), false).encode();
    }

    @Test public void roundTripKeepsOrderAndEdge() throws Exception {
        SettingsBackup result = SettingsBackup.read(new ByteArrayInputStream(example().getBytes(StandardCharsets.UTF_8)));
        assertEquals(Arrays.asList("com.example/com.example.Main", "org.test/.Home"), result.pins);
        assertFalse(result.right);
        assertFalse(new JSONObject(result.encode()).has("enabled"));
    }

    @Test public void duplicatePinsKeepTheirFirstPosition() {
        SettingsBackup result = new SettingsBackup(Arrays.asList("a.b/.One", "a.b/.Two", "a.b/.One"), true);
        assertEquals(Arrays.asList("a.b/.One", "a.b/.Two"), result.pins);
    }

    @Test public void unicodeActivityNamesSurviveBackup() throws Exception {
        SettingsBackup original = new SettingsBackup(Collections.singletonList("org.example/.Écran"), true);
        assertEquals(original.pins, SettingsBackup.decode(original.encode()).pins);
    }

    @Test public void emptyBackupCanClearPinsDeliberately() throws Exception {
        assertTrue(SettingsBackup.decode(new SettingsBackup(Collections.emptyList(), true).encode()).pins.isEmpty());
    }

    @Test public void rejectsForeignAndUnsupportedBackups() throws Exception {
        JSONObject object = new JSONObject(example());
        object.put("format", "another.app");
        assertThrows(IllegalArgumentException.class, () -> SettingsBackup.decode(object.toString()));
        object.put("format", "dev.bags156.edgepanel.settings").put("version", 2);
        assertThrows(IllegalArgumentException.class, () -> SettingsBackup.decode(object.toString()));
        object.put("version", "1");
        assertThrows(IllegalArgumentException.class, () -> SettingsBackup.decode(object.toString()));
    }

    @Test public void rejectsBadEdgeAndAppEntries() throws Exception {
        JSONObject object = new JSONObject(example()).put("edge", "middle");
        assertThrows(IllegalArgumentException.class, () -> SettingsBackup.decode(object.toString()));
        object.put("edge", "left").getJSONArray("pins").put(0, 123);
        assertThrows(IllegalArgumentException.class, () -> SettingsBackup.decode(object.toString()));
        assertThrows(IllegalArgumentException.class, () -> new SettingsBackup(Collections.singletonList("https://example.org"), true));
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
        assertThrows(IllegalArgumentException.class, () -> new SettingsBackup(Collections.nCopies(513, "a.b/.Main"), true));
    }
}
