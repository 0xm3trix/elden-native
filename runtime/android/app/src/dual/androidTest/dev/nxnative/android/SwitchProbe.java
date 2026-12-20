package dev.nxnative.android;

import android.content.Context;
import android.os.Bundle;

/** Run separately from DualProbe's PS4 path to keep native loads in distinct processes. */
public final class SwitchProbe {
    public static void run(Context context, Bundle result) {
        if (Updater.available(context))
            throw new AssertionError("The dual app must not offer Switch-only updates");
        Native.load("0400F5802371E000");
        if (!Native.hasInput()) throw new AssertionError("Switch 2 input bridge missing");
        result.putString("switch", "host and input bridge loaded");
    }
    private SwitchProbe() {}
}
