package dev.nxnative.android;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Names must match the archives' meta.json names, which determine installation folders. */
enum BundledTurnip {
    V39("Turnip Gen8 V39", "Turnip_Gen8_V39.zip", "Adreno 8xx", "bundled_turnip_gen8_v39_installed"),
    STANDARD("Mesa Turnip v27.0.0-20261217-r2", "Turnip-v27.0.0-20261217-r2.zip",
            "Adreno 6xx / 7xx", "bundled_turnip_standard_20261217_r2_installed");

    final String name, archive, family, seeded;
    BundledTurnip(String name, String archive, String family, String seeded) {
        this.name = name;
        this.archive = archive;
        this.family = family;
        this.seeded = seeded;
    }

    private static final Pattern ADRENO = Pattern.compile("(?i)^Adreno\\s+(?:\\(TM\\)\\s*)?([678][0-9]{2})\\b.*");

    static BundledTurnip forGpu(String renderer) {
        if (renderer == null) return null;
        Matcher m = ADRENO.matcher(renderer.trim());
        if (!m.matches()) return null;
        int model = Integer.parseInt(m.group(1));
        if (model >= 800) return V39;
        // Banner publishes separate experimental builds for these GPUs.
        if (model == 710 || model == 720 || model == 722) return null;
        return STANDARD;
    }
}
