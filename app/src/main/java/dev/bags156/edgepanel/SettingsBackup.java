package dev.bags156.edgepanel;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;

/** Versioned interchange format. It never contains permissions or service-enabled state. */
final class SettingsBackup {
    static final int MAX_BYTES = 65536;
    private static final int MAX_PINS = 512;
    final List<String> pins;
    final boolean right;

    SettingsBackup(List<String> pins, boolean right) {
        if (pins == null || pins.size() > MAX_PINS) throw new IllegalArgumentException("Too many pinned apps");
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String pin : pins) {
            if (pin == null || pin.length() > 512 || !pin.matches("[\\p{L}\\p{N}_.$]+/[\\p{L}\\p{N}_.$]+")) {
                throw new IllegalArgumentException("Backup contains an invalid app entry");
            }
            unique.add(pin);
        }
        this.pins = Collections.unmodifiableList(new ArrayList<>(unique));
        this.right = right;
    }

    String encode() throws JSONException {
        String json = new JSONObject().put("format", "dev.bags156.edgepanel.settings")
                .put("version", 1).put("edge", right ? "right" : "left")
                .put("pins", new JSONArray(pins)).toString(2);
        if (json.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new IllegalArgumentException("Backup exceeds 64 KB");
        }
        return json;
    }

    static SettingsBackup decode(String json) throws JSONException {
        if (json.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new IllegalArgumentException("Backup exceeds 64 KB");
        }
        JSONTokener tokens = new JSONTokener(json);
        Object parsed = tokens.nextValue();
        if (!(parsed instanceof JSONObject) || tokens.nextClean() != 0) {
            throw new IllegalArgumentException("Choose an Edge Panel settings backup");
        }
        JSONObject object = (JSONObject) parsed;
        if (!"dev.bags156.edgepanel.settings".equals(object.get("format"))) {
            throw new IllegalArgumentException("Choose an Edge Panel settings backup");
        }
        Object version = object.get("version");
        if (!(version instanceof Number) || ((Number) version).doubleValue() != 1.0) {
            throw new IllegalArgumentException("This backup version is not supported");
        }
        Object edge = object.get("edge");
        if (!"left".equals(edge) && !"right".equals(edge)) {
            throw new IllegalArgumentException("Backup contains an invalid edge setting");
        }
        JSONArray array = object.getJSONArray("pins");
        if (array.length() > MAX_PINS) throw new IllegalArgumentException("Too many pinned apps");
        List<String> pins = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            Object pin = array.get(i);
            if (!(pin instanceof String)) throw new IllegalArgumentException("Backup contains an invalid app entry");
            pins.add((String) pin);
        }
        return new SettingsBackup(pins, "right".equals(edge));
    }

    static SettingsBackup read(InputStream input) throws IOException, JSONException {
        if (input == null) throw new IOException("Could not open the backup");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (bytes.size() + count > MAX_BYTES) throw new IOException("Backup exceeds 64 KB");
            bytes.write(buffer, 0, count);
        }
        String text = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes.toByteArray())).toString();
        return decode(text);
    }
}
