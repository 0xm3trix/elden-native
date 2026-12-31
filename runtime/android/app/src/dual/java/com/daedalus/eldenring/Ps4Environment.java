package com.daedalus.eldenring;

import android.content.Context;
import android.system.Os;
import java.io.File;

/** The GPU library reads these paths in its static initializers, before SDL main. */
final class Ps4Environment {
    static File root(Context context) {
        File external = context.getExternalFilesDir("ps4");
        return external != null ? external : context.getDir("ps4", 0);
    }

    static void prepare(File dir) {
        File home = new File(dir, "home");
        File share = new File(home, ".local/share");
        if (!share.isDirectory() && !share.mkdirs() && !share.isDirectory())
            throw new IllegalStateException("Cannot create PS4 runtime storage");
        try {
            Os.setenv("HOME", home.getAbsolutePath(), true);
            Os.setenv("XDG_DATA_HOME", share.getAbsolutePath(), true);
            Os.setenv("BB_CONFIG", new File(dir, "bbport.ini").getAbsolutePath(), true);
        } catch (android.system.ErrnoException e) {
            throw new IllegalStateException("Cannot initialize PS4 runtime storage", e);
        }
    }

    // Android's ARM translation layer can have its own libc environment.
    // SDL exposes a native setenv, so populate that copy before libmain pulls
    // in the GPU library and its global constructors read the paths.
    static void syncNative() {
        System.loadLibrary("SDL3");
        for (String name : System.getenv().keySet()) {
            if (name.equals("HOME") || name.equals("XDG_DATA_HOME") || name.startsWith("BB_")
                    || name.startsWith("FEX_") || name.startsWith("SDL_")) {
                String value = Os.getenv(name);
                if (value != null) org.libsdl.app.SDLActivity.nativeSetenv(name, value);
            }
        }
    }

    private Ps4Environment() {}
}
