package dev.nxnative.android;

/** Output framebuffer and gameplay viewport. Index zero keeps the original game behaviour. */
enum EldenResolution {
    OUTPUT("er_output", "DM_ER_OUTPUT", "1080", "900", "720"),
    SCENE("er_scene", "DM_ER_SCENE", "", "100", "87.5", "75", "62.5", "50");

    final String key, env;
    final String[] choices;

    EldenResolution(String key, String env, String... choices) {
        this.key = key;
        this.env = env;
        this.choices = choices;
    }

    static final String TITLE_ID = "0400F5802371E000";
    static boolean supports(String id) { return TITLE_ID.equalsIgnoreCase(id); }

    int index(String stored) {
        for (int i = 1; i < choices.length; i++) if (choices[i].equals(stored)) return i;
        return 0;
    }

    // The game rounds viewport dimensions to the nearest four pixels.
    String[] labels(int output, String dynamic, String defaultLabel) {
        String[] labels = new String[choices.length];
        for (int i = 0; i < choices.length; i++) {
            if (this == SCENE && i == 0) { labels[i] = dynamic; continue; }
            int h = Integer.parseInt(OUTPUT.choices[this == OUTPUT ? i : output]);
            int w = h * 16 / 9;
            if (this == SCENE) {
                double scale = Double.parseDouble(choices[i]) / 100;
                labels[i] = choices[i] + "% · " + (4 * Math.round(w / 4.0 * scale)) + " × " + (4 * Math.round(h / 4.0 * scale));
            } else {
                labels[i] = w + " × " + h + (i == 0 ? " · " + defaultLabel : "");
            }
        }
        return labels;
    }
}
