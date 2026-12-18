package com.salempocket;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/**
 * The four humours at a glance, made for a phone: a row each, a bar in the humour's colour (the solid part its hard
 * value, the lighter part its soft value, out of its most) with the numbers on it: hard (soft) / most. Tap for more.
 */
final class HumoursView extends View {
    static final String[] NAMES = {"Blood", "Phlegm", "Yellow Bile", "Black Bile"};
    static final String[] SHORT = {"B", "P", "Y", "K"};
    static final int[] COLOURS = {0xffd7263d, 0xffe8eef2, 0xffe6c229, 0xff5b4b8a};

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), t = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final float dp;
    /** Per humour: hard, soft, most. Null until the game says. */
    float[][] values;

    HumoursView(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        t.setTextSize(10 * dp);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextAlign(Paint.Align.CENTER);
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        p.setColor(Ui.alpha(Ui.PANEL, 215));
        r.set(0, 0, w, h);
        c.drawRoundRect(r, 8 * dp, 8 * dp, p);
        if (values == null)
            return;
        /* a row each: its letter, then a bar (solid hard, lighter soft) with the numbers on it */
        float pad = 4 * dp, lw = 11 * dp, rh = (h - pad * 2) / 4, gap = 2 * dp;
        for (int i = 0; i < 4; i++) {
            float y = pad + i * rh, x0 = pad + lw, x1 = w - pad;
            float max = Math.max(0.001f, values[i][2]);
            float hard = Math.min(1, values[i][0] / max), soft = Math.min(1, Math.max(values[i][0], values[i][1]) / max);
            t.setTextAlign(Paint.Align.CENTER);
            t.setColor(COLOURS[i] == 0xff5b4b8a ? 0xffa797d8 : COLOURS[i]);
            c.drawText(SHORT[i], pad + lw / 2, y + rh / 2 + 3.5f * dp, t);
            p.setColor(0xff0f151c);
            r.set(x0, y + gap / 2, x1, y + rh - gap / 2);
            c.drawRoundRect(r, 3 * dp, 3 * dp, p);
            p.setColor(Ui.alpha(COLOURS[i], 100));
            r.set(x0, y + gap / 2, x0 + (x1 - x0) * soft, y + rh - gap / 2);
            c.drawRoundRect(r, 3 * dp, 3 * dp, p);
            p.setColor(Ui.alpha(COLOURS[i], 230));
            r.set(x0, y + gap / 2, x0 + (x1 - x0) * hard, y + rh - gap / 2);
            c.drawRoundRect(r, 3 * dp, 3 * dp, p);
            String n = num(values[i][0]) + (values[i][1] > values[i][0] + 0.05f ? " (" + num(values[i][1]) + ")" : "") + " / " + num(values[i][2]);
            t.setTextAlign(Paint.Align.LEFT);
            float tx = x0 + 4 * dp, ty = y + rh / 2 + 3.5f * dp;
            t.setColor(0xd0000000);
            c.drawText(n, tx + dp, ty + dp, t);
            t.setColor(0xffffffff);
            c.drawText(n, tx, ty, t);
        }
    }

    /** A humour's number, short: one decimal under 100. */
    static String num(float v) {
        return Math.abs(v) < 100 ? String.format(java.util.Locale.ROOT, "%.1f", v) : String.valueOf(Math.round(v));
    }

    /** The numbers, for the details. */
    String details(int insanity) {
        if (values == null)
            return "The game hasn't sent your humours yet.";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 4; i++)
            b.append(NAMES[i]).append(": hard ").append(fmt(values[i][0])).append(", soft ").append(fmt(values[i][1])).append(" of ")
             .append(fmt(values[i][2])).append(values[i][2] > 0 ? String.format(java.util.Locale.ROOT, " (%.0f%%)", 100 * values[i][0] / values[i][2]) : "")
             .append('\n');
        b.append("\nThe solid bar is hard, the lighter part soft (eating fills soft, which slowly becomes hard).");
        if (insanity > 0)
            b.append("\nMadness level: ").append(insanity);
        return b.toString();
    }

    static String fmt(float v) {
        return String.format(java.util.Locale.ROOT, "%.1f", v);
    }
}
