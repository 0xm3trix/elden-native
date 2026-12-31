package com.daedalus.eldenring;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.os.Bundle;
import android.util.Log;
import java.io.File;
import java.nio.file.Files;

import org.libsdl.app.SDLActivity;

/** Installed only by the local emulator test. Does not start a guest or load game data. */
public final class DualProbe extends Instrumentation {
    private boolean testSwitch;

    @Override public void onCreate(Bundle options) {
        super.onCreate(options);
        testSwitch = options != null && "switch".equals(options.getString("edition"));
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            Context c = getTargetContext();
            if (!"dev.eldennative.android.dual".equals(c.getPackageName()))
                throw new AssertionError("Unexpected target");
            if (testSwitch) {
                dev.nxnative.android.SwitchProbe.run(c, result);
                finish(Activity.RESULT_OK, result);
                return;
            }
            SaveProbe.run(c.getCacheDir().toPath());
            result.putString("saves", "two profiles restored, unrelated data preserved");
            System.loadLibrary("ps4platform");
            result.putBoolean("rcpc", Ps4Platform.hasRcpc());
            Ps4Environment.prepare(new File(c.getCacheDir(), "ps4-probe"));
            File nativeDir = new File(c.getApplicationInfo().nativeLibraryDir);
            File hooks = new File(Ps4Hooks.dir(c));
            for (String tag : new String[]{"main_hook", "hook_impl", "file_redirect_hook", "gsl_alloc_hook"}) {
                File link = new File(hooks, "lib" + tag + ".so");
                File correct = new File(nativeDir, "libps4_" + tag + ".so");
                if (!Files.isSymbolicLink(link.toPath()) || !Files.isSameFile(correct.toPath(), link.toPath()))
                    throw new AssertionError("PS4 hook path mismatch for " + tag);
            }
            for (String tag : new String[]{"hook_impl", "main_hook"}) {
                File sw = new File(nativeDir, "lib" + tag + ".so");
                if (!sw.isFile() || Files.isSameFile(sw.toPath(), new File(hooks, sw.getName()).toPath()))
                    throw new AssertionError("Switch driver library collision");
            }
            result.putString("driverPaths", "separate");
            if (!new File(nativeDir, "liborbis_pkg.so").canExecute())
                throw new AssertionError("No executable PS4 import helper");
            for (String lib : new String[]{"bbprepare", "c++_shared", "SDL3", "avutil", "swresample",
                                            "swscale", "avcodec", "avformat", "main"}) {
                if (lib.equals("main")) {
                    Ps4Environment.syncNative();
                    if (Ps4Platform.ISSUE != null) {
                        result.putString("gameplayUnavailable", Ps4Platform.ISSUE);
                        break;
                    }
                }
                Log.i("DualProbe", "Loading " + lib);
                System.loadLibrary(lib);
            }
            String sdl = SDLActivity.nativeGetVersion();
            if (!"3.4.18".equals(sdl)) throw new AssertionError("Unexpected SDL version " + sdl);
            result.putString("SDL", sdl);
            if (Launcher.sfoValue(c.getCacheDir().getPath(), "TITLE_ID") != null)
                throw new AssertionError("Empty directory returned metadata");
            SetupProbe.run(c);
            result.putString("setup", "PS4 metadata and bundled driver verified");
            result.putString("runtime", Ps4Platform.ISSUE == null ? "loaded" : "launcher only");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable t) {
            result.putString("error", Log.getStackTraceString(t));
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}
