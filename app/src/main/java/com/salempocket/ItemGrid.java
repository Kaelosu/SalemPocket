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
    /** How the items are laid out on the screen: 0 where they are in the game, else sorted ({@link #SORTS}). */
    static int sort;
    static final String[] SORTS = {"As in game", "By name", "By purity", "By count"};
    /** Where each item is drawn (its own square, or its place in the sorted order). */
    private final java.util.Map<Integer, Coord> shown = new java.util.HashMap<Integer, Coord>();
    private final Paint pur = new Paint(Paint.ANTI_ALIAS_FLAG);

    ItemGrid(Context ctx, Listener l) {
        super(ctx);
        listener = l;
        dp = ctx.getResources().getDisplayMetrics().density;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(dp);
        num.setTypeface(Typeface.DEFAULT_BOLD);
        num.setTextSize(11 * dp);
        num.setTextAlign(Paint.Align.RIGHT);
        pur.setTypeface(Typeface.DEFAULT_BOLD);
        pur.setTextSize(9.5f * dp);
        pur.setTextAlign(Paint.Align.LEFT);
        gestures = new GestureDetector(ctx, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                Coord sq = square(e.getX(), e.getY());
                if (sq != null && listener != null)
                    listener.tapped(inv, sq, at(sq));
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                Coord sq = square(e.getX(), e.getY());
                Panels.Item it = sq == null ? null : at(sq);
                if (it != null && listener != null)
                    listener.doubled(inv, it);
                else if (sq != null && listener != null)
                    listener.tapped(inv, sq, null);
                return true;
            }

            @Override
            public void onLongPress(MotionEvent e) {
                Coord sq = square(e.getX(), e.getY());
                Panels.Item it = sq == null ? null : at(sq);
                if (it != null && listener != null)
                    listener.held(inv, it);
            }
        });
    }

    void set(Client c, Panels.Inv v, boolean holding) {
        this.client = c;
        this.inv = v;
        this.holding = holding;
        layout();
        requestLayout();
        invalidate();
    }

    /** The item drawn at a square. */
    Panels.Item at(Coord sq) {
        if (inv == null)
            return null;
        for (Panels.Item i : inv.items)
            if (sq.equals(shown.get(i.id)))
                return i;
        return null;
    }

    /** Places the items: where they are, or one after another in the chosen order (on this screen only, as
     * Taipion's client sorts; the game's squares don't change). */
    private void layout() {
        shown.clear();
        if (inv == null)
            return;
        if (sort == 0) {
            for (Panels.Item i : inv.items)
                if (i.slot != null)
                    shown.put(i.id, i.slot);
            return;
        }
        java.util.List<Panels.Item> l = new java.util.ArrayList<Panels.Item>();
        for (Panels.Item i : inv.items)
            if (i.slot != null)
                l.add(i);
        final Client c = client;
        java.util.Collections.sort(l, (a, b) -> {
            int r;
            if (sort == 2) {
                r = Double.compare(b.purity, a.purity);
                if (r != 0)
                    return r;
            } else if (sort == 3) {
                r = Integer.compare(b.num, a.num);
                if (r != 0)
                    return r;
            }
            r = Icons.name(c, a).compareToIgnoreCase(Icons.name(c, b));
            if (r != 0)
                return r;
            r = Double.compare(b.purity, a.purity);
            if (r != 0)
                return r;
            r = Integer.compare(b.num, a.num);
            if (r != 0)
                return r;
            return a.slot.y != b.slot.y ? Integer.compare(a.slot.y, b.slot.y) : Integer.compare(a.slot.x, b.slot.x);
        });
        int w = Math.max(1, inv.size.x);
        for (int k = 0; k < l.size(); k++)
            shown.put(l.get(k).id, new Coord(k % w, k / w));
    }

    private static final java.util.regex.Pattern LITRES = java.util.regex.Pattern.compile("([0-9]+(?:[.,][0-9]+)?)\\s*(l|L|liters?|litres?)\\b");

    /** How much an item holds, short ("3.5l"), from what it holds; or its amount; or null. */
    static String litres(Panels.Item it) {
        if (it.contents != null) {
            java.util.regex.Matcher m = LITRES.matcher(it.contents);
            if (m.find())
                return m.group(1) + "l";
        }
        return it.amount >= 0 ? String.valueOf(it.amount) : null;
    }

    /** A purity as the desktop shows it: "75.25%". */
    static String purity(double p) {
        return String.format(java.util.Locale.ROOT, p >= 0.9995 ? "%.0f%%" : "%.2f%%", 100 * p);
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
            Coord at = shown.get(it.id);
            if (at == null)
                continue;
            float x = at.x * s, y = at.y * s;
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
            /* its purity, top left, when the square is big enough to read it (else it shows when it's selected) */
            if (it.purity >= 0 && s >= 44 * dp) {
                String t = purity(it.purity);
                float tx = x + pad * 2, ty = y + pad * 2 + 9 * dp;
                fill.setColor(0xb0000000);
                r.set(tx - dp, ty - 9 * dp, tx + pur.measureText(t) + dp, ty + 2 * dp);
                c.drawRoundRect(r, 2 * dp, 2 * dp, fill);
                pur.setColor(0xffc0c0ff); /* aether's colour */
                c.drawText(t, tx, ty, pur);
            }
            /* uses left (a tool, a flask), or how much it holds (a bucket's litres): bottom left */
            String ul = it.uses >= 0 ? String.valueOf(it.uses) : litres(it);
            if (ul != null) {
                pur.setColor(0xee000000);
                c.drawText(ul, x + pad * 2 + dp, y + s - pad * 2 - dp, pur);
                pur.setColor(it.uses >= 0 ? 0xffffd27a : 0xff9ad7ff);
                c.drawText(ul, x + pad * 2, y + s - pad * 2 - 2 * dp, pur);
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
