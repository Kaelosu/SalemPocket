package com.salempocket;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.opengl.GLSurfaceView;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.FrameLayout;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLDisplay;

import java.util.ArrayList;
import java.util.List;

import salempocket.core.Client;
import salempocket.core.Coord;
import salempocket.core.MapPainter;
import salempocket.core.Scene3;
import salempocket.core.World;

/**
 * The 3D view, like the desktop's: the world drawn by OpenGL ({@link GlRenderer}), and over it names, speech and
 * markers drawn plainly. Tap the ground to walk; tap something to see what it is; long-press it to use it (or to use
 * what you're holding on it); drag sideways to turn the camera round you; pinch to zoom.
 */
final class World3D extends FrameLayout implements GlRenderer.Listener {
    final GLSurfaceView gl;
    final GlRenderer renderer;
    /** The ground's painter (claims shown or not, a claim being staked out). */
    MapPainter painter;
    final Scene3 scene;
    private final Overlay overlay;
    private final GestureDetector gestures;
    private final ScaleGestureDetector pinch;
    private final float density;
    MapScreen.Listener listener;
    volatile boolean holding;
    volatile long selected = -1;
    private Coord target;
    private long targetAt, lastMapAsk;

    World3D(Context ctx, World world) {
        super(ctx);
        density = ctx.getResources().getDisplayMetrics().density;
        painter = new MapPainter();
        painter.looks = App.get().looks;
        painter.cliffRock = false; /* cliffs are cut into the ground with rock walls, as on the desktop */
        painter.bakeLight = false; /* and the 3D view lights slopes itself (shaded twice, cliff tops showed pale) */
        scene = new Scene3(world, App.get().looks, painter);
        renderer = new GlRenderer(scene, painter, this);
        gl = new GLSurfaceView(ctx);
        gl.setEGLContextClientVersion(2);
        gl.setEGLConfigChooser(new DepthChooser());
        gl.setPreserveEGLContextOnPause(true);
        gl.setRenderer(renderer);
        gl.setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
        addView(gl);
        overlay = new Overlay(ctx);
        addView(overlay);
        gestures = new GestureDetector(ctx, new GestureDetector.SimpleOnGestureListener() {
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
                /* turning round you, as the desktop camera turns when dragged */
                scene.angle -= dx / (120 * density);
                return true;
            }
        });
        pinch = new ScaleGestureDetector(ctx, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                scene.zoom(d.getScaleFactor());
                return true;
            }
        });
    }

    void setClient(Client c) {
        renderer.client = c;
    }

    void onPause() {
        gl.onPause();
    }

    void onResume() {
        gl.onResume();
    }

    void zoom(float f) {
        scene.zoom(f);
    }

    /** Turns the camera back to the desktop's default angle. */
    void resetCamera() {
        scene.angle = Scene3.DEFANGLE;
        scene.field = (float) (100 * Math.sqrt(2));
    }

    private void tap(float x, float y, boolean longPress) {
        Client c = renderer.client;
        if (c == null)
            return;
        if (c.placing() != null) {
            /* building: the tap says where it goes (the card's Place button puts it down) */
            Coord to = scene.groundAt(x, y);
            if (to != null)
                c.placeAt(to);
            return;
        }
        Scene3.Hit hit = scene.hit(x, y, c.player());
        World.Gob g = hit == null ? null : hit.gob;
        if (c.cursor() != null) {
            /* an action is waiting for its target: the tap aims it (a thing, or a spot on the ground) */
            if (g != null)
                c.clickGob(g, hit.part, hit.at);
            else {
                Coord to = scene.groundAt(x, y);
                if (to != null)
                    c.clickGround(to);
            }
            return;
        }
        if (g != null) {
            selected = g.id;
            String res = c.world.resName(g.resId);
            if (listener != null)
                listener.picked(g, g.buddy != null ? g.buddy : MapPainter.shortName(res));
            if (longPress) {
                if (holding)
                    c.useHeldOn(g);
                else
                    c.interact(g, hit.part, hit.at); /* the part pressed: a house's door, a mine's entrance */
            }
        } else if (!longPress) {
            selected = -1;
            Coord to = scene.groundAt(x, y);
            if (to == null)
                return;
            c.walk(to);
            target = to;
            targetAt = System.currentTimeMillis();
            if (listener != null)
                listener.walking(to);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        boolean a = pinch.onTouchEvent(e);
        boolean b = pinch.isInProgress() || gestures.onTouchEvent(e);
        return a || b || super.onTouchEvent(e);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        return true;
    }

    /* ---------------------------------------------------------------- names and markers, over the 3D */

    /** What the overlay draws: worked out on the drawing thread after each frame. */
    private volatile List<Object[]> labels = new ArrayList<Object[]>();

    @Override
    public void drawn(Scene3 s, Scene3.Frame f) {
        Client c = renderer.client;
        if (c == null)
            return;
        long now = System.currentTimeMillis();
        if (now - lastMapAsk > 1000) {
            lastMapAsk = now;
            c.keepMap();
        }
        List<Object[]> l = new ArrayList<Object[]>();
        long sel = selected;
        java.util.Set<Long> wait = new java.util.HashSet<Long>();
        for (World.Gob g : f.waiting)
            wait.add(g.id);
        for (World.Gob g : c.world.gobs()) {
            boolean waiting = wait.contains(g.id);
            String name = g.buddy != null ? g.buddy : g.id == sel ? MapPainter.shortName(c.world.resName(g.resId)) : null;
            if (name == null && g.speech == null && !waiting && g.id != sel)
                continue;
            float[] p = s.top(g, now);
            if (p[0] < -50 || p[1] < -50 || p[0] > s.w + 50 || p[1] > s.h + 50)
                continue;
            l.add(new Object[] {p, name, g.speech, waiting, g.id == sel, g.id == c.player()});
        }
        if (target != null && now - targetAt < 4000) {
            float[] p = s.toScreen(target.x, target.y, s.height(target.x, target.y));
            l.add(new Object[] {p, null, null, false, false, false, 1f - (now - targetAt) / 4000f});
        }
        labels = l;
        overlay.postInvalidate();
    }

    final class Overlay extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Overlay(Context c) {
            super(c);
            ring.setStyle(Paint.Style.STROKE);
            text.setTextSize(12 * density);
            text.setTypeface(Typeface.DEFAULT);
        }

        @Override
        protected void onDraw(Canvas c) {
            float d = density;
            for (Object[] o : labels) {
                float[] p = (float[]) o[0];
                float x = p[0], y = p[1];
                if (o.length > 6) {
                    /* where you're walking to */
                    ring.setStrokeWidth(2 * d);
                    ring.setColor(Ui.alpha(Ui.ACCENT, (int) (255 * (Float) o[6])));
                    c.drawCircle(x, y, 10 * d, ring);
                    continue;
                }
                String name = (String) o[1], speech = (String) o[2];
                boolean waiting = (Boolean) o[3], sel = (Boolean) o[4];
                if (waiting) {
                    fill.setColor(0xaa000000);
                    c.drawCircle(x, y + 6 * d, 5 * d, fill);
                    fill.setColor(0xffcbd5e1);
                    c.drawCircle(x, y + 6 * d, 3.5f * d, fill);
                }
                if (sel) {
                    ring.setStrokeWidth(2 * d);
                    ring.setColor(0xfffacc15);
                    c.drawCircle(x, y - 4 * d, 6 * d, ring);
                }
                float ty = y - 12 * d;
                if (name != null) {
                    float tw = text.measureText(name);
                    fill.setColor(0xaa0d1117);
                    r.set(x - tw / 2 - 4 * d, ty - 13 * d, x + tw / 2 + 4 * d, ty + 4 * d);
                    c.drawRoundRect(r, 4 * d, 4 * d, fill);
                    text.setColor(0xffe6edf3);
                    c.drawText(name, x - tw / 2, ty, text);
                    ty -= 22 * d;
                }
                if (speech != null) {
                    float tw = text.measureText(speech);
                    fill.setColor(0xeefaf7f0);
                    r.set(x - tw / 2 - 6 * d, ty - 14 * d, x + tw / 2 + 6 * d, ty + 5 * d);
                    c.drawRoundRect(r, 6 * d, 6 * d, fill);
                    text.setColor(0xff111111);
                    c.drawText(speech, x - tw / 2, ty, text);
                }
            }
        }
    }

    /**
     * 8-bit colour with a 24-bit depth buffer if the phone has one, else 16-bit. With only 16 bits, surfaces close
     * together (a hide on a drying frame, its two sides) fought over which is in front and showed lines.
     */
    static final class DepthChooser implements GLSurfaceView.EGLConfigChooser {
        @Override
        public EGLConfig chooseConfig(EGL10 egl, EGLDisplay display) {
            for (int depth : new int[] {24, 16}) {
                int[] spec = {EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_DEPTH_SIZE, depth,
                    EGL10.EGL_RENDERABLE_TYPE, 4 /* EGL_OPENGL_ES2_BIT */, EGL10.EGL_NONE};
                int[] n = new int[1];
                if (!egl.eglChooseConfig(display, spec, null, 0, n) || n[0] <= 0)
                    continue;
                EGLConfig[] cs = new EGLConfig[n[0]];
                egl.eglChooseConfig(display, spec, cs, n[0], n);
                /* the first with exactly 8-bit colour, no alpha, and at least this depth */
                EGLConfig best = null;
                for (EGLConfig c : cs) {
                    int r = attr(egl, display, c, EGL10.EGL_RED_SIZE), g = attr(egl, display, c, EGL10.EGL_GREEN_SIZE),
                        b = attr(egl, display, c, EGL10.EGL_BLUE_SIZE), a = attr(egl, display, c, EGL10.EGL_ALPHA_SIZE),
                        d = attr(egl, display, c, EGL10.EGL_DEPTH_SIZE);
                    if (r == 8 && g == 8 && b == 8 && d >= depth) {
                        if (a == 0)
                            return c;
                        if (best == null)
                            best = c;
                    }
                }
                if (best != null)
                    return best;
                return cs[0];
            }
            throw new IllegalArgumentException("no OpenGL ES 2 configuration");
        }

        private static int attr(EGL10 egl, EGLDisplay d, EGLConfig c, int a) {
            int[] v = new int[1];
            return egl.eglGetConfigAttrib(d, c, a, v) ? v[0] : 0;
        }
    }
}
