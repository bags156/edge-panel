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
import java.util.List;

/**
 * Versioned interchange format. It never contains permissions, service-enabled state or widgets
 * (widget IDs belong to one installation and can't be carried to another).
 * Version 2 holds a full layout; version 1 files (ordered pins and an edge) still restore.
 */
final class SettingsBackup {
    static final int MAX_BYTES = 1024 * 1024;
    static final int VERSION = 2;
    static final String FORMAT = "dev.bags156.edgepanel.settings";
    private static final int MAX_V1_PINS = 512;
    final Layout layout;

    SettingsBackup(Layout layout) {
        if (layout == null) throw new IllegalArgumentException("Nothing to back up");
        this.layout = layout;
    }

    /** A version 1 layout: launcher components in order, on the left or right edge. */
    static SettingsBackup fromPins(List<String> pins, boolean right) {
        if (pins == null || pins.size() > MAX_V1_PINS) throw new IllegalArgumentException("Too many pinned apps");
        return new SettingsBackup(Layout.fromPins(pins, right));
    }

    String encode() throws JSONException {
        String json = new JSONObject().put("format", FORMAT).put("version", VERSION)
                .put("layout", layout.toJson(false)).toString(2);
        if (json.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new IllegalArgumentException("Backup exceeds 1 MB");
        }
        return json;
    }

    static SettingsBackup decode(String json) throws JSONException {
        if (json.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new IllegalArgumentException("Backup exceeds 1 MB");
        }
        JSONTokener tokens = new JSONTokener(json);
        Object parsed = tokens.nextValue();
        if (!(parsed instanceof JSONObject) || tokens.nextClean() != 0) {
            throw new IllegalArgumentException("Choose an Edge Panel settings backup");
        }
        JSONObject object = (JSONObject) parsed;
        if (!object.has("format") || !FORMAT.equals(object.get("format"))) {
            throw new IllegalArgumentException("Choose an Edge Panel settings backup");
        }
        Object version = object.has("version") ? object.get("version") : null;
        if (!(version instanceof Number)) throw new IllegalArgumentException("This backup version is not supported");
        double number = ((Number) version).doubleValue();
        if (number == 1.0) return decodeVersion1(object);
        if (number != 2.0) throw new IllegalArgumentException("This backup version is not supported");
        Object layout = object.has("layout") ? object.get("layout") : null;
        if (!(layout instanceof JSONObject)) throw new IllegalArgumentException("Choose an Edge Panel settings backup");
        return new SettingsBackup(Layout.fromJson((JSONObject) layout, false));
    }

    private static SettingsBackup decodeVersion1(JSONObject object) throws JSONException {
        Object edge = object.get("edge");
        if (!"left".equals(edge) && !"right".equals(edge)) {
            throw new IllegalArgumentException("Backup contains an invalid edge setting");
        }
        JSONArray array = object.getJSONArray("pins");
        if (array.length() > MAX_V1_PINS) throw new IllegalArgumentException("Too many pinned apps");
        List<String> pins = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            Object pin = array.get(i);
            if (!(pin instanceof String)) throw new IllegalArgumentException("Backup contains an invalid app entry");
            pins.add((String) pin);
        }
        return fromPins(pins, "right".equals(edge));
    }

    static SettingsBackup read(InputStream input) throws IOException, JSONException {
        if (input == null) throw new IOException("Could not open the backup");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (bytes.size() + count > MAX_BYTES) throw new IOException("Backup exceeds 1 MB");
            bytes.write(buffer, 0, count);
        }
        String text = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes.toByteArray())).toString();
        return decode(text);
    }
}
