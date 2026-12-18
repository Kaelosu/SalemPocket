package com.salempocket;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import salempocket.core.MapPainter;
import salempocket.core.Res;

/**
 * The map painter's drawing calls, on an Android Canvas (the painter passes sizes in pixels). Keeps the game's
 * pictures decoded, and the painter's kept map pictures (25 x 25 tiles each), within memory limits.
 */
final class CanvasGfx implements MapPainter.Gfx {
    Canvas c;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tiles = new Paint(), pics = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF dst = new RectF();
    /** Kept map pictures, shared by this painter and the ones it records with. */
    private final Kept kept;

    /** Bitmaps by key, least recently used dropped first once over a size in bytes. */
    static final class Kept {
        final LinkedHashMap<Object, Bitmap> map = new LinkedHashMap<Object, Bitmap>(64, 0.75f, true);
        final long limit;
        long bytes;

        Kept(long limit) {
            this.limit = limit;
        }

        Bitmap get(Object k) {
            return map.get(k);
        }

        void put(Object k, Bitmap b) {
            Bitmap old = map.put(k, b);
            if (old != null && old != b)
                bytes -= old.getByteCount();
            if (old != b)
                bytes += b.getByteCount();
            for (Iterator<Map.Entry<Object, Bitmap>> i = map.entrySet().iterator(); bytes > limit && i.hasNext();) {
                Map.Entry<Object, Bitmap> e = i.next();
                if (e.getKey() == k)
                    continue;
                bytes -= e.getValue().getByteCount();
                i.remove();
            }
        }

        void clear() {
            map.clear();
            bytes = 0;
        }
    }

    /** Decoded game pictures, for every painter (the map's and the item panels'). */
    static final Kept decoded = new Kept(32L << 20);

    CanvasGfx() {
        this(new Kept(64L << 20));
    }

    private CanvasGfx(Kept kept) {
        this.kept = kept;
        fill.setStyle(Paint.Style.FILL);
        tiles.setStyle(Paint.Style.FILL);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
    }

    /** A game picture as a bitmap (decoded once), or null if it isn't a picture Android can read. */
    static Bitmap bitmap(Res.Pic p) {
        if (p == null)
            return null;
        synchronized (decoded) {
            Bitmap b = decoded.get(p);
            if (b == null) {
                b = android.graphics.BitmapFactory.decodeByteArray(p.png, 0, p.png.length);
                if (b == null)
                    return null;
                decoded.put(p, b);
            }
            return b;
        }
    }

    @Override
    public void rect(float x, float y, float w, float h, int color) {
        /* tiles are drawn without smoothing, so neighbours meet without seams */
        Paint p = (w > 2 && h > 2 && (color >>> 24) == 0xff) ? tiles : fill;
        p.setColor(color);
        c.drawRect(x, y, x + w, y + h, p);
    }

    @Override
    public void circle(float cx, float cy, float r, int color) {
        fill.setColor(color);
        c.drawCircle(cx, cy, r, fill);
    }

    @Override
    public void ring(float cx, float cy, float r, float width, int color) {
        stroke.setColor(color);
        stroke.setStrokeWidth(width);
        c.drawCircle(cx, cy, r, stroke);
    }

    @Override
    public void line(float x1, float y1, float x2, float y2, float width, int color) {
        stroke.setColor(color);
        stroke.setStrokeWidth(width);
        c.drawLine(x1, y1, x2, y2, stroke);
    }

    @Override
    public void text(String s, float x, float y, float size, int color, boolean bold) {
        text.setTextSize(size);
        text.setColor(color);
        text.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        c.drawText(s, x, y, text);
    }

    @Override
    public float textWidth(String s, float size) {
        text.setTextSize(size);
        return text.measureText(s);
    }

    @Override
    public boolean image(Res.Pic pic, float x, float y, float w, float h) {
        Bitmap b = bitmap(pic);
        if (b == null)
            return false;
        dst.set(x, y, x + w, y + h);
        c.drawBitmap(b, null, dst, pics);
        return true;
    }

    @Override
    public boolean picture(Object key, float x, float y, float w, float h) {
        Bitmap b = kept.get(key);
        if (b == null)
            return false;
        dst.set(x, y, x + w, y + h);
        c.drawBitmap(b, null, dst, pics);
        return true;
    }

    @Override
    public MapPainter.Gfx record(Object key, int w, int h) {
        Bitmap b = kept.get(key);
        if (b == null || b.getWidth() != w || b.getHeight() != h)
            b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        else
            b.eraseColor(Color.TRANSPARENT);
        CanvasGfx r = new CanvasGfx(kept);
        r.c = new Canvas(b);
        kept.put(key, b);
        return r;
    }

    @Override
    public void done(MapPainter.Gfx rec) {
        ((CanvasGfx) rec).c = null;
    }

    /** Forgets the kept map pictures (the screen is going away). */
    void forget() {
        kept.clear();
    }
}
