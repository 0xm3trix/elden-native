package dev.nxnative.android;

import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.util.TypedValue;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Single-game title screen. MainActivity owns the pack check and all launch decisions. */
final class EldenHome extends LinearLayout {
    private static final int GOLD = 0xffe5c98b, IVORY = 0xfffff1d2, LIGHT = 0xffffe5a1;
    private final MainActivity a;
    private final boolean wide;
    final Ui.Action primary;
    final boolean ps4, ps4Ready;
    private final FrameLayout launchFrame;
    final TextView status;
    final LinearLayout info;
    private final View dot, settings;

    EldenHome(MainActivity a, Game g, OnClickListener github) {
        super(a);
        this.a = a;
        ps4 = HomeEdition.ps4(a);
        ps4Ready = ps4 && HomeEdition.ready(a);
        boolean installed = ps4 ? ps4Ready : g != null;
        setOrientation(VERTICAL);
        wide = getResources().getConfiguration().screenWidthDp > getResources().getConfiguration().screenHeightDp;
        LinearLayout header = Ui.row(a);
        header.setGravity(Gravity.CENTER_VERTICAL);
        addView(header, new LayoutParams(-1, dp(48)));
        ImageView crest = new ImageView(a);
        crest.setImageResource(R.drawable.ic_launcher_monochrome);
        crest.setColorFilter(GOLD);
        header.addView(crest, new LayoutParams(dp(44), dp(44)));
        TextView version = text("v" + BuildConfig.VERSION_NAME, 13, GOLD);
        version.setGravity(Gravity.CENTER_VERTICAL);
        version.setLetterSpacing(.06f);
        header.addView(version, new LayoutParams(0, -1, 1));
        if (HomeEdition.DUAL) header.addView(HomeEdition.selector(a, ps4));
        header.addView(tool(R.drawable.ic_github, R.string.er_github, github));

        ScrollView scroll = new ScrollView(a);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        addView(scroll, new LayoutParams(-1, 0, 1));
        LinearLayout body = new LinearLayout(a);
        body.setOrientation(VERTICAL);
        body.setGravity(wide ? Gravity.LEFT | Gravity.CENTER_VERTICAL : Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        scroll.addView(body, new FrameLayout.LayoutParams(-1, -2));
        LinearLayout menu = new LinearLayout(a);
        menu.setOrientation(VERTICAL);
        int width = getResources().getConfiguration().screenWidthDp;
        int height = getResources().getConfiguration().screenHeightDp;
        int panelWidth = Math.min(440, Math.round(width * (wide ? .44f : .84f)));
        LayoutParams panel = new LayoutParams(dp(panelWidth), -2);
        if (wide) panel.leftMargin = dp(18);
        panel.bottomMargin = dp(wide ? 12 : Math.min(64, height / 23));
        body.addView(menu, panel);

        TextView title = text("ELDEN NATIVE", 36, 0xfffae6b6);
        SpannableString heading = new SpannableString(title.getText());
        for (int i : new int[]{0, 6})
            heading.setSpan(new RelativeSizeSpan(1.22f), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        title.setText(heading);
        title.setTypeface(Typeface.SERIF);
        title.setLetterSpacing(.045f);
        title.setSingleLine();
        title.setIncludeFontPadding(false);
        title.setAutoSizeTextTypeUniformWithConfiguration(14, 44, 1, TypedValue.COMPLEX_UNIT_DIP);
        title.setShadowLayer(dp(5), 0, 1, 0xff000000);
        LayoutParams headingBox = new LayoutParams(-1, dp(Math.min(65, panelWidth / 6)));
        headingBox.bottomMargin = dp(wide ? 12 : 20);
        menu.addView(title, headingBox);

        info = new LinearLayout(a);
        info.setOrientation(VERTICAL);
        info.setGravity(wide ? Gravity.START : Gravity.CENTER_HORIZONTAL);
        status = Ui.status(a, Tx.s(R.string.home_checking), R.color.bn_text_2);
        status.setGravity(Gravity.CENTER);
        status.setVisibility(GONE);
        info.addView(status);
        if (!installed) {
            TextView hint = text(ps4 ? "Select a PS4 game folder or install a .pkg to get started." : Tx.s(R.string.er_choose_game), 15, IVORY);
            hint.setPadding(0, 0, 0, dp(16));
            info.addView(hint);
        }
        menu.addView(info, new LayoutParams(-1, -2));

        int rowHeight = wide ? Math.max(48, Math.min(60, height / 8)) : Math.max(52, Math.min(68, width / 6));
        primary = entry(!installed ? R.drawable.ic_add : R.drawable.ic_play,
                !installed ? R.string.home_add_game : ps4 ? R.string.er_launch : R.string.home_checking, rowHeight, true,
                v -> {
                    if (ps4) HomeEdition.open(a, installed ? "play" : "setup");
                    else if (g == null) a.addGame();
                    else a.launch(g);
                });
        // PadFocus owns the action foreground. Keep the animation independent of its focus ring.
        launchFrame = new FrameLayout(a);
        launchFrame.addView(primary, new FrameLayout.LayoutParams(-1, -2));
        menu.addView(launchFrame, new LayoutParams(-1, -2));
        if (installed) {
            launchFrame.setForeground(new LaunchGlitter(launchFrame, primary, Tx.s(R.string.er_launch)));
            primary.setEnabled(false);
            if (ps4) primary.setOnLongClickListener(v -> { HomeEdition.open(a, "setup"); return true; });
            menu.addView(entry(R.drawable.ic_speed, R.string.game_performance, rowHeight, false,
                    v -> { if (ps4) HomeEdition.open(a, "performance"); else GameSettings.open(a, g); }), new LayoutParams(-1, -2));
            menu.addView(entry(R.drawable.er_save, R.string.game_saves, rowHeight, false,
                    v -> { if (ps4) HomeEdition.open(a, "saves"); else GameSettings.openSaves(a, g); }), new LayoutParams(-1, -2));
        }
        FrameLayout box = new FrameLayout(a);
        settings = entry(R.drawable.ic_settings, R.string.home_settings, rowHeight, false, v -> { if (ps4) HomeEdition.open(a, "settings"); else a.page(true); });
        box.addView(settings, new FrameLayout.LayoutParams(-1, -2));
        dot = new View(a);
        dot.setBackground(Ui.round(GOLD, dp(6), 0, 0));
        FrameLayout.LayoutParams badge = new FrameLayout.LayoutParams(dp(8), dp(8), Gravity.TOP | Gravity.END);
        badge.topMargin = dp(8);
        badge.setMarginEnd(dp(32));
        box.addView(dot, badge);
        menu.addView(box, new LayoutParams(-1, -2));
        updateDot();
        if (ps4Ready) checked();
        else if (g == null) focusPrimary();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && launchFrame != null) launchFrame.invalidate();
    }

    void checked() {
        primary.setText(Tx.s(R.string.er_launch));
        primary.icon.setImageDrawable(null); // Keep the icon slot for the flame.
        primary.setEnabled(true);
        launchFrame.invalidate();
        focusPrimary();
    }

    private void focusPrimary() {
        primary.post(() -> {
            if (isAttachedToWindow() && !isInTouchMode() && a.getCurrentFocus() == null) primary.requestFocus();
        });
    }

    void updateDot() {
        dot.setVisibility(Updater.dot(a) ? VISIBLE : GONE);
        UpdateCheck.Update u = Updater.waiting;
        settings.setContentDescription(Tx.s(R.string.home_settings) +
                (Updater.dot(a) && u != null ? ", " + Tx.s(R.string.settings_update_ready, u.label()) : ""));
    }

    private int dp(int n) { return Ui.dp(a, n); }

    private Ui.Action entry(int icon, int label, int height, boolean main, OnClickListener click) {
        Ui.Action item = Ui.action(a, icon, Tx.s(label), Ui.Kind.QUIET, click);
        item.setMinimumHeight(dp(height));
        item.setGravity(wide ? Gravity.START | Gravity.CENTER_VERTICAL : Gravity.CENTER);
        item.setPadding(dp(wide ? 14 : 10), 0, dp(10), 0);
        if (!wide) {
            // Balance the leading icon so the label itself sits on the screen centerline.
            LayoutParams labelParams = (LayoutParams) item.label.getLayoutParams();
            labelParams.setMarginEnd(item.icon.getLayoutParams().width + labelParams.getMarginStart());
        }
        item.icon.setImageTintList(ColorStateList.valueOf(main ? LIGHT : GOLD));
        item.label.setTypeface(Typeface.SERIF);
        item.label.setTextColor(main ? LIGHT : IVORY);
        item.label.setLetterSpacing(.035f);
        item.label.setTextSize(height >= 56 ? 21 : 18);
        item.label.setShadowLayer(dp(main ? 6 : 3), 0, 0, main ? 0x99eead3c : 0xff000000);
        item.label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, highlight());
        states.addState(new int[]{android.R.attr.state_pressed}, highlight());
        states.addState(new int[]{}, new android.graphics.drawable.ColorDrawable(0));
        item.setBackground(new RippleDrawable(ColorStateList.valueOf(0x35ffe6a1), states, null));
        item.setForeground(null);
        return item;
    }

    private LayerDrawable highlight() {
        GradientDrawable.Orientation across = GradientDrawable.Orientation.LEFT_RIGHT;
        GradientDrawable glow = new GradientDrawable(across,
                new int[]{wide ? 0x30b28436 : 0x00d9ad53, 0x98e9bc5f, 0x00d9ad53});
        int[] edge = {0x00ffda8b, 0xffffeaad, 0x00bca462};
        LayerDrawable band = new LayerDrawable(new android.graphics.drawable.Drawable[]{
                glow, new GradientDrawable(across, edge), new GradientDrawable(across, edge)});
        for (int i = 1; i <= 2; i++) {
            band.setLayerHeight(i, Math.max(1, dp(1) / 2));
            band.setLayerGravity(i, Gravity.FILL_HORIZONTAL | (i == 1 ? Gravity.TOP : Gravity.BOTTOM));
        }
        return band;
    }

    private TextView text(String s, int size, int color) {
        TextView t = Ui.text(a, s, size, R.color.bn_text, 500);
        t.setTextColor(color);
        t.setGravity(wide ? Gravity.START | Gravity.CENTER_VERTICAL : Gravity.CENTER);
        return t;
    }

    private ImageView tool(int icon, int name, OnClickListener click) {
        ImageView b = new ImageView(a);
        b.setImageResource(icon);
        b.setColorFilter(GOLD);
        b.setPadding(dp(12), dp(12), dp(12), dp(12));
        b.setContentDescription(Tx.s(name));
        b.setTooltipText(Tx.s(name));
        b.setForeground(a.ring(24, false));
        b.setFocusable(true);
        b.setOnClickListener(click);
        b.setLayoutParams(new LayoutParams(dp(48), dp(48)));
        return b;
    }
}
