package dev.nxnative.android;

import android.content.Context;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** One Switch 2 launch preference, shared with the running game's process. */
final class EldenGraphics {
    static final String KEY = "er_graphics";
    static final String[] PRESETS = {"Max", "Original", "Balanced", "Performance", "Custom"};
    static final int ORIGINAL = 1, CUSTOM = 4;
    static final String[] FIELDS = {
        "Texture filtering", "Anti-aliasing", "Ambient occlusion (SSAO)", "Depth of field",
        "Motion blur", "Shadows", "Lighting", "Effects", "Decals", "Reflections",
        "Water", "Shaders", "Volumetric effects"
    };
    // Original's 1.0.1 indices seed the editor only. Launching Original uses the engine defaults.
    static final String[] ROWS = {"4444444444444", "2333333333333", "2222222222222", "0000000000000"};
    private static final String[] STEPS = {"0", "1", "2", "3", "4"};

    private EldenGraphics() {}

    static String read(Context c, String id) {
        String value = Prefs.of(c).getString(Prefs.gameKey(KEY, id), "");
        if (value != null && value.matches("C?[0-4]{13}")) {
            if (value.startsWith("C")) return value;
            if (value.equals("0000010000000")) return ROWS[3]; // Former Performance workaround
            for (String row : ROWS) if (row.equals(value)) return value;
        }
        return "";
    }

    static int mode(String value) {
        if (value.isEmpty()) return ORIGINAL;
        for (int i = 0; i < ROWS.length; ++i) if (value.equals(ROWS[i])) return i;
        return CUSTOM;
    }

    static String indices(String value) {
        return value.isEmpty() ? ROWS[ORIGINAL] : value.startsWith("C") ? value.substring(1) : value;
    }

    static void save(Context c, String id, int mode, String custom) {
        String key = Prefs.gameKey(KEY, id);
        android.content.SharedPreferences.Editor edit = Prefs.of(c).edit();
        if (mode == ORIGINAL) edit.remove(key);
        else edit.putString(key, mode == CUSTOM ? "C" + custom : ROWS[mode]);
        edit.commit();
    }

    static void choose(Context c, String id, Runnable again) {
        String current = read(c, id);
        new PadFocus.Builder(c).setTitle("Graphics Settings")
                .setSingleChoiceItems(PRESETS, mode(current), (dialog, choice) -> {
                    dialog.dismiss();
                    if (choice == CUSTOM) custom(c, id, indices(current), again);
                    else {
                        save(c, id, choice, null);
                        again.run();
                    }
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private static void custom(Context c, String id, String initial, Runnable again) {
        char[] values = initial.toCharArray();
        ScrollView scroll = new ScrollView(c);
        LinearLayout column = new LinearLayout(c);
        column.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(c, 20);
        column.setPadding(pad, pad / 2, pad, pad);
        scroll.addView(column);
        for (int i = 0; i < FIELDS.length; i++) {
            int k = i;
            TextView title = new TextView(c);
            title.setTextSize(15);
            title.setPadding(0, pad / 2, 0, 0);
            column.addView(title);
            column.addView(StepSlider.view(c, FIELDS[i], STEPS, values[i] - '0', null, null,
                    title::setText, v -> values[k] = (char)('0' + v)));
        }
        new PadFocus.Builder(c).setTitle("Custom graphics").setView(scroll)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    save(c, id, CUSTOM, new String(values));
                    again.run();
                }).setNegativeButton(android.R.string.cancel, null).show();
    }
}
