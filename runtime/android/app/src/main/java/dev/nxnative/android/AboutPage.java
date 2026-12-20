package dev.nxnative.android;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.widget.LinearLayout;

/** The same About cards for both launchers. PS4 also ships offline component licenses. */
public final class AboutPage {
    private AboutPage() {}

    public static void add(Activity a, LinearLayout content, Runnable ps4Licenses) {
        boolean ps4 = ps4Licenses != null;
        LinearLayout about = Ui.add(content, Ui.card(a), 8);
        int size = Ui.dp(a, 56);
        Ui.add(about, Ui.badge(a, 56), 0, new LinearLayout.LayoutParams(size, size));
        Ui.add(about, Ui.heading(a, Tx.s(R.string.settings_banana_native_version, BuildConfig.VERSION_NAME)), 10);
        Ui.add(about, Ui.small(a, Tx.s(ps4 ? R.string.er_ps4_description : R.string.er_description)), 6);

        LinearLayout links = Ui.add(content, Ui.listCard(a), 8);
        links.addView(new Ui.Setting(a, R.drawable.ic_github, Tx.s(R.string.er_project),
                v -> open(a, UpdateCheck.PROJECT_URL)).chevron(a).view);
        links.addView(new Ui.Setting(a, R.drawable.er_bug, Tx.s(R.string.er_report),
                v -> open(a, UpdateCheck.PROJECT_URL + "/issues/new")).chevron(a).view);
        links.addView(new Ui.Setting(a, R.drawable.ic_github, "MaliBridge by ASEbrahim",
                v -> open(a, "https://github.com/ASEbrahim/MaliBridge")).chevron(a).view);
        links.addView(new Ui.Setting(a, R.drawable.er_info, Tx.s(R.string.er_credits),
                v -> credits(a, ps4Licenses)).value(Tx.s(ps4 ? R.string.er_ps4_credit_note : R.string.er_credit_note))
                .chevron(a).view);
    }

    private static void credits(Activity a, Runnable ps4Licenses) {
        String license = UpdateCheck.PROJECT_URL + "/blob/main/LICENSE";
        if (ps4Licenses == null) {
            open(a, license);
            return;
        }
        new PadFocus.Builder(a).setTitle(Tx.s(R.string.er_credits))
                .setItems(new String[]{"Elden Native license", "Daedalus project and credits", "PS4 component licenses"},
                        (dialog, which) -> {
                            if (which == 0) open(a, license);
                            else if (which == 1) open(a, "https://github.com/erickmendes22/Elden-Ring-Daedalus-Android");
                            else ps4Licenses.run();
                        }).setNegativeButton(Tx.s(R.string.common_cancel), null).show();
    }

    private static void open(Activity a, String url) {
        try { a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (ActivityNotFoundException e) {
            new PadFocus.Builder(a).setMessage(Tx.s(R.string.err_no_app_can_open, url))
                    .setPositiveButton(android.R.string.ok, null).show();
        }
    }
}
