/*
 *  Salem Pocket core. Licensed under the GNU Lesser General Public License, version 3 (see LGPL-3 at the project root).
 *  The camera, object placement and sprite rules follow the Salem client (MapView's OrthoCam, PointedCam, Gob,
 *  StaticSprite, Composited, and the game's tree and crop libraries), Copyright (C) 2009 Fredrik Tolf and Björn
 *  Johannessen.
 */
package salempocket.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * The world in 3D, as the desktop client shows it: the ground as a height map painted with the game's tile
 * textures, and every object as its own model, placed, turned and sized as the desktop places it, under the desktop's
 * default camera (looking down at 30 degrees, turned 45 degrees, without perspective).
 *
 * Each frame, {@link #build} lists what to draw: ground pieces and model parts with their matrices. A renderer
 * (OpenGL ES on the phone, a small software renderer in the tests) draws the list. Space here is the desktop's GL
 * space: x east, y north (the game's y turned round), z up, one tile 11 units.
 */
public final class Scene3 {
    public final World world;
    public final ResLoader looks;
    /** Paints the ground pictures (the same tile textures and blends as the 2D map). */
    public final MapPainter painter;

    /* ---------------------------------------------------------------- the camera */

    public static final float DEFANGLE = -(float) Math.PI / 4;
    /** Turn around the target (radians), height angle, half the view's width in units (the zoom), distance. */
    public float angle = DEFANGLE, elev = (float) Math.PI / 6, field = (float) (100 * Math.sqrt(2)), dist = 500;
    /** What the camera looks at, in game units. */
    public double cx, cy;
    /** The view's size in pixels. */
    public int w = 1, h = 1;
    public float[] view = M4.id(), proj = M4.id(), vp = M4.id(), ivp = M4.id();

    public Scene3(World world, ResLoader looks, MapPainter painter) {
        this.world = world;
        this.looks = looks;
        this.painter = painter;
    }

    public void zoom(float f) {
        field = Math.max(25, Math.min(500, field / f));
    }

    /** Works out the camera's matrices for its target, turn, height angle and zoom. */
    public void updateCamera() {
        float cz = height(cx, cy) + 15;
        view = M4.mul(M4.mul(M4.mul(M4.xlate(0, 0, -dist), M4.rot(-1, 0, 0, (float) Math.PI / 2 - elev)),
                             M4.rot(0, 0, -1, (float) Math.PI / 2 + angle)),
                      M4.xlate((float) -cx, (float) cy, -cz));
        float aspect = (float) h / Math.max(1, w);
        proj = M4.ortho(-field, field, -field * aspect, field * aspect, 1, 5000);
        vp = M4.mul(proj, view);
        float[] i = M4.invert(vp);
        if (i != null)
            ivp = i;
    }

    /* ---------------------------------------------------------------- the ground's height */

    /** The ground's height at a tile corner (tile coordinates), or 0 where the map isn't here. */
    public int tileZ(int tx, int ty) {
        World.Grid g = world.grid(new Coord(Math.floorDiv(tx, World.GRID), Math.floorDiv(ty, World.GRID)));
        return g == null ? 0 : g.height(tx - g.gc.x * World.GRID, ty - g.gc.y * World.GRID);
    }

    /** The ground's height at a place (game units), between the four corners around it as the desktop works it out. */
    public float height(double px, double py) {
        double tw = World.TILE;
        int ux = (int) Math.floor(px / tw), uy = (int) Math.floor(py / tw);
        float sx = (float) ((px - ux * tw) / tw), sy = (float) ((py - uy * tw) / tw);
        return (1 - sy) * ((1 - sx) * tileZ(ux, uy) + sx * tileZ(ux + 1, uy)) + sy * ((1 - sx) * tileZ(ux, uy + 1) + sx * tileZ(ux + 1, uy + 1));
    }

    /* ---------------------------------------------------------------- screen and world */

    /** Where a point (game units, height) shows on the screen: pixels x, y, and depth (smaller is nearer). */
    public float[] toScreen(double gx, double gy, double z) {
        float[] c = M4.apply(vp == null ? lastVp : vp, (float) gx, (float) -gy, (float) z, 1);
        return new float[] {(c[0] / c[3] + 1) / 2 * w, (1 - c[1] / c[3]) / 2 * h, c[2] / c[3]};
    }

    /**
     * A direction on the screen (pixels: right, down) as a direction on the ground (game units), for the joystick:
     * pushing up walks away from the camera, whichever way it's turned.
     */
    public double[] screenToGround(float sdx, float sdy) {
        float z = height(cx, cy);
        float[] o = toScreen(cx, cy, z), ex = toScreen(cx + 10, cy, z), ey = toScreen(cx, cy + 10, z);
        double ax = ex[0] - o[0], ay = ex[1] - o[1], bx = ey[0] - o[0], by = ey[1] - o[1];
        double det = ax * by - bx * ay;
        if (Math.abs(det) < 1e-9)
            return new double[] {sdx, sdy};
        /* solve u * (ax, ay) + v * (bx, by) = (sdx, sdy) */
        double u = (sdx * by - bx * sdy) / det, v = (ax * sdy - sdx * ay) / det;
        return new double[] {u, v};
    }

    /** The line of sight through a screen point: a start and a direction, in GL space. */
    public float[][] ray(float sx, float sy) {
        float nx = sx / w * 2 - 1, ny = 1 - sy / h * 2;
        float[] a = M4.apply(ivp, nx, ny, -1, 1), b = M4.apply(ivp, nx, ny, 1, 1);
        float[] p = {a[0] / a[3], a[1] / a[3], a[2] / a[3]};
        float[] q = {b[0] / b[3], b[1] / b[3], b[2] / b[3]};
        float[] d = {q[0] - p[0], q[1] - p[1], q[2] - p[2]};
        float l = (float) Math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]);
        return new float[][] {p, {d[0] / l, d[1] / l, d[2] / l}};
    }

    /** The place on the ground under a screen point (game units), or null if the line misses the ground. */
    public Coord groundAt(float sx, float sy) {
        float[][] r = ray(sx, sy);
        float[] p = r[0], d = r[1];
        /* walk along the line until it goes under the ground, then narrow down */
        float t = 0, step = 2;
        float prev = Float.NaN;
        for (int i = 0; i < 6000; i++) {
            float x = p[0] + d[0] * t, y = p[1] + d[1] * t, z = p[2] + d[2] * t;
            float above = z - height(x, -y);
            if (above <= 0 && !Float.isNaN(prev)) {
                float lo = t - step, hi = t;
                for (int k = 0; k < 20; k++) {
                    float mid = (lo + hi) / 2;
                    float zz = p[2] + d[2] * mid - height(p[0] + d[0] * mid, -(p[1] + d[1] * mid));
                    if (zz > 0)
                        lo = mid;
                    else
                        hi = mid;
                }
                return new Coord(Math.round(p[0] + d[0] * hi), Math.round(-(p[1] + d[1] * hi)));
            }
            prev = above;
            t += step;
        }
        return null;
    }

    /* ---------------------------------------------------------------- what to draw */

    /** A model part to draw: vertices, the triangles of one mesh, its material, and where it goes. */
    public static final class Part {
        public final Model.Geom geom;
        public final short[] idx;
        public final Model.Mat mat;
        /** The resource the material is from (where "this resource's texture" is). */
        public final Res matRes;
        public final float[] xf;
        public final long gob;
        /** Which part of the object it is (its mesh's id, -1 if none): a click says which part it hit (a house's door). */
        public int partId = -1;

        Part(Model.Geom geom, short[] idx, Model.Mat mat, Res matRes, float[] xf, long gob) {
            this.geom = geom;
            this.idx = idx;
            this.mat = mat;
            this.matRes = matRes;
            this.xf = xf;
            this.gob = gob;
        }

        Part id(int id) {
            partId = id;
            return this;
        }
    }

    /** A piece of ground: CHUNK x CHUNK tiles as a height mesh, painted with the 2D map's picture of them. */
    public static final class Ground {
        public final int kx, ky;
        public final Model.Geom geom;
        public final short[] idx;
        /** What its picture depends on ({@link MapPainter#chunkStamp}); a new value means paint it again. */
        public final long stamp;

        /** Its cliffs' rock walls (drawn like objects' parts). */
        public List<Part> cliffs = java.util.Collections.emptyList();
        /** Whether everything it is made from was here (else it is made again when more arrives), and when it was made. */
        boolean complete = true;
        int gen;

        Ground(int kx, int ky, Model.Geom geom, short[] idx, long stamp) {
            this.kx = kx;
            this.ky = ky;
            this.geom = geom;
            this.idx = idx;
            this.stamp = stamp;
        }

        /** A key for its picture, the same as the 2D painter's. */
        public Long key() {
            return ((long) kx << 32) | (ky & 0xffffffffL);
        }
    }

    /**
     * Keeps track, for a renderer, of which ground pictures it has painted and from what: one is painted again when
     * its map changes, or when it was painted while textures were still missing and more have arrived since.
     */
    public static final class Painted {
        private final Map<Long, long[]> done = new HashMap<Long, long[]>();

        /** Pictures painted while textures were missing are painted again at most this often (milliseconds). */
        public long retry = 2000;

        public boolean needs(Ground g, int generation) {
            long[] d = done.get(g.key());
            if (d == null || d[0] != g.stamp)
                return true;
            return d[1] == 0 && d[2] != generation && System.currentTimeMillis() - d[3] >= retry;
        }

        public void painted(Ground g, boolean complete, int generation) {
            done.put(g.key(), new long[] {g.stamp, complete ? 1 : 0, generation, System.currentTimeMillis()});
        }

        public void forget(Long key) {
            done.remove(key);
        }

        public void clear() {
            done.clear();
        }
    }

    public static final class Frame {
        public float[] view, proj, vp;
        /** Towards the sun (GL space, length one), and how much light comes from it and from all around. */
        public final float[] sun = {-0.36f, -0.48f, 0.80f};
        public float ambient = 0.55f, diffuse = 0.6f;
        public final List<Ground> ground = new ArrayList<Ground>();
        public final List<Part> solid = new ArrayList<Part>(), late = new ArrayList<Part>();
        /** Objects whose models aren't here yet (game units and id): shown as markers. */
        public final List<World.Gob> waiting = new ArrayList<World.Gob>();
        /** Every object drawn and where (GL space: x, y, z of its foot, and the top of its model), for effects. */
        public final List<Object[]> spots = new ArrayList<Object[]>();
        /** Ground detail: pixels per tile in the ground pictures. */
        public int det;
    }

    /** Where each object's model is (its matrix and model-space bounds), for tapping. */
    private Map<Long, float[][]> placed = new HashMap<Long, float[][]>();
    /** The last frame's placements (built on the drawing thread, read when tapping). */
    private volatile Map<Long, float[][]> lastPlaced = new HashMap<Long, float[][]>();
    private volatile Map<Long, List<Part>> lastParts = new HashMap<Long, List<Part>>();
    /** The last frame's camera, for tapping from another thread. */
    private volatile float[] lastIvp = M4.id(), lastVp = M4.id();
    private final Map<Long, Ground> grounds = new LinkedHashMap<Long, Ground>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Ground> e) {
            return size() > 200;
        }
    };
    private final Map<String, Object[]> plantCache = new LinkedHashMap<String, Object[]>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Object[]> e) {
            return size() > 2000;
        }
    };
    /** Ground detail (pixels per tile) for the ground pictures. */
    public int groundDetail = 32;

    /** Lists everything to draw now, with the camera on (cx, cy). */
    public Frame build(long player, long now) {
        updateCamera();
        Frame f = new Frame();
        f.view = view;
        f.proj = proj;
        f.vp = vp;
        f.det = groundDetail;
        ground(f);
        placed = new HashMap<Long, float[][]>();
        for (World.Gob g : world.gobs()) {
            double[] p = g.pos(now);
            float z = height(p[0], p[1]) + g.zoff;
            float[] xf = M4.mul(M4.xlate((float) p[0], (float) -p[1], z), M4.rot(0, 0, 1, (float) -g.angle));
            if (!visible(p[0], p[1], z))
                continue;
            if (!object(f, g, xf, p, now))
                f.waiting.add(g);
            float[][] pl = placed.get(g.id);
            f.spots.add(new Object[] {g, new float[] {(float) p[0], (float) -p[1], z, pl == null || pl.length < 2 || pl[1].length < 6 ? 10 : pl[1][5]}});
        }
        /* a thing being placed (building): drawn where it would go, not tappable */
        World.Gob gh = ghost;
        if (gh != null && gh.rc != null) {
            float gz = height(gh.rc.x, gh.rc.y);
            float[] gxf = M4.mul(M4.xlate(gh.rc.x, -gh.rc.y, gz), M4.rot(0, 0, 1, (float) -gh.angle));
            object(f, gh, gxf, new double[] {gh.rc.x, gh.rc.y}, now);
            placed.remove(gh.id);
        }
        if (animated.size() > 0 && (now / 1000) % 10 == 0)
            animated.keySet().retainAll(placed.keySet());
        Map<Long, List<Part>> byGob = new HashMap<Long, List<Part>>();
        for (List<Part> l : java.util.Arrays.asList(f.solid, f.late))
            for (Part p : l) {
                List<Part> x = byGob.get(p.gob);
                if (x == null)
                    byGob.put(p.gob, x = new ArrayList<Part>());
                x.add(p);
            }
        lastParts = byGob;
        lastPlaced = placed;
        lastVp = vp;
        lastIvp = ivp;
        return f;
    }

    /** Whether a place is near enough the view to be worth drawing. */
    private boolean visible(double gx, double gy, float z) {
        float[] s = toScreen(gx, gy, z);
        float m = Math.max(w, h) * 0.6f;
        return s[0] > -m && s[0] < w + m && s[1] > -m && s[1] < h + m * 1.5f;
    }

    /** The resource behind a resource id, or null while it's on its way. */
    private Res res(int id) {
        String n = world.resName(id);
        return n == null ? null : looks.get(n, world.resVersion(id));
    }

    /** Adds an object's parts; false if its model isn't here yet. */
    private boolean object(Frame f, World.Gob g, float[] xf, double[] p, long now) {
        Res r = res(g.resId);
        if (r == null)
            return false;
        if (g.composite)
            return composite(f, g, r, xf, now);
        Model m = Model.of(r);
        if (m == null)
            return false;
        float[] bounds = m.bounds.clone();
        switch (m.sprite) {
            case TREE: {
                float s = g.sdt != null && g.sdt.length > 0 ? (g.sdt[0] & 0xff) / 100f : 1;
                float[] sx = s == 1 ? xf : M4.mul(xf, M4.scale(s, s, s));
                for (Model.Mesh me : m.staticMeshes(0xffff0000))
                    add(f, new Part(m.geom(), me.idx, me.mat, r, sx, g.id).id(me.id));
                for (int i = 0; i < 6; i++)
                    bounds[i] *= s;
                break;
            }
            case PLANT: {
                int stage = g.sdt != null && g.sdt.length > 0 ? g.sdt[0] & 0xff : 0;
                for (Object[] pm : plant(g, r, m, stage, p))
                    add(f, new Part((Model.Geom) pm[0], (short[]) pm[1], (Model.Mat) pm[2], r, xf, g.id));
                bounds = new float[] {-22, -22, 0, 22, 22, Math.max(4, m.bounds[5])};
                break;
            }
            default: {
                int fl = Model.spriteFlags(g.sdt);
                /* a thing with a skeleton and its own animations (a gate opening, a door): its sprite data chooses
                 * which play, as the desktop's SkelSprite */
                Model.Geom geom = m.geom();
                if (m.skel != null && !m.anims.isEmpty() && m.bones != null && animate)
                    geom = skelSprite(g, m, fl, now);
                for (Model.Mesh me : m.staticMeshes(fl))
                    add(f, new Part(geom, me.idx, me.mat, r, xf, g.id).id(me.id));
                for (Model.Link l : m.links) {
                    Res mr = looks.get(l.mesh, l.meshVer), tr = looks.get(l.mat, l.matVer);
                    Model mm = Model.of(mr), tm = Model.of(tr);
                    if (mm == null || tm == null)
                        continue;
                    Model.Mesh me = null;
                    for (Model.Mesh x : mm.meshes)
                        if (l.meshId < 0 || x.id == l.meshId) {
                            me = x;
                            break;
                        }
                    Model.Mat ma = null;
                    for (Model.Mat x : tm.mats.values())
                        if (l.matId < 0 || x.id == l.matId) {
                            ma = x;
                            break;
                        }
                    if (me != null && ma != null) {
                        add(f, new Part(mm.geom(), me.idx, ma, tr, xf, g.id).id(me.id));
                        for (int i = 0; i < 3; i++) {
                            bounds[i] = Math.min(bounds[i], mm.bounds[i]);
                            bounds[i + 3] = Math.max(bounds[i + 3], mm.bounds[i + 3]);
                        }
                    }
                }
                break;
            }
        }
        placed.put(g.id, new float[][] {xf, bounds});
        return true;
    }

    private static void add(Frame f, Part p) {
        if (p.mat == null)
            return;
        (p.mat.late ? f.late : f.solid).add(p);
    }

    /**
     * A crop: at its growth stage, many small plants scattered over the field square (the number the crop's own code
     * gives), each turned at random, one of the stage's variants each, standing on the ground. As the game's plant
     * library does it, with the same random numbers (seeded by the object's id).
     */
    private List<Object[]> plant(World.Gob g, Res r, Model m, int stage, double[] p) {
        String key = g.id + "/" + r.name + "/" + stage + "/" + g.rc;
        Object[] c = plantCache.get(key);
        if (c != null) {
            @SuppressWarnings("unchecked")
            List<Object[]> l = (List<Object[]>) c[0];
            return l;
        }
        List<Integer> refs = new ArrayList<Integer>();
        for (Model.Mesh me : m.meshes)
            if (me.id == stage && me.mat != null && !refs.contains(me.ref))
                refs.add(me.ref);
        List<Object[]> out = new ArrayList<Object[]>();
        if (refs.isEmpty()) {
            plantCache.put(key, new Object[] {out});
            return out;
        }
        Random rnd = new Random(g.id);
        float base = height(g.rc.x, g.rc.y);
        Map<Model.Mat, List<float[]>> byMat = new LinkedHashMap<Model.Mat, List<float[]>>();
        Map<Model.Mat, List<Short>> idxByMat = new HashMap<Model.Mat, List<Short>>();
        float[] P = m.geom().pos, N = m.geom().nrm, U = m.geom().uv;
        for (int i = 0; i < m.plants; i++) {
            float ox = rnd.nextFloat() * 44 - 22, oy = rnd.nextFloat() * 44 - 22;
            float oz = height(g.rc.x + ox, g.rc.y + oy) - base;
            double a = rnd.nextDouble() * Math.PI * 2;
            float s = (float) Math.sin(a), co = (float) Math.cos(a);
            int ref = refs.get(rnd.nextInt(refs.size()));
            for (Model.Mesh me : m.meshes) {
                if (me.ref != ref || me.id != stage || me.mat == null)
                    continue;
                List<float[]> vs = byMat.get(me.mat);
                if (vs == null) {
                    byMat.put(me.mat, vs = new ArrayList<float[]>());
                    idxByMat.put(me.mat, new ArrayList<Short>());
                }
                List<Short> is = idxByMat.get(me.mat);
                Map<Integer, Integer> remap = new HashMap<Integer, Integer>();
                for (short sv : me.idx) {
                    int v = sv & 0xffff;
                    Integer nvx = remap.get(v);
                    if (nvx == null) {
                        float x = P[v * 3], y = P[v * 3 + 1], z = P[v * 3 + 2];
                        float nx = N[v * 3], ny = N[v * 3 + 1], nz = N[v * 3 + 2];
                        vs.add(new float[] {x * co - y * s + ox, (y * co + x * s) - oy, z + oz, nx * co - ny * s, ny * co + nx * s, nz,
                            U[v * 2], U[v * 2 + 1]});
                        nvx = vs.size() - 1;
                        remap.put(v, nvx);
                    }
                    is.add((short) (int) nvx);
                }
            }
        }
        for (Map.Entry<Model.Mat, List<float[]>> e : byMat.entrySet()) {
            List<float[]> vs = e.getValue();
            if (vs.size() > 65535)
                continue;
            float[] pos = new float[vs.size() * 3], nrm = new float[vs.size() * 3], uv = new float[vs.size() * 2];
            for (int i = 0; i < vs.size(); i++) {
                float[] v = vs.get(i);
                System.arraycopy(v, 0, pos, i * 3, 3);
                System.arraycopy(v, 3, nrm, i * 3, 3);
                System.arraycopy(v, 6, uv, i * 2, 2);
            }
            List<Short> is = idxByMat.get(e.getKey());
            short[] idx = new short[is.size()];
            for (int i = 0; i < idx.length; i++)
                idx[i] = is.get(i);
            out.add(new Object[] {new Model.Geom(vs.size(), pos, nrm, uv), idx, e.getKey()});
        }
        plantCache.put(key, new Object[] {out});
        return out;
    }

    /** An animated object's state: its pose, the animations playing, and its moved vertices. */
    static final class Animated {
        Model base;
        List<int[]> poses;
        int poseSeq = -1;
        boolean posesReady;
        final List<Pose.Playing> playing = new ArrayList<Pose.Playing>();
        Pose pose;
        long last;
        final Map<Model, Model.Geom> skinned = new HashMap<Model, Model.Geom>();
        /** While climbing: how far the body has moved (model space: forward and up). */
        float[] lift;
        /** A one-off move playing (a swing), and how long it must at least last; which one it was. */
        List<Pose.Playing> once;
        float onceLeft;
        int onceCount;
        /** The pose being eased away from (after a change), and how much of it is left (1 to 0). */
        float[][][] old;
        float oldLeft;
        /** A skeleton sprite's flags (which of its animations play). */
        int mask;
    }

    /** A skeleton sprite's moved vertices: its pose from the animations its flags choose, played on. */
    private Model.Geom skelSprite(World.Gob g, Model m, int fl, long now) {
        Animated a = animated.get(g.id);
        if (a == null || a.base != m) {
            animated.put(g.id, a = new Animated());
            a.base = m;
            a.pose = new Pose(m);
            a.last = now;
            a.mask = ~fl;
        }
        if (a.mask != fl) {
            a.mask = fl;
            a.playing.clear();
            Pose.select(m, fl, a.playing);
        }
        float dt = Math.max(0, Math.min(0.5f, (now - a.last) / 1000f));
        a.last = now;
        a.pose.reset();
        for (Pose.Playing p : a.playing) {
            p.tick(dt, 0);
            a.pose.apply(p.anim, p.time);
        }
        a.pose.build();
        Model.Geom out = a.pose.skin(m, rest(m), a.skinned.get(m));
        a.skinned.put(m, out);
        return out;
    }

    /** How long poses take to ease into each other (seconds), as the desktop's. */
    static final float IPOLLEN = 0.2f;

    private final Map<Long, Animated> animated = new HashMap<Long, Animated>();
    private final Map<Model, Pose> restPoses = new java.util.WeakHashMap<Model, Pose>();
    /** A thing being placed, to draw (id -1), or null. */
    public volatile World.Gob ghost;

    /** Animations on (false: everything stands in its resting pose). */
    public boolean animate = true;

    private Pose rest(Model m) {
        Pose p = restPoses.get(m);
        if (p == null)
            restPoses.put(m, p = new Pose(m));
        return p;
    }

    /** How fast an object walks (units per second), for animations made for a walking speed. */
    static double speed(World.Gob g) {
        if (g.ls == null || g.lc <= 0)
            return 0;
        return Math.hypot(g.lt.x - g.ls.x, g.lt.y - g.ls.y) / (g.lc * 0.06) * 0.9;
    }

    /** Brings an object's pose up to now: the server's chosen animations, played on from where they were. */
    private Pose pose(World.Gob g, Model bm, long now) {
        Animated a = animated.get(g.id);
        if (a == null || a.base != bm) {
            animated.put(g.id, a = new Animated());
            a.base = bm;
            a.pose = new Pose(bm);
            a.last = now;
        }
        boolean changed = a.poseSeq != g.poseSeq || a.poses != g.poses;
        if (changed || !a.posesReady) {
            if (changed && a.posesReady) {
                /* ease from where it is now into the new poses */
                a.old = a.pose.snapshot();
                a.oldLeft = 1;
            }
            a.poseSeq = g.poseSeq;
            a.poses = g.poses;
            a.playing.clear();
            a.posesReady = true;
            for (int[] pr : g.poses) {
                Model pm = Model.of(res(pr[0]));
                if (pm == null) {
                    if (res(pr[0]) == null)
                        a.posesReady = false; /* still on its way: try again next frame */
                    continue;
                }
                int mask = 0;
                for (int i = 1; i < pr.length && i < 5; i++)
                    mask |= pr[i] << ((i - 1) * 8);
                Pose.select(pm, pr.length > 1 ? mask : 0, a.playing);
            }
        }
        if (a.onceCount != g.tposeCount) {
            /* a one-off move: all its animations played once from the start, for at least its time */
            List<Pose.Playing> once = new ArrayList<Pose.Playing>();
            boolean ready = true;
            for (int[] pr : g.tposes) {
                Model pm = Model.of(res(pr[0]));
                if (pm == null) {
                    if (res(pr[0]) == null)
                        ready = false;
                    continue;
                }
                for (Model.Anim an : pm.anims) {
                    Pose.Playing p = new Pose.Playing(an);
                    p.mode = 0;
                    once.add(p);
                }
            }
            if (ready) {
                a.onceCount = g.tposeCount;
                if (!once.isEmpty()) {
                    a.old = a.pose.snapshot();
                    a.oldLeft = 1;
                    a.once = once;
                    a.onceLeft = g.ttime;
                }
            }
        }
        float dt = Math.max(0, Math.min(0.5f, (now - a.last) / 1000f));
        a.last = now;
        double sp = speed(g);
        a.pose.reset();
        a.lift = null;
        if (animate && !climb(g, a, now)) {
            if (a.once != null) {
                boolean done = (a.onceLeft -= dt) < 0;
                for (Pose.Playing p : a.once) {
                    p.tick(dt, 0);
                    a.pose.apply(p.anim, p.time);
                    if (!Pose.done(p))
                        done = false;
                }
                if (done) {
                    /* the move is over: ease back into the usual poses */
                    a.once = null;
                    a.old = a.pose.snapshot();
                    a.oldLeft = 1;
                }
            } else {
                for (Pose.Playing p : a.playing) {
                    p.tick(dt, sp);
                    a.pose.apply(p.anim, p.time);
                }
            }
            if (a.oldLeft > 0) {
                a.pose.blend(a.old, a.oldLeft);
                if ((a.oldLeft -= dt / IPOLLEN) <= 0) {
                    a.oldLeft = 0;
                    a.old = null;
                }
            }
        }
        a.pose.build();
        return a.pose;
    }

    /**
     * Climbing (an effect the server puts on you, "gfx/fx/climb-..."): its own animations take over the pose (a
     * start, a climb that repeats, an end), and the body rises by the climb's height and moves a tile forward as it
     * goes, as the game's climbing code does. True if climbing.
     */
    private boolean climb(World.Gob g, Animated a, long now) {
        for (Object[] ov : g.overlays.values()) {
            String n = world.resName((Integer) ov[0]);
            if (n == null || !n.startsWith("gfx/fx/climb"))
                continue;
            Model cm = Model.of(res((Integer) ov[0]));
            if (cm == null || cm.anims.isEmpty())
                return false;
            byte[] sdt = (byte[]) ov[1];
            int dz = sdt.length >= 2 ? (short) ((sdt[0] & 0xff) | ((sdt[1] & 0xff) << 8)) : 0;
            float tt = sdt.length >= 4 ? (((sdt[2] & 0xff) | ((sdt[3] & 0xff) << 8)) * 0.3f) : 3;
            float t = (now - (Long) ov[2]) / 1000f;
            List<Model.Anim> an = new ArrayList<Model.Anim>(cm.anims);
            java.util.Collections.sort(an, (x, y) -> x.id - y.id);
            Model.Anim use;
            float at;
            if (an.size() >= 3) {
                Model.Anim beg = an.get(0), mid = an.get(1), end = an.get(2);
                float ct = Math.max(0.1f, tt - beg.len - end.len);
                if (t < beg.len) {
                    use = beg;
                    at = t;
                } else if (t < beg.len + ct) {
                    use = mid;
                    at = mid.len > 0 ? (t - beg.len) % mid.len : 0;
                } else {
                    use = end;
                    at = Math.min(end.len, t - beg.len - ct);
                }
            } else {
                use = an.get(0);
                at = Math.min(use.len, t);
            }
            a.pose.apply(use, at);
            float k = Math.max(0, Math.min(1, t / Math.max(0.1f, tt)));
            a.lift = new float[] {11 * k, 0, dz * k};
            return true;
        }
        return false;
    }

    /**
     * A person or creature: a skeleton (the base resource), models painted with the materials of their texture
     * resources and moved with the skeleton's pose, and things held or worn at bones.
     */
    private boolean composite(Frame f, World.Gob g, Res base, float[] xf, long now) {
        Model bm = Model.of(base);
        boolean any = false;
        float[] bounds = null;
        Pose pose = bm != null && bm.skel != null ? pose(g, bm, now) : null;
        Pose rest = pose == null ? null : rest(bm);
        Animated an = pose == null ? null : animated.get(g.id);
        if (an != null && an.lift != null)
            xf = M4.mul(xf, M4.xlate(an.lift[0], an.lift[1], an.lift[2]));
        for (World.Mod md : g.mods) {
            Res mr = res(md.res);
            Model mm = Model.of(mr);
            if (mm == null || mm.meshes.isEmpty())
                continue;
            Model.Mesh me = mm.meshes.get(0);
            Model.Geom geom = mm.geom();
            if (pose != null && mm.bones != null) {
                Model.Geom old = an.skinned.get(mm);
                geom = pose.skin(mm, rest, old);
                an.skinned.put(mm, geom);
            }
            for (int t : md.tex) {
                Res tr = res(t);
                Model tm = Model.of(tr);
                if (tm == null)
                    continue;
                for (Model.Mat ma : sorted(tm.mats))
                    add(f, new Part(geom, me.idx, ma, tr, xf, g.id).id(me.id));
                any = true;
            }
            bounds = grow(bounds, mm.bounds);
        }
        if (pose != null) {
            float[][] mats = null;
            for (World.Equ e : g.equ) {
                if (e.type != 0)
                    continue;
                Res er = res(e.res);
                Model em = Model.of(er);
                if (em == null)
                    continue;
                if (mats == null) {
                    mats = new float[pose.nb][];
                    for (int i = 0; i < pose.nb; i++)
                        mats[i] = pose.bone(i);
                }
                float[] at = attach(bm, mats, em, e.at);
                if (at == null)
                    continue;
                float[] exf = M4.mul(M4.mul(xf, at), M4.xlate(e.off[0], e.off[1], e.off[2]));
                for (Model.Mesh me : em.staticMeshes(0xffff0000))
                    add(f, new Part(em.geom(), me.idx, me.mat, er, exf, g.id).id(me.id));
            }
        }
        if (bounds == null)
            bounds = new float[] {-4, -4, 0, 4, 4, 16};
        placed.put(g.id, new float[][] {xf, bounds});
        return any;
    }

    private static List<Model.Mat> sorted(Map<Integer, Model.Mat> m) {
        List<Integer> ids = new ArrayList<Integer>(m.keySet());
        java.util.Collections.sort(ids);
        List<Model.Mat> l = new ArrayList<Model.Mat>();
        for (int i : ids)
            l.add(m.get(i));
        return l;
    }

    static float[] grow(float[] a, float[] b) {
        if (a == null)
            return b.clone();
        float[] r = a.clone();
        for (int i = 0; i < 3; i++) {
            r[i] = Math.min(r[i], b[i]);
            r[i + 3] = Math.max(r[i + 3], b[i + 3]);
        }
        return r;
    }

    /** Each bone's matrix in the skeleton's resting pose (its place and turn from its parents). */
    static float[][] restPose(Model m) {
        float[][] r = new float[m.skel.length][];
        for (Model.Bone b : m.skel) {
            float[] local = M4.mul(M4.xlate(b.pos[0], b.pos[1], b.pos[2]), M4.rot(b.rax[0], b.rax[1], b.rax[2], b.rang));
            r[b.idx] = b.parent < 0 ? local : M4.mul(r[b.parent], local);
        }
        return r;
    }

    /** Where a thing attaches: its own attachment program for that name if it has one, else the skeleton's bone. */
    static float[] attach(Model skel, float[][] pose, Model thing, String at) {
        Model.BoneOff bo = thing.boneOffs.get(at);
        if (bo == null) {
            int b = skel.bone(at);
            return b < 0 ? null : pose[b];
        }
        float[] m = M4.id();
        for (Object[] op : bo.prog) {
            int k = (Integer) op[0];
            if (k == 0) {
                m = M4.mul(m, M4.xlate((Float) op[1], (Float) op[2], (Float) op[3]));
            } else if (k == 1) {
                float ax = (Float) op[2], ay = (Float) op[3], az = (Float) op[4];
                float l = (float) Math.sqrt(ax * ax + ay * ay + az * az);
                if (l > 0)
                    m = M4.mul(m, M4.rot(ax / l, ay / l, az / l, (Float) op[1]));
            } else if (k == 2) {
                int b = skel.bone((String) op[1]);
                if (b < 0)
                    return null;
                m = M4.mul(m, pose[b]);
            }
            /* 3 (turn to point from one bone to another): left as it is in the resting pose */
        }
        return m;
    }

    /* ---------------------------------------------------------------- the ground */

    private void ground(Frame f) {
        /* the ground under the screen's corners, and a margin */
        double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
        float cz = height(cx, cy);
        for (int[] c : new int[][] {{0, 0}, {w, 0}, {0, h}, {w, h}, {w / 2, h / 2}}) {
            float[][] r = ray(c[0], c[1]);
            for (float zz : new float[] {cz - 60, cz + 60}) {
                if (Math.abs(r[1][2]) < 1e-4)
                    continue;
                float t = (zz - r[0][2]) / r[1][2];
                double gx = r[0][0] + r[1][0] * t, gy = -(r[0][1] + r[1][1] * t);
                x0 = Math.min(x0, gx);
                y0 = Math.min(y0, gy);
                x1 = Math.max(x1, gx);
                y1 = Math.max(y1, gy);
            }
        }
        if (x0 > x1)
            return;
        int c = MapPainter.CHUNK;
        int kx0 = Math.floorDiv((int) Math.floor(x0 / World.TILE) - 2, c), kx1 = Math.floorDiv((int) Math.ceil(x1 / World.TILE) + 2, c);
        int ky0 = Math.floorDiv((int) Math.floor(y0 / World.TILE) - 2, c), ky1 = Math.floorDiv((int) Math.ceil(y1 / World.TILE) + 2, c);
        if ((long) (kx1 - kx0 + 1) * (ky1 - ky0 + 1) > 400)
            return; /* zoomed out too far to be sensible */
        for (int ky = ky0; ky <= ky1; ky++)
            for (int kx = kx0; kx <= kx1; kx++) {
                long stamp = painter.chunkStamp(world, kx, ky, f.det);
                if (stamp == 0)
                    continue;
                Long key = ((long) kx << 32) | (ky & 0xffffffffL);
                Ground gr = grounds.get(key);
                if (gr == null || gr.stamp != stamp || (!gr.complete && gr.gen != looks.generation))
                    grounds.put(key, gr = groundMesh(kx, ky, stamp));
                f.ground.add(gr);
                f.solid.addAll(gr.cliffs);
                f.solid.addAll(walls(key, kx, ky, stamp));
            }
    }

    /* ---------------------------------------------------------------- mine walls */

    /** A chunk's mine walls, and what they were made from (made again if a cave's look was still on its way). */
    private static final class Walls {
        long stamp;
        int gen;
        boolean complete;
        List<Part> parts;
    }

    private final Map<Long, Walls> walls = new LinkedHashMap<Long, Walls>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Walls> e) {
            return size() > 200;
        }
    };

    /** For each tile type: its wall height if it is a cave floor (a mine's), 0 if not, -1 while unknown. */
    private final Map<String, Integer> caveHeights = new HashMap<String, Integer>();

    /** A tile resource's wall height if it is a cave ("haven/resutil/CaveTile", as the mines' tiles are), else 0. */
    static int caveHeight(Res r) {
        List<byte[]> code = r.raw.get("code");
        if (code == null)
            return 0;
        byte[] pat = "haven/resutil/CaveTile".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        for (byte[] c : code) {
            if (indexOf(c, pat, 0) < 0)
                continue;
            /* new CaveTile(id, set, h, tex): "bipush h; aload_3; invokespecial" */
            for (int i = 0; i + 3 < c.length; i++)
                if ((c[i] & 0xff) == 0x10 && (c[i + 2] & 0xff) == 0x2d && (c[i + 3] & 0xff) == 0xb7 && c[i + 1] > 0)
                    return c[i + 1];
            return 25;
        }
        return 0;
    }

    private static int indexOf(byte[] b, byte[] p, int from) {
        outer:
        for (int i = from; i + p.length <= b.length; i++) {
            for (int j = 0; j < p.length; j++)
                if (b[i + j] != p[j])
                    continue outer;
            return i;
        }
        return -1;
    }

    private Res tileLook(int t) {
        String n = world.tileset(t);
        return n == null ? null : looks.get(n, world.tilesetVersion(t));
    }

    /** -1 unknown (on its way), 0 not a cave, else the wall height. */
    private int cave(int t) {
        String n = world.tileset(t);
        if (n == null)
            return 0;
        Integer h = caveHeights.get(n);
        if (h != null)
            return h;
        Res r = tileLook(t);
        if (r == null)
            return looks.failure(n) != null ? 0 : -1;
        caveHeights.put(n, h = caveHeight(r));
        return h;
    }

    private static final int[] WDX = {-1, 0, 1, 0}, WDY = {0, -1, 0, 1};
    /* each side's wall: from corner (x+a, y+b) to (x+c, y+d), and which way it faces (GL space, y turned round) */
    private static final int[][] WEDGE = {{0, 1, 0, 0}, {0, 0, 1, 0}, {1, 0, 1, 1}, {1, 1, 0, 1}};
    private static final float[][] WNRM = {{1, 0, 0}, {0, 1, 0}, {-1, 0, 0}, {0, -1, 0}};

    /**
     * A chunk's mine walls, as the desktop's CaveTile makes them: where a tile that isn't a cave floor borders a cave
     * floor of a lower tile number, a wall stands on that edge, the cave's height tall, painted with the cave tile's
     * picture.
     */
    private List<Part> walls(Long key, int kx, int ky, long stamp) {
        Walls w = walls.get(key);
        int gen = looks.generation;
        if (w != null && w.stamp == stamp && (w.complete || w.gen == gen))
            return w.parts;
        if (w == null)
            walls.put(key, w = new Walls());
        w.stamp = stamp;
        w.gen = gen;
        w.complete = true;
        w.parts = new ArrayList<Part>();
        MapPainter.Tiles ts = new MapPainter.Tiles(world);
        int c = MapPainter.CHUNK, tx0 = kx * c, ty0 = ky * c;
        List<int[]> quads = new ArrayList<int[]>();
        for (int y = 0; y < c; y++)
            for (int x = 0; x < c; x++) {
                int tx = tx0 + x, ty = ty0 + y, t = ts.num(tx, ty);
                if (t < 0)
                    continue;
                for (int o = 0; o < 4; o++) {
                    int n = ts.num(tx + WDX[o], ty + WDY[o]);
                    if (n < 0 || n >= t)
                        continue;
                    int hn = cave(n);
                    if (hn < 0) {
                        w.complete = false;
                        continue;
                    }
                    if (hn == 0)
                        continue;
                    int ht = cave(t);
                    if (ht < 0) {
                        w.complete = false;
                        continue;
                    }
                    if (ht > 0)
                        continue;
                    quads.add(new int[] {n, tx, ty, o, hn});
                }
            }
        if (quads.isEmpty())
            return w.parts;
        /* one mesh per cave kind */
        Map<Integer, List<int[]>> groups = new LinkedHashMap<Integer, List<int[]>>();
        for (int[] q : quads) {
            List<int[]> l = groups.get(q[0]);
            if (l == null)
                groups.put(q[0], l = new ArrayList<int[]>());
            l.add(q);
        }
        for (Map.Entry<Integer, List<int[]>> e : groups.entrySet()) {
            Res r = tileLook(e.getKey());
            Res.Image img = r == null ? null : r.image();
            if (img == null)
                continue;
            List<int[]> l = e.getValue();
            int nv = l.size() * 4;
            float[] pos = new float[nv * 3], nrm = new float[nv * 3], uv = new float[nv * 2];
            short[] idx = new short[l.size() * 6];
            int v = 0, k = 0;
            for (int[] q : l) {
                int tx = q[1], ty = q[2], o = q[3], h = q[4];
                int[] ed = WEDGE[o];
                int ax = tx + ed[0], ay = ty + ed[1], bx = tx + ed[2], by = ty + ed[3];
                float za = tileZ(ax, ay), zb = tileZ(bx, by);
                float[][] pts = {{ax, ay, za}, {bx, by, zb}, {bx, by, zb + h}, {ax, ay, za + h}};
                float[][] tc = {{0, 1}, {1, 1}, {1, 0}, {0, 0}};
                for (int i = 0; i < 4; i++) {
                    pos[(v + i) * 3] = pts[i][0] * World.TILE;
                    pos[(v + i) * 3 + 1] = -pts[i][1] * World.TILE;
                    pos[(v + i) * 3 + 2] = pts[i][2];
                    System.arraycopy(WNRM[o], 0, nrm, (v + i) * 3, 3);
                    uv[(v + i) * 2] = tc[i][0];
                    uv[(v + i) * 2 + 1] = tc[i][1];
                }
                idx[k++] = (short) v;
                idx[k++] = (short) (v + 2);
                idx[k++] = (short) (v + 3);
                idx[k++] = (short) v;
                idx[k++] = (short) (v + 1);
                idx[k++] = (short) (v + 2);
                v += 4;
            }
            Model.Mat mat = new Model.Mat(-1);
            mat.tex = new Model.TexRef(null, 0, img.id);
            mat.noCull = true;
            mat.clip = false;
            w.parts.add(new Part(new Model.Geom(nv, pos, nrm, uv), idx, mat, r, M4.id(), 0));
        }
        return w.parts;
    }

    /* ---------------------------------------------------------------- cliffs */

    static final String[] RIDGE_WALLS = {"gfx/tiles/ridges/soil1", "gfx/tiles/ridges/soil-cl1", "gfx/tiles/ridges/soil-cr1"};

    /** For each tile type: its cliff break height if it is ridge ground (the desktop's RidgeTile), 0 if not, -1 unknown. */
    private final Map<String, Integer> ridgeBreaks = new HashMap<String, Integer>();

    /** A tile resource's cliff break height: tiles whose code is a "gfx/tiles/ridges/..." factory break at 12. */
    static int ridgeBreak(Res r) {
        List<byte[]> ce = r.raw.get("codeentry");
        if (ce == null)
            return 0;
        byte[] pat = "gfx/tiles/ridges/".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        for (byte[] c : ce)
            if (indexOf(c, pat, 0) >= 0)
                return 12;
        return 0;
    }

    private int ridgeOf(int t) {
        String n = world.tileset(t);
        if (n == null)
            return 0;
        Integer h = ridgeBreaks.get(n);
        if (h != null)
            return h;
        Res r = tileLook(t);
        if (r == null)
            return looks.failure(n) != null ? 0 : -1;
        ridgeBreaks.put(n, h = ridgeBreak(r));
        return h;
    }

    /** A chunk's ground: a height mesh (a vertex at every tile corner, texture coordinates over its picture), with
     *  cliffs cut in where ridge ground drops steeply, and their rock walls. */
    private Ground groundMesh(int kx, int ky, long stamp) {
        final int c = MapPainter.CHUNK, n = c + 1;
        final int tx0 = kx * c, ty0 = ky * c;
        final MapPainter.Tiles ts = new MapPainter.Tiles(world);
        final boolean[] complete = {true};
        /* the tiles' kinds, with a margin of one (cliffs look at their neighbours) */
        final int[][] kind = new int[c + 2][c + 2];
        for (int y = -1; y <= c; y++)
            for (int x = -1; x <= c; x++) {
                int t = ts.num(tx0 + x, ty0 + y);
                int k = t < 0 ? 0 : ridgeOf(t);
                if (k < 0) {
                    complete[0] = false;
                    k = 0;
                }
                kind[y + 1][x + 1] = k;
            }
        Ridges.Map rm = new Ridges.Map() {
            @Override
            public int z(int tx, int ty) {
                return tileZ(tx, ty);
            }

            @Override
            public boolean ridge(int tx, int ty) {
                int x = tx - tx0 + 1, y = ty - ty0 + 1;
                if (x >= 0 && y >= 0 && x < c + 2 && y < c + 2)
                    return kind[y][x] > 0;
                int t = ts.num(tx, ty);
                return t >= 0 && ridgeOf(t) > 0;
            }
        };
        float[] pos0 = new float[n * n * 3], nrm0 = new float[n * n * 3], uv0 = new float[n * n * 2];
        int[][] z = new int[n + 2][n + 2];
        for (int y = -1; y <= n; y++)
            for (int x = -1; x <= n; x++)
                z[y + 1][x + 1] = tileZ(tx0 + x, ty0 + y);
        for (int y = 0; y < n; y++)
            for (int x = 0; x < n; x++) {
                int v = y * n + x;
                pos0[v * 3] = (tx0 + x) * World.TILE;
                pos0[v * 3 + 1] = -(ty0 + y) * World.TILE;
                pos0[v * 3 + 2] = z[y + 1][x + 1];
                /* the slope from the neighbours (y turned round) */
                float dx = (z[y + 1][x + 2] - z[y + 1][x]) / (2f * World.TILE), dy = -(z[y + 2][x + 1] - z[y][x + 1]) / (2f * World.TILE);
                float l = (float) Math.sqrt(dx * dx + dy * dy + 1);
                nrm0[v * 3] = -dx / l;
                nrm0[v * 3 + 1] = -dy / l;
                nrm0[v * 3 + 2] = 1 / l;
                uv0[v * 2] = (float) x / c;
                uv0[v * 2 + 1] = (float) y / c;
            }
        /* extra vertices for cliff pieces, and the walls */
        final List<float[]> extra = new ArrayList<float[]>();
        final List<Short> idx = new ArrayList<Short>(c * c * 6);
        final List<Object[]> wallList = new ArrayList<Object[]>();
        Ridges.Out out = new Ridges.Out() {
            @Override
            public void plane(float[][] poly) {
                int first = n * n + extra.size();
                /* a flat piece: one normal for it (up-facing) */
                float[] a = poly[0], b = poly[1], d = poly[poly.length - 1];
                float ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2], vx = d[0] - a[0], vy = d[1] - a[1], vz = d[2] - a[2];
                float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
                float l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                if (l < 1e-6f) {
                    nx = 0;
                    ny = 0;
                    nz = 1;
                    l = 1;
                }
                if (nz < 0) {
                    nx = -nx;
                    ny = -ny;
                    nz = -nz;
                }
                for (float[] p : poly)
                    extra.add(new float[] {p[0], p[1], p[2], nx / l, ny / l, nz / l, (p[0] / World.TILE - tx0) / c, (-p[1] / World.TILE - ty0) / c});
                Ridges.fan(idx, first, poly.length);
            }

            @Override
            public void wall(float[] ul, float[] bl, float[] br, float[] ur, int k, float w) {
                wallList.add(new Object[] {ul.clone(), bl.clone(), br.clone(), ur.clone(), k, w});
            }
        };
        for (int y = 0; y < c; y++)
            for (int x = 0; x < c; x++) {
                int brk = kind[y + 1][x + 1];
                if (brk > 0 && Ridges.lay(rm, tx0 + x, ty0 + y, brk, out))
                    continue;
                int a = y * n + x, b = y * n + x + 1, d = (y + 1) * n + x, e = (y + 1) * n + x + 1;
                /* counter-clockwise seen from above (y is turned round) */
                idx.add((short) a);
                idx.add((short) d);
                idx.add((short) b);
                idx.add((short) b);
                idx.add((short) d);
                idx.add((short) e);
            }
        int nv = n * n + extra.size();
        float[] pos = java.util.Arrays.copyOf(pos0, nv * 3), nrm = java.util.Arrays.copyOf(nrm0, nv * 3), uv = java.util.Arrays.copyOf(uv0, nv * 2);
        for (int i = 0; i < extra.size(); i++) {
            float[] v = extra.get(i);
            int o = n * n + i;
            System.arraycopy(v, 0, pos, o * 3, 3);
            System.arraycopy(v, 3, nrm, o * 3, 3);
            uv[o * 2] = v[6];
            uv[o * 2 + 1] = v[7];
        }
        short[] ix = new short[idx.size()];
        for (int i = 0; i < ix.length; i++)
            ix[i] = idx.get(i);
        Ground g = new Ground(kx, ky, new Model.Geom(nv, pos, nrm, uv), ix, stamp);
        g.cliffs = cliffWalls(wallList, complete);
        g.complete = complete[0];
        g.gen = looks.generation;
        return g;
    }

    /** The rock walls, one mesh per wall model (straight, corners), from the cliff pieces' places. */
    private List<Part> cliffWalls(List<Object[]> walls, boolean[] complete) {
        if (walls.isEmpty())
            return java.util.Collections.emptyList();
        List<Part> parts = new ArrayList<Part>();
        for (int k = 0; k < RIDGE_WALLS.length; k++) {
            int count = 0;
            for (Object[] w : walls)
                if ((Integer) w[4] == k)
                    count++;
            if (count == 0)
                continue;
            Res r = looks.get(RIDGE_WALLS[k]);
            Model m = r == null ? null : Model.of(r);
            if (m == null || m.meshes.isEmpty()) {
                if (looks.failure(RIDGE_WALLS[k]) == null)
                    complete[0] = false;
                continue;
            }
            int nv = m.nv * count;
            if (nv > 32000)
                continue;
            float[] pos = new float[nv * 3], nrm = new float[nv * 3], uv = new float[nv * 2];
            int at = 0, inst = 0;
            int[] base = new int[count];
            for (Object[] w : walls) {
                if ((Integer) w[4] != k)
                    continue;
                base[inst++] = at;
                int nx = Ridges.makewall(m, (float[]) w[0], (float[]) w[1], (float[]) w[2], (float[]) w[3], (Float) w[5], pos, nrm, uv, at);
                at = nx == at ? at + m.nv : nx; /* a wall with no width: its vertices stay at 0, unused */
            }
            Model.Geom geom = new Model.Geom(nv, pos, nrm, uv);
            for (Model.Mesh me : m.meshes) {
                short[] ix = new short[me.idx.length * count];
                for (int i = 0; i < count; i++)
                    for (int j = 0; j < me.idx.length; j++)
                        ix[i * me.idx.length + j] = (short) (me.idx[j] + base[i]);
                Model.Mat mat = me.mat != null ? me.mat : new Model.Mat(-1);
                parts.add(new Part(geom, ix, mat, r, M4.id(), 0));
            }
        }
        return parts;
    }

    /* ---------------------------------------------------------------- textures */

    /**
     * The picture a part's material is painted with: a "tex" layer ({@link Model.Tex}) or an "image" layer
     * ({@link Res.Image}), in the material's own resource or another. Null if it has none, or while it's on its way.
     */
    public Object texture(Part p) {
        Model.TexRef t = p.mat.tex;
        if (t == null)
            return null;
        Res r = t.res == null ? p.matRes : looks.get(t.res, t.ver);
        if (r == null)
            return null;
        Model m = Model.of(r);
        if (m != null)
            return m.localTexture(r, t.id);
        return r.image(t.id);
    }

    /** Whether a part's material has a texture that isn't here yet (then it waits rather than showing bare). */
    public boolean textureMissing(Part p) {
        return p.mat.tex != null && texture(p) == null;
    }

    /* ---------------------------------------------------------------- tapping */

    /**
     * The object under a screen point, or null. First the nearest object whose triangles the line of sight goes
     * through; if none, the nearest whose box it goes through (boxes of small things made bigger, for fingers).
     */
    public World.Gob pick(float sx, float sy, long skip) {
        Hit h = hit(sx, sy, skip);
        return h == null ? null : h.gob;
    }

    /** What a tap hit: the object, which part of it (its mesh id, or -1), and where (game units). */
    public static final class Hit {
        public final World.Gob gob;
        public final int part;
        public final Coord at;

        Hit(World.Gob gob, int part, Coord at) {
            this.gob = gob;
            this.part = part;
            this.at = at;
        }
    }

    public Hit hit(float sx, float sy, long skip) {
        float[][] r = ray(sx, sy);
        long best = -1, boxBest = -1;
        int bestPart = -1;
        float[] bestAt = null;
        float bt = Float.MAX_VALUE, boxT = Float.MAX_VALUE;
        Map<Long, List<Part>> parts = lastParts;
        for (Map.Entry<Long, float[][]> e : lastPlaced.entrySet()) {
            if (e.getKey() == skip)
                continue;
            float[] inv = M4.invert(e.getValue()[0]);
            if (inv == null)
                continue;
            float[] b = e.getValue()[1].clone();
            for (int i = 0; i < 2; i++) {
                if (b[i + 3] - b[i] < 8) {
                    float m = (b[i] + b[i + 3]) / 2;
                    b[i] = m - 4;
                    b[i + 3] = m + 4;
                }
            }
            b[5] = Math.max(b[5], b[2] + 6);
            float[] p = M4.apply(inv, r[0][0], r[0][1], r[0][2], 1), d = M4.apply(inv, r[1][0], r[1][1], r[1][2], 0);
            float t = box(p, d, b);
            if (t == Float.MAX_VALUE)
                continue;
            if (t < boxT) {
                boxT = t;
                boxBest = e.getKey();
            }
            List<Part> pl = parts.get(e.getKey());
            if (pl == null)
                continue;
            for (Part pt : pl) {
                float[] pinv = M4.invert(pt.xf);
                if (pinv == null)
                    continue;
                float[] pp = M4.apply(pinv, r[0][0], r[0][1], r[0][2], 1), dd = M4.apply(pinv, r[1][0], r[1][1], r[1][2], 0);
                float th = triangles(pt.geom, pt.idx, pp, dd);
                if (th < bt) {
                    bt = th;
                    best = e.getKey();
                    bestPart = pt.partId;
                    bestAt = new float[] {r[0][0] + r[1][0] * th, r[0][1] + r[1][1] * th};
                }
            }
        }
        long id = best >= 0 ? best : boxBest;
        World.Gob g = id < 0 ? null : world.gob(id);
        if (g == null)
            return null;
        if (best < 0)
            return new Hit(g, -1, g.rc);
        /* triangles hit in a part's own space: the distance along the ray is the same in GL space (rigid moves);
           scaled trees are near enough for a click's place */
        return new Hit(g, bestPart, new Coord(Math.round(bestAt[0]), Math.round(-bestAt[1])));
    }

    /**
     * For the "use" button, which has no tap to say which part: of an object's parts that have an id (a house's door,
     * a mine's hole...), the one nearest to a place (yours), with its middle (game units). Null if none has an id.
     */
    public Hit nearestPart(long gob, double fx, double fy) {
        List<Part> pl = lastParts.get(gob);
        World.Gob g = world.gob(gob);
        if (g == null)
            return null;
        if (pl == null) {
            /* not drawn lately (the flat map is showing): its parts worked out just for this */
            long now = System.currentTimeMillis();
            double[] p = g.pos(now);
            float z = height(p[0], p[1]) + g.zoff;
            float[] xf = M4.mul(M4.xlate((float) p[0], (float) -p[1], z), M4.rot(0, 0, 1, (float) -g.angle));
            Frame tmp = new Frame();
            Map<Long, float[][]> keep = placed;
            placed = new HashMap<Long, float[][]>();
            object(tmp, g, xf, p, now);
            placed = keep;
            pl = new ArrayList<Part>(tmp.solid);
            pl.addAll(tmp.late);
        }
        Hit best = null;
        double bd = Double.MAX_VALUE;
        for (Part p : pl) {
            if (p.partId < 0)
                continue;
            double sx = 0, sy = 0;
            int n = 0;
            for (int k = 0; k < p.idx.length; k += 3) {
                int v = p.idx[k] & 0xffff;
                float[] w = M4.apply(p.xf, p.geom.pos[v * 3], p.geom.pos[v * 3 + 1], p.geom.pos[v * 3 + 2], 1);
                sx += w[0];
                sy += -w[1];
                n++;
            }
            if (n == 0)
                continue;
            sx /= n;
            sy /= n;
            double d = Math.hypot(sx - fx, sy - fy);
            if (d < bd) {
                bd = d;
                best = new Hit(g, p.partId, new Coord((int) Math.round(sx), (int) Math.round(sy)));
            }
        }
        return best;
    }

    /** Where a line first enters a box (min x, y, z, max x, y, z), or MAX_VALUE if it misses. */
    static float box(float[] p, float[] d, float[] b) {
        float t0 = -Float.MAX_VALUE, t1 = Float.MAX_VALUE;
        for (int i = 0; i < 3; i++) {
            if (Math.abs(d[i]) < 1e-9) {
                if (p[i] < b[i] || p[i] > b[i + 3])
                    return Float.MAX_VALUE;
            } else {
                float a = (b[i] - p[i]) / d[i], c = (b[i + 3] - p[i]) / d[i];
                t0 = Math.max(t0, Math.min(a, c));
                t1 = Math.min(t1, Math.max(a, c));
            }
        }
        return t0 <= t1 && t1 > 0 ? t0 : Float.MAX_VALUE;
    }

    /** Where a line first meets a mesh's triangles (either side), or MAX_VALUE. */
    static float triangles(Model.Geom g, short[] idx, float[] o, float[] d) {
        float best = Float.MAX_VALUE;
        float[] P = g.pos;
        for (int k = 0; k + 2 < idx.length; k += 3) {
            int a = (idx[k] & 0xffff) * 3, b = (idx[k + 1] & 0xffff) * 3, c = (idx[k + 2] & 0xffff) * 3;
            float e1x = P[b] - P[a], e1y = P[b + 1] - P[a + 1], e1z = P[b + 2] - P[a + 2];
            float e2x = P[c] - P[a], e2y = P[c + 1] - P[a + 1], e2z = P[c + 2] - P[a + 2];
            float px = d[1] * e2z - d[2] * e2y, py = d[2] * e2x - d[0] * e2z, pz = d[0] * e2y - d[1] * e2x;
            float det = e1x * px + e1y * py + e1z * pz;
            if (Math.abs(det) < 1e-9)
                continue;
            float inv = 1 / det;
            float tx = o[0] - P[a], ty = o[1] - P[a + 1], tz = o[2] - P[a + 2];
            float u = (tx * px + ty * py + tz * pz) * inv;
            if (u < 0 || u > 1)
                continue;
            float qx = ty * e1z - tz * e1y, qy = tz * e1x - tx * e1z, qz = tx * e1y - ty * e1x;
            float v = (d[0] * qx + d[1] * qy + d[2] * qz) * inv;
            if (v < 0 || u + v > 1)
                continue;
            float t = (e2x * qx + e2y * qy + e2z * qz) * inv;
            if (t > 0 && t < best)
                best = t;
        }
        return best;
    }

    /** The top of an object on the screen (for its name and speech), or null if it isn't drawn. */
    public float[] top(World.Gob g, long now) {
        float[][] pl = lastPlaced.get(g.id);
        double[] p = g.pos(now);
        float z = height(p[0], p[1]) + g.zoff + (pl == null ? 10 : pl[1][5]);
        return toScreen(p[0], p[1], z);
    }
}
