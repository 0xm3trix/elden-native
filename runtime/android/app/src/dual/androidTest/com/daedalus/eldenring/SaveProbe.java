package com.daedalus.eldenring;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Exercise the upstream save code in an isolated test cache on Android. */
final class SaveProbe {
    private static void put(Path file, int marker) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, new byte[] {(byte)marker});
    }

    private static void check(Path file, int marker) throws IOException {
        if (!Arrays.equals(Files.readAllBytes(file), new byte[]{(byte)marker}))
            throw new AssertionError("Unexpected contents for " + file);
    }

    static void run(Path cache) throws IOException {
        Path temp = Files.createTempDirectory(cache, "ps4-save-probe");
        try {
            Path user = temp.resolve("user");
            Path backup = temp.resolve("backup");
            String current = "savedata/1/CUSA18581/profile/sample";
            String base = "savedata-gr100/1/CUSA18581/profile/sample";
            String other = "savedata/1/CUSA18723/profile/sample";
            put(user.resolve(current), 17);
            put(user.resolve(base), 10);
            ByteArrayOutputStream export = new ByteArrayOutputStream();
            EldenFiles.export(user.toFile(), export);

            put(user.resolve(current), 31);
            put(user.resolve(base), 32);
            put(user.resolve(other), 33);
            EldenFiles.restore(user.toFile(), new ByteArrayInputStream(export.toByteArray()), backup.toFile());
            check(user.resolve(current), 17);
            check(user.resolve(base), 10);
            check(user.resolve(other), 33);
            check(backup.resolve(current), 31);
            check(backup.resolve(base), 32);

            ByteArrayOutputStream foreign = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(foreign)) {
                zip.putNextEntry(new ZipEntry("saves/0400F5802371E000/sample"));
                zip.write(0);
            }
            try {
                EldenFiles.restore(user.toFile(), new ByteArrayInputStream(foreign.toByteArray()),
                        temp.resolve("foreign").toFile());
                throw new AssertionError("Unrecognized save was accepted");
            } catch (IOException expected) {
                check(user.resolve(current), 17);
                check(user.resolve(base), 10);
                check(user.resolve(other), 33);
            }
        } finally {
            EldenFiles.remove(temp.toFile());
        }
    }

    private SaveProbe() {}
}
