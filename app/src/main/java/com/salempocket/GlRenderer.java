package com.salempocket;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.GLUtils;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

import salempocket.core.Client;
import salempocket.core.MapPainter;
import salempocket.core.Model;
import salempocket.core.Res;
import salempocket.core.Scene3;
import salempocket.core.World;

/**
 * Draws the 3D view with OpenGL ES 2: each frame the core lists the ground pieces and model parts
 * ({@link Scene3#build}); this keeps their vertices and textures on the graphics chip and draws them, lit by the
 * sun, holes in textures cut out, see-through parts last. Runs on the GLSurfaceView's own thread.
 */
final class GlRenderer implements GLSurfaceView.Renderer {
    interface Listener {
        /** A frame was drawn (on the drawing thread): the overlay can draw names and markers again. */
        void drawn(Scene3 scene, Scene3.Frame f);
    }

    /* invariant: a body and the clothes painted over it land on exactly the same depths, so the clothes show */
    private static final String VS = "invariant gl_Position;\n" + "uniform mat4 u_mvp;\n" + "uniform mat4 u_model;\n" + "uniform vec3 u_sun;\n" + "uniform vec3 u_amb, u_dif;\n" + "uniform float u_unlit;\n" + "uniform vec4 u_lp[4];\n" + "uniform vec3 u_lc[4];\n"
        + "attribute vec3 a_pos;\n" + "attribute vec3 a_nrm;\n" + "attribute vec2 a_uv;\n" + "varying vec2 v_uv;\n" + "varying vec3 v_light;\n"
        + "void main() {\n" + "  gl_Position = u_mvp * vec4(a_pos, 1.0);\n" + "  vec3 n = normalize((u_model * vec4(a_nrm, 0.0)).xyz);\n"
        + "  float d = max(dot(n, u_sun), 0.0);\n" + "  vec3 wp = (u_model * vec4(a_pos, 1.0)).xyz;\n" + "  vec3 pl = vec3(0.0);\n"
        + "  for (int i = 0; i < 4; i++) {\n" + "    vec3 dl = u_lp[i].xyz - wp;\n" + "    float at = max(0.0, 1.0 - length(dl) / max(u_lp[i].w, 0.001));\n"
        + "    pl += u_lc[i] * at * at * (0.35 + 0.65 * max(dot(n, normalize(dl + vec3(0.0, 0.0, 0.001))), 0.0));\n" + "  }\n"
        + "  v_light = mix(min(u_amb + u_dif * d + pl, vec3(1.25)), vec3(1.0), u_unlit);\n" + "  v_uv = a_uv;\n" + "}\n";
    /* particles: round soft points, sized by the view's zoom; additive (fire) or see-through (smoke), premultiplied */
    private static final String PVS = "uniform mat4 u_vp;\n" + "uniform float u_scale;\n" + "attribute vec3 a_p;\n" + "attribute float a_s;\n"
        + "attribute vec4 a_c;\n" + "attribute float a_add;\n" + "varying vec4 v_c;\n" + "varying float v_add;\n" + "void main() {\n"
        + "  gl_Position = u_vp * vec4(a_p, 1.0);\n" + "  gl_PointSize = clamp(u_scale * a_s, 1.0, 96.0);\n" + "  v_c = a_c;\n" + "  v_add = a_add;\n" + "}\n";
    private static final String PFS = "precision mediump float;\n" + "varying vec4 v_c;\n" + "varying float v_add;\n" + "void main() {\n"
        + "  float d = length(gl_PointCoord - vec2(0.5)) * 2.0;\n" + "  float a = v_c.a * (1.0 - smoothstep(0.25, 1.0, d));\n"
        + "  gl_FragColor = vec4(v_c.rgb * a, a * (1.0 - v_add));\n" + "}\n";
    private int pprog, paP, paS, paC, paAdd, puVp, puScale, uLp, uLc;
    private java.nio.FloatBuffer pbuf;
    private salempocket.core.Effects fx;
    private Client fxFor;
    /** Effects on (a setting). */
    volatile boolean effects = true;

    private static final String FS = "precision mediump float;\n" + "uniform sampler2D u_tex;\n" + "uniform vec4 u_col;\n" + "uniform float u_hastex, u_clip;\n"
        + "varying vec2 v_uv;\n" + "varying vec3 v_light;\n" + "void main() {\n"
        + "  vec4 c = u_hastex > 0.5 ? texture2D(u_tex, v_uv) : u_col;\n" + "  if (c.a < u_clip) discard;\n"
        + "  gl_FragColor = vec4(c.rgb * v_light, c.a);\n" + "}\n";

    final Scene3 scene;
    final MapPainter painter;
    private final Listener listener;
    volatile Client client;
    /** Where the camera looks (game units), smoothed towards the target as the desktop's camera does. */
    private double camX = Double.NaN, camY;
    private long lastFrame;
    private int prog, aPos, aNrm, aUv, uMvp, uModel, uSun, uAmb, uDif, uUnlit, uTex, uCol, uHasTex, uClip;
    private int blank;
    /** What's on the graphics chip: vertex buffers by vertex set, index buffers by triangle list, textures by picture. */
    private final Map<Object, int[]> vbos = new IdentityHashMap<Object, int[]>(), ibos = new IdentityHashMap<Object, int[]>(),
        texs = new IdentityHashMap<Object, int[]>();
    private final Map<Long, int[]> groundTex = new java.util.HashMap<Long, int[]>();
    private final Scene3.Painted painted = new Scene3.Painted();
    private int frameNo;
    /** Ground pictures painted per frame at most (the rest wait their turn). */
    int groundBudget = 2;
    volatile long lastFrameMs;

    GlRenderer(Scene3 scene, MapPainter painter, Listener listener) {
        this.scene = scene;
        this.painter = painter;
        this.listener = listener;
    }

    @Override
    public void onSurfaceCreated(GL10 unused, EGLConfig config) {
        /* a new context: everything on the chip before is gone */
        vbos.clear();
        ibos.clear();
        texs.clear();
        groundTex.clear();
        painted.clear();
        prog = program(VS, FS);
        aPos = GLES20.glGetAttribLocation(prog, "a_pos");
        aNrm = GLES20.glGetAttribLocation(prog, "a_nrm");
        aUv = GLES20.glGetAttribLocation(prog, "a_uv");
        uMvp = GLES20.glGetUniformLocation(prog, "u_mvp");
        uModel = GLES20.glGetUniformLocation(prog, "u_model");
        uSun = GLES20.glGetUniformLocation(prog, "u_sun");
        uAmb = GLES20.glGetUniformLocation(prog, "u_amb");
        uDif = GLES20.glGetUniformLocation(prog, "u_dif");
        uUnlit = GLES20.glGetUniformLocation(prog, "u_unlit");
        uTex = GLES20.glGetUniformLocation(prog, "u_tex");
        uCol = GLES20.glGetUniformLocation(prog, "u_col");
        uHasTex = GLES20.glGetUniformLocation(prog, "u_hastex");
        uClip = GLES20.glGetUniformLocation(prog, "u_clip");
        uLp = GLES20.glGetUniformLocation(prog, "u_lp");
        uLc = GLES20.glGetUniformLocation(prog, "u_lc");
        pprog = program(PVS, PFS);
        paP = GLES20.glGetAttribLocation(pprog, "a_p");
        paS = GLES20.glGetAttribLocation(pprog, "a_s");
        paC = GLES20.glGetAttribLocation(pprog, "a_c");
        paAdd = GLES20.glGetAttribLocation(pprog, "a_add");
        puVp = GLES20.glGetUniformLocation(pprog, "u_vp");
        puScale = GLES20.glGetUniformLocation(pprog, "u_scale");
        pbuf = ByteBuffer.allocateDirect(salempocket.core.Effects.MAX * salempocket.core.Effects.STRIDE * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        Bitmap b = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
        b.eraseColor(0xff4a4a3a);
        blank = upload(b, false);
        GLES20.glClearColor(0.05f, 0.067f, 0.09f, 1);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthFunc(GLES20.GL_LEQUAL);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        Client.trace("3d: drawing with " + GLES20.glGetString(GLES20.GL_RENDERER));
    }

    @Override
    public void onSurfaceChanged(GL10 unused, int w, int h) {
        GLES20.glViewport(0, 0, w, h);
        scene.w = w;
        scene.h = h;
    }

    /** Frames per second at most (fewer keeps the phone cooler); 0 for as many as the screen shows. */
    volatile int fps = 30;
    private long lastStart;

    @Override
    public void onDrawFrame(GL10 unused) {
        int cap = fps;
        if (cap > 0) {
            long wait = 1000 / cap - (System.currentTimeMillis() - lastStart);
            if (wait > 0) {
                try {
                    Thread.sleep(wait);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }
        lastStart = System.currentTimeMillis();
        long t0 = lastStart;
        if (clear != null)
            GLES20.glClearColor(clear[0], clear[1], clear[2], 1);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        Client c = client;
        if (c == null)
            return;
        try {
            frame(c, t0);
        } catch (RuntimeException e) {
            /* one bad frame mustn't end the app: log it (not every frame) and carry on */
            if (t0 - lastError > 5000) {
                lastError = t0;
                Client.trace("3d: a frame went wrong", e);
            }
        }
        lastFrameMs = System.currentTimeMillis() - t0;
    }

    private long lastError;

    /** The game's light (day, dusk, night), once it has told us: towards the sun, and its colours. */
    private float[] sun, amb, dif;
    private int lightSeen = -1;

    private static float[] rgb(int c, float k) {
        return new float[] {((c >> 16) & 255) / 255f * k, ((c >> 8) & 255) / 255f * k, (c & 255) / 255f * k};
    }

    private void daylight(Client c) {
        int v = c.world.lightVersion;
        if (v == lightSeen || v == 0)
            return;
        lightSeen = v;
        World.Light l = c.world.light();
        float a = (float) (l.ang * Math.PI * 2), e = (float) (l.elev * Math.PI * 2);
        sun = new float[] {(float) (Math.cos(a) * Math.cos(e)), (float) (Math.sin(a) * Math.cos(e)), (float) Math.sin(e)};
        amb = rgb(l.amb, 1);
        dif = rgb(l.dif, 1);
        /* as the desktop client's "brighten": nights dark, but never so dark you can't see (its floor is 0.62) */
        float top = Math.max(amb[0], Math.max(amb[1], amb[2]));
        if (top < 0.45f) {
            float k = top <= 0.01f ? 0 : 0.45f / top;
            for (int i = 0; i < 3; i++)
                amb[i] = top <= 0.01f ? 0.45f : amb[i] * k;
        }
        Client.trace(String.format(java.util.Locale.ROOT, "light: amb %08x dif %08x ang %.3f elev %.3f season %d", l.amb, l.dif, l.ang, l.elev, l.season));
        float sky = Math.min(1, top / 0.6f);
        clear = new float[] {0.05f + 0.25f * sky, 0.067f + 0.3f * sky, 0.09f + 0.35f * sky};
    }

    private float[] clear;

    private void frame(Client c, long t0) {
        follow(c, t0);
        Client.Placing pl = c.placing();
        scene.ghost = pl == null || pl.rc == null ? null : World.Gob.ghost(pl.resId, pl.sdt, pl.rc, pl.angle);
        Scene3.Frame f = scene.build(c.player(), t0);
        if (fx == null || fxFor != c) {
            fx = new salempocket.core.Effects(scene.looks, c.world);
            fxFor = c;
        }
        fx.on = effects;
        fx.step(f.spots, t0);
        GLES20.glUseProgram(prog);
        float[] lp = new float[16], lc = new float[12];
        for (int i = 0; i < fx.lightCount; i++) {
            lp[i * 4] = fx.lights[i * 7];
            lp[i * 4 + 1] = fx.lights[i * 7 + 1];
            lp[i * 4 + 2] = fx.lights[i * 7 + 2];
            lp[i * 4 + 3] = fx.lights[i * 7 + 3];
            /* fires light things most at night: less by day */
            float k = amb == null ? 0.6f : Math.max(0.25f, 1.1f - Math.max(amb[0], Math.max(amb[1], amb[2])));
            lc[i * 3] = fx.lights[i * 7 + 4] * k;
            lc[i * 3 + 1] = fx.lights[i * 7 + 5] * k;
            lc[i * 3 + 2] = fx.lights[i * 7 + 6] * k;
        }
        GLES20.glUniform4fv(uLp, 4, lp, 0);
        GLES20.glUniform3fv(uLc, 4, lc, 0);
        daylight(c);
        if (sun != null) {
            GLES20.glUniform3f(uSun, sun[0], sun[1], sun[2]);
            GLES20.glUniform3f(uAmb, amb[0], amb[1], amb[2]);
            GLES20.glUniform3f(uDif, dif[0], dif[1], dif[2]);
        } else {
            GLES20.glUniform3f(uSun, f.sun[0], f.sun[1], f.sun[2]);
            GLES20.glUniform3f(uAmb, f.ambient, f.ambient, f.ambient);
            GLES20.glUniform3f(uDif, f.diffuse, f.diffuse, f.diffuse);
        }
        GLES20.glUniform1i(uTex, 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glEnableVertexAttribArray(aPos);
        GLES20.glEnableVertexAttribArray(aNrm);
        GLES20.glEnableVertexAttribArray(aUv);
        frameNo++;

        /* the ground */
        int budget = groundBudget, gen = scene.looks.generation;
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDepthMask(true);
        for (Scene3.Ground g : f.ground) {
            int[] t = groundTex.get(g.key());
            if ((t == null || painted.needs(g, gen)) && budget > 0) {
                budget--;
                t = paintGround(g, f.det, t, gen);
            }
            if (t != null)
                t[1] = frameNo; /* in use: not to be freed (it was, every ten seconds: the ground blinked) */
            draw(g.geom, g.idx, null, t == null ? blank : t[0], null, 0, false, 0.01f);
        }
        /* solid parts, then see-through ones over them */
        for (Scene3.Part p : f.solid)
            part(p, false);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glDepthMask(false);
        for (Scene3.Part p : f.late)
            part(p, true);
        GLES20.glDisableVertexAttribArray(aPos);
        GLES20.glDisableVertexAttribArray(aNrm);
        GLES20.glDisableVertexAttribArray(aUv);
        particles();
        GLES20.glDepthMask(true);
        GLES20.glDisable(GLES20.GL_BLEND);
        if (frameNo % 300 == 0)
            sweep();
        if (listener != null)
            listener.drawn(scene, f);
    }

    /** Fire, sparks and smoke, over everything else but behind what's in front of them. */
    private void particles() {
        if (fx == null || fx.count == 0)
            return;
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        GLES20.glUseProgram(pprog);
        GLES20.glUniformMatrix4fv(puVp, 1, false, scene.vp, 0);
        GLES20.glUniform1f(puScale, scene.proj[0] * scene.w / 2f);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        pbuf.clear();
        pbuf.put(fx.points, 0, fx.count * salempocket.core.Effects.STRIDE);
        int st = salempocket.core.Effects.STRIDE * 4;
        GLES20.glEnableVertexAttribArray(paP);
        GLES20.glEnableVertexAttribArray(paS);
        GLES20.glEnableVertexAttribArray(paC);
        GLES20.glEnableVertexAttribArray(paAdd);
        pbuf.position(0);
        GLES20.glVertexAttribPointer(paP, 3, GLES20.GL_FLOAT, false, st, pbuf);
        pbuf.position(3);
        GLES20.glVertexAttribPointer(paS, 1, GLES20.GL_FLOAT, false, st, pbuf);
        pbuf.position(4);
        GLES20.glVertexAttribPointer(paC, 4, GLES20.GL_FLOAT, false, st, pbuf);
        pbuf.position(8);
        GLES20.glVertexAttribPointer(paAdd, 1, GLES20.GL_FLOAT, false, st, pbuf);
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, fx.count);
        GLES20.glDisableVertexAttribArray(paP);
        GLES20.glDisableVertexAttribArray(paS);
        GLES20.glDisableVertexAttribArray(paC);
        GLES20.glDisableVertexAttribArray(paAdd);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glUseProgram(prog);
    }

    /** The camera follows you, easing towards you as the desktop's default camera does. */
    private void follow(Client c, long now) {
        World.Gob me = c.world.gob(c.player());
        double tx, ty;
        if (me != null) {
            double[] p = me.pos(now);
            tx = p[0];
            ty = p[1];
        } else if (c.where() != null) {
            tx = c.where().x;
            ty = c.where().y;
        } else {
            return;
        }
        double dt = lastFrame == 0 ? 1 : Math.min(1, (now - lastFrame) / 1000.0);
        lastFrame = now;
        if (Double.isNaN(camX) || Math.hypot(tx - camX, ty - camY) > 250) {
            camX = tx;
            camY = ty;
        } else {
            double k = 1 - Math.pow(500, -dt);
            camX += (tx - camX) * k;
            camY += (ty - camY) * k;
        }
        scene.cx = camX;
        scene.cy = camY;
    }

    private void part(Scene3.Part p, boolean late) {
        Object t = scene.texture(p);
        if (p.mat.tex != null && t == null)
            return; /* its texture is on its way */
        int tex = t == null ? -1 : texture(t);
        float[] col = p.mat.tex == null ? p.mat.dif : null;
        float clip = p.mat.clip ? 0.5f : late ? 0.01f : 0.03f;
        draw(p.geom, p.idx, p.xf, tex, col, p.mat.unlit ? 1 : 0, late, clip);
    }

    private final float[] mvp = new float[16];

    private void draw(Model.Geom g, short[] idx, float[] model, int tex, float[] col, float unlit, boolean late, float clip) {
        int[] vb = vbos.get(g);
        if (vb == null) {
            vbos.put(g, vb = vertexBuffer(g, null));
            vb[3] = g.version;
        } else if (vb[3] != g.version) {
            /* an animated model moved: send its vertices again */
            vertexBuffer(g, vb);
            vb[3] = g.version;
        }
        int[] ib = ibos.get(idx);
        if (ib == null)
            ibos.put(idx, ib = indexBuffer(idx));
        vb[1] = frameNo;
        ib[1] = frameNo;
        float[] m = model == null ? salempocket.core.M4.id() : model;
        float[] vpm = salempocket.core.M4.mul(scene.vp, m);
        System.arraycopy(vpm, 0, mvp, 0, 16);
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0);
        GLES20.glUniformMatrix4fv(uModel, 1, false, m, 0);
        GLES20.glUniform1f(uUnlit, unlit);
        GLES20.glUniform1f(uClip, clip);
        if (tex >= 0) {
            GLES20.glUniform1f(uHasTex, 1);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex);
        } else {
            GLES20.glUniform1f(uHasTex, 0);
            float[] c = col == null ? new float[] {0.8f, 0.8f, 0.8f, 1} : col;
            GLES20.glUniform4f(uCol, c[0], c[1], c[2], c[3]);
        }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vb[0]);
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 32, 0);
        GLES20.glVertexAttribPointer(aNrm, 3, GLES20.GL_FLOAT, false, 32, 12);
        GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 32, 24);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ib[0]);
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, idx.length, GLES20.GL_UNSIGNED_SHORT, 0);
    }

    /* ---------------------------------------------------------------- the chip's memory */

    private static int[] vertexBuffer(Model.Geom g, int[] into) {
        FloatBuffer fb = ByteBuffer.allocateDirect(g.nv * 32).order(ByteOrder.nativeOrder()).asFloatBuffer();
        for (int i = 0; i < g.nv; i++) {
            fb.put(g.pos, i * 3, 3);
            fb.put(g.nrm, i * 3, 3);
            fb.put(g.uv, i * 2, 2);
        }
        fb.position(0);
        if (into != null) {
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, into[0]);
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, g.nv * 32, fb, GLES20.GL_DYNAMIC_DRAW);
            return into;
        }
        int[] id = new int[1];
        GLES20.glGenBuffers(1, id, 0);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, id[0]);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, g.nv * 32, fb, GLES20.GL_STATIC_DRAW);
        return new int[] {id[0], 0, g.nv * 32, 0};
    }

    private static int[] indexBuffer(short[] idx) {
        ShortBuffer sb = ByteBuffer.allocateDirect(idx.length * 2).order(ByteOrder.nativeOrder()).asShortBuffer();
        sb.put(idx).position(0);
        int[] id = new int[1];
        GLES20.glGenBuffers(1, id, 0);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, id[0]);
        GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, idx.length * 2, sb, GLES20.GL_STATIC_DRAW);
        return new int[] {id[0], 0, idx.length * 2};
    }

    /** A model texture on the chip (decoded and uploaded the first time). */
    private int texture(Object t) {
        int[] e = texs.get(t);
        if (e == null) {
            Bitmap b = decode(t);
            e = new int[] {b == null ? blank : upload(b, true), 0};
            if (b != null)
                b.recycle();
            texs.put(t, e);
        }
        e[1] = frameNo;
        return e[0];
    }

    /** A "tex" layer (with its separate transparency, if any) or an "image" layer, as a bitmap. */
    static Bitmap decode(Object t) {
        if (t instanceof Model.Tex) {
            Model.Tex mt = (Model.Tex) t;
            Bitmap c = BitmapFactory.decodeByteArray(mt.png, 0, mt.png.length);
            if (c == null)
                return null;
            if (mt.mask == null)
                return c;
            Bitmap m = BitmapFactory.decodeByteArray(mt.mask, 0, mt.mask.length);
            if (m == null)
                return c;
            Bitmap out = c.copy(Bitmap.Config.ARGB_8888, true);
            if (m.getWidth() != out.getWidth() || m.getHeight() != out.getHeight())
                m = Bitmap.createScaledBitmap(m, out.getWidth(), out.getHeight(), true);
            int n = out.getWidth() * out.getHeight();
            int[] cp = new int[n], mp = new int[n];
            out.getPixels(cp, 0, out.getWidth(), 0, 0, out.getWidth(), out.getHeight());
            m.getPixels(mp, 0, out.getWidth(), 0, 0, out.getWidth(), out.getHeight());
            for (int i = 0; i < n; i++) {
                /* a grey mask: its brightness is the transparency */
                int a = (mp[i] >> 8) & 0xff;
                cp[i] = (cp[i] & 0xffffff) | (a << 24);
            }
            out.setPixels(cp, 0, out.getWidth(), 0, 0, out.getWidth(), out.getHeight());
            c.recycle();
            m.recycle();
            return out;
        }
        if (t instanceof Res.Pic) {
            Res.Pic p = (Res.Pic) t;
            return BitmapFactory.decodeByteArray(p.png, 0, p.png.length);
        }
        return null;
    }

    /** Uploads a bitmap: made a power of two in size first, so it can repeat and have smaller copies for distance. */
    private static int upload(Bitmap b, boolean mip) {
        int w = pow2(b.getWidth()), h = pow2(b.getHeight());
        Bitmap u = (w != b.getWidth() || h != b.getHeight()) ? Bitmap.createScaledBitmap(b, w, h, true) : b;
        int[] id = new int[1];
        GLES20.glGenTextures(1, id, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0]);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, u, 0);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_REPEAT);
        if (mip) {
            GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR);
        } else {
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        }
        if (u != b)
            u.recycle();
        return id[0];
    }

    static int pow2(int v) {
        int p = 1;
        while (p < v && p < 2048)
            p <<= 1;
        return p;
    }

    /** Paints a ground piece's picture (the 2D map's tiles and blends) into a 1024 x 1024 texture. */
    private int[] paintGround(Scene3.Ground g, int det, int[] old, int gen) {
        int n = MapPainter.CHUNK * det;
        Bitmap b = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        cv.scale(1024f / n, 1024f / n);
        CanvasGfx gfx = new CanvasGfx();
        gfx.c = cv;
        boolean complete = painter.paintChunk(gfx, scene.world, g.kx, g.ky, det);
        painted.painted(g, complete, gen);
        if (old != null)
            GLES20.glDeleteTextures(1, old, 0);
        int[] t = new int[] {0, frameNo};
        /* the ground's edges mustn't wrap round */
        t[0] = upload(b, true);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0]);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        b.recycle();
        groundTex.put(g.key(), t);
        return t;
    }

    /** Frees what hasn't been drawn for a while. */
    private void sweep() {
        int old = frameNo - 600;
        for (Map<Object, int[]> m : new Map[] {vbos, ibos}) {
            for (Iterator<int[]> i = m.values().iterator(); i.hasNext();) {
                int[] e = i.next();
                if (e[1] < old) {
                    GLES20.glDeleteBuffers(1, e, 0);
                    i.remove();
                }
            }
        }
        for (Iterator<int[]> i = texs.values().iterator(); i.hasNext();) {
            int[] e = i.next();
            if (e[1] < old && e[0] != blank) {
                GLES20.glDeleteTextures(1, e, 0);
                i.remove();
            }
        }
        for (Iterator<Map.Entry<Long, int[]>> i = groundTex.entrySet().iterator(); i.hasNext();) {
            Map.Entry<Long, int[]> e = i.next();
            if (e.getValue()[1] < old) {
                GLES20.glDeleteTextures(1, e.getValue(), 0);
                painted.forget(e.getKey());
                i.remove();
            }
        }
    }

    private static int shader(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0)
            Client.trace("3d: shader failed: " + GLES20.glGetShaderInfoLog(s));
        return s;
    }

    private static int program(String vs, String fs) {
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, vs));
        GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, fs));
        GLES20.glLinkProgram(p);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0)
            Client.trace("3d: program failed: " + GLES20.glGetProgramInfoLog(p));
        return p;
    }
}
