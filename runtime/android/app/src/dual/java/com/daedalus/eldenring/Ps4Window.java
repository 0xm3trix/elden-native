package com.daedalus.eldenring;

import android.app.Activity;
import android.content.res.Configuration;
import android.view.WindowInsets;
import android.view.WindowInsetsController;

final class Ps4Window {
    static void apply(Activity a) {
        WindowInsetsController bars = a.getWindow().getInsetsController();
        if (bars == null) return;
        if (a.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE) {
            bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            bars.hide(WindowInsets.Type.systemBars());
        } else {
            bars.show(WindowInsets.Type.systemBars());
        }
    }
    private Ps4Window() {}
}
