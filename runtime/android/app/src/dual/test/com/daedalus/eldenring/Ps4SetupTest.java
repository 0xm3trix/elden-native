package com.daedalus.eldenring;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** Run against temporary placeholders only, without native calls or game data. */
public final class Ps4SetupTest {
    private static final String[] MODULES = {"sce_module/libc.prx", "sce_module/libSceFios2.prx", "sce_sys/param.sfo"};
    private static final String WEB = "sce_module/libSceNpCppWebApi.prx";
    private static void expect(String path, String part) {
        String problem = Ps4Setup.problem(path, MODULES, WEB);
        if (part == null ? problem != null : problem == null || !problem.contains(part))
            throw new AssertionError("Expected " + part + ", got " + problem);
    }
    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        String path = root.toString();
        expect("", "eboot.bin");
        expect("Wrong.NUP", "Switch 2");
        expect("Game.PkG", "Install PKG");
        expect(path + "/missing", "Cannot read");
        expect(path, "eboot.bin");
        Path marker = Files.createFile(root.resolve(".er-incomplete"));
        expect(path, "Incomplete");
        Files.delete(marker);
        for (String name : Arrays.asList("eboot.bin", WEB, MODULES[0], MODULES[1], MODULES[2])) {
            expect(path, name);
            Path file = root.resolve(name);
            Files.createDirectories(file.getParent());
            Files.createFile(file);
            expect(path, "Empty or unreadable");
            Files.write(file, new byte[] {1});
        }
        expect(path, null); // Native title and executable checks still follow.
        if (Ps4Setup.folderProblem(path, MODULES, WEB, d -> "CUSA18581") != null ||
                Ps4Setup.folderProblem(path, MODULES, WEB, d -> "CUSA00000") == null ||
                Ps4Setup.folderProblem(path, MODULES, WEB, d -> null) == null)
            throw new AssertionError("Incorrect title validation");
        Files.createFile(marker);
        Ps4Setup.folderProblem(path, MODULES, WEB, d -> {
            throw new AssertionError("Read metadata on an incomplete installation");
        });
        expect(path, "Incomplete");
        for (String id : Arrays.asList("CUSA18581", "CUSA18723", "CUSA28527", "CUSA28863"))
            if (!EldenFiles.supportedTitle(id)) throw new AssertionError(id);
        for (String id : new String[]{null, "CUSA00000", "0400F5802371E000", "CUSA18581x"})
            if (EldenFiles.supportedTitle(id)) throw new AssertionError(id);
    }
}
