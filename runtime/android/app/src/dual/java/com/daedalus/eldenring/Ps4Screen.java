package com.daedalus.eldenring;

import java.util.List;

/** Preserve the selected width. Limit the aspect ratio to 3:1 and use a four-row grid. */
final class Ps4Screen {
    private Ps4Screen() {}

    static String renderSize(String preset, int w, int h) {
        if (w <= 0 || h <= 0) return preset;
        double aspect = Math.min(3.0, (double)Math.max(w,h)/Math.min(w,h));
        if (aspect <= 16.0/9) return preset;
        int split = preset.indexOf('x');
        int width = Integer.parseInt(preset.substring(0,split));
        int height = Integer.parseInt(preset.substring(split+1));
        int rows = Math.max((width+11)/12, (int)Math.round(width/aspect/4));
        return width + "x" + Math.min(height, rows*4);
    }

    static boolean supported(List<String> presets, int width, int height) {
        if (presets.contains(width+"x"+height)) return true;
        if (width <= 0 || height <= 0 || height%4 != 0 || width > 3L*height) return false;
        for (String preset : presets) {
            if (preset.startsWith(width+"x") && height < Integer.parseInt(preset.split("x")[1]))
                return true;
        }
        return false;
    }
}
