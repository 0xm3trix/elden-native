package com.daedalus.eldenring;

import android.system.Os;
import android.system.OsConstants;

final class Ps4Platform {
    static native boolean hasRcpc();
    static final String ISSUE = check();

    private static String check() {
        if (Os.sysconf(OsConstants._SC_PAGESIZE) != 4096)
            return "PS4 requires 4 KB memory pages.";
        if (!"aarch64".equals(Os.uname().machine))
            return "PS4 gameplay requires a native ARM64 device. You can still check the game folder.";
        try {
            System.loadLibrary("ps4platform");
            if (!hasRcpc()) return "PS4 requires an ARM64 CPU with the RCpc instruction set.";
        } catch (LinkageError failure) {
            return "Could not check PS4 CPU compatibility. Reinstall the dual APK.";
        }
        return null;
    }

    private Ps4Platform() {}
}
