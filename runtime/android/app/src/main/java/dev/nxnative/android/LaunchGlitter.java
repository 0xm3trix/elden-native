package dev.nxnative.android;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.text.Layout;
import android.view.View;
import android.widget.TextView;

import java.util.Random;

/** The launch flame, four-second metallic sweep and a few sparks emitted by each letter. */
final class LaunchGlitter extends Drawable {
    private final View frame;
    private final Ui.Action row;
    private final Paint ribbon = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix shift = new Matrix();
    private final float[] straw = new float[48 * 4];
    private final Path wisp = new Path();
    private Bitmap textMask;
    private final String launch;
    private final float dp;
    private final Paint light = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path star = new Path();
    private Layout sampled;
    private final int[] anchors;
    private int letters, stride;
    private int opacity = 255;

    LaunchGlitter(View frame, Ui.Action row, String launch) {
        this.frame = frame;
        dp = row.getResources().getDisplayMetrics().density;
        ribbon.setShader(new RadialGradient(0, 0, 1, new int[]{0xfffff9ac, 0x99ffda45, 0x00ffba22},
                new float[]{0, .36f, 1}, Shader.TileMode.CLAMP));
        // Short overlapping strands fan out from the crown of the mound.
        Random rng = new Random(823);
        for (int i = 0; i < straw.length; i += 4) {
            float x = (rng.nextFloat() - .5f) * 34;
            float y = -7 + Math.abs(x) * .39f + rng.nextFloat() * 3;
            straw[i] = x;
            straw[i + 1] = y;
            straw[i + 2] = x + Math.signum(x) * (2 + rng.nextFloat() * 7);
            straw[i + 3] = y + 1 + rng.nextFloat() * 3;
        }
        shine.setShader(new LinearGradient(-24 * dp, 0, 21 * dp, 17 * dp,
                new int[]{0x00ffcf52, 0x88ffcf52, 0xfffffff5, 0xd0fffac6, 0x00ffe681},
                new float[]{0, .28f, .5f, .67f, 1}, Shader.TileMode.CLAMP));
        this.row = row;
        this.launch = launch;
        anchors = new int[launch.length() * 4];
        halo.setShader(new RadialGradient(0, 0, 1.65f, 0xcaffbc39, 0x00ffad20, Shader.TileMode.CLAMP));
        star.moveTo(0, -1);
        star.quadTo(.07f, -.08f, .82f, 0);
        star.quadTo(.07f, .08f, 0, 1);
        star.quadTo(-.07f, .08f, -.82f, 0);
        star.quadTo(-.07f, -.08f, 0, -1);
        star.close();
    }

    // Sample once per layout. Keep four points per letter, never the shadow or the word space.
    private void sample(Layout layout) {
        sampled = layout;
        letters = 0;
        // A single-line TextView can have a virtual layout much wider than its visible bounds.
        int w = Math.min(row.label.getWidth(), layout.getWidth()), h = layout.getHeight();
        stride = w;
        Bitmap mask = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        layout.draw(new Canvas(mask));
        int[] pixels = new int[w * h];
        int[] ink = new int[w * h];
        mask.getPixels(pixels, 0, w, 0, 0, w, h);
        // Exclude the label shadow from the sweep so its bounds never show as a rectangle.
        for (int i = 0; i < pixels.length; i++)
            if ((pixels[i] >>> 24) < 160) pixels[i] = 0;
        mask.setPixels(pixels, 0, w, 0, 0, w, h);
        textMask = mask.extractAlpha();
        mask.recycle();
        Random random = new Random(391);
        for (int i = 0; i < launch.length(); i++) {
            if (Character.isWhitespace(launch.charAt(i))) continue;
            int a = Math.round(layout.getPrimaryHorizontal(i));
            int b = Math.round(layout.getPrimaryHorizontal(i + 1));
            int left = Math.max(0, Math.min(a, b)), right = Math.min(w, Math.max(a, b));
            int count = 0;
            for (int y = 0; y < h; y++) {
                for (int x = left; x < right; x++) {
                    int index = y * w + x;
                    if ((pixels[index] >>> 24) >= 210) ink[count++] = index;
                }
            }
            if (count == 0) continue;
            // Alternate emission points between upper and lower strokes.
            for (int k = 0; k < 4; k++) {
                int quarter = (k * 2 + k / 2) % 4;
                int point = (int) ((quarter + random.nextFloat()) * count / 4);
                anchors[letters * 4 + k] = ink[point];
            }
            letters++;
        }
    }

    @Override public void draw(Canvas canvas) {
        TextView label = row.label;
        Layout layout = label.getLayout();
        if (!row.isEnabled() || !launch.contentEquals(label.getText()) || layout == null
                || label.getWidth() == 0 || layout.getWidth() == 0 || layout.getHeight() == 0) return;
        if (sampled != layout || stride != Math.min(label.getWidth(), layout.getWidth())) sample(layout);
        // The launch artwork uses its own clock, independent of Android's transition scale.
        boolean animate = row.hasWindowFocus() && row.isShown() && row.getWindowVisibility() == View.VISIBLE;
        long now = animate ? SystemClock.uptimeMillis() : 0L;
        float left = label.getLeft() + label.getCompoundPaddingLeft() - label.getScrollX();
        float top = label.getTop() + label.getBaseline() - layout.getLineBaseline(0) - label.getScrollY();
        float unit = Math.min(dp, label.getTextSize() / 18f);
        long phase = now % 4000;
        flame(canvas, phase * Math.PI / 2000, unit);
        float sweep = -1;
        if (phase >= 520 && phase < 2140) {
            sweep = (stride + 80 * dp) * ((phase - 520) / 1620f) - 40 * dp;
            shift.setTranslate(sweep, 0);
            shine.getShader().setLocalMatrix(shift);
            shine.setAlpha(opacity);
            canvas.drawBitmap(textMask, left, top, shine);
        }
        for (int i = 0; i < letters; i++) {
            // One spark per letter, staggered across the whole label.
            float clock = (now % 16000) * .00075f + i * .371f;
            int flight = (int) clock;
            int index = anchors[i * 4 + (flight & 3)];
            float x = left + index % stride + .5f;
            float y = top + index / stride + .5f;
            int sector = flight * 5 % 12;
            spark(canvas, x, y, clock - flight, i * 31 + sector * 17, unit,
                    sector * (Math.PI / 6) + i * 2.399963);
            if (sweep >= 0) {
                float strength = 1 - Math.abs(x - left - sweep) / (11 * unit);
                if (strength > 0) glint(canvas, x, y, 4.2f * unit * strength, strength);
            }
        }
        if (animate) frame.postInvalidateDelayed(33);
    }

    private void glint(Canvas c, float x, float y, float size, float intensity) {
        c.save();
        c.translate(x, y);
        c.scale(size, size);
        halo.setAlpha((int) (opacity * intensity * .72f));
        c.drawCircle(0, 0, 1.65f, halo);
        light.setColor(0xfffff9ce);
        light.setAlpha((int) (opacity * intensity));
        c.drawPath(star, light);
        c.restore();
    }

    private void bloom(Canvas c, float x, float y, float rx, float ry, float intensity) {
        c.save();
        c.translate(x, y);
        c.scale(rx, ry);
        ribbon.setAlpha((int) (opacity * intensity));
        c.drawCircle(0, 0, 1, ribbon);
        c.restore();
    }

    private void flame(Canvas c, double t, float unit) {
        c.save();
        c.translate(row.icon.getLeft() + row.icon.getWidth() * .5f,
                row.icon.getTop() + row.icon.getHeight() * .5f + 10 * unit);
        c.scale(.5f * unit, .5f * unit);

        // A low, broken ripple of light along the ground.
        bloom(c, 0, 0, 37, 9, .42f);
        c.save();
        c.rotate(-5);
        light.setStyle(Paint.Style.STROKE);
        light.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < 5; i++) {
            float radius = 31 + i % 3;
            light.setColor(i == 0 ? 0x88ddbc72 : 0xffffe8a2);
            light.setStrokeWidth(i == 0 ? .65f : 1.05f);
            c.drawArc(-radius, -6, radius, 6, (float) Math.toDegrees(t) + i * 93,
                    i == 0 ? 360 : 22 + i * 5, false, light);
        }
        c.restore();
        light.setStrokeWidth(1.4f);
        light.setColor(0xffa78753);
        c.drawLines(straw, light);
        light.setStrokeWidth(.95f);
        light.setColor(0xffffe9ab);
        c.drawLines(straw, 0, straw.length / 2, light);
        bloom(c, 0, -6, 15, 4, .92f);

        // The bright core stays suspended. Its tapered tip sways more than its base.
        float sway = (float) Math.sin(t * 2);
        float base = -16 + 1.4f * sway;
        float tip = -47 + 1.6f * (float) Math.sin(3*t);
        bloom(c, 0, -30, 14, 27, .41f);
        bloom(c, 0, -31, 7, 21, .85f);
        light.setStyle(Paint.Style.FILL);
        wisp.rewind();
        for (int k = 0; k <= 48; k++) {
            float u = 1 - Math.abs(1 - k / 24f);
            float width = (float) Math.pow(Math.sin(Math.PI * u), .56) *
                    (1.8f + .42f * (float) Math.cos(20*u - 5*t));
            float x = 2 - 3*u + u * sway * 2 + (float) Math.sin(7*u - t) * .94f;
            x += k < 24 ? width : -width;
            float y = base + u * (tip - base);
            if (k == 0) wisp.moveTo(x, y); else wisp.lineTo(x, y);
        }
        wisp.close();
        light.setColor(0xffffffec);
        c.drawPath(wisp, light);
        for (int i = 0; i < 14; i++) {
            float age = (float) ((t / (2*Math.PI) * (2+i%3) + i*.618) % 1);
            float x = (float) Math.sin(i*4+age*3)*(i%3 == 0 ? 9 : 4);
            glint(c, x, -6-age*43, 1.2f + .6f * (float) Math.cos(i),
                    .9f * (float) Math.sin(Math.PI * age));
        }
        c.restore();
    }

    private void spark(Canvas canvas, float x, float y, float age, int seed, float unit, double angle) {
        float fade = 1f - age;
        float strength = .78f * (float) Math.sin(Math.PI * Math.pow(age, .68));
        float flash = Math.max(0f, 1f - age * 5f);
        float dx = (float) Math.cos(angle), dy = (float) Math.sin(angle);
        float reach = unit * (13 + seed % 6);
        // Shorten steep paths so the last glimmers fade before the row clips them.
        float room = dy < 0 ? y : row.getHeight() - y;
        if (Math.abs(dy) > .01f) reach = Math.min(reach, Math.max(0f, room - 2 * unit) / Math.abs(dy));
        float distance = reach * age * (1.35f - .35f * age);
        float px = x + dx * distance;
        float py = y + dy * distance;
        float twinkle = .5f + .5f * (float) Math.sin(seed + 14f * age);
        float radius = unit * (.55f + .45f * fade + .28f * twinkle);
        float scale = radius * (2.1f + 1.8f * flash + twinkle * twinkle);
        canvas.save();
        canvas.translate(px, py);
        canvas.scale(scale, scale);
        halo.setAlpha((int) (opacity * strength * .82f));
        canvas.drawCircle(0, 0, 1.65f, halo);
        light.setColor(0xfffff8cb);
        light.setAlpha((int) (opacity * strength * Math.min(1f, flash + twinkle * twinkle)));
        canvas.drawPath(star, light);
        canvas.restore();
        light.setColor(flash > 0f ? 0xfffffae6 : 0xffffcd5e);
        light.setAlpha((int) (opacity * strength));
        canvas.drawCircle(px, py, radius, light);
    }

    @Override public void setAlpha(int alpha) { opacity = alpha; invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) {
        light.setColorFilter(filter);
        halo.setColorFilter(filter);
        shine.setColorFilter(filter);
        ribbon.setColorFilter(filter);
        invalidateSelf();
    }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
