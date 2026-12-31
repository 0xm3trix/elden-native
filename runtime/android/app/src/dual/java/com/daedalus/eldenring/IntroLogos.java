package com.daedalus.eldenring;

import java.io.IOException;
import java.io.RandomAccessFile;

/** Locate the title-step flag only in the two executables accepted by PatchRecipe. */
final class IntroLogos {
    // PS-Game-Patch, EldenRing-Orbis.xml, illusion's "Skip Intro Logos" for 01.00.
    // The other store to the same field is unrelated. Match the call following
    // the title initializer too, ignoring its build-dependent RIP displacement.
    private static final long BASE_STORE = 0x01c6cfa3L;
    private static final byte[] STORE = {0x41, (byte)0xc6, (byte)0x86, (byte)0xc5, 0, 0, 0, 0, 0x48, (byte)0x8b, 0x3d};
    private static final byte[] CALL = {0x48, (byte)0x8b, 7, (byte)0xff, 0x50, 0x58, 0x48, (byte)0x85, (byte)0xc0};
    private static final int LENGTH = STORE.length + 4 + CALL.length;

    static long flag(RandomAccessFile f, long imageAt, long size, long base, boolean update) throws IOException {
        long start = (update ? 0x01900000L : BASE_STORE) - base;
        long end = Math.min(size, (update ? 0x01e00000L : BASE_STORE + LENGTH) - base);
        if (start < 0 || end - start < LENGTH) return -1;
        byte[] code = new byte[(int)(end - start)];
        f.seek(imageAt + start);
        f.readFully(code);
        int found = -1;
        for (int i = 0; i <= code.length - LENGTH; i++) {
            if (code[i] != STORE[0] || !matches(code, i, STORE) || !matches(code, i + STORE.length + 4, CALL)) continue;
            if (found >= 0) return -1;
            found = i;
        }
        return found < 0 ? -1 : base + start + found + 7;
    }

    private static boolean matches(byte[] code, int offset, byte[] expected) {
        for (int j = 0; j < expected.length; j++)
            if (code[offset + j] != expected[j]) return false;
        return true;
    }
}
