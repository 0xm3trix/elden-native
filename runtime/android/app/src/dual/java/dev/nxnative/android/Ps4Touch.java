package dev.nxnative.android;

import android.app.Activity;
import android.content.SharedPreferences;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

/** The Elden Native overlay uses Daedalus' touch pad API without emulating a physical gamepad. */
public final class Ps4Touch implements TouchControls.MobilePad, Runnable {
    private static final String[] PROMPTS = {"○","×","△","□","L3","R3","L1","R1","L2","R2","OPT","PAD"};
    private static native boolean bindPad();
    private static native boolean suspended(boolean automatic);
    private static native int setLayout(float[] controls, int width, int height, float gain);
    private static native void sendPad(int action, int id, float x, float y);
    private static native void readPad(long[] pressed, float[] sticks);

    private final TouchControls controls;
    private final boolean automatic;
    private boolean resumed, menuOpen, enabled = true;

    void menuOpen(boolean open) {
        menuOpen = open;
        if (open) controls.cancelMobile();
    }

    boolean enabled() { return enabled; }

    void setEnabled(boolean value) {
        enabled = value;
        if (resumed) refreshVisibility();
    }

    private final Runnable flush = () -> sendPad(-1, 0, 0, 0);

    public static Ps4Touch attach(Activity activity, ViewGroup layout) {
        SharedPreferences prefs = activity.getSharedPreferences("ps4_launcher", 0);
        String mode = prefs.getString("touch_pad", "auto");
        if (!prefs.getBoolean("elden_mobile", true) || mode.equals("0") || layout == null) return null;
        System.loadLibrary("ps4platform");
        if (!bindPad()) {
            Log.e("Ps4Touch","PS4 touch API unavailable");
            android.widget.Toast.makeText(activity, "Mobile controls unavailable. Select Classic in Settings.",
                    android.widget.Toast.LENGTH_LONG).show();
            return null;
        }
        Log.i("Ps4Touch","Mobile overlay attached, mode=" + mode);
        return new Ps4Touch(activity, layout, mode.equals("auto"));
    }

    private Ps4Touch(Activity activity, ViewGroup layout, boolean auto) {
        automatic = auto;
        controls = new TouchControls(activity, false, this);
        // Consume any remaining fingers from gestures that began before the drawer opened.
        controls.setOnTouchListener((view, event) -> menuOpen);
        controls.setVisibility(View.INVISIBLE);
        layout.addView(controls, new ViewGroup.LayoutParams(-1, -1));
    }

    public void resume() {
        if (resumed) return;
        resumed = true;
        controls.post(this);
    }

    public void pause() {
        resumed = false;
        controls.removeCallbacks(this);
        controls.cancelMobile();
        controls.setVisibility(View.INVISIBLE);
    }

    @Override public void run() {
        if (!resumed) return;
        refreshVisibility();
        controls.postDelayed(this, 80);
    }

    private void refreshVisibility() {
        boolean hidden = !enabled || suspended(automatic);
        if (hidden && controls.getVisibility() == View.VISIBLE) controls.cancelMobile();
        controls.setVisibility(hidden ? View.INVISIBLE : View.VISIBLE);
    }

    @Override public int layout(float[] data, int w, int h, float gain) {
        return setLayout(data,w,h,gain);
    }

    @Override public String badge(long button) {
        return PROMPTS[Long.numberOfTrailingZeros(button)];
    }

    @Override public boolean passThrough(float x, float y) {
        // Edge gestures belong to the Elden Native drawer.
        return x <= .03f || x >= .97f || suspended(automatic);
    }

    @Override public void event(int action, int id, float x, float y) {
        sendPad(action,id,x,y);
        if (action == MotionEvent.ACTION_CANCEL) controls.removeCallbacks(flush);
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP)
            controls.postDelayed(flush, 78);
    }

    @Override public void state(long[] pressed, float[] sticks) { readPad(pressed, sticks); }
}
