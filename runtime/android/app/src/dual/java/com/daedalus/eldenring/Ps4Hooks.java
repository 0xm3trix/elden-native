package com.daedalus.eldenring;

import android.content.Context;
import android.system.Os;
import java.io.File;
import java.nio.file.Files;

// Both engines need distinct versions of libmain_hook and libhook_impl.
// Keep Daedalus' original names only in its private Adreno search path.
final class Ps4Hooks {
    static String dir(Context context) {
        File dir = context.getDir("ps4_hooks", 0);
        try {
            for (String name : new String[]{"main_hook", "hook_impl", "file_redirect_hook", "gsl_alloc_hook"}) {
                File lib = new File(context.getApplicationInfo().nativeLibraryDir, "libps4_" + name + ".so");
                if (!lib.isFile()) throw new java.io.IOException(lib.toString());
                File link = new File(dir, "lib" + name + ".so");
                if (Files.isSymbolicLink(link.toPath()) && lib.getPath().equals(Os.readlink(link.getPath()))) continue;
                Files.deleteIfExists(link.toPath());
                Os.symlink(lib.getPath(), link.getPath());
            }
            return dir.getPath();
        } catch (Exception e) {
            android.util.Log.e("EldenNative", "PS4 driver hooks unavailable", e);
            return dir.getPath();
        }
    }
}
