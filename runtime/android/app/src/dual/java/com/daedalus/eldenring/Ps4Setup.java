package com.daedalus.eldenring;

import java.io.File;
import java.util.Locale;

/** Cheap file checks before the native metadata and preparation steps. */
final class Ps4Setup {
    static String folderProblem(String path, String[] modules, String webApi,
                                java.util.function.Function<String, String> title) {
        String issue = problem(path, modules, webApi);
        if (issue != null) return issue;
        return EldenFiles.supportedTitle(title.apply(path)) ? null
                : "This folder has no supported Elden Ring PS4 title ID.";
    }

    static String problem(String path, String[] modules, String webApi) {
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".nup")) return "This is a Switch 2 file. Go back and choose Switch 2.";
        if (lower.endsWith(".pkg")) return "Choose Install PKG to import a PS4 package.";
        if (path.isEmpty()) return "Choose the PS4 folder containing eboot.bin or install a PS4 package.";
        File root = new File(path);
        if (!root.isDirectory() || !root.canRead()) return "Cannot read this PS4 folder. Select it again.";
        if (new File(root, ".er-incomplete").exists())
            return "Incomplete PS4 installation. Resume the install or select a complete folder.";
        File boot = new File(root, "eboot.bin");
        if (!boot.isFile()) return "Choose the PS4 folder containing eboot.bin. Switch 2 files use the other edition.";
        String issue = check(boot, "eboot.bin");
        if (issue == null) issue = check(new File(root, webApi), webApi);
        for (String name : modules) {
            if (issue != null) break;
            issue = check(new File(root, name), name);
        }
        return issue;
    }

    private static String check(File file, String name) {
        if (!file.isFile()) return "Missing PS4 file — " + name;
        if (!file.canRead() || file.length() == 0) return "Empty or unreadable PS4 file — " + name;
        return null;
    }

    private Ps4Setup() {}
}
