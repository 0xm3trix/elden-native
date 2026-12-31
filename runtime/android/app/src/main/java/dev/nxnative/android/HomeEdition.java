package dev.nxnative.android;

import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Environment;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;

/** Only the dual build offers edition selection. The two engines never share game records. */
public final class HomeEdition {
    static final boolean DUAL = BuildConfig.NX_PS4;
    private static final String PREFS = "edition";
    private static final String PS4 = "ps4";
    public static final String PANEL = "elden_panel";

    static boolean ps4(Context context) {
        return DUAL && context.getSharedPreferences(PREFS, 0).getBoolean(PS4, false);
    }

    // The PS4 launcher runs in another process. This is only a UI hint. The
    // launcher checks the actual folder and platform again before every launch.
    private static File marker(Context context) {
        return new File(context.getNoBackupFilesDir(), "ps4-ready");
    }

    public static void publishReady(Context context, boolean ready) {
        File file = marker(context);
        if (file.exists() == ready) return;
        try {
            if (ready) file.createNewFile();
            else java.nio.file.Files.deleteIfExists(file.toPath());
        } catch (java.io.IOException e) {
            android.util.Log.w("EldenNative", "Could not update PS4 home status", e);
        }
    }

    static boolean ready(Context context) {
        return Environment.isExternalStorageManager() && marker(context).isFile();
    }

    static final int SETTINGS_RESULT = 301;
    static final String SECTION = "elden_section";

    enum Category {
        FOLDER("Game files", R.drawable.er_folder),
        LANGUAGE("Language", R.drawable.er_language),
        DISPLAY("Display", R.drawable.ic_display),
        DRIVER("Graphics driver", R.drawable.er_chip),
        CONTROLS("Controls", R.drawable.ic_gamepad),
        SAVES("Saves", R.drawable.er_save),
        DIAGNOSTICS("Diagnostics", R.drawable.er_pulse),
        ABOUT("About", R.drawable.er_info);

        final String label;
        final int icon;
        Category(String label, int icon) { this.label = label; this.icon = icon; }
    }

    // The narrow menu needs no game data. Only open the PS4 process for a detail page.
    static void settingsList(MainActivity a, LinearLayout content) {
        content.addView(Ui.header(a, Ui.back(a, v -> a.page(false)), Tx.s(R.string.settings_settings), null));
        LinearLayout menu = Ui.add(content, Ui.listCard(a), 10);
        for (Category category : Category.values()) {
            TextView row = Ui.navItem(a, category.icon, category.label, false, v -> openSection(a, category));
            row.setCompoundDrawablesRelativeWithIntrinsicBounds(row.getCompoundDrawablesRelative()[0],
                    null, Ui.icon(a, R.drawable.ic_chevron, R.color.bn_text_2), null);
            menu.addView(row);
        }
    }

    static void openSection(MainActivity a, Category category) {
        a.startActivityForResult(launcher(a, "settings").putExtra(SECTION, category.ordinal())
                .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION), SETTINGS_RESULT);
    }

    private static Intent launcher(MainActivity a, String panel) {
        return new Intent().setClassName(a, "com.daedalus.eldenring.Launcher").putExtra(PANEL, panel);
    }

    static void open(MainActivity activity, String panel) {
        if ("settings".equals(panel) && activity.getResources().getConfiguration().screenWidthDp < 600) {
            activity.page(true);
            return;
        }
        if ("setup".equals(panel)) {
            boolean access = Environment.isExternalStorageManager();
            String[] choices = access ? new String[]{"A PS4 game folder containing eboot.bin", "A PS4 package (.pkg)"}
                    : new String[]{Tx.s(R.string.home_allow_all_files_access)};
            new PadFocus.Builder(activity).setTitle(Tx.s(R.string.home_add_game_your_dump_is))
                    .setItems(choices, (dialog, which) -> {
                        if (access) open(activity, which == 0 ? "folder" : "package");
                        else activity.openAccessSettings();
                    }).setNegativeButton(Tx.s(R.string.common_cancel), null).show();
            return;
        }
        activity.startActivity(launcher(activity, panel));
    }

    static View selector(MainActivity activity, boolean ps4) {
        LinearLayout group = new LinearLayout(activity);
        group.setGravity(Gravity.CENTER);
        for (boolean playstation : new boolean[]{false, true}) {
            boolean selected = playstation == ps4;
            TextView label = new TextView(activity);
            label.setText(playstation ? "PS4" : "Switch 2");
            label.setTextSize(13);
            label.setTypeface(Typeface.SERIF);
            label.setTextColor(selected ? 0xffffe4a0 : 0xffe1d9c6);
            label.setGravity(Gravity.CENTER);
            label.setSelected(selected);
            label.setFocusable(true);
            label.setForeground(activity.ring(10, false));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(selected ? 0xaa523f1d : 0x80080b0e);
            bg.setStroke(Ui.dp(activity, 1), selected ? 0xffd6b671 : 0x706e6552);
            bg.setCornerRadius(Ui.dp(activity, 4));
            android.graphics.drawable.InsetDrawable pill = new android.graphics.drawable.InsetDrawable(
                    bg, 1, Ui.dp(activity, 8), 1, Ui.dp(activity, 8));
            label.setBackground(pill);
            label.setPadding(0,0,0,0);
            label.setOnClickListener(v -> {
                if (selected) return;
                activity.getSharedPreferences(PREFS, 0).edit().putBoolean(PS4, playstation).apply();
                activity.refresh();
            });
            group.addView(label, Ui.dp(activity, playstation ? 49 : 76), Ui.dp(activity, 48));
        }
        return group;
    }

    private HomeEdition() {}
}
