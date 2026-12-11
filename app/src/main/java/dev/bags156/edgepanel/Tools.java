package dev.bags156.edgepanel;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Quick tools that can sit in the panel beside apps. Plain Java so the list can be unit tested. */
final class Tools {
    static final int NO_PERMISSION = 0, SYSTEM_SETTINGS = 1, ACCESSIBILITY = 2;

    static final class Tool {
        final String id, label, symbol;
        final int needs;
        Tool(String id, String label, String symbol, int needs) {
            this.id = id; this.label = label; this.symbol = symbol; this.needs = needs;
        }
    }

    static final List<Tool> ALL = Collections.unmodifiableList(Arrays.asList(
            new Tool("flashlight", "Flashlight", "🔦", NO_PERMISSION),
            new Tool("volume", "Volume", "🔊", NO_PERMISSION),
            new Tool("sound_mode", "Ring / vibrate", "📳", NO_PERMISSION),
            new Tool("wifi", "Wi-Fi", "📶", NO_PERMISSION),
            new Tool("internet", "Internet", "🌐", NO_PERMISSION),
            new Tool("bluetooth", "Bluetooth", "🎧", NO_PERMISSION),
            new Tool("nfc", "NFC", "💳", NO_PERMISSION),
            new Tool("settings", "Settings", "⚙️", NO_PERMISSION),
            new Tool("brightness", "Brightness", "☀️", SYSTEM_SETTINGS),
            new Tool("auto_brightness", "Auto brightness", "🔆", SYSTEM_SETTINGS),
            new Tool("rotation", "Auto-rotate", "🔄", SYSTEM_SETTINGS),
            new Tool("home", "Home", "🏠", ACCESSIBILITY),
            new Tool("back", "Back", "⬅️", ACCESSIBILITY),
            new Tool("recents", "Recent apps", "🗂️", ACCESSIBILITY),
            new Tool("notifications", "Notifications", "🔔", ACCESSIBILITY),
            new Tool("quick_settings", "Quick settings", "🎛️", ACCESSIBILITY),
            new Tool("power", "Power menu", "⚡", ACCESSIBILITY),
            new Tool("screenshot", "Screenshot", "📸", ACCESSIBILITY),
            new Tool("lock", "Lock screen", "🔒", ACCESSIBILITY),
            new Tool("split_screen", "Split screen", "🪟", ACCESSIBILITY)));

    static Tool find(String id) {
        for (Tool tool : ALL) if (tool.id.equals(id)) return tool;
        return null;
    }

    private Tools() {}
}
