package com.salempocket;

import android.content.Context;
import android.graphics.Canvas;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import salempocket.core.Client;
import salempocket.core.Coord;
import salempocket.core.MapPainter;
import salempocket.core.World;

/**
 * The map, from above, around you. Tap the ground to walk there; tap an object to see what it is; long-press an
 * object to use it (as a right click does); drag to look around; pinch to zoom.
 */
final class MapScreen extends View {
    interface Listener {
        void picked(World.Gob g, String name);

        void walking(Coord to);
    }

    final MapPainter painter = new MapPainter();
    private final CanvasGfx gfx;
    private final GestureDetector gestures;
    private final ScaleGestureDetector pinch;
    private final float density;
    Client client;
    Listener listener;
    /** Following you (true), or looking around after a drag. */
    boolean follow = true;
    /** Something is on your cursor: a long-press uses it on what you press. */
    boolean holding;
    long selected = -1;
    private Coord target;
    private long targetAt;
    private long lastMapAsk;

    MapScreen(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        gfx = new CanvasGfx();
        painter.looks = App.get().looks;
        painter.chunkBudget = 1;
        painter.dp = density;
        painter.scale = 1.4 * density;
        gestures = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                tap(e.getX(), e.getY(), false);
                return true;
            }

            @Override
            public void onLongPress(MotionEvent e) {
                tap(e.getX(), e.getY(), true);
            }

            @Override
            public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                follow = false;
                painter.cx += dx / painter.scale;
                painter.cy += dy / painter.scale;
                invalidate();
                return true;
            }
        });
        pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                zoom(d.getScaleFactor());
                return true;
            }
        });
    }

    void zoom(double f) {
        painter.scale = Math.max(0.25 * density, Math.min(8 * density, painter.scale * f));
        invalidate();
    }

    private void tap(float x, float y, boolean longPress) {
        Client c = client;
        if (c == null)
            return;
        long now = System.currentTimeMillis();
        World.Gob g = painter.pick(c.world, x, y, 22 * density, now);
        if (c.cursor() != null) {
            /* an action is waiting for its target: the tap aims it */
            if (g != null && g.id != c.player())
                c.clickGob(g);
            else
                c.clickGround(painter.toWorld(x, y));
            invalidate();
            return;
        }
        if (g != null && g.id != c.player()) {
            selected = g.id;
            String name = MapPainter.shortName(c.world.resName(g.resId));
            if (listener != null)
                listener.picked(g, g.buddy != null ? g.buddy : name);
            if (longPress) {
                if (holding)
                    c.useHeldOn(g);
                else
                    c.interact(g);
            }
        } else if (!longPress) {
            selected = -1;
            Coord to = painter.toWorld(x, y);
            c.walk(to);
            target = to;
            targetAt = now;
            follow = true;
            if (listener != null)
                listener.walking(to);
        }
        invalidate();
    }

    /** Plain colours (true) or the game's own textures (false). */
    void plain(boolean p) {
        painter.textures = !p;
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        gfx.forget();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        boolean a = pinch.onTouchEvent(e);
        boolean b = pinch.isInProgress() || gestures.onTouchEvent(e);
        return a || b || super.onTouchEvent(e);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Client c = client;
        painter.w = getWidth();
        painter.h = getHeight();
        long now = System.currentTimeMillis();
        if (c != null) {
            Coord me = c.where();
            if (follow && me != null) {
                World.Gob g = c.world.gob(c.player());
                if (g != null) {
                    double[] p = g.pos(now);
                    painter.cx = p[0];
                    painter.cy = p[1];
                } else {
                    painter.cx = me.x;
                    painter.cy = me.y;
                }
            }
            if (now - lastMapAsk > 1000) {
                lastMapAsk = now;
                c.keepMap();
            }
            gfx.c = canvas;
            painter.paint(gfx, c.world, c.player(), selected, now);
            /* where you're walking to, for a few seconds */
            if (target != null && now - targetAt < 4000) {
                float tx = painter.sx(target.x), ty = painter.sy(target.y);
                gfx.ring(tx, ty, 10 * density, 2 * density, Ui.alpha(Ui.ACCENT, (int) (255 * (1 - (now - targetAt) / 4000.0))));
            }
        } else {
            canvas.drawColor(Ui.BG);
        }
        /* keep drawing while visible: things move */
        postInvalidateOnAnimation();
    }
}
