package com.salempocket;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

import salempocket.core.Client;
import salempocket.core.Res;
import salempocket.core.World;

/**
 * Small icons beside the humours: the feasting fork (when the game offers it), what you crave, and your buffs with
 * their numbers, meters and countdowns. Tap the fork to start feasting; tap anything else for its name.
 */
final class StatusIcons extends View {
    interface Listener {
        void fork();

        void say(String s);
    }

    /** One icon: a picture (or a symbol), and what tapping says. */
    private static final class Chip {
        Bitmap pic;
        String symbol, tip;
        int number = -1, meter = -1;
        /** Countdown left (0-1), or -1. */
        float left = -1;
        boolean fork, craving, dim;
    }

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), t = new Paint(Paint.ANTI_ALIAS_FLAG), pic = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF r = new RectF();
    private final float dp;
    private final List<Chip> chips = new ArrayList<Chip>();
    Listener listener;

    StatusIcons(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextAlign(Paint.Align.RIGHT);
    }

    /** What to show now. */
    void set(Client c, Client.Feast feast, List<World.Buff> buffs) {
        chips.clear();
        if (feast != null && !feast.feasting) {
            /* the fork: always here (bright when the game offers a feast), as the way into gluttony */
            Chip k = new Chip();
            k.fork = true;
            k.dim = !feast.available;
            k.symbol = "\uD83C\uDF74";
            k.tip = "Gluttony: tap the fork, then tap food (in your bag) to feast on it";
            chips.add(k);
        }
        if (feast != null && feast.craving >= 0) {
            Chip k = new Chip();
            k.craving = true;
            k.pic = Icons.of(c, feast.craving);
            Res res = Icons.res(c, feast.craving);
            k.tip = "Craving: " + (res != null && res.tooltip != null ? res.tooltip : Icons.pretty(c.world.resName(feast.craving)));
            k.symbol = "?";
            chips.add(k);
        }
        long now = System.currentTimeMillis();
        for (World.Buff b : buffs) {
            Chip k = new Chip();
            k.pic = Icons.of(c, b.resId);
            Res res = Icons.res(c, b.resId);
            String name = b.tt != null ? b.tt : res != null && res.tooltip != null ? res.tooltip : Icons.pretty(c.world.resName(b.resId));
            k.tip = name + (b.nmeter >= 0 ? " (" + b.nmeter + ")" : "") + (b.ameter >= 0 ? ", " + b.ameter + "%" : "");
            k.symbol = name.isEmpty() ? "?" : name.substring(0, 1);
            k.number = b.nmeter;
            k.meter = b.ameter;
            if (b.cmeter >= 0) {
                /* cmeter percent left when it came, counting down over cticks (game ticks of 60 ms), as the desktop draws it */
                double m = b.cmeter / 100.0;
                if (b.cticks > 0)
                    m *= 1 - (now - b.gettime) / (b.cticks * 60.0);
                k.left = (float) Math.max(0, Math.min(1, m));
            }
            chips.add(k);
        }
        setVisibility(chips.isEmpty() ? GONE : VISIBLE);
        requestLayout();
        invalidate();
    }

    private float size() {
        return 30 * dp;
    }

    @Override
    protected void onMeasure(int ws, int hs) {
        float s = size(), gap = 4 * dp;
        int avail = MeasureSpec.getSize(ws);
        int per = Math.max(1, (int) ((avail + gap) / (s + gap)));
        int n = chips.size(), rows = Math.max(1, (n + per - 1) / per);
        int w = (int) Math.min(avail, n * (s + gap));
        setMeasuredDimension(Math.max(w, 1), (int) (rows * (s + gap)));
    }

    private int perRow() {
        float s = size(), gap = 4 * dp;
        return Math.max(1, (int) ((getWidth() + gap) / (s + gap)));
    }

    @Override
    protected void onDraw(Canvas c) {
        float s = size(), gap = 4 * dp;
        int per = perRow();
        for (int i = 0; i < chips.size(); i++) {
            Chip k = chips.get(i);
            float x = (i % per) * (s + gap), y = (i / per) * (s + gap);
            r.set(x, y, x + s, y + s);
            p.setColor(k.fork && !k.dim ? Ui.ACCENT : Ui.alpha(Ui.PANEL, 225));
            c.drawRoundRect(r, 6 * dp, 6 * dp, p);
            if (k.craving) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2 * dp);
                p.setColor(0xffe6c229);
                c.drawRoundRect(r, 6 * dp, 6 * dp, p);
                p.setStyle(Paint.Style.FILL);
            }
            if (k.pic != null) {
                r.set(x + 3 * dp, y + 3 * dp, x + s - 3 * dp, y + s - 3 * dp);
                c.drawBitmap(k.pic, null, r, pic);
            } else if (k.symbol != null) {
                t.setTextAlign(Paint.Align.CENTER);
                t.setTextSize(15 * dp);
                t.setColor(k.fork && !k.dim ? Ui.ON_ACCENT : Ui.TEXT);
                c.drawText(k.symbol, x + s / 2, y + s / 2 + 5.5f * dp, t);
            }
            if (k.meter >= 0) {
                p.setColor(0xaa000000);
                c.drawRect(x + 2 * dp, y + s - 5 * dp, x + s - 2 * dp, y + s - 2 * dp, p);
                p.setColor(Ui.ACCENT);
                c.drawRect(x + 2 * dp, y + s - 5 * dp, x + 2 * dp + (s - 4 * dp) * Math.min(100, k.meter) / 100f, y + s - 2 * dp, p);
            }
            if (k.left >= 0) {
                /* the time left, darkening the icon from the top as it runs out */
                p.setColor(0x88000000);
                c.drawRect(x, y, x + s, y + s * (1 - k.left), p);
            }
            if (k.number >= 0) {
                t.setTextAlign(Paint.Align.RIGHT);
                t.setTextSize(10 * dp);
                String n = String.valueOf(k.number);
                t.setColor(0xee000000);
                c.drawText(n, x + s - dp, y + s - 2 * dp, t);
                t.setColor(0xffffffff);
                c.drawText(n, x + s - 2 * dp, y + s - 3 * dp, t);
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() != MotionEvent.ACTION_UP)
            return true;
        float s = size(), gap = 4 * dp;
        int per = perRow();
        int col = (int) (e.getX() / (s + gap)), row = (int) (e.getY() / (s + gap));
        int i = row * per + col;
        if (col < per && i >= 0 && i < chips.size() && listener != null) {
            Chip k = chips.get(i);
            if (k.fork)
                listener.fork();
            else
                listener.say(k.tip);
        }
        return true;
    }
}
