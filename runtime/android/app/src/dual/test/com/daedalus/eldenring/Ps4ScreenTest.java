package com.daedalus.eldenring;

import java.util.List;

public final class Ps4ScreenTest {
    private static void expect(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        var presets = List.of("1920x1080","1280x720","960x540","854x480","640x360");
        for (String preset : presets) {
            for (int[] window : new int[][]{{0,0},{1080,1920},{1080,1440}})
                expect(Ps4Screen.renderSize(preset,window[0],window[1]).equals(preset),preset);
            for (int w : new int[]{1921,2160,2400,2688,3840}) {
                String output = Ps4Screen.renderSize(preset,w,1080);
                expect(output.equals(Ps4Screen.renderSize(preset,1080,w)), "rotation");
                String[] dims = output.split("x");
                expect(preset.startsWith(dims[0]+"x"),"preserve width");
                expect(Ps4Screen.supported(presets,Integer.parseInt(dims[0]),Integer.parseInt(dims[1])),output);
            }
        }
        expect(Ps4Screen.renderSize("1280x720",1216,2688).equals("1280x580"),"REDMAGIC");
        for (int h : new int[]{0,384,579,724})
            expect(!Ps4Screen.supported(presets,1280,h),"unexpected height "+h);
        expect(!Ps4Screen.supported(presets,1279,580),"unknown width");
    }
}
