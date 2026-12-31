package com.daedalus.eldenring;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import static java.nio.charset.StandardCharsets.US_ASCII;

public final class Ps4ContentTest {
    private static final String ID = "CUSA18723";

    private static void expect(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    // Minimal synthetic PKG table and PARAM.SFO. No game data is required.
    private static byte[] fixture(String label, String version) {
        String cid = "EP0700-" + ID + "_00-" + label;
        ByteBuffer pkg = ByteBuffer.allocate(768);
        pkg.putInt(0, 0x7f434e54).putInt(16, 1).putInt(24, 128);
        pkg.position(64).put(cid.getBytes(US_ASCII));
        pkg.putInt(128, 0x1000).putInt(144, 256).putInt(148, 512);
        ByteBuffer sfo = pkg.position(256).slice().order(ByteOrder.LITTLE_ENDIAN);
        sfo.putInt(0x46535000).putInt(0).putInt(100).putInt(200).putInt(4);
        String[] keys = {"CATEGORY", "TITLE_ID", "CONTENT_ID", "APP_VER"};
        String[] values = {version.isEmpty() ? "ac" : "gp", ID, cid, version};
        for (int i=0; i<4; i++) {
            sfo.position(20+16*i).putShort((short)(20*i)).putShort((short)0x204)
                    .putInt(values[i].length()+1).putInt(64).putInt(64*i);
            sfo.position(100+20*i).put(keys[i].getBytes(US_ASCII));
            sfo.position(200+64*i).put(values[i].getBytes(US_ASCII));
        }
        return pkg.array();
    }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]), game = Files.createDirectory(root.resolve("game"));
        Path pkg = root.resolve("test.pkg");
        expect(Ps4Content.supportsUpdate("CUSA18581","01.17"));
        expect(!Ps4Content.supportsUpdate("CUSA18581","01.24"));
        Files.write(pkg, fixture("ELDENRING0000000", "01.25"));
        try {
            new EldenPackage(pkg.toFile(), true, false);
            throw new AssertionError("Unsupported version accepted");
        } catch (IOException expected) { expect(expected.getMessage().contains("APP_VER")); }
        for (String label : new String[]{"ELDENRING0000000","ELDENRINGDLC0000","ELDENRINGDLC0001"}) {
            boolean dlc = label.contains("DLC");
            byte[] data = fixture(label, dlc ? "" : "01.24");
            Files.write(pkg, data);
            EldenPackage meta = new EldenPackage(pkg.toFile(), true, dlc);
            expect(!meta.matchesInstalled(game.toFile(), "CUSA18581"));
            meta.install(game.toFile(), (target,force) -> {
                Path sys = Files.createDirectories(target.toPath().resolve("sce_sys"));
                Files.write(sys.resolve("param.sfo"), java.util.Arrays.copyOfRange(data,256,data.length));
                if (!dlc) Files.writeString(target.toPath().resolve("eboot.bin"),"test");
            });
        }
        String info = Ps4Content.summary(game.toFile(),"Game",ID,"01.24");
        expect(info.contains("1.24") && info.contains("Shadow of the Erdtree") && info.contains("Tarnished Pack"));
        Files.createFile(game.resolve("addcont/ELDENRINGDLC0000/.er-incomplete"));
        expect(!Ps4Content.summary(game.toFile(),"Game",ID,"01.24").contains("Shadow of the Erdtree"));
    }
}
