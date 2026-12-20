package dev.unchartedg2.game;

import android.content.Context;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.json.JSONObject;

/** Native PS4 metadata reader and bundled driver checks, without any executable game data. */
final class SetupProbe {
    static void run(Context context) throws Exception {
        Path root = Files.createTempDirectory(context.getCacheDir().toPath(), "ps4-setup");
        try {
            Path meta = Files.createDirectory(root.resolve("sce_sys")).resolve("param.sfo");
            for (String id : new String[]{"CUSA00000", "CUSA18581"}) {
                // Single synthetic TITLE_ID string field in a PSF header.
                ByteBuffer data = ByteBuffer.allocate(60).order(ByteOrder.LITTLE_ENDIAN);
                data.putInt(0x46535000).putInt(0x101).putInt(36).putInt(48).putInt(1);
                data.putShort((short)0).putShort((short)0x0204).putInt(10).putInt(12).putInt(0);
                data.put("TITLE_ID".getBytes(StandardCharsets.US_ASCII));
                data.position(48);
                data.put(id.getBytes(StandardCharsets.US_ASCII));
                Files.write(meta, data.array());
                String read = Launcher.sfoValue(root.toString(), "TITLE_ID");
                if (!id.equals(read) || EldenFiles.supportedTitle(read) != id.equals("CUSA18581"))
                    throw new AssertionError("Unexpected TITLE_ID " + read);
            }
            String driver = "Turnip_V41_Elden_Ring_ER16_Profile_G8";
            try (ZipInputStream in = new ZipInputStream(context.getAssets().open("drivers/" + driver + ".zip"))) {
                for (ZipEntry entry; (entry = in.getNextEntry()) != null;) {
                    String name = entry.getName();
                    if (name.equals("meta.json") || name.equals("libvulkan_freedreno.so"))
                        Files.copy(in, root.resolve(name));
                }
            }
            JSONObject info = new JSONObject(new String(Files.readAllBytes(root.resolve("meta.json")),
                                                       StandardCharsets.UTF_8));
            if (!driver.equals(info.getString("name").replaceAll("[^A-Za-z0-9._-]+", "_"))
                    || !"ER16-profile".equals(info.getString("packageVersion")))
                throw new AssertionError("PS4 Turnip package mismatch");
            EldenDriver.validate(root.toFile(), info.getString("libraryName"));
        } finally {
            EldenFiles.remove(root.toFile());
        }
    }

    private SetupProbe() {}
}
