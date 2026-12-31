package dev.nxnative.android;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Elden Native navigation around the live PS4 controls. No Switch preferences are written. */
public final class Ps4Panel {
    public static class Dialog extends PadFocus.Builder {
        public Dialog(Context context) { super(context); }
    }

    public static String route(Activity a) {
        String value = a.getIntent().getStringExtra(HomeEdition.PANEL);
        return value == null ? "setup" : value;
    }

    private record Section(String label, int icon, List<View> cards) {}
    private final ArrayList<Section> sections = new ArrayList<>();
    private final Activity a;
    private final String route;
    private final boolean wide;
    private final TextView status;
    private final BananaBackgroundView background;
    private final FrameLayout frame;
    private int selected;
    private ScrollView pane;
    private final java.util.Set<View> styled = new java.util.HashSet<>();

    public Ps4Panel(Activity a, int selected, TextView status, LinearLayout games,
                    LinearLayout folder, LinearLayout language, LinearLayout driver,
                    LinearLayout controls, LinearLayout display, LinearLayout patches,
                    LinearLayout saves, LinearLayout diagnostics, LinearLayout about,
                    Button install) {
        this.a = a;
        this.route = route(a);
        this.status = status;
        this.selected = selected;
        if (selected < 0 && route.equals("settings"))
            this.selected = a.getIntent().getIntExtra(HomeEdition.SECTION, -1);
        wide = route.equals("settings") && a.getResources().getConfiguration().screenWidthDp >= 600;
        frame = new FrameLayout(a);
        frame.setBackgroundColor(Ui.col(a, R.color.bn_bg));
        background = new BananaBackgroundView(a);
        background.setLook(Prefs.background(a));
        background.setRunning(true);
        frame.addView(background);
        detach(status);
        status.setPadding(0,0,0,0);
        status.setVisibility(status.length() == 0 ? View.GONE : View.VISIBLE);
        status.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(android.text.Editable text) {
                status.setVisibility(text.length() == 0 ? View.GONE : View.VISIBLE);
            }
        });
        status.setTextColor(Ui.col(a,R.color.bn_text_2));
        if (route.equals("settings")) {
            detach(install);
            folder.addView(install);
            add(HomeEdition.Category.FOLDER, folder);
            add(HomeEdition.Category.LANGUAGE, language);
            add(HomeEdition.Category.DISPLAY, display);
            add(HomeEdition.Category.DRIVER, driver);
            add(HomeEdition.Category.CONTROLS, controls);
            add(HomeEdition.Category.SAVES, saves);
            add(HomeEdition.Category.DIAGNOSTICS, diagnostics);
            add(HomeEdition.Category.ABOUT, about);
        } else {
            this.selected = 0;
            switch (route) {
                case "performance" -> add("Performance", R.drawable.ic_speed, patches, display);
                case "saves" -> add("Saves", R.drawable.er_save, saves);
                case "play" -> add("Elden Native · PS4", R.drawable.ic_play);
                default -> add("Add game", R.drawable.ic_add, games);
            }
        }
        if (this.selected >= sections.size()) this.selected = -1;
        render();
        a.setContentView(frame);
    }

    private static void detach(View child) {
        if (child.getParent() instanceof ViewGroup parent) parent.removeView(child);
    }

    private void add(HomeEdition.Category category, LinearLayout card) {
        if (category.ordinal() != sections.size()) throw new IllegalStateException(category.name());
        add(category.label, category.icon, card);
    }

    private void add(String label, int icon, LinearLayout... cards) {
        ArrayList<View> items = new ArrayList<>();
        for (LinearLayout card : cards) {
            if (card.getTag() != null) items.add(card);
            else for (int i=0; i<card.getChildCount(); i++) items.add(card.getChildAt(i));
        }
        for (View v : items) detach(v);
        sections.add(new Section(label, icon, items));
    }

    public int selection() { return selected; }
    public ScrollView scroll() { return pane; }
    public void running(boolean on) { background.setRunning(on); }

    public void back() {
        if (route.equals("settings") && !wide && selected >= 0
                && !a.getIntent().hasExtra(HomeEdition.SECTION)) {
            selected = -1;
            render();
        } else a.finish();
    }

    public boolean key(KeyEvent e) {
        int key = e.getKeyCode();
        if (PadFocus.isBack(key)) {
            if (e.getAction() == KeyEvent.ACTION_UP) back();
            return true;
        }
        if (!route.equals("settings") || a.getCurrentFocus() instanceof EditText ||
                (key != KeyEvent.KEYCODE_BUTTON_L1 && key != KeyEvent.KEYCODE_BUTTON_R1)) return false;
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            int delta = key == KeyEvent.KEYCODE_BUTTON_L1 ? -1 : 1;
            selected = Math.floorMod((selected < 0 ? (delta > 0 ? -1 : 0) : selected) + delta, sections.size());
            render();
        }
        return true;
    }

    private void render() {
        while (frame.getChildCount() > 1) frame.removeViewAt(1);
        LinearLayout content = Ui.page(a, frame, wide ? 4000 : 640, false, wide);
        pane = (ScrollView)content.getParent();
        LinearLayout left = content;
        if (wide) {
            LinearLayout row = Ui.row(a);
            content.addView(row, new LinearLayout.LayoutParams(-1, -1));
            ScrollView menu = new ScrollView(a);
            menu.setVerticalScrollBarEnabled(false);
            row.addView(menu, new LinearLayout.LayoutParams(Ui.dp(a,200),-1));
            left = new LinearLayout(a);
            left.setOrientation(LinearLayout.VERTICAL);
            menu.addView(left);
            pane = new ScrollView(a);
            row.addView(pane, new LinearLayout.LayoutParams(0,-1,1));
            content = new LinearLayout(a);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setPadding(Ui.dp(a,16),0,0,Ui.dp(a,16));
            pane.addView(content);
        }
        int active = Math.max(0, selected);
        boolean list = wide || selected < 0;
        String title = list ? Tx.s(R.string.settings_settings) : sections.get(active).label();
        left.addView(Ui.header(a, Ui.back(a, v -> back()), title, null));
        if (list) {
            LinearLayout menu = wide ? left : Ui.add(left, Ui.listCard(a), 10);
            for (int i=0; i<sections.size(); i++) {
                int index = i;
                Section section = sections.get(i);
                TextView item = Ui.navItem(a, section.icon(), section.label(), wide && active == i,
                        v -> { selected = index; render(); });
                if (wide) item.setMinHeight(Ui.dp(a,38));
                else item.setCompoundDrawablesRelativeWithIntrinsicBounds(item.getCompoundDrawablesRelative()[0],
                        null, Ui.icon(a,R.drawable.ic_chevron,R.color.bn_text_2), null);
                menu.addView(item);
                if (wide && active == i) item.post(() -> item.requestRectangleOnScreen(
                        new android.graphics.Rect(0,0,item.getWidth(),item.getHeight()), true));
            }
        }
        detach(status);
        content.addView(status);
        if (wide || selected >= 0) {
            boolean firstCard = true;
            for (View card : sections.get(active).cards()) {
                detach(card);
                if (card instanceof LinearLayout group && group.getTag() instanceof String
                        && (route.equals("settings") || route.equals("saves") || route.equals("performance"))) {
                    if (styled.add(group)) {
                        TextView heading = (TextView) group.getChildAt(0);
                        group.setTag(heading.getText().toString());
                        group.removeViewAt(0);
                        group.setPadding(Ui.dp(a,4), Ui.dp(a,3), Ui.dp(a,4), Ui.dp(a,3));
                        bindRows(group, sections.get(active).icon());
                    }
                    if (sections.get(active).cards().size() > 1)
                        Ui.add(content, Ui.section(a, (String)group.getTag()), firstCard ? 12 : Ui.SECTION_GAP);
                }
                Ui.add(content, card, 8);
                firstCard = false;
            }
        }
        frame.requestApplyInsets();
    }

    // Keep Daedalus callbacks and live state behind the same rows used by Switch settings.
    public static final class Action extends Button {
        public int icon;
        private Ui.Setting row;

        public Action(Context c) { super(c, null, android.R.attr.borderlessButtonStyle); }

        View bind(int fallback) {
            Context c = getContext();
            row = new Ui.Setting(c, icon == 0 ? fallback : icon, "", v -> performClick()).chevron(c);
            update(getText());
            row.view.setVisibility(getVisibility());
            row.view.setEnabled(isEnabled());
            return row.view;
        }

        private void update(CharSequence text) {
            String label = text.toString();
            int split = label.indexOf('·');
            row.title.setText(split < 0 ? label : label.substring(0,split).trim());
            row.value(split < 0 ? null : label.substring(split+1).trim());
        }

        @Override protected void onTextChanged(CharSequence text, int start, int before, int count) {
            super.onTextChanged(text, start, before, count);
            if (row != null) update(text);
        }

        @Override public void setEnabled(boolean enabled) {
            super.setEnabled(enabled);
            if (row != null) row.view.setEnabled(enabled);
        }

        @Override public void setVisibility(int visibility) {
            super.setVisibility(visibility);
            if (row != null) row.view.setVisibility(visibility);
        }
    }

    private static View choice(RadioGroup options, String title, int icon) {
        Context c = options.getContext();
        CharSequence[] labels = new CharSequence[options.getChildCount()];
        for (int i=0; i<labels.length; i++) labels[i] = ((RadioButton) options.getChildAt(i)).getText();
        Ui.Setting row = new Ui.Setting(c, icon, title, null);
        RadioButton selected = options.findViewById(options.getCheckedRadioButtonId());
        if (selected != null) row.value(selected.getText());
        if (labels.length > 1) {
            row.chevron(c);
            row.view.setOnClickListener(v -> new Dialog(c).setTitle(title)
                    .setSingleChoiceItems(labels, options.indexOfChild(options.findViewById(options.getCheckedRadioButtonId())),
                            (dialog, index) -> {
                                options.check(options.getChildAt(index).getId());
                                row.value(labels[index]);
                                dialog.dismiss();
                            }).setNegativeButton(android.R.string.cancel, null).show());
        } else row.view.setClickable(false);
        return row.view;
    }

    public static void driverChoice(LinearLayout parent, RadioGroup options, String title) {
        parent.setTag(RadioGroup.class);
        parent.addView(choice(options, title, R.drawable.er_chip));
    }

    public static void effect(LinearLayout group, String title, String on, String off,
                              String mixed, int selected, Consumer<Boolean> saveDisabled) {
        // A switch cannot represent legacy groups with only some effects disabled.
        if (selected < 0) {
            performanceChoice(group, title, on, off, mixed, selected, saveDisabled);
            return;
        }
        Switch toggle = new Switch(group.getContext());
        toggle.setText(title);
        toggle.setChecked(selected == 0);
        toggle.setOnCheckedChangeListener((button, enabled) -> saveDisabled.accept(!enabled));
        group.addView(toggle);
    }

    public static void performanceChoice(LinearLayout group, String title, String first, String second,
                                         String mixed, int selected, Consumer<Boolean> save) {
        Context c = group.getContext();
        String[] labels = {first, second};
        int[] current = {selected};
        Action action = new Action(c);
        action.setText(title + " · " + (selected < 0 ? mixed : labels[selected]));
        action.setOnClickListener(v -> new Dialog(c).setTitle(title)
                .setSingleChoiceItems(labels, current[0], (dialog, index) -> {
                    save.accept(index == 1);
                    current[0] = index;
                    action.setText(title + " · " + labels[index]);
                    dialog.dismiss();
                }).setNegativeButton(android.R.string.cancel, null).show());
        group.addView(action);
    }

    private void bindRows(LinearLayout group, int icon) {
        group.setOrientation(LinearLayout.VERTICAL);
        for (int i=0; i<group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            View replacement;
            if (child instanceof Action action) {
                replacement = action.bind(icon);
            } else if (child instanceof CompoundButton toggle) {
                replacement = new Ui.Setting(a, icon, toggle.getText().toString(), null)
                        .toggle(a, toggle.isChecked(), (button, on) -> toggle.setChecked(on)).view;
            } else if (child instanceof RadioGroup options) {
                String title = options.getContentDescription().toString().replaceFirst(":$", "");
                replacement = choice(options, title, R.drawable.er_mapping);
            } else {
                if (child instanceof LinearLayout nested && nested.getTag() != RadioGroup.class) {
                    bindRows(nested, icon);
                } else if (child instanceof TextView text) {
                    text.setPaddingRelative(Ui.dp(a,12), Ui.dp(a,6), Ui.dp(a,12), Ui.dp(a,6));
                    if (!(text instanceof EditText) && (text.getTypeface() == null || !text.getTypeface().isBold())) {
                        text.setTextColor(Ui.col(a,R.color.bn_text_2));
                        text.setTextSize(12);
                    }
                }
                continue;
            }
            group.removeViewAt(i);
            group.addView(replacement, i, Ui.fill());
        }
    }

    public static void styleCard(LinearLayout card, String title) {
        Context c = card.getContext();
        card.setTag(title);
        card.setBackground(Ui.card(c).getBackground());
        int p = Ui.dp(c,14);
        card.setPadding(p, p, p, p);
    }

    public static void styleButton(Button b) {
        Context c = b.getContext();
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setCompoundDrawablesRelativeWithIntrinsicBounds(null,null,Ui.icon(c,R.drawable.ic_chevron,R.color.bn_text_2),null);
        b.setTextColor(Ui.col(c,R.color.bn_text));
        b.setTextSize(15);
        b.setMinHeight(Ui.dp(c,46));
        b.setMinimumHeight(Ui.dp(c,46));
        b.setPadding(0,0,0,0);
        b.setBackground(Ui.ripple(c,Ui.round(Color.TRANSPARENT,Ui.dp(c,12),0,0)));
    }

    public static void watch(Activity a) { PadFocus.watch(a.getWindow()); }
}
