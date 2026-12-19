package dev.nxnative.android;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Cheats on the JVM, driven by dm/tools/tests/test_android_cheats.py. args[0]: an empty folder; args[1]: Ocarina of Time's profile cheat file
 * (dm/games/0400486024DEC000/cheats/E0F3CCFAF50065AE.txt). Prints "ok" or throws. Covers the parse (the host's rules), the rule that the switch off passes nothing
 * and lists nothing, and loading only bundled files.
 */
public final class CheatsJvmTest {
    static final String B = "E0F3CCFAF50065AE", TID = "0400486024DEC000";

    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
    static byte[] u(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    static String read(File f) throws IOException { return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); }
    static List<String> keys(List<Cheats.Entry> l) { List<String> o = new ArrayList<>(); for (Cheats.Entry e : l) if (e.toggles()) o.add(e.key); return o; }

    public static void main(String[] a) throws Exception {
        File root = new File(a[0]);
        String oot = read(new File(a[1]));

        // ---- the parse, as the host's: labels and sections, masters, duplicates, a header with code on its line ----
        List<Cheats.Entry> l = Cheats.parse(oot);
        List<String> k = keys(l);
        check(k.size() == 12 && k.get(0).equals("Infinite Rupees (999)") && k.contains("Infinite Health (experimental)") && k.contains("Gold Skulltula Tokens (100)"), "OoT's cheats: " + k);
        check(l.get(0).label && !l.get(0).toggles(), "the header lines are labels");
        for (Cheats.Entry e : l) if (e.key.startsWith("Infinite Arrows")) check(e.section.equals("Ammo"), "Arrows in Ammo: " + e.section);
        List<Cheats.Entry> d = Cheats.parse("{M}\n04000000 00000010 00000001\n[A]\n04000000 00000010 00000001\n[A] 04000000 00000010 00000002\n[Credit]\n[P]\nnot code\n");
        check(keys(d).equals(List.of("A", "A #2")), "duplicates keyed as the host does, the master, a label and a prose-only entry not listed: " + keys(d));
        check(d.get(0).master && !d.get(0).toggles(), "the master is never a toggle");

        // ---- the switch: off passes nothing and lists nothing ----
        File folder = new File(root, "cheats/" + TID);
        check(Cheats.env(false, true, folder).isEmpty() && Cheats.panel(false, true, l).isEmpty(), "switch off: no DM_CHEATS, no panel rows");
        check(Cheats.env(true, false, folder).isEmpty() && Cheats.panel(true, false, l).isEmpty(), "a game without cheats: nothing");
        check(Cheats.env(true, true, folder).equals(List.of("DM_CHEATS=" + folder.getPath())) && Cheats.panel(true, true, l).size() == 12, "switch on: the folder and the rows");
        check(Cheats.decodeOn(Cheats.encodeOn(new LinkedHashSet<>(List.of("x", "y #2")))).equals(Set.of("x", "y #2")) && Cheats.decodeOn("").isEmpty(), "toggles in a preference");

        // ---- the build gate ----
        check(Cheats.builds16("458752 main=e0f3ccfaf50065ae4ea01eb5aeb13b1a subsdk0=aa").equals(Set.of(B)), "main build of a builds column");
        File legacy = new File(folder, "imported/custom.txt");
        Files.createDirectories(legacy.getParentFile().toPath());
        String custom = "build " + B + "\n[Custom]\n01000000 00000000 00000001\n";
        Files.write(legacy.toPath(), u(custom));
        File output = new File(folder, B + ".txt");
        Files.write(output.toPath(), u(oot + custom));
        try (java.io.InputStream asset = Files.newInputStream(new File(a[1]).toPath())) {
            List<Cheats.Entry> active = Cheats.install(asset, folder, B, Set.of("Custom", "Infinite Rupees (999)"));
            check(keys(active).equals(keys(l)), "only bundled codes are listed");
        }
        check(read(output).equals(oot), "old merged file replaced");
        check(read(new File(folder, B + ".enabled")).equals("Infinite Rupees (999)\n"), "only built-in toggles applied");
        check(read(legacy).equals(custom), "old import left untouched");
        System.out.println("ok");
    }
}
