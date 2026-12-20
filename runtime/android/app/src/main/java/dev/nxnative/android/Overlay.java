package dev.nxnative.android;

import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.BatteryManager;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.SpannableStringBuilder;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.SeekBar;
import java.util.function.IntConsumer;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The overlay's upper-left dial over the game (GameActivity polls it twice a second while the overlay is on; nothing is read while it is off): the frame rate and frame
 * time (nxhost_fps), the throttle dot, the GPU's time a frame (nxhost_fps), the CPU clock caps, the battery and the memory (MemText: the game process's VmRSS and
 * the phone's RAM in use, read every 2 s on a thread of its own). The text is drawn into a bitmap when it changes and handed to the host, whose present draws it into
 * the game's own images (Block, nxhost_overlay_set): Android views over the SurfaceView made the app's window draw a new buffer on the GPU at every change and the
 * compositor take a second changing layer, which cost a GPU-bound game frames (issue #34). The views show it only where the present does not. The three styles share a build
 * label toggle. The master switch controls the entire HUD.
 *
 * <p>The throttle dot, worst of three readings:
 * <ul>
 * <li>red: thermal status MODERATE or worse (PowerManager.getCurrentThermalStatus() >= 2), or thermal headroom >= 1.0 (getThermalHeadroom(10): 1.0 is SEVERE, where the system
 *     throttles hard), or the main CPU cluster capped below 65 % of its top clock;</li>
 * <li>yellow: thermal status LIGHT (1), or headroom >= 0.85 (the PNM-N49 sits at 0.69-0.75 with full clocks), or the main cluster capped below 85 %;</li>
 * <li>green otherwise; grey when nothing could be read.</li>
 * </ul>
 * The main cluster is the cpufreq policy with the most cores (the one the game's threads run on), its cap scaling_max_freq / cpuinfo_max_freq. On the Honor PNM-N49
 * (cpu0-5 up to 3.63 GHz, cpu6-7 up to 4.61 GHz) the game runs 30 fps with the main cluster at 2.5 GHz or more and drops to 20 fps at the 2.0-2.23 GHz caps (55-61 %)
 * the phone sets once warm, while the thermal status still reads 1: that reads red. The 2.50 GHz cap (69 %) the phone keeps even when cool reads yellow.
 */
final class Overlay {
    private static final String HUD_OPACITY = "hud_opacity_pct";

    static int opacity(SharedPreferences prefs) {
        return Math.max(10, Math.min(100, prefs.getInt(HUD_OPACITY, 100)));
    }

    static void opacityRow(LinearLayout box, SharedPreferences prefs, IntConsumer preview) {
        percentRow(box, R.string.game_hud_opacity_pct, 10, 100, opacity(prefs), percent -> {
            preview.accept(percent);
            prefs.edit().putInt(HUD_OPACITY, percent).apply();
        });
    }

    static void percentRow(LinearLayout box, int title, int min, int max, int value, IntConsumer preview) {
        Context c = box.getContext();
        TextView label = new TextView(c);
        SeekBar slider = new SeekBar(c);
        slider.setMax((max - min) / 5);
        slider.setKeyProgressIncrement(1);
        slider.setProgress((value - min) / 5);
        slider.setId(View.generateViewId());
        label.setLabelFor(slider.getId());
        label.setText(c.getString(title, value));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int step, boolean user) {
                int percent = min + 5 * step;
                label.setText(c.getString(title, percent));
                preview.accept(percent);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        box.addView(label);
        box.addView(slider, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    /** The three choices of the "Building shaders" label (Prefs.layerLabel, LayerStatus.LABEL_*), in that order */
    static String[] labelChoices() { return Tx.arr(R.array.arr_layer_label); }

    // The two smaller presets have exact equivalents in the old per-item preferences.
    // Migrate once. Other combinations keep the default Full layout.
    static int style(SharedPreferences prefs) {
        if (prefs.contains("hud_style")) return Math.max(0,Math.min(2,prefs.getInt("hud_style",2)));
        int detail = 2;
        if (prefs.getBoolean("overlay_fps",true) && !prefs.getBoolean("overlay_gpu",true)
                && !prefs.getBoolean("overlay_cpu",true)) {
            boolean compact = prefs.getBoolean("overlay_throttle",true);
            if (prefs.getBoolean("overlay_battery",true) == compact
                    && prefs.getBoolean("overlay_memory",true) == compact
                    && prefs.getBoolean("overlay_gpu_name",true) == compact
                    && prefs.getBoolean("overlay_driver",true) == compact)
                detail = compact ? 1 : 0;
        }
        style(prefs,detail);
        return detail;
    }

    static void style(SharedPreferences prefs, int detail) {
        prefs.edit().putInt("hud_style",detail).apply();
    }

    // ---- Readings ----
    private static final class Cluster { String dir; int cores; long maxKHz, capKHz; }
    private final Context ctx;
    private final PowerManager power;
    private List<Cluster> clusters;   // read once: /sys/devices/system/cpu/cpufreq/policy*, main cluster first
    private int ticks, thermal = -1, level = -1, noted = -2, batLevel = -1;
    private float headroom = Float.NaN, batTemp = Float.NaN;
    private boolean charging;
    private long notedAt;
    private final float[] rate = new float[6];

    // The memory, read every 2 s on a thread of its own (ActivityManager.getMemoryInfo is a call into the system server; the UI thread only formats what it last read)
    private static ExecutorService memThread;
    private final ActivityManager am;
    private final ActivityManager.MemoryInfo memInfo = new ActivityManager.MemoryInfo();
    private final Runnable readMem = this::readMemory;
    private volatile long rss = -1, memTotal, memAvail;
    private volatile boolean memLow;

    Overlay(Context c) { ctx = c; power = c.getSystemService(PowerManager.class); am = c.getSystemService(ActivityManager.class); }

    /** On the memory thread: this process's resident set (the host and the game run in it) and the phone's memory */
    private void readMemory() {
        try { rss = MemText.vmRss(new String(Files.readAllBytes(new File("/proc/self/status").toPath()), StandardCharsets.US_ASCII)); }
        catch (IOException | RuntimeException e) { rss = -1; }
        if (am == null) return;
        am.getMemoryInfo(memInfo);
        memAvail = memInfo.availMem; memLow = memInfo.lowMemory; memTotal = memInfo.totalMem;
    }

    private void askMemory() {
        if (ticks % 4 != 1 && memTotal > 0) return;   // every 2 s
        synchronized (Overlay.class) {
            if (memThread == null) memThread = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "overlay-mem"); t.setDaemon(true); return t; });
        }
        memThread.execute(readMem);
    }

    private static long readLong(File f) {
        try { return Long.parseLong(new String(Files.readAllBytes(f.toPath()), StandardCharsets.US_ASCII).trim()); }
        catch (IOException | RuntimeException e) { return -1; }
    }

    private void findClusters() {
        clusters = new ArrayList<>();
        File[] ps = new File("/sys/devices/system/cpu/cpufreq").listFiles((d, n) -> n.startsWith("policy"));
        if (ps == null) return;
        for (File p : ps) {
            Cluster k = new Cluster();
            k.dir = p.getPath();
            k.maxKHz = readLong(new File(p, "cpuinfo_max_freq"));
            try { k.cores = new String(Files.readAllBytes(new File(p, "related_cpus").toPath()), StandardCharsets.US_ASCII).trim().split("\\s+").length; }
            catch (IOException | RuntimeException e) { k.cores = 1; }
            if (k.maxKHz > 0) clusters.add(k);
        }
        clusters.sort((a, b) -> a.cores != b.cores ? b.cores - a.cores : Long.compare(a.maxKHz, b.maxKHz));
    }

    private void readCpu() {
        if (clusters == null) findClusters();
        for (Cluster k : clusters) k.capKHz = readLong(new File(k.dir, "scaling_max_freq"));
    }

    private void readThermal() {
        thermal = power != null ? power.getCurrentThermalStatus() : -1;
        if (power != null && ticks % 4 == 1) headroom = power.getThermalHeadroom(10);   // NaN when asked more than about once a second: every 2 s
    }

    private void readBattery() {
        if (ticks % 4 != 1 && batLevel >= 0) return;   // every 2 s
        Intent b = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));   // the sticky broadcast: no receiver is registered
        if (b == null) return;
        int l = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), s = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100), t = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
        int st = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        batLevel = l >= 0 && s > 0 ? l * 100 / s : -1;
        batTemp = t != Integer.MIN_VALUE ? t / 10f : Float.NaN;
        // plugged in counts: the PNM-N49 reports "discharging" on a 5 V charger that only holds the level
        charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL || b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
    }

    private float mainCap() {
        if (clusters == null || clusters.isEmpty()) return Float.NaN;
        Cluster k = clusters.get(0);
        return k.capKHz > 0 ? (float) k.capKHz / k.maxKHz : Float.NaN;
    }

    /** 0 green, 1 yellow, 2 red, -1 nothing read (class comment) */
    private int level() {
        float cap = mainCap();
        if (thermal < 0 && Float.isNaN(headroom) && Float.isNaN(cap)) return -1;
        int lv = 0;
        if (thermal >= PowerManager.THERMAL_STATUS_MODERATE || headroom >= 1.0f || cap < 0.65f) lv = 2;
        else if (thermal >= PowerManager.THERMAL_STATUS_LIGHT || headroom >= 0.85f || cap < 0.85f) lv = 1;
        return lv;
    }

    private static void item(SpannableStringBuilder s, String t) { if (s.length() > 0) s.append("  \u00b7  "); s.append(t); }

    /** "CPU 2.7/3.6" and subsequent clusters ("3.1/4.6 GHz"): cap / top clock in GHz, main cluster first */
    private void caps(SpannableStringBuilder s) {
        int n = 0;
        for (Cluster k : clusters) {
            if (k.capKHz <= 0) continue;
            if (n++ == 0) item(s, "CPU "); else s.append("  ");
            s.append(String.format(Locale.ROOT, "%.1f/%.1f", k.capKHz / 1e6, k.maxKHz / 1e6));
        }
        if (n == 0) item(s, "CPU cap ?");
        else s.append(" GHz");
    }

    Sundial.Reading tick(String gpuLabel, String driverLabel) {
        return tick(gpuLabel, driverLabel, null, style(Prefs.of(ctx)));
    }

    Sundial.Reading tick(String gpuLabel, String driverLabel, float[] external, int detail) {
        ticks++;
        boolean compact = detail >= 1, full = detail >= 2;
        if (compact) {
            askMemory();
            readCpu();
            readThermal();
            level = level();
            if (external == null) note();
            readBattery();
        }
        float[] rate = external == null ? this.rate : external;
        boolean fresh = external == null ? Native.fps(rate) : rate[0] > 0;

        boolean generated = fresh && (rate[3] == 1 || rate[3] == 2);
        String output = fresh ? String.format(Locale.ROOT, "%.0f", rate[generated ? 1 : 0]) : "--";
        String nativeRate = fresh ? String.format(Locale.ROOT, "%.0f native FPS",rate[0]) : null;
        String engine = null;
        if (fresh && rate[3] != 0) {
            String name = external != null || Lsfg.zero(ctx) ? "ZeroFG" : "LSFG";
            engine = rate[3] < 0 ? "no " + name : rate[3] == 2 ? name + " idle" : name;
            if (rate[3] == 1 && rate[0] > 0 && rate[1] >= 1.5f * rate[0])
                engine += " " + Math.round(rate[1] / rate[0]) + "×";
        }
        String battery = compact && batLevel >= 0 ? (Float.isNaN(batTemp) ? "" :
                String.format(Locale.ROOT, "%.0f°C · ", batTemp)) + batLevel + (charging ? "% ⚡︎" : "%") : null;
        String frame = fresh ? String.format(Locale.ROOT,"FRAME %.1f ms",rate[2]) : null;
        String gpuTime = full && external == null && fresh && rate[5] >= 0 ? String.format(Locale.ROOT,"GPU %.1f ms",rate[5]) :
                external != null && full ? "GPU —" : null;
        SpannableStringBuilder clocks = new SpannableStringBuilder();
        if (full) caps(clocks);
        String app = compact && memTotal > 0 ? MemText.app(rss) : null;
        String ram = compact && memTotal > 0 ? MemText.system(memTotal,memAvail) + (memLow ? " low" : "") : null;
        return new Sundial.Reading(output,nativeRate,engine,battery,frame,gpuTime,
                full ? clocks.toString() : null, app,ram,compact ? gpuLabel : null,compact ? driverLabel : null,
                compact ? level : -2,compact && memLow);
    }

    /**
     * One block of the overlay (slot 0 the build tag top centre, 1 the items top left) for the host's present, which draws it into each game image at its assigned position
     * (nxhost_overlay_set): drawn with a View styled as the on-screen one but never attached, into a bitmap kept for the next time, and handed over only when the text
     * changed. Nothing is drawn while the present does not take it (Native.overlayState() -1: DM_VK_OVERLAY=0, a failure, a host without it); the views show it then.
     */
    static final class Block {
        private final int slot;
        private final View view;
        private Bitmap bm;
        private Canvas canvas;
        private ByteBuffer px;
        private Object key;
        private int width;
        private boolean sent;

        void opacity(float alpha) {
            if (view.getAlpha() == alpha) return;
            view.setAlpha(alpha);
            sent = false; // Upload even when the label or readings haven't changed.
        }

        void width(int pixels) {
            if (width != pixels) { width = pixels; sent = false; }
        }

        Block(int slot, View view) {
            this.slot = slot;
            this.view = view;
            view.setLayoutParams(new ViewGroup.LayoutParams(-2,-2));
        }

        /** The tag is static. Readings are immutable so unchanged samples skip the upload. */
        boolean host(Object value) {
            int st = Native.overlayState();
            if (st < 0) { sent = false; return false; }
            if (!sent || !Objects.equals(value, key)) {
                key = value;
                sent = value == null ? Native.overlaySet(slot, null, 0, 0, 0) : draw(value);
                st = Native.overlayState();
            }
            return sent && st == 1;
        }

        private boolean draw(Object value) {
            if (view instanceof Sundial dial) dial.update((Sundial.Reading)value,width);
            int any = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
            view.measure(any, any);
            int w = view.getMeasuredWidth(), h = view.getMeasuredHeight();
            if (w <= 0 || h <= 0) return Native.overlaySet(slot, null, 0, 0, 0);
            view.layout(0, 0, w, h);
            int bw = w, bh = h;
            if (bm == null || bm.getWidth() < bw || bm.getHeight() < bh) {   // a little larger than asked, so a block a few pixels wider does not need a new one
                bm = Bitmap.createBitmap(Math.max(bw + 32, bm != null ? bm.getWidth() : 0), Math.max(bh + 16, bm != null ? bm.getHeight() : 0), Bitmap.Config.ARGB_8888);
                canvas = new Canvas(bm);
                px = ByteBuffer.allocateDirect(bm.getByteCount());
            }
            bm.eraseColor(Color.TRANSPARENT);
            int save = canvas.saveLayerAlpha(0, 0, w, h, Math.round(view.getAlpha() * 255));   // the view's own alpha, which its parent applies on screen
            view.draw(canvas);
            canvas.restoreToCount(save);
            px.rewind();
            bm.copyPixelsToBuffer(px);   // premultiplied RGBA bytes, as the present blends them
            return Native.overlaySet(slot, px, bw, bh, bm.getRowBytes());
        }
    }

    /** The log gets the dot's colour and why when it changes (at most every 10 s), so a slow stretch in a log can be matched with throttling */
    private void note() {
        long now = SystemClock.elapsedRealtime();
        if (level == noted || now - notedAt < 10000) return;
        noted = level; notedAt = now;
        StringBuilder c = new StringBuilder();
        if (clusters != null) for (Cluster k : clusters) c.append(' ').append(k.capKHz / 1000).append('/').append(k.maxKHz / 1000);
        Native.note(String.format(Locale.ROOT, "[overlay] throttle %s: thermal status %d, headroom %.2f, CPU caps (MHz)%s",
                level < 0 ? "unknown" : new String[] {"green", "yellow", "red"}[level], thermal, headroom, c.length() > 0 ? c : " unreadable"));
    }
}
