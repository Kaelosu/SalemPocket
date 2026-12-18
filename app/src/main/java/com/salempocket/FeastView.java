package com.salempocket;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

import salempocket.core.Client;
import salempocket.core.Res;

/**
 * Feasting, as the desktop's gluttony window shows it: gobble points, a bar per humour for how far its gluttony has
 * gone (out of the highest humour's most), flashing when one goes up a level, and the food groups eaten with each
 * one's number, as the game sends it.
 */
final class FeastView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), t = new Paint(Paint.ANTI_ALIAS_FLAG), pic = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF r = new RectF();
    private final float dp;
    private Client.Feast feast;
    private float[] max = new float[4];
    private final List<Bitmap> icons = new ArrayList<Bitmap>();
    private final List<String> names = new ArrayList<String>();

    FeastView(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        t.setTypeface(Typeface.DEFAULT_BOLD);
    }

    void set(Client c, Client.Feast f) {
        feast = f;
        for (int i = 0; i < 4; i++) {
            int[] a = c.world.attr(new String[] {"blood", "phlegm", "ybile", "bbile"}[i]);
            max[i] = a == null ? 0 : a[0] / 1000f;
        }
        icons.clear();
        names.clear();
        for (int[] tid : f.typeIds) {
            Res res = Icons.res(c, tid[0]);
            icons.add(Icons.of(c, tid[0]));
            names.add(res != null && res.tooltip != null ? res.tooltip : Icons.pretty(c.world.resName(tid[0])));
        }
        requestLayout();
        invalidate();
    }

    @Override
    protected void onMeasure(int ws, int hs) {
        int n = feast == null ? 0 : feast.typeIds.size();
        setMeasuredDimension(MeasureSpec.getSize(ws), (int) ((30 + 4 * 20 + (n > 0 ? 8 + n * 24 : 0) + 8) * dp));
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), pad = 8 * dp;
        p.setColor(Ui.alpha(Ui.PANEL, 238));
        r.set(0, 0, w, getHeight());
        c.drawRoundRect(r, 10 * dp, 10 * dp, p);
        if (feast == null)
            return;
        t.setTextSize(13 * dp);
        t.setColor(0xffe6c229);
        c.drawText("Feasting" + (feast.points >= 0 ? "  \u00b7  " + feast.points + " gobble points" : ""), pad, pad + 13 * dp, t);
        float top = pad + 22 * dp, mx = 0.001f;
        for (float m : max)
            mx = Math.max(mx, m);
        for (int i = 0; i < 4; i++)
            if (feast.levels != null)
                mx = Math.max(mx, feast.levels[i] / 1000f);
        boolean flash = feast.levelUp >= 0 && System.currentTimeMillis() - feast.levelUpAt < 3000;
        for (int i = 0; i < 4; i++) {
            float y = top + i * 20 * dp, x0 = pad + 14 * dp, x1 = w - pad;
            float v = feast.levels == null ? 0 : feast.levels[i] / 1000f;
            t.setTextSize(11 * dp);
            t.setColor(HumoursView.COLOURS[i] == 0xff5b4b8a ? 0xffa797d8 : HumoursView.COLOURS[i]);
            c.drawText(HumoursView.SHORT[i], pad, y + 12 * dp, t);
            p.setColor(0xff0f151c);
            r.set(x0, y + 2 * dp, x1, y + 16 * dp);
            c.drawRoundRect(r, 3 * dp, 3 * dp, p);
            /* its most, faint; how far gluttony has gone, solid */
            p.setColor(Ui.alpha(HumoursView.COLOURS[i], 60));
            r.set(x0, y + 2 * dp, x0 + (x1 - x0) * Math.min(1, max[i] / mx), y + 16 * dp);
            c.drawRoundRect(r, 3 * dp, 3 * dp, p);
            p.setColor(flash && feast.levelUp == i ? 0xffffffff : Ui.alpha(HumoursView.COLOURS[i], 230));
            r.set(x0, y + 2 * dp, x0 + (x1 - x0) * Math.min(1, v / mx), y + 16 * dp);
            c.drawRoundRect(r, 3 * dp, 3 * dp, p);
            String n = HumoursView.num(v) + " / " + HumoursView.num(max[i]) + (flash && feast.levelUp == i ? "  level up!" : "");
            t.setColor(0xd0000000);
            c.drawText(n, x0 + 5 * dp, y + 13 * dp, t);
            t.setColor(0xffffffff);
            c.drawText(n, x0 + 4 * dp, y + 12 * dp, t);
        }
        /* the food groups eaten, and what each is worth now */
        float y = top + 4 * 20 * dp + 8 * dp;
        for (int i = 0; i < feast.typeIds.size(); i++, y += 24 * dp) {
            Bitmap b = i < icons.size() ? icons.get(i) : null;
            if (b != null) {
                r.set(pad, y, pad + 20 * dp, y + 20 * dp);
                c.drawBitmap(b, null, r, pic);
            }
            t.setTextSize(12 * dp);
            t.setColor(Ui.TEXT);
            c.drawText(i < names.size() ? names.get(i) : "", pad + 26 * dp, y + 14 * dp, t);
            int pct = (int) Math.round(feast.typeMods.get(i) * 100);
            t.setColor(0xffe6c229);
            String ps = pct + "%";
            c.drawText(ps, w - pad - t.measureText(ps), y + 14 * dp, t);
        }
    }
}
