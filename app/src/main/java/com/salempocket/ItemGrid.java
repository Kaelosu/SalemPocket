package com.salempocket;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;

import salempocket.core.Client;
import salempocket.core.Coord;
import salempocket.core.Panels;

/**
 * An inventory's squares with the items in them, drawn like the desktop client's but in the app's colours: the
 * item's picture, the stack count, a progress bar. Tap a square, or long-press an item, and the listener is told.
 */
final class ItemGrid extends View {
    interface Listener {
        /** A tap on a square (`item` is what's there, or null). */
        void tapped(Panels.Inv inv, Coord square, Panels.Item item);

        /** A long press on an item. */
        void held(Panels.Inv inv, Panels.Item item);

        /** A double tap on an item. */
        void doubled(Panels.Inv inv, Panels.Item item);
    }

    private final Listener listener;
    private final GestureDetector gestures;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG), num = new Paint(Paint.ANTI_ALIAS_FLAG),
        pic = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF r = new RectF();
    private final float dp;
    Client client;
    Panels.Inv inv;
    boolean holding;
    /** The selected item's id (outlined), or -1. */
    int selected = -1;

    ItemGrid(Context ctx, Listener l) {
        super(ctx);
        listener = l;
        dp = ctx.getResources().getDisplayMetrics().density;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(dp);
        num.setTypeface(Typeface.DEFAULT_BOLD);
        num.setTextSize(11 * dp);
        num.setTextAlign(Paint.Align.RIGHT);
        gestures = new GestureDetector(ctx, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                Coord sq = square(e.getX(), e.getY());
                if (sq != null && listener != null)
                    listener.tapped(inv, sq, inv.at(sq));
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                Coord sq = square(e.getX(), e.getY());
                Panels.Item it = sq == null ? null : inv.at(sq);
                if (it != null && listener != null)
                    listener.doubled(inv, it);
                else if (sq != null && listener != null)
                    listener.tapped(inv, sq, null);
                return true;
            }

            @Override
            public void onLongPress(MotionEvent e) {
                Coord sq = square(e.getX(), e.getY());
                Panels.Item it = sq == null ? null : inv.at(sq);
                if (it != null && listener != null)
                    listener.held(inv, it);
            }
        });
    }

    void set(Client c, Panels.Inv v, boolean holding) {
        this.client = c;
        this.inv = v;
        this.holding = holding;
        requestLayout();
        invalidate();
    }

    /** A square's side in pixels: up to 52dp, smaller if the inventory is wide. */
    float cell(int width) {
        int cols = Math.max(1, inv == null ? 1 : inv.size.x);
        return Math.min(60 * dp, (width - 2 * dp) / cols);
    }

    private Coord square(float x, float y) {
        if (inv == null)
            return null;
        float s = cell(getWidth());
        int cx = (int) (x / s), cy = (int) (y / s);
        if (x < 0 || y < 0 || cx >= inv.size.x || cy >= inv.size.y)
            return null;
        return new Coord(cx, cy);
    }

    @Override
    protected void onMeasure(int ws, int hs) {
        int w = MeasureSpec.getSize(ws);
        int rows = inv == null ? 0 : inv.size.y;
        setMeasuredDimension(w, (int) Math.ceil(cell(w) * rows + 2 * dp));
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        return gestures.onTouchEvent(e) || super.onTouchEvent(e);
    }

    @Override
    protected void onDraw(Canvas c) {
        if (inv == null)
            return;
        float s = cell(getWidth()), pad = 2 * dp;
        for (int y = 0; y < inv.size.y; y++) {
            for (int x = 0; x < inv.size.x; x++) {
                r.set(x * s + pad / 2, y * s + pad / 2, (x + 1) * s - pad / 2, (y + 1) * s - pad / 2);
                fill.setColor(Ui.FIELD);
                c.drawRoundRect(r, 5 * dp, 5 * dp, fill);
                line.setColor(holding ? Ui.alpha(Ui.ACCENT, 90) : Ui.LINE);
                c.drawRoundRect(r, 5 * dp, 5 * dp, line);
            }
        }
        for (Panels.Item it : inv.items) {
            if (it.slot == null)
                continue;
            float x = it.slot.x * s, y = it.slot.y * s;
            if (it.id == selected) {
                r.set(x + pad / 2, y + pad / 2, x + s - pad / 2, y + s - pad / 2);
                fill.setColor(Ui.alpha(Ui.ACCENT, 70));
                c.drawRoundRect(r, 5 * dp, 5 * dp, fill);
                line.setColor(Ui.ACCENT);
                line.setStrokeWidth(2.5f * dp);
                c.drawRoundRect(r, 5 * dp, 5 * dp, line);
                line.setStrokeWidth(dp);
            }
            r.set(x + pad * 2, y + pad * 2, x + s - pad * 2, y + s - pad * 2);
            Bitmap b = Icons.of(client, it.resId);
            if (b != null) {
                c.drawBitmap(b, null, r, pic);
            } else {
                fill.setColor(0xff2a3542);
                c.drawRoundRect(r, 4 * dp, 4 * dp, fill);
                num.setTextAlign(Paint.Align.CENTER);
                num.setColor(Ui.TEXT2);
                String n = Icons.name(client, it);
                c.drawText(n.length() > 4 ? n.substring(0, 4) : n, x + s / 2, y + s / 2 + 4 * dp, num);
                num.setTextAlign(Paint.Align.RIGHT);
            }
            if (it.meter >= 0) {
                fill.setColor(0xaa000000);
                c.drawRect(x + pad * 2, y + s - pad * 2 - 4 * dp, x + s - pad * 2, y + s - pad * 2, fill);
                fill.setColor(Ui.ACCENT);
                c.drawRect(x + pad * 2, y + s - pad * 2 - 4 * dp, x + pad * 2 + (s - pad * 4) * Math.min(100, it.meter) / 100f, y + s - pad * 2, fill);
            }
            if (it.num >= 0) {
                String t = String.valueOf(it.num);
                num.setColor(0xee000000);
                c.drawText(t, x + s - pad * 2 + dp, y + s - pad * 2 - 2 * dp + dp, num);
                num.setColor(0xffffffff);
                c.drawText(t, x + s - pad * 2, y + s - pad * 2 - 2 * dp, num);
            }
        }
    }
}
