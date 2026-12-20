package dev.nxnative.android;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.graphics.Path;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/** Mobile actions, indexed by the Switch button bit. Draw the prompt badge last. */
final class MobileArtwork {
    private static final int[] ICONS = {
        R.drawable.er_touch_dodge, R.drawable.er_touch_jump, R.drawable.er_touch_hand, R.drawable.er_touch_potion,
        R.drawable.er_touch_crouch, R.drawable.er_touch_target, R.drawable.er_touch_shield, R.drawable.er_touch_attack,
        R.drawable.er_touch_grace, R.drawable.er_touch_heavy, R.drawable.er_touch_menu, R.drawable.er_touch_map
    };
    private final Drawable[] icons = new Drawable[ICONS.length];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RadialGradient light = new RadialGradient(0, 0, 100,
            new int[]{0xfffff7cb, 0x99ffb737, 0x00ffa526}, new float[]{0, .25f, 1}, Shader.TileMode.CLAMP);
    private final RadialGradient thumb = new RadialGradient(0, 0, 45,
            new int[]{0x88665e52, 0x88837461, 0xfffbe4b2}, new float[]{0, .92f, 1}, Shader.TileMode.CLAMP);
    private final Path arrow = new Path(), triangle = new Path();

    private final Path mote = new Path();
    private final RectF bounds = new RectF(-128, -128, 128, 128);
    private final Bitmap rim;
    private float particleTurn, rimDegrees;

    private static final long RIM_PERIOD_MS = 50_000L;

    void frame(long millis) {
        particleTurn = (millis % 9600L) / 9600f;
        rimDegrees = (millis % RIM_PERIOD_MS) * (360f / RIM_PERIOD_MS);
    }

    MobileArtwork(Context context) {
        paint.setFilterBitmap(true);
        mote.moveTo(0, -4);
        mote.lineTo(1.5f, 0);
        mote.lineTo(0, 4);
        mote.lineTo(-1.5f, 0);
        mote.close();
        rim = prepareRim(context);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.SERIF);
        for (int i = 0; i < ICONS.length; i++) {
            icons[i] = context.getDrawable(ICONS[i]).mutate();
            icons[i].setFilterBitmap(true);
        }
        arrow.moveTo(0, -86);
        arrow.lineTo(18, -49);
        arrow.lineTo(0, -60);
        arrow.lineTo(-18, -49);
        arrow.close();
    }

    // Layer the fine gold strands once so they survive downsampling on small buttons.
    private Bitmap prepareRim(Context context) {
        Bitmap source = BitmapFactory.decodeResource(context.getResources(), R.drawable.er_touch_rim);
        Bitmap rim = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(rim);
        canvas.translate(256, 256);
        canvas.scale(2, 2);
        RectF sourceBounds = new RectF(-120, -124, 122, 123);
        for (int angle : new int[]{143, 241, 0}) {
            canvas.save();
            canvas.rotate(angle);
            paint.setAlpha(angle == 0 ? 255 : angle == 143 ? 193 : 125);
            canvas.drawBitmap(source, null, sourceBounds, paint);
            canvas.drawBitmap(source, null, sourceBounds, paint);
            canvas.restore();
        }
        paint.setAlpha(255);
        rim.setHasMipMap(true);
        return rim;
    }

    private void glow(Canvas c, float x, float y, float scale, int alpha) {
        c.save();
        c.translate(x, y);
        c.scale(scale, scale);
        paint.setShader(light);
        paint.setAlpha(alpha);
        c.drawCircle(0, 0, 100, paint);
        paint.setShader(null);
        c.restore();
    }

    private void drawRim(Canvas c, float angle, int alpha, int count) {
        c.save();
        c.rotate(angle + rimDegrees);
        paint.setAlpha(alpha);
        c.drawBitmap(rim, null, bounds, paint);
        c.rotate(particleTurn * 360 - rimDegrees);
        paint.setColor(0xffffc559);
        for (int i = 0; i < count; i++) {
            float age = (particleTurn * 5 + i * .618f + Math.abs(angle) * .013f) % 1;
            float fade = 4 * age * (1 - age);
            c.save();
            c.rotate(i * 137 - age * 54);
            c.translate(99 + age * (i % 3 == 0 ? -23 : 18), 0);
            c.rotate(65 * age);
            float size = fade * (i % 2 == 0 ? 1.45f : .85f);
            c.scale(size, size);
            paint.setAlpha((int)(alpha * fade));
            c.drawPath(mote, paint);
            c.restore();
        }
        c.restore();
    }

    // All Mobile artwork uses a 100-unit radius. The caller restores the canvas.
    private void ring(Canvas c, float x, float y, float radius, int alpha, boolean held, float angle) {
        c.save();
        c.translate(x, y);
        c.scale(radius / 100, radius / 100);
        paint.setColor(held ? 0xffc08025 : 0xff100e0b);
        paint.setAlpha(held ? alpha / 2 : alpha / 4);
        c.drawCircle(0, 0, 100, paint);
        drawRim(c, angle, alpha, radius > 120 ? 12 : 5);
        if (held) glow(c, 0, 0, 1, alpha / 2);
    }
    void stick(Canvas c, float x, float y, float radius, float sx, float sy, int alpha) {
        ring(c, x, y, radius, alpha, false, 15);
        c.translate(sx * 55, -sy * 55);
        paint.setShader(thumb);
        paint.setAlpha(alpha);
        c.drawCircle(0, 0, 45, paint);
        paint.setShader(null);
        c.restore();
    }

    void dpad(Canvas c, float x, float y, float radius, int alpha, long pressed, long[] directions) {
        ring(c, x, y, radius, alpha, false, -12);
        for (int i = 0; i < 4; i++) {
            boolean held = (pressed & directions[i]) != 0;
            glow(c, 0, -65, held ? .54f : .36f, held ? alpha : alpha / 2);
            paint.setColor(held ? 0xffffffff : 0xffffe4aa);
            paint.setAlpha(alpha);
            c.drawPath(arrow, paint);
            c.rotate(90);
        }
        c.restore();
    }

    void draw(Canvas c, float x, float y, float radius, long button, String label, int alpha, boolean held) {
        int index = Long.numberOfTrailingZeros(button);
        boolean primary = ICONS[index] == R.drawable.er_touch_attack;
        boolean skill = ICONS[index] == R.drawable.er_touch_grace;
        ring(c, x, y, radius, alpha, held, index * 37);
        if (skill) glow(c, 0, 0, .85f, alpha);
        int half = primary ? 74 : skill ? 76 : ICONS[index] == R.drawable.er_touch_heavy ? 83 : 70;
        Drawable icon = icons[index];
        icon.setBounds(-half, -half, half, half);
        icon.setAlpha(alpha);
        icon.draw(c);
        c.restore();

        float badge = radius * (primary ? .18f : .33f);
        float bx = x + radius * .71f, by = y - radius * .71f;
        paint.setColor(0xffefbd65);
        paint.setAlpha(alpha);
        c.drawCircle(bx, by, badge, paint);
        paint.setColor(0xff080707);
        paint.setAlpha(alpha);
        c.drawCircle(bx, by, badge * .93f, paint);
        paint.setColor(switch (label) {
            case "×" -> 0xff73adff;
            case "○" -> 0xffff626b;
            case "△" -> 0xff54e6ae;
            case "□" -> 0xffff90cf;
            default -> 0xffffedc6;
        });
        paint.setAlpha(alpha);
        if (label.length() == 1 && "×○△□".contains(label)) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(badge * .14f);
            float r = badge * .53f;
            if ("○".equals(label)) c.drawCircle(bx, by, r, paint);
            else if ("□".equals(label)) c.drawRect(bx-r, by-r, bx+r, by+r, paint);
            else if ("×".equals(label)) {
                c.drawLine(bx-r, by-r, bx+r, by+r, paint);
                c.drawLine(bx-r, by+r, bx+r, by-r, paint);
            } else {
                triangle.reset();
                triangle.moveTo(bx, by - r * 1.2f);
                triangle.lineTo(bx - r, by + r * .85f);
                triangle.lineTo(bx + r, by + r * .85f);
                triangle.close();
                c.drawPath(triangle, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            return;
        }
        paint.setTextSize(badge * (label.length() == 1 ? 1.23f : label.length() == 2 ? .97f : .69f));
        c.drawText(label, bx, by - (paint.ascent() + paint.descent()) * .5f, paint);
    }
}
