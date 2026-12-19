package dev.nxnative.android;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Built-in cheats for the active game build.
 * The entries are read as the host reads them (hle_cheats.c parse_file): a line starting with [Name] or {Name} (after spaces) starts an entry, {Name} the master
 * (always on, never listed); words of 8 hex digits (or runs of them) are code; an entry without code words is a label (credits, or EdiZon's [--SectionStart:X--] /
 * [--SectionEnd:X--] markers, which give the entries between them a section); a duplicate name's later entries are keyed "Name #2", "Name #3" (cheat_key).
 */
final class Cheats {
    private Cheats() {}

    static final class Entry {
        final String name, key, section;
        final boolean master, label;
        Entry(String name, String key, String section, boolean master, boolean label) { this.name = name; this.key = key; this.section = section; this.master = master; this.label = label; }
        /** A row the player toggles: no master, no label */
        boolean toggles() { return !master && !label; }
        @Override public String toString() { return (master ? "{" + name + "}" : label ? "(" + name + ")" : key) + (section.isEmpty() ? "" : "@" + section); }
    }

    /** The header of a line ([Name] or {Name} after spaces): {open char, name, the rest of the line after the header}, null when the line has none or an empty name */
    static String[] header(String line) {
        String t = line.replaceFirst("^[ \t]+", "");
        if (t.isEmpty() || (t.charAt(0) != '[' && t.charAt(0) != '{')) return null;
        int e = t.indexOf(t.charAt(0) == '[' ? ']' : '}');
        if (e <= 1) return null;
        String name = t.substring(1, e);
        if (name.length() > 127) name = name.substring(0, 127);
        return new String[] {t.substring(0, 1), name, t.substring(e + 1)};
    }

    /** Whether a line (or a header's rest) is code words only: tokens of hex digits whose length is a multiple of 8, at least one */
    static boolean codeLine(String s) {
        String[] tok = s.trim().split("[ \t\r]+");
        if (tok.length == 0 || tok[0].isEmpty()) return false;
        for (String t : tok) if (t.length() % 8 != 0 || !t.matches("[0-9A-Fa-f]+")) return false;
        return true;
    }

    /** EdiZon's section marker: 1 start, 2 end, 0 none; out[0] gets the section's name */
    static int sectionMarker(String name, String[] out) {
        if (!name.endsWith("--")) return 0;
        int kind = name.startsWith("--SectionStart:") ? 1 : name.startsWith("--SectionEnd:") ? 2 : 0;
        if (kind == 0) return 0;
        int s = kind == 1 ? 15 : 13;
        if (name.length() - 2 < s) return 0;
        out[0] = name.substring(s, name.length() - 2);
        return kind;
    }

    /** The entries of a cheat file, in file order */
    static List<Entry> parse(String text) {
        List<String> names = new ArrayList<>();
        List<Boolean> masters = new ArrayList<>(), code = new ArrayList<>();
        List<String> sections = new ArrayList<>();
        String section = "";
        int cur = -1;
        for (String line : text.split("\n", -1)) {
            String[] h = header(line);
            String rest = line;
            if (h != null) {
                String[] sec = new String[1];
                int mark = sectionMarker(h[1], sec);
                if (mark == 1) section = sec[0];
                names.add(h[1]); masters.add(h[0].equals("{")); code.add(false); sections.add(mark == 1 ? sec[0] : section);
                if (mark == 2) section = "";
                cur = names.size() - 1;
                rest = h[2];
            }
            if (cur >= 0 && codeLine(rest)) code.set(cur, true);
        }
        List<Entry> out = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            int dup = 0;
            for (int k = 0; k < i; k++) if (names.get(k).equals(names.get(i))) dup++;
            String key = dup == 0 ? names.get(i) : names.get(i) + " #" + (dup + 1);
            out.add(new Entry(names.get(i), key, sections.get(i), masters.get(i), !code.get(i)));
        }
        return Collections.unmodifiableList(out);
    }

    // ---- The build gate ----

    /** The main build IDs, first 16 hex digits upper case, of "main=&lt;ID&gt;" tokens (a pack's build rows, a profile's builds column) */
    static Set<String> builds16(String... texts) {
        Set<String> out = new LinkedHashSet<>();
        for (String t : texts) if (t != null) for (String w : t.split("[\\s,;]+"))
            if (w.startsWith("main=") && w.length() >= 21 && w.substring(5, 21).matches("[0-9A-Fa-f]{16}")) out.add(w.substring(5, 21).toUpperCase(Locale.ROOT));
        return out;
    }

    /** &lt;build&gt;.enabled's text: the key of each toggled entry that is in on, in file order */
    static String enabledFile(List<Entry> list, Set<String> on) {
        StringBuilder sb = new StringBuilder();
        for (Entry e : list) if (e.toggles() && on.contains(e.key)) sb.append(e.key).append('\n');
        return sb.toString();
    }

    /** The player's toggles as one preference string (keys, one a line) and back */
    static String encodeOn(Set<String> on) { return String.join("\n", on); }
    static Set<String> decodeOn(String s) {
        Set<String> out = new LinkedHashSet<>();
        if (s != null) for (String k : s.split("\n")) if (!k.isEmpty()) out.add(k);
        return out;
    }

    /** The host's line for a start: DM_CHEATS=&lt;folder&gt; only when the game's profile has cheats, its Cheats switch is on and the bundled file was loaded */
    static List<String> env(boolean master, boolean profileHas, File folder) {
        return master && profileHas && folder != null ? List.of("DM_CHEATS=" + folder.getPath()) : List.of();
    }

    /** The in-game panel's rows: the entries the player toggles, none while the switch is off or the game has no cheats */
    static List<Entry> panel(boolean master, boolean profileHas, List<Entry> all) {
        if (!master || !profileHas || all == null) return List.of();
        List<Entry> out = new ArrayList<>();
        for (Entry e : all) if (e.toggles()) out.add(e);
        return out;
    }

    /** Only the APK asset supplies codes. Never merge previously imported files or toggles. */
    static List<Entry> install(java.io.InputStream asset, File folder, String build, Set<String> on) throws IOException {
        java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        for (int n; (n = asset.read(chunk)) != -1;) buffer.write(chunk, 0, n);
        String text = buffer.toString("UTF-8");
        List<Entry> list = parse(text);
        boolean any = false;
        for (Entry e : list) if (e.toggles()) any = true;
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("cannot create " + folder);
        File[] old = folder.listFiles((d, n) -> n.endsWith(".txt") || n.endsWith(".enabled"));
        if (old != null) for (File f : old) if (!f.delete()) throw new IOException("cannot remove " + f);
        if (!any) return null;
        write(new File(folder, build + ".txt"), text);
        write(new File(folder, build + ".enabled"), enabledFile(list, on));
        return list;
    }

    private static void write(File f, String text) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        Files.write(tmp.toPath(), text.getBytes(StandardCharsets.UTF_8));
        if (!tmp.renameTo(f)) { tmp.delete(); throw new IOException("cannot write " + f); }
    }
}
