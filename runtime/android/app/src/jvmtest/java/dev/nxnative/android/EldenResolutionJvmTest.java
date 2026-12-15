package dev.nxnative.android;

public final class EldenResolutionJvmTest {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    public static void main(String[] args) {
        EldenResolution output = EldenResolution.OUTPUT, scene = EldenResolution.SCENE;
        check(EldenResolution.supports("0400F5802371E000"));
        check(!EldenResolution.supports("0100000000000000"));
        check(output.index("invalid") == 0 && scene.index("") == 0);
        check(output.labels(0, "Auto", "Default")[0].equals("1920 × 1080 · Default"));
        for (int i = 0; i < output.choices.length; i++) {
            check(output.index(output.choices[i]) == i);
            String[] labels = scene.labels(i, "Auto", "Default");
            check(labels[0].equals("Auto"));
            for (int k = 1; k < labels.length; k++) check(scene.index(scene.choices[k]) == k);
            check(labels[1].endsWith(output.labels(i, "", "")[i].split(" ·")[0]));
        }
        check(scene.labels(output.index("720"), "", "")[scene.index("62.5")].equals("62.5% · 800 × 452"));
        check(scene.labels(0, "", "")[scene.index("50")].equals("50% · 960 × 540"));
    }
}
