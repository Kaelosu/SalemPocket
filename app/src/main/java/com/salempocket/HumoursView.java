package com.salempocket;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/**
 * The four humours at a glance, made for a phone: four short bars side by side, each a humour's colour, the solid
 * part its hard value and the lighter part above it the soft value, out of its most. Tap for the numbers.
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
        t.setTextSize(9 * dp);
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
        float pad = 5 * dp, bw = (w - pad * 5) / 4, top = pad, bottom = h - 13 * dp;
        for (int i = 0; i < 4; i++) {
            float x = pad + i * (bw + pad);
            float max = Math.max(0.001f, values[i][2]);
            float hard = Math.min(1, values[i][0] / max), soft = Math.min(1, Math.max(values[i][0], values[i][1]) / max);
            p.setColor(0xff0f151c);
            r.set(x, top, x + bw, bottom);
            c.drawRoundRect(r, 3 * dp, 3 * dp, p);
            p.setColor(Ui.alpha(COLOURS[i], 110));
            r.set(x, bottom - (bottom - top) * soft, x + bw, bottom);
            c.drawRoundRect(r, 3 * dp, 3 * dp, p);
            p.setColor(COLOURS[i]);
            r.set(x, bottom - (bottom - top) * hard, x + bw, bottom);
            c.drawRoundRect(r, 3 * dp, 3 * dp, p);
            t.setColor(Ui.TEXT2);
            c.drawText(SHORT[i], x + bw / 2, h - 3 * dp, t);
        }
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
