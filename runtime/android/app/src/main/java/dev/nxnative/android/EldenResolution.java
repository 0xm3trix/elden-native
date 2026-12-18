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

    static double wideRatio(int width, int height) {
        if (width <= 0 || height <= 0) return 0;
        double ratio = (double) Math.max(width, height) / Math.min(width, height);
        return ratio > 16.0 / 9 ? Math.min(3, ratio) : 0;
    }

    static int width(int output) { return Integer.parseInt(OUTPUT.choices[output]) * 16 / 9; }

    // Keep the selected width and align the output to the game's four-pixel viewport grid.
    static int height(int output, double ratio) {
        int normal = Integer.parseInt(OUTPUT.choices[output]);
        if (ratio <= 16.0 / 9) return normal;
        int w = width(output);
        return Math.min(normal, 4 * Math.max((w + 11) / 12, (int)Math.round(w / ratio / 4)));
    }

    String[] labels(int output, String dynamic, String defaultLabel) {
        return labels(output, dynamic, defaultLabel, 0);
    }

    String[] labels(int output, String dynamic, String defaultLabel, double ratio) {
        String[] labels = new String[choices.length];
        for (int i = 0; i < choices.length; i++) {
            if (this == SCENE && i == 0) { labels[i] = dynamic; continue; }
            int index = this == OUTPUT ? i : output;
            int h = height(index, ratio), w = width(index);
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
