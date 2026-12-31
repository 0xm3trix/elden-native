package com.daedalus.eldenring;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Map;

/** Package versions are distinct from the executable revision used for patches and saves. */
final class Ps4Content {
    private Ps4Content() {}

    static boolean supportsUpdate(String id, String version) {
        return "01.17".equals(version) || ("CUSA18723".equals(id) && "01.24".equals(version));
    }

    private static Map<String,String> read(File dir) throws IOException {
        File sys = new File(dir, "sce_sys");
        File sfo = new File(sys, "param.sfo");
        if (Files.isSymbolicLink(dir.toPath()) || Files.isSymbolicLink(sys.toPath())
                || Files.isSymbolicLink(sfo.toPath()) || !sfo.isFile()
                || sfo.length() < 20 || sfo.length() > 1048576) throw new IOException("Invalid PARAM.SFO");
        return EldenPackage.metadata(Files.readAllBytes(sfo.toPath()));
    }

    static boolean matchesUpdate(File dir, String id, String version) throws IOException {
        Map<String,String> fields = read(dir);
        return "gp".equals(fields.get("CATEGORY")) && id.equals(fields.get("TITLE_ID"))
                && version.equals(fields.get("APP_VER"));
    }

    static boolean matchesDlc(File dir, String id, String label) throws IOException {
        Map<String,String> fields = read(dir);
        return "ac".equals(fields.get("CATEGORY")) && id.equals(fields.getOrDefault("TITLE_ID", id))
                && fields.getOrDefault("CONTENT_ID", "").matches("[A-Z]{2}[0-9]{4}-" + id + "_[0-9]{2}-" + label);
    }

    static String summary(File game, String title, String id, String version) {
        StringBuilder text = new StringBuilder(title == null ? "Elden Ring" : title);
        if (version != null && !version.isEmpty()) text.append(" ").append(version.replaceFirst("^0", ""));
        text.append("  ·  ").append(id);
        File root = new File(game, "addcont");
        if (EldenFiles.supportedTitle(id) && root.isDirectory() && !Files.isSymbolicLink(root.toPath())) {
            appendDlc(text, root, id, "ELDENRINGDLC0000", "Shadow of the Erdtree");
            appendDlc(text, root, id, "ELDENRINGDLC0001", "Tarnished Pack");
        }
        return text.toString();
    }

    private static void appendDlc(StringBuilder text, File root, String id, String label, String name) {
        File dir = new File(root, label);
        if (!dir.isDirectory()) return;
        try {
            if (!new File(dir, ".er-incomplete").exists() && matchesDlc(dir, id, label))
                text.append("\nDLC · ").append(name);
        } catch (IOException | RuntimeException ignored) {
            // An interrupted or malformed add-on must not break the settings screen.
        }
    }
}
