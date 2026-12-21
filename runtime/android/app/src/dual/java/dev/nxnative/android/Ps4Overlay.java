package dev.nxnative.android;

import android.app.Activity;
import android.graphics.Typeface;
import android.content.SharedPreferences;
import android.view.*;
import android.widget.*;
import java.util.function.IntConsumer;

/** Android presentation for the isolated PS4 runtime. No calls to the Switch host. */
public final class Ps4Overlay implements SidePanel.Alternate, Runnable {
    private static native boolean bind();
    private static native boolean busy();
    private static native void sample(int[] data);
    private static native void change(int key, int value);
    private static final int ZERO = 1, FULL = 2, DETAIL = 3, PAD = 4;
    private final Activity a;
    private final Ps4Touch touch;
    private final Runnable quit;
    private final SharedPreferences prefs;
    private final SidePanel panel;
    private final FrameLayout layer;
    private final Overlay stats;
    private final TextView tag;
    private final Sundial fps;
    private final HudLayout hud;
    private final int[] state = new int[8];
    private final float[] rate = new float[6];
    private final String driver, gpu;
    private boolean running, edge, l3, r3;
    private float startX;

    public static String gpu(Activity a) {
        return Prefs.of(a).getString("bundled_turnip_gpu", null);
    }

    public static Ps4Overlay attach(Activity a, ViewGroup layout, Ps4Touch touch, Runnable quit) {
        if (layout == null) return null;
        System.loadLibrary("ps4platform");
        if (!bind()) {
            android.util.Log.w("Ps4Overlay", "PS4 settings API unavailable");
            return null;
        }
        return new Ps4Overlay(a, layout, touch, quit);
    }

    private Ps4Overlay(Activity activity, ViewGroup layout, Ps4Touch mobile, Runnable exit) {
        a = activity;
        touch = mobile;
        quit = exit;
        prefs = a.getSharedPreferences("ps4_launcher", 0);
        gpu = a.getIntent().getStringExtra("ps4_gpu");
        driver = a.getIntent().getStringExtra("ps4_driver");
        stats = new Overlay(a);
        layer = new FrameLayout(a);
        layout.addView(layer, new ViewGroup.LayoutParams(-1,-1));
        int top = Gravity.TOP | Gravity.LEFT;
        tag = Sundial.tag(a, "PS4");
        layer.addView(tag, new FrameLayout.LayoutParams(-2,-2,top));
        fps = new Sundial(a);
        hudOpacity(Overlay.opacity(prefs));
        layer.addView(fps,new FrameLayout.LayoutParams(-2,-2,Gravity.TOP | Gravity.LEFT));
        hud = new HudLayout(layer,prefs,fps,tag,null);
        panel = new SidePanel(a, this);
        panel.padButtons(new int[]{KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B});
        panel.onOpen = () -> { if (touch != null) touch.menuOpen(true); };
        panel.onClose = () -> { if (touch != null) touch.menuOpen(false); };
        layer.addView(panel, new FrameLayout.LayoutParams(-1,-1));
    }

    public void resume() { running = true; run(); }
    public void pause() {
        running = false;
        panel.removeCallbacks(this);
        l3 = r3 = edge = false;
    }

    @Override public void run() {
        panel.removeCallbacks(this);
        if (!running) return;
        boolean textEntry = busy();
        boolean show = !textEntry && prefs.getBoolean("show_fps", true);
        boolean showTag = !textEntry && prefs.getBoolean("hud_tag", true);
        tag.setVisibility(showTag ? View.VISIBLE : View.GONE);
        fps.setVisibility(show ? View.VISIBLE : View.GONE);
        Sundial.Reading reading = null;
        if (show) {
            sample(state);
            int real = state[0] >>> 16, total = state[0] & 65535;
            rate[0] = real;
            rate[1] = total;
            rate[2] = real == 0 ? 0 : 1000f / real;
            rate[3] = state[1] <= 1 ? 0 : state[2] != 0 ? -1 : total > real ? 1 : 2;
            rate[5] = -1;
            reading = stats.tick(gpu,driver,rate,state[4]);
        }
        hud.update(reading,showTag);
        panel.postDelayed(this, 500);
    }

    public boolean back() {
        if (busy()) return false;
        panel.back();
        return true;
    }

    public boolean key(KeyEvent e) {
        int key = e.getKeyCode();
        if (busy()) return false;
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (key == KeyEvent.KEYCODE_INSERT) {
            if (down && e.getRepeatCount() == 0) panel.padToggle();
            return true;
        }
        if (key == KeyEvent.KEYCODE_BACK) {
            if (!down) panel.back();
            return true;
        }
        if (key == KeyEvent.KEYCODE_BUTTON_THUMBL || key == KeyEvent.KEYCODE_BUTTON_THUMBR) {
            if (key == KeyEvent.KEYCODE_BUTTON_THUMBL) l3 = down; else r3 = down;
            if (down && l3 && r3 && e.getRepeatCount() == 0) {
                panel.padToggle();
                return true;
            }
            if (!down) return false;
        }
        return panel.isOpen() && panel.padKey(e);
    }

    public boolean motion(MotionEvent e) {
        return panel.isOpen() && e.isFromSource(InputDevice.SOURCE_CLASS_JOYSTICK) && panel.padMotion(e);
    }

    public boolean touch(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            edge = false;
            if (panel.isOpen() || busy()) return false;
            // The drawer itself is GONE and unmeasured until its first opening.
            float w = layer.getWidth(), h = layer.getHeight();
            if (w <= 0 || h <= 0) return false;
            startX = e.getX();
            edge = startX < .03f*w || startX > .97f*w;
        }
        if (edge && action == MotionEvent.ACTION_MOVE && Math.abs(e.getX()-startX) > Ui.dp(a,32)) {
            if (!panel.isOpen()) panel.back();
        }
        return edge;
    }

    @Override public String subtitle() {
        sample(state);
        String id = a.getIntent().getStringExtra("title_id");
        return Tx.s(R.string.game_menu_gpu_driver, driver == null ? "PS4" : driver)
                + "\n" + (id == null ? "PS4" : id);
    }

    @Override public void stop() { quit.run(); }

    private void label(LinearLayout box, String text) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextSize(15);
        t.setPadding(0, Ui.dp(a,18), 0, 0);
        box.addView(t);
    }

    private void toggle(LinearLayout box, String title, boolean on, java.util.function.Consumer<Boolean> set) {
        CheckBox cb = new CheckBox(a);
        cb.setText(title);
        cb.setChecked(on);
        cb.setOnCheckedChangeListener((v, checked) -> set.accept(checked));
        box.addView(cb);
    }

    private void choices(LinearLayout box, String title, String[] options, int selected, IntConsumer set) {
        label(box,title);
        RadioGroup group = new RadioGroup(a);
        for (int i=0; i<options.length; i++) {
            RadioButton b = new RadioButton(a);
            b.setId(View.generateViewId());
            b.setText(options[i]);
            group.addView(b);
            if (i == selected) group.check(b.getId());
        }
        group.setOnCheckedChangeListener((g,id) -> {
            int index = g.indexOfChild(g.findViewById(id));
            if (index >= 0) set.accept(index);
        });
        box.addView(group);
    }

    @Override public void performance(LinearLayout box) {
        sample(state);
        choices(box, "ZeroFG", new String[]{"Off","2×","3×","4×"}, state[1]-1,
                index -> change(ZERO,index+1));
        if (state[2] != 0) label(box,"ZeroFG unavailable");
        if (state[5] > 0 && state[6] > 0) label(box,"Render resolution  " + state[5] + " × " + state[6]);
    }

    private void hudOpacity(int percent) {
        fps.setAlpha(percent / 100f);
        tag.setAlpha(percent / 100f);
    }

    @Override public void display(LinearLayout box) {
        sample(state);
        toggle(box,"Fullscreen",state[3] != 0, on -> change(FULL,on ? 1 : 0));
        toggle(box,"Widescreen (experimental, next launch)",prefs.getBoolean("elden_widescreen",false),
                on -> prefs.edit().putBoolean("elden_widescreen",on).apply());
        hud.rows(box,panel,"show_fps","hud_tag",state[4],
                index -> change(DETAIL,index),this::hudOpacity,this::run);
    }

    @Override public void controls(LinearLayout box) {
        sample(state);
        if (touch != null) {
            toggle(box,"Show mobile controls",touch.enabled(),touch::setEnabled);
            label(box,"Automatic mode hides touch controls while a controller is connected.");
        } else {
            choices(box,"On-screen gamepad",new String[]{"Off","On","Auto"},state[7],
                    index -> change(PAD,index));
        }
        label(box,"Open the menu with Back, an edge swipe or L3 + R3.");
    }

}
