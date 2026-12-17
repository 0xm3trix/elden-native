package dev.nxnative.android;

import java.util.Map;

/** The Vulkan probe reports the custom driver's folder and whether its library was mapped. */
final class DriverOverlay {
    private DriverOverlay() {}

    static String name(Map<String, String> facts, String system) {
        String custom = facts.get("driver.custom");
        String name;
        if (custom == null) {
            // A failed or timed-out probe cannot confirm which driver loaded.
            name = facts.get("driver.name");
            if (name == null || name.isEmpty()) return null;
        } else if (custom.isEmpty() || "0".equals(facts.get("driver.customMapped"))) {
            String reported = facts.get("driver.name");
            name = reported == null || reported.isEmpty() ? system : system + " (" + reported + ")";
        } else {
            name = custom.replace('_', ' ');
        }
        return compact(name);
    }

    static String compact(String name) {
        return name != null && name.length() > 24 ? name.substring(0, 23) + "\u2026" : name;
    }
}
