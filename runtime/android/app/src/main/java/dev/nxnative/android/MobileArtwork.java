package dev.nxnative.android;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/** Mobile actions, indexed by the Switch button bit. Draw the prompt badge last. */
final class MobileArtwork {
    private static final int[] ICONS = {
        R.drawable.er_touch_dodge, R.drawable.er_touch_jump, R.drawable.er_touch_hand, R.drawable.er_touch_potion,
        R.drawable.er_touch_crouch, R.drawable.er_touch_target, R.drawable.er_touch_shield, R.drawable.er_touch_attack,
        R.drawable.er_touch_flame, R.drawable.er_touch_heavy, R.drawable.er_touch_menu, R.drawable.er_touch_map
    };
    private final Drawable[] icons = new Drawable[ICONS.length];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RadialGradient glow = new RadialGradient(0, 0, 1.18f,
            new int[]{0x00ffbe44, 0x99ffbe44, 0x00ffbe44}, new float[]{.67f,.84f,1}, Shader.TileMode.CLAMP);

    MobileArtwork(Context context) {
        for (int i = 0; i < ICONS.length; i++) icons[i] = context.getDrawable(ICONS[i]).mutate();
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setFakeBoldText(true);
    }

    void draw(Canvas c, float x, float y, float radius, long button, String label, int alpha, boolean held) {
        int index = Long.numberOfTrailingZeros(button);
        boolean primary = label.equals("R");
        if (primary || held) {
            c.save();
            c.translate(x, y);
            c.scale(radius, radius);
            paint.setShader(glow);
            paint.setAlpha(alpha);
            c.drawCircle(0, 0, 1.18f, paint);
            paint.setShader(null);
            c.restore();
        }
        paint.setColor(held ? 0xff93601d : 0xff100f0c);
        paint.setAlpha(alpha * (held ? 9 : 7) / 10);
        c.drawCircle(x, y, radius, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(radius * (primary ? .021f : .035f));
        paint.setColor(primary || held ? 0xffffdf85 : 0xffd8bb84);
        paint.setAlpha(alpha);
        c.drawCircle(x, y, radius, paint);
        if (primary) c.drawCircle(x, y, radius * .94f, paint);
        paint.setStyle(Paint.Style.FILL);
        float half = radius * .54f;
        Drawable icon = icons[index];
        icon.setBounds(Math.round(x-half), Math.round(y-half), Math.round(x+half), Math.round(y+half));
        icon.setAlpha(alpha);
        icon.draw(c);
        float badge = radius * (primary ? .25f : .4f);
        float bx = x + radius * .71f, by = y - radius * .71f;
        paint.setColor(0xff1b1409);
        paint.setAlpha(alpha);
        c.drawCircle(bx, by, badge * 1.07f, paint);
        paint.setColor(0xffffdb85);
        paint.setAlpha(alpha);
        c.drawCircle(bx, by, badge, paint);
        paint.setColor(Color.BLACK);
        paint.setAlpha(alpha);
        paint.setTextSize(badge * (label.length() == 1 ? 1.24f : 1f));
        c.drawText(label, bx, by - (paint.ascent() + paint.descent()) * .5f, paint);
    }
}
