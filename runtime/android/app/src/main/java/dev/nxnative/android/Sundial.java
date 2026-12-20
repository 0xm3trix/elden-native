package dev.nxnative.android;

import android.content.Context;
import android.graphics.*;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.Objects;

/** One drawing for the PS4 window, the Switch presenter bitmap and its view fallback. */
final class Sundial extends View {
    record Reading(String output, String nativeRate, String engine, String battery, String frame,
                   String gpuTime, String clocks, String app, String ram, String gpu, String driver,
                   int thermal, boolean low) {}

    private static final int GOLD = 0xffffdb8b, TEXT = 0xfffffaee;
    private static final Typeface SERIF = Typeface.create("serif", Typeface.NORMAL);
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path star = new Path();
    private final Shader shade = new LinearGradient(0,0,1000,0,
            new int[]{0x0013120b,0xd6111412,0xbf111412,0x00111412},
            new float[]{0f,.14f,.94f,1f}, Shader.TileMode.CLAMP);
    private Reading data;
    private int width;
    private float line;
    private boolean dial;

    Sundial(Context c) {
        super(c);
        width = width(c.getResources().getDisplayMetrics().widthPixels);
        star.moveTo(0,-122);
        star.lineTo(8,-101);
        star.lineTo(0,-88);
        star.lineTo(-8,-101);
        star.close();
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    static TextView tag(Context c, String edition) {
        TextView v = GameActivity.overlayText(c, Gravity.TOP | Gravity.CENTER_HORIZONTAL, 1);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        String name = c.getString(R.string.settings_banana_native_version, BuildConfig.VERSION_NAME);
        SpannableString text = new SpannableString(name + "  │  " + edition);
        text.setSpan(new ForegroundColorSpan(GOLD), name.length(), text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        v.setText(text);
        v.setBackground(Ui.round(0xcf0a0e0f, Ui.dp(c,4), 0,0));
        v.setPadding(Ui.dp(c,7),Ui.dp(c,2),Ui.dp(c,7),Ui.dp(c,2));
        return v;
    }

    static int width(int screen) { return Math.max(1, Math.round(screen * .296f)); }
    static int left(int screen) { return Math.round(screen * .112f); }
    static int top(int height) { return Math.round(height * .034f); }

    void update(Reading r, int w) {
        if (w <= 0) w = width;
        if (Objects.equals(data,r) && w == width) return;
        width = w;
        data = r;
        requestLayout();
        invalidate();
    }

    private static boolean any(String... cells) {
        for (String value : cells) if (value != null) return true;
        return false;
    }

    @Override protected void onMeasure(int ws, int hs) {
        if (data == null) { setMeasuredDimension(0,0); return; }
        dial = data.output != null;
        int lines = (any(data.nativeRate, data.engine, data.battery) || data.thermal >= -1 ? 1 : 0)
                + (any(data.frame, data.gpuTime) ? 1 : 0) + (any(data.clocks, data.app) ? 1 : 0)
                + (data.ram != null ? 1 : 0) + (any(data.gpu,data.driver) ? 1 : 0);
        int w = resolveSize(width,ws);
        setMeasuredDimension(w,resolveSize(Math.round(w * Math.max(dial ? 252 : 0, 34 + 52*lines) / 1000f),hs));
    }

    private int thermalColor() {
        return switch (data.thermal) {
            case 0 -> 0xff8add99;
            case 1 -> 0xffffbf4c;
            case 2 -> 0xffff6550;
            default -> GOLD;
        };
    }

    private void face(Canvas c, float cy) {
        c.save();
        c.translate(128,cy);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xec110f09);
        c.drawCircle(0,0,113,p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3);
        p.setColor(0xffc5a56b);
        c.drawCircle(0,0,112,p);
        p.setColor(0xff74603f);
        p.setStrokeWidth(1.5f);
        c.drawCircle(0,0,83,p);
        p.setColor(GOLD);
        for (int i=0;i<60;i++) {
            p.setStrokeWidth(i%5 == 0 ? 4 : 2);
            c.drawLine(0,-103,0,i%5 == 0 ? -89 : -95,p);
            c.rotate(6);
        }
        p.setColor(thermalColor());
        p.setStrokeWidth(5);
        c.drawArc(-108,-108,108,108,162,180,false,p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xffffe3a4);
        for (int i=0;i<4;i++) { c.drawPath(star,p); c.rotate(90); }
        p.setTypeface(SERIF);
        p.setTextAlign(Paint.Align.CENTER);
        p.setColor(TEXT);
        p.setTextSize(86);
        p.setTextSize(Math.min(86, 134*86 / Math.max(1,p.measureText(data.output))));
        c.drawText(data.output,0,8,p);
        p.setTextSize(27);
        p.setColor(GOLD);
        c.drawText("F P S",0,52,p);
        c.restore();
    }

    private void row(Canvas c, String first, String last, int color, boolean rule, boolean thermal) {
        if (first == null && last == null && !thermal) return;
        float x = dial ? 260 : 46, end = 949;
        if (rule && line > 48) {
            p.setStrokeWidth(1.7f);
            p.setColor(0x87e0b76d);
            c.drawLine(x,line-38,end,line-38,p);
        }
        if (thermal) {
            p.setColor(data.thermal < 0 ? 0xff999999 : thermalColor());
            c.drawCircle(x+11,line-12,10,p);
            x += 36;
        }
        p.setTextSize(37);
        float gap = first != null && last != null ? 25 : 0;
        float total = (first == null ? 0 : p.measureText(first)) + (last == null ? 0 : p.measureText(last));
        p.setTextSize(Math.min(37,37*(end-x-gap)/Math.max(total,1)));
        if (first != null) {
            p.setColor(color);
            p.setTextAlign(Paint.Align.LEFT);
            c.drawText(first,x,line,p);
        }
        if (last != null) {
            p.setColor(TEXT);
            p.setTextAlign(first == null ? Paint.Align.LEFT : Paint.Align.RIGHT);
            c.drawText(last,first == null ? x : end,line,p);
        }
        line += 52;
    }

    @Override protected void onDraw(Canvas c) {
        if (data == null || getWidth() == 0) return;
        float scale = getWidth()/1000f, h = getHeight()/scale;
        c.save();
        c.scale(scale,scale);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.WHITE);
        p.setShader(shade);
        c.drawRect(dial ? 100 : 0,0,1000,h,p);
        p.setShader(null);
        if (dial) face(c,h/2);
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        int lines = (any(data.nativeRate,data.engine,data.battery) || data.thermal >= -1 ? 1 : 0)
                + (any(data.frame,data.gpuTime) ? 1 : 0) + (any(data.clocks,data.app) ? 1 : 0)
                + (data.ram != null ? 1 : 0) + (any(data.gpu,data.driver) ? 1 : 0);
        line = (h-lines*52)/2+39;
        String first = data.nativeRate;
        if (data.engine != null) first = first == null ? data.engine : first+"   "+data.engine;
        row(c,first,data.battery,GOLD,false,data.thermal >= -1);
        row(c,data.frame,data.gpuTime,TEXT,true,false);
        row(c,data.clocks,data.app,TEXT,false,false);
        row(c,data.ram,null,data.low ? 0xffff6550 : TEXT,false,false);
        row(c,data.gpu,data.driver,GOLD,true,false);
        c.restore();
    }
}
