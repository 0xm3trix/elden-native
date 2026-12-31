package com.daedalus.eldenring;

import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.HexFormat;

public final class IntroLogosTest {
    private static void expect(long actual, long expected) {
        if (actual != expected) throw new AssertionError(actual + " != " + expected);
    }

    public static void main(String[] args) throws Exception {
        var path = Files.createTempFile("intro-logos", ".bin");
        long base = 0x01900000L, header = 64, size = 0x400000;
        long store = 0x01c6cfa3L - base;
        byte[] initializer = HexFormat.of().parseHex("41c686c500000000488b3d12345678488b07ff50584885c0");
        try (RandomAccessFile f = new RandomAccessFile(path.toFile(), "rw")) {
            f.setLength(header + size);
            f.seek(header + store);
            f.write(initializer);
            expect(IntroLogos.flag(f,header,size,base,false), 0x01c6cfaaL);
            expect(IntroLogos.flag(f,header,store + 7,base,false), -1);
            // Simulate a relocated initializer and reject ambiguous matches.
            f.seek(header + 512);
            f.write(initializer);
            expect(IntroLogos.flag(f,header,size,base,true), -1);
            f.seek(header + store + 7);
            f.write(1);
            expect(IntroLogos.flag(f,header,size,base,false), -1);
            expect(IntroLogos.flag(f,header,size,base,true), base + 519);
            f.seek(header + 512 + 18);
            f.write(0);
            expect(IntroLogos.flag(f,header,size,base,true), -1);
        } finally {
            Files.deleteIfExists(path);
        }
    }
}
