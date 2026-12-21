package dev.nxnative.android;

import android.content.SharedPreferences;
import android.graphics.Rect;
import android.view.*;
import android.widget.*;

/** Positions use fractions of each item's available travel, so a resize keeps edge anchors. */
final class HudLayout {
    private final FrameLayout root;
    private final SharedPreferences prefs;
    private final Sundial dial;
    private final TextView tag;
    private final Overlay.Block dialBlock;
    private final Rect safe = new Rect();
    private final Item stats = new Item("hud_stats"), version = new Item("hud_tag");
    private Sundial.Reading reading;
    private int size;
    private Item selected = stats;
    private LinearLayout toolbar;
    private FrameLayout editorLayer;

    private final class Item {
        final String key;
        final Rect bounds = new Rect();
        float x, y;
        boolean visible;
        Item(String key) { this.key = key; }
        void load() {
            x = prefs.getFloat(key+"_x", -1);
            y = prefs.getFloat(key+"_y", -1);
        }
        void save(SharedPreferences.Editor e) {
            e.putFloat(key+"_x", x).putFloat(key+"_y", y);
        }
        void place(View view, int slot, int defaultX, int defaultY) {
            int w = view.getMeasuredWidth(), h = view.getMeasuredHeight();
            int dx = Math.max(0, safe.width()-w), dy = Math.max(0, safe.height()-h);
            int left = x < 0 ? Math.max(safe.left, Math.min(defaultX, safe.left+dx)) : safe.left+Math.round(dx*x);
            int top = y < 0 ? Math.max(safe.top, Math.min(defaultY, safe.top+dy)) : safe.top+Math.round(dy*y);
            bounds.set(left, top, left+w, top+h);
            view.setTranslationX(left);
            view.setTranslationY(top);
            if (dialBlock != null) Native.overlayPosition(slot, left, top);
        }
        void move(float left, float top) {
            x = Math.max(0, Math.min(1, (left-safe.left)/Math.max(1,safe.width()-bounds.width())));
            y = Math.max(0, Math.min(1, (top-safe.top)/Math.max(1,safe.height()-bounds.height())));
            layout();
        }
    }

    HudLayout(FrameLayout root, SharedPreferences prefs, Sundial dial, TextView tag,
              Overlay.Block dialBlock) {
        this.root = root;
        this.prefs = prefs;
        this.dial = dial;
        this.tag = tag;
        this.dialBlock = dialBlock;
        version.load();
        stats.load();
        resize(Math.max(50, Math.min(150, prefs.getInt("hud_size_pct", 70))));
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> layout());
    }

    private void resize(int percent) {
        size = percent;
        layout();
    }

    void update(Sundial.Reading sample, boolean showTag) {
        boolean tagChanged = version.visible != showTag;
        version.visible = showTag;
        stats.visible = sample != null;
        if (tagChanged || !java.util.Objects.equals(reading, sample)) {
            reading = sample;
            layout();
        }
    }

    void layout() {
        int w = root.getWidth(), h = root.getHeight();
        if (w <= 0 || h <= 0) return;
        WindowInsets in = root.getRootWindowInsets();
        DisplayCutout cut = in == null ? null : in.getDisplayCutout();
        safe.set(0,0,w,h);
        if (cut != null) safe.set(cut.getSafeInsetLeft(),cut.getSafeInsetTop(),
                w-cut.getSafeInsetRight(),h-cut.getSafeInsetBottom());
        int width = Math.min(safe.width(), Math.round(Sundial.width(w)*size/100f));
        if (dialBlock != null) dialBlock.width(width);
        dial.update(reading, width);
        int maxWidth = View.MeasureSpec.makeMeasureSpec(safe.width(), View.MeasureSpec.AT_MOST);
        int maxHeight = View.MeasureSpec.makeMeasureSpec(safe.height(), View.MeasureSpec.AT_MOST);
        dial.measure(maxWidth,maxHeight);
        tag.measure(maxWidth,maxHeight);
        stats.place(dial,1,Sundial.left(w),Sundial.top(h));
        version.place(tag,0,(w-tag.getMeasuredWidth())/2,0);
        if (editorLayer != null) {
            editorLayer.invalidate();
            placeToolbar();
        }
    }

    private static void toggle(LinearLayout box, SharedPreferences prefs, int title, String key, Runnable refresh) {
        CheckBox button = new CheckBox(box.getContext());
        button.setText(title);
        button.setChecked(prefs.getBoolean(key,true));
        button.setOnCheckedChangeListener((view,checked) -> {
            prefs.edit().putBoolean(key,checked).apply();
            refresh.run();
        });
        box.addView(button);
    }

    void rows(LinearLayout box, SidePanel panel, String masterKey, String tagKey,
              int detail, java.util.function.IntConsumer setStyle,
              java.util.function.IntConsumer opacity, Runnable refresh) {
        toggle(box,prefs,R.string.game_hud_show,masterKey,refresh);
        toggle(box,prefs,R.string.game_hud_version,tagKey,refresh);
        Overlay.opacityRow(box,prefs,opacity);
        Overlay.percentRow(box,R.string.game_hud_size_pct,50,150,size, percent -> {
            resize(percent);
            prefs.edit().putInt("hud_size_pct",percent).apply();
        });
        box.addView(Ui.button(box.getContext(),Tx.s(R.string.game_hud_move),Ui.Kind.TONAL,
                v -> {
                    if (stats.visible || version.visible) panel.editHud(this);
                    else Toast.makeText(box.getContext(),R.string.game_hud_enable,Toast.LENGTH_SHORT).show();
                }));

        styleRows(box,detail,index -> {
            setStyle.accept(index);
            refresh.run();
        });
    }

    static void launcherRows(LinearLayout box) {
        SharedPreferences prefs = Prefs.of(box.getContext());
        toggle(box,prefs,R.string.game_hud_show,"overlay",() -> {});
        toggle(box,prefs,R.string.game_hud_version,"overlay_tag",() -> {});
        styleRows(box,Overlay.style(prefs),index -> Overlay.style(prefs,index));
    }

    static int styleName(int detail) {
        return switch (detail) {
            case 0 -> R.string.game_hud_minimal;
            case 1 -> R.string.game_hud_compact;
            default -> R.string.game_hud_full;
        };
    }

    private static void styleRows(LinearLayout box, int detail, java.util.function.IntConsumer setStyle) {
        var c = box.getContext();
        TextView title = new TextView(c);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setTextSize(15);
        title.setPadding(0, Ui.dp(c,18), 0, 0);
        title.setText(R.string.game_hud_style);
        box.addView(title);
        RadioGroup styles = new RadioGroup(c);
        for (int i = 0; i < 3; i++) {
            RadioButton option = new RadioButton(c);
            option.setId(View.generateViewId());
            option.setText(styleName(i));
            styles.addView(option);
            if (i == detail) styles.check(option.getId());
        }
        styles.setOnCheckedChangeListener((group,id) -> {
            int index = group.indexOfChild(group.findViewById(id));
            if (index >= 0) setStyle.accept(index);
        });
        box.addView(styles);
    }

    // Prefer the bottom edge. When occupied, avoid both HUD elements, including a top-centred tag.
    private void placeToolbar() {
        if (toolbar == null || toolbar.getHeight() == 0) return;
        int h = toolbar.getHeight(), left = toolbar.getLeft(), right = toolbar.getRight();
        int gap = Ui.dp(root.getContext(),8);
        int bottom = safe.bottom - gap - h;
        int above = bottom;
        if (stats.visible && stats.bounds.intersects(left,bottom,right,safe.bottom))
            above = Math.min(above,stats.bounds.top-gap-h);
        if (version.visible && version.bounds.intersects(left,bottom,right,safe.bottom))
            above = Math.min(above,version.bounds.top-gap-h);
        if (above < bottom) {
            // Keep the toolbar clear of the finger as well as the item being dragged.
            int top = safe.top+gap;
            if (version.visible && version.bounds.intersects(left,top,right,top+h))
                top = version.bounds.bottom+gap;
            if (stats.visible && stats.bounds.intersects(left,top,right,top+h))
                top = stats.bounds.bottom+gap;
            if (top+h <= above) above = top;
        }
        toolbar.setTranslationY(Math.max(safe.top,above)-toolbar.getTop());
    }

    void finish(boolean save) {
        toolbar = null;
        editorLayer = null;
        if (save) {
            SharedPreferences.Editor e = prefs.edit();
            stats.save(e);
            version.save(e);
            e.apply();
        } else {
            stats.load();
            version.load();
            layout();
        }
    }

    void switchItem() {
        if (version.visible && stats.visible) selected = selected == stats ? version : stats;
        editorLayer.invalidate();
    }

    void step(int dir) {
        int delta = Ui.dp(root.getContext(),4);
        selected.move(selected.bounds.left + (dir == PadPanel.LEFT ? -delta : dir == PadPanel.RIGHT ? delta : 0),
                selected.bounds.top + (dir == PadPanel.UP ? -delta : dir == PadPanel.DOWN ? delta : 0));
    }

    View editor(SidePanel panel) {
        var c = root.getContext();
        selected = stats.visible ? stats : version;
        FrameLayout layer = new FrameLayout(c) {
            private final android.graphics.Paint outline = new android.graphics.Paint(1);
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                outline.setStyle(android.graphics.Paint.Style.STROKE);
                outline.setStrokeWidth(Ui.dp(c,1));
                outline.setColor(0xbfffd58a);
                Rect b = selected.bounds;
                int r = Ui.dp(c,5);
                canvas.drawRoundRect(b.left,b.top,b.right,b.bottom,r,r,outline);
            }
        };
        layer.setWillNotDraw(false);
        editorLayer = layer;
        layer.setOnTouchListener(new View.OnTouchListener() {
            float dx, dy;
            @Override public boolean onTouch(View view, MotionEvent e) {
                float x = e.getX(), y = e.getY();
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN -> {
                        if (version.visible && version.bounds.contains((int)x,(int)y)) selected = version;
                        else if (stats.visible && stats.bounds.contains((int)x,(int)y)) selected = stats;
                        layer.invalidate();
                        dx = x-selected.bounds.left;
                        dy = y-selected.bounds.top;
                    }
                    case MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> selected.move(x-dx,y-dy);
                }
                return true;
            }
        });
        LinearLayout bar = new LinearLayout(c);
        toolbar = bar;
        bar.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> placeToolbar());
        bar.setGravity(Gravity.CENTER);
        bar.setBackground(Ui.round(0xed151416,Ui.dp(c,16),0,0));
        int pad = Ui.dp(c,8);
        bar.setPadding(pad,0,pad,0);
        TextView hint = new TextView(c);
        hint.setText(R.string.game_hud_drag);
        hint.setTextColor(0xffffdf9c);
        hint.setPadding(pad,0,pad,0);
        bar.addView(hint,new LinearLayout.LayoutParams(0,-2,1f));
        bar.addView(Ui.button(c,Tx.s(R.string.game_hud_reset),Ui.Kind.QUIET,v -> {
            version.x = version.y = stats.x = stats.y = -1;
            layout();
        }));
        bar.addView(Ui.button(c,Tx.s(R.string.common_cancel),Ui.Kind.QUIET,v -> panel.finishHud(false)));
        bar.addView(Ui.button(c,Tx.s(R.string.common_done),Ui.Kind.PRIMARY,v -> panel.finishHud(true)));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                Math.min(Ui.dp(c,510),root.getWidth()-2*pad),-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = pad;
        layer.addView(bar,lp);
        return layer;
    }
}
