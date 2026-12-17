package dev.nxnative.android;

import java.util.HashMap;
import java.util.Map;

public final class DriverOverlayJvmTest {
    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }

    public static void main(String[] args) {
        Map<String, String> facts = new HashMap<>();
        check(DriverOverlay.compact(null) == null);
        check("Adreno 840".equals(DriverOverlay.compact("Adreno 840")));
        check("12345678901234567890123\u2026".equals(DriverOverlay.compact("1234567890123456789012345")));
        check(DriverOverlay.name(facts, "System") == null);
        facts.put("driver.custom", "Turnip_Gen8_V39");
        facts.put("driver.customMapped", "1");
        String label = DriverOverlay.name(facts, "System");
        check("Turnip Gen8 V39".equals(label));
        facts.put("driver.customMapped", "0");
        check("System".equals(DriverOverlay.name(facts, "System")));
        facts.put("driver.custom", "");
        facts.put("driver.name", "Qualcomm");
        check("System (Qualcomm)".equals(DriverOverlay.name(facts, "System")));
        facts.put("driver.custom", "Long_custom_driver_name_123456");
        facts.put("driver.customMapped", "1");
        check(DriverOverlay.name(facts, "System").length() == 24);
    }
}
