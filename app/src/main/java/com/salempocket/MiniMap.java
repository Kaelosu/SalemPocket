package com.salempocket;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import salempocket.core.Client;
import salempocket.core.Coord;
import salempocket.core.MapPainter;
import salempocket.core.World;

/**
 * The minimap, top right like the desktop's: the ground around you (north up), you in the middle, your party in their
 * colours, and an arrow at the edge toward your homestead with how far it is. Tap it to make it bigger or smaller.
 */
final class MiniMap extends View {
    private final MapPainter painter = new MapPainter();
    private final CanvasGfx gfx = new CanvasGfx();
    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    Client client;
    /** Big (true) or small. */
    boolean big;
    Runnable onResize;

    MiniMap(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        painter.looks = App.get().looks;
        painter.chunkBudget = 1;
        painter.dp = density * 0.6f;
        painter.labels = false;
        painter.scale = 0.22 * density;
        setOnClickListener(v -> {
            big = !big;
            painter.scale = (big ? 0.3 : 0.22) * density;
            if (onResize != null)
                onResize.run();
        });
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Client c = client;
        int w = getWidth(), h = getHeight();
        float r = 12 * density;
        clip.reset();
        clip.addRoundRect(new RectF(0, 0, w, h), r, r, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clip);
        canvas.drawColor(0xff1b1f24);
        long now = System.currentTimeMillis();
        if (c != null) {
            painter.w = w;
            painter.h = h;
            World.Gob me = c.world.gob(c.player());
            Coord at = c.where();
            if (me != null) {
                double[] p = me.pos(now);
                painter.cx = p[0];
                painter.cy = p[1];
            } else if (at != null) {
                painter.cx = at.x;
                painter.cy = at.y;
            }
            gfx.c = canvas;
            painter.paint(gfx, c.world, c.player(), -1, now);
            /* your party, in their colours */
            for (World.Member m : c.world.party()) {
                if (m.id == c.player())
                    continue;
                World.Gob g = c.world.gob(m.id);
                double x, y;
                if (g != null) {
                    double[] p = g.pos(now);
                    x = p[0];
                    y = p[1];
                } else if (m.c != null) {
                    x = m.c.x;
                    y = m.c.y;
                } else {
                    continue;
                }
                edgeDot(canvas, painter.sx(x), painter.sy(y), m.color | 0xff000000, w, h);
            }
            /* your homestead: an arrow at the edge if it's off the map, and how far */
            Coord home = c.home();
            if (home != null) {
                float hx = painter.sx(home.x), hy = painter.sy(home.y);
                if (hx >= 0 && hy >= 0 && hx <= w && hy <= h) {
                    paint.setColor(0xfffacc15);
                    canvas.drawCircle(hx, hy, 5 * density, paint);
                } else {
                    double ang = Math.atan2(hy - h / 2.0, hx - w / 2.0);
                    float m = 10 * density;
                    float ex = (float) (w / 2.0 + Math.cos(ang) * (w / 2.0 - m)), ey = (float) (h / 2.0 + Math.sin(ang) * (h / 2.0 - m));
                    Path a = new Path();
                    a.moveTo(ex + (float) Math.cos(ang) * 8 * density, ey + (float) Math.sin(ang) * 8 * density);
                    a.lineTo(ex + (float) Math.cos(ang + 2.5) * 7 * density, ey + (float) Math.sin(ang + 2.5) * 7 * density);
                    a.lineTo(ex + (float) Math.cos(ang - 2.5) * 7 * density, ey + (float) Math.sin(ang - 2.5) * 7 * density);
                    a.close();
                    paint.setColor(0xfffacc15);
                    canvas.drawPath(a, paint);
                }
                double tiles = Math.hypot(home.x - painter.cx, home.y - painter.cy) / 11.0;
                String d = "\u2302 " + (tiles >= 1000 ? String.format(java.util.Locale.ROOT, "%.1fk", tiles / 1000) : String.valueOf((int) tiles));
                paint.setTextSize(11 * density);
                paint.setColor(0xcc0d1117);
                float tw = paint.measureText(d);
                canvas.drawRoundRect(new RectF(4 * density, h - 18 * density, 10 * density + tw, h - 3 * density), 4 * density, 4 * density, paint);
                paint.setColor(0xfffacc15);
                canvas.drawText(d, 7 * density, h - 6 * density, paint);
            }
        }
        canvas.restore();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.5f * density);
        paint.setColor(Ui.LINE);
        canvas.drawRoundRect(new RectF(1, 1, w - 1, h - 1), r, r, paint);
        paint.setStyle(Paint.Style.FILL);
        if (getVisibility() == VISIBLE)
            postInvalidateDelayed(120);
    }

    private void edgeDot(Canvas canvas, float x, float y, int colour, int w, int h) {
        float m = 6 * density;
        x = Math.max(m, Math.min(w - m, x));
        y = Math.max(m, Math.min(h - m, y));
        paint.setColor(0xff000000);
        canvas.drawCircle(x, y, 5 * density, paint);
        paint.setColor(colour);
        canvas.drawCircle(x, y, 3.8f * density, paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        return super.onTouchEvent(e);
    }
}
