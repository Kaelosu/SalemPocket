/*
 *  Salem Pocket core. Licensed under the GNU Lesser General Public License, version 3 (see LGPL-3 at the project root).
 *  The formats read here are those of the Salem / Haven & Hearth client (VertexBuf, FastMesh, Material, TexR,
 *  Skeleton, RenderLink, Resource.CodeEntry), Copyright (C) 2009 Fredrik Tolf and Björn Johannessen.
 */
package salempocket.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A resource's 3D model, read from its layers the way the desktop client reads them:
 * <ul>
 * <li>"vbuf": the vertices (positions, normals, texture coordinates, and for animated models the bone weights);</li>
 * <li>"mesh": triangle lists over those vertices, each with its material, and an id and a group ("ref") that sprite
 * data chooses between (a crop's growth stage, a bush's berries);</li>
 * <li>"mat2" (and the older "mat"): materials: a texture, colours, whether its holes are cut out, culling;</li>
 * <li>"tex": the textures (a PNG, and maybe a second PNG for its transparency);</li>
 * <li>"skel", "skan", "boneoff": the skeleton, its animations, and where things attach to it;</li>
 * <li>"rlink": a link to a mesh and material in other resources;</li>
 * <li>"codeentry": the Java code some objects bring along (trees, crops); the phone can't run it, so the few kinds
 * that matter are recognised and drawn natively ({@link #sprite}).</li>
 * </ul>
 * All coordinates are as in the files: x east, y north (the map's y flipped), z up; one map tile is 11 units.
 */
public final class Model {
    /* ---------------------------------------------------------------- vertices */

    public final int nv;
    /** x, y, z per vertex. */
    public final float[] pos;
    /** Normal per vertex (x, y, z), or null. */
    public final float[] nrm;
    /** Texture coordinates per vertex (u, v), or null. */
    public final float[] uv;
    /** Bones that move the vertices: names, then per vertex `mba` bone numbers (-1 for none) and weights. */
    public final String[] bones;
    public final int mba;
    public final int[] boneIdx;
    public final float[] boneW;
    /** Bounds of the vertices: min x, y, z, max x, y, z (all zero if none). */
    public final float[] bounds = new float[6];

    /* ---------------------------------------------------------------- meshes, materials, textures */

    public static final class Mesh {
        public final int id, ref, matId;
        /** Triangles: three vertex numbers each. */
        public final short[] idx;
        /** Its material (from this resource), or null if it has none (then it isn't drawn). */
        public Mat mat;

        Mesh(int id, int ref, int matId, short[] idx) {
            this.id = id;
            this.ref = ref;
            this.matId = matId;
            this.idx = idx;
        }
    }

    /** Where a material's texture is: in a resource (null: this one) at a "tex" or "image" layer id. */
    public static final class TexRef {
        public final String res;
        public final int ver, id;

        TexRef(String res, int ver, int id) {
            this.res = res;
            this.ver = ver;
            this.id = id;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof TexRef))
                return false;
            TexRef t = (TexRef) o;
            return id == t.id && (res == null ? t.res == null : res.equals(t.res));
        }

        @Override
        public int hashCode() {
            return id * 31 + (res == null ? 0 : res.hashCode());
        }
    }

    public static final class Mat {
        public final int id;
        public TexRef tex;
        /** Holes in the texture are cut out (alpha below a half isn't drawn). */
        public boolean clip = true;
        /** Colours: ambient, diffuse, specular, emission (r, g, b, a each), and shininess. */
        public float[] amb = {0.2f, 0.2f, 0.2f, 1}, dif = {0.8f, 0.8f, 0.8f, 1}, spc = {0, 0, 0, 1}, emi = {0, 0, 0, 1};
        public float shine;
        public boolean colours;
        /** Both sides drawn. */
        public boolean noCull;
        /** Drawn after the rest, blended (glass, water, smoke). */
        public boolean late;
        /** Not lit (drawn at full brightness). */
        public boolean unlit;
        /** A colour the vertices are drawn in (0xAARRGGBB), or 0. */
        public int vcol;

        Mat(int id) {
            this.id = id;
        }
    }

    /** A "tex" layer's picture: a PNG and maybe a separate PNG for its transparency. */
    public static final class Tex {
        public final int id;
        public final byte[] png, mask;

        Tex(int id, byte[] png, byte[] mask) {
            this.id = id;
            this.png = png;
            this.mask = mask;
        }
    }

    public final List<Mesh> meshes;
    public final Map<Integer, Mat> mats;
    public final Map<Integer, Tex> texs;

    /* ---------------------------------------------------------------- skeleton and animation */

    public static final class Bone {
        public final String name, parentName;
        public final float[] pos, rax;
        public final float rang;
        public int idx, parent = -1;

        Bone(String name, float[] pos, float[] rax, float rang, String parentName) {
            this.name = name;
            this.pos = pos;
            this.rax = rax;
            this.rang = rang;
            this.parentName = parentName;
        }
    }

    /** Bones in an order where parents come before their children; null if there's no skeleton. */
    public final Bone[] skel;

    public static final class Track {
        public final String bone;
        /** Per frame: time, translation x/y/z, rotation as a quaternion w/x/y/z. */
        public final float[][] frames;

        Track(String bone, float[][] frames) {
            this.bone = bone;
            this.frames = frames;
        }
    }

    public static final class Anim {
        public final int id;
        /** 0 once, 1 loop, 2 pong, 3 pong-loop. */
        public final int mode;
        public final float len;
        /** The walking speed the animation is made for (units per second), or -1. */
        public final double nspeed;
        public final List<Track> tracks;

        Anim(int id, int mode, float len, double nspeed, List<Track> tracks) {
            this.id = id;
            this.mode = mode;
            this.len = len;
            this.nspeed = nspeed;
            this.tracks = tracks;
        }
    }

    public final List<Anim> anims;

    /** A named attachment point: a program of moves (0 translate, 1 rotate), bones (2), and alignments (3). */
    public static final class BoneOff {
        public final String name;
        public final List<Object[]> prog;

        BoneOff(String name, List<Object[]> prog) {
            this.name = name;
            this.prog = prog;
        }
    }

    public final Map<String, BoneOff> boneOffs;

    /* ---------------------------------------------------------------- links and code */

    /** An "rlink": a mesh in one resource with a material from another (-1 ids: the first). */
    public static final class Link {
        public final String mesh, mat;
        public final int meshVer, meshId, matVer, matId;

        Link(String mesh, int meshVer, int meshId, String mat, int matVer, int matId) {
            this.mesh = mesh;
            this.meshVer = meshVer;
            this.meshId = meshId;
            this.mat = mat;
            this.matVer = matVer;
            this.matId = matId;
        }
    }

    public final List<Link> links;

    /** How objects of this resource are drawn: all meshes (by sprite data), a tree, a crop, or code the phone can't run. */
    public enum Sprite {STATIC, TREE, PLANT, CODE}

    public final Sprite sprite;
    /** A crop's number of plants per field square. */
    public final int plants;

    /* ---------------------------------------------------------------- reading */

    private Model(Res r) throws IOException {
        List<byte[]> vb = r.raw.get("vbuf");
        float[] p = new float[0], n = null, t = null;
        int nv = 0, mba = 0;
        String[] bones = null;
        int[] bi = null;
        float[] bw = null;
        if (vb != null && !vb.isEmpty()) {
            byte[] b = vb.get(0);
            nv = u16(b, 1);
            int off = 3;
            while (off < b.length) {
                int id = b[off++] & 0xff;
                if (id == 0 || id == 1) {
                    float[] a = new float[nv * 3];
                    for (int i = 0; i < a.length; i++)
                        a[i] = (float) floatd(b, off + i * 5);
                    off += nv * 15;
                    if (id == 0)
                        p = a;
                    else
                        n = a;
                } else if (id == 2) {
                    t = new float[nv * 2];
                    for (int i = 0; i < t.length; i++)
                        t[i] = (float) floatd(b, off + i * 5);
                    off += nv * 10;
                } else if (id == 3) {
                    mba = b[off++] & 0xff;
                    bi = new int[nv * mba];
                    java.util.Arrays.fill(bi, -1);
                    bw = new float[nv * mba];
                    int[] na = new int[nv];
                    List<String> bl = new ArrayList<String>();
                    while (true) {
                        int[] o = {off};
                        String bone = strd(b, o);
                        off = o[0];
                        if (bone.isEmpty())
                            break;
                        int bidx = bl.size();
                        bl.add(bone);
                        while (true) {
                            int run = u16(b, off), st = u16(b, off + 2);
                            off += 4;
                            if (run == 0)
                                break;
                            for (int i = 0; i < run; i++) {
                                float w = (float) floatd(b, off);
                                off += 5;
                                int v = i + st;
                                int cna = na[v]++;
                                if (cna >= mba)
                                    continue;
                                bw[v * mba + cna] = w;
                                bi[v * mba + cna] = bidx;
                            }
                        }
                    }
                    /* weights add up to one */
                    for (int v = 0; v < nv; v++) {
                        float tw = 0;
                        for (int k = 0; k < mba && bi[v * mba + k] >= 0; k++)
                            tw += bw[v * mba + k];
                        if (tw > 0 && tw != 1)
                            for (int k = 0; k < mba && bi[v * mba + k] >= 0; k++)
                                bw[v * mba + k] /= tw;
                    }
                    bones = bl.toArray(new String[0]);
                } else {
                    throw new IOException(r.name + ": unknown vertex data " + id);
                }
            }
        }
        this.nv = nv;
        this.pos = p;
        this.nrm = n;
        this.uv = t;
        this.mba = mba;
        this.bones = bones;
        this.boneIdx = bi;
        this.boneW = bw;
        if (nv > 0) {
            bounds[0] = bounds[1] = bounds[2] = Float.MAX_VALUE;
            bounds[3] = bounds[4] = bounds[5] = -Float.MAX_VALUE;
            for (int i = 0; i < nv; i++)
                for (int k = 0; k < 3; k++) {
                    bounds[k] = Math.min(bounds[k], p[i * 3 + k]);
                    bounds[k + 3] = Math.max(bounds[k + 3], p[i * 3 + k]);
                }
        }

        /* textures and materials first, so meshes can find theirs */
        Map<Integer, Tex> texs = new HashMap<Integer, Tex>();
        for (byte[] b : list(r, "tex")) {
            Msg m = new Msg(0, b);
            int id = m.int16();
            m.uint16();
            m.uint16();
            m.uint16();
            m.uint16();
            byte[] img = null, mask = null;
            while (!m.eom()) {
                int k = m.uint8();
                switch (k) {
                    case 0:
                        img = m.bytes(m.int32());
                        break;
                    case 1:
                    case 2:
                    case 3:
                        m.uint8();
                        break;
                    case 4:
                        mask = m.bytes(m.int32());
                        break;
                    default:
                        throw new IOException(r.name + ": unknown texture part " + k);
                }
            }
            if (img != null)
                texs.put(id, new Tex(id, img, mask));
        }
        Map<Integer, Mat> mats = new HashMap<Integer, Mat>();
        for (byte[] b : list(r, "mat2"))
            mat2(r, b, mats);
        for (byte[] b : list(r, "mat"))
            oldMat(r, b, mats);
        List<Mesh> meshes = new ArrayList<Mesh>();
        for (byte[] b : list(r, "mesh")) {
            int fl = b[0] & 0xff;
            int num = u16(b, 1);
            int matid = s16(b, 3);
            int off = 5;
            int id = -1, ref = -1;
            if ((fl & 2) != 0) {
                id = s16(b, off);
                off += 2;
            }
            if ((fl & 4) != 0) {
                ref = s16(b, off);
                off += 2;
            }
            if ((fl & ~7) != 0)
                throw new IOException(r.name + ": unknown mesh flags " + fl);
            short[] idx = new short[num * 3];
            for (int i = 0; i < idx.length; i++)
                idx[i] = (short) s16(b, off + i * 2);
            for (short x : idx)
                if ((x & 0xffff) >= nv)
                    throw new IOException(r.name + ": a triangle uses vertex " + (x & 0xffff) + " of " + nv);
            Mesh me = new Mesh(id, ref, matid, idx);
            me.mat = matid >= 0 ? mats.get(matid) : null;
            meshes.add(me);
        }
        this.meshes = Collections.unmodifiableList(meshes);
        this.mats = Collections.unmodifiableMap(mats);
        this.texs = Collections.unmodifiableMap(texs);

        /* skeleton */
        List<byte[]> sk = r.raw.get("skel");
        this.skel = sk == null || sk.isEmpty() ? null : skeleton(sk.get(0));
        List<Anim> anims = new ArrayList<Anim>();
        for (byte[] b : list(r, "skan"))
            anims.add(anim(b));
        this.anims = Collections.unmodifiableList(anims);
        Map<String, BoneOff> bo = new HashMap<String, BoneOff>();
        for (byte[] b : list(r, "boneoff")) {
            BoneOff x = boneOff(b);
            if (x != null)
                bo.put(x.name, x);
        }
        this.boneOffs = Collections.unmodifiableMap(bo);

        /* links */
        List<Link> links = new ArrayList<Link>();
        for (byte[] b : list(r, "rlink")) {
            if (b[0] != 0)
                continue; /* sounds */
            int[] o = {1};
            String mn = strd(b, o);
            int mv = u16(b, o[0]), mi = s16(b, o[0] + 2);
            o[0] += 4;
            String tn = strd(b, o);
            int tv = u16(b, o[0]), ti = s16(b, o[0] + 2);
            links.add(new Link(mn, mv, mi, tn, tv, ti));
        }
        this.links = Collections.unmodifiableList(links);

        /* code: recognise what it is from the classes it builds on */
        Sprite sp = Sprite.STATIC;
        int plants = 0;
        List<byte[]> code = r.raw.get("code");
        if (code != null && r.raw.containsKey("codeentry") && entryHasSprite(r.raw.get("codeentry"))) {
            sp = Sprite.CODE;
            for (byte[] c : code) {
                String all = new String(c, StandardCharsets.ISO_8859_1);
                if (all.contains("haven/res/lib/tree/TreeSprite")) {
                    sp = Sprite.TREE;
                } else if (all.contains("haven/res/lib/plants/GrowingPlant")) {
                    sp = Sprite.PLANT;
                    plants = constructorConstant(c);
                }
            }
        }
        this.sprite = sp;
        this.plants = plants > 0 ? plants : 1;
    }

    /** Vertices ready to draw: positions, normals (straight up where the file has none), texture coordinates. */
    public static final class Geom {
        public final int nv;
        public final float[] pos, nrm, uv;
        /** The renderer's own data for it (its buffers), kept here so it's made once. */
        public volatile Object gpu;
        /** Goes up when its vertices are moved (an animated model): the renderer sends them again. */
        public volatile int version;

        public Geom(int nv, float[] pos, float[] nrm, float[] uv) {
            this.nv = nv;
            this.pos = pos;
            this.nrm = nrm;
            this.uv = uv;
        }
    }

    private volatile Geom geom;

    /** This model's vertices in their resting shape. */
    public Geom geom() {
        Geom g = geom;
        if (g == null) {
            float[] n = nrm;
            if (n == null) {
                n = new float[nv * 3];
                for (int i = 0; i < nv; i++)
                    n[i * 3 + 2] = 1;
            }
            geom = g = new Geom(nv, pos, n, uv == null ? new float[nv * 2] : uv);
        }
        return g;
    }

    /** The model of a resource (read once and kept with it), or null if it has none. */
    public static Model of(Res r) {
        if (r == null)
            return null;
        Object m = r.model;
        if (m == null) {
            try {
                m = r.is3d() ? new Model(r) : NONE;
            } catch (Exception e) {
                m = NONE;
                bad.put(r.name, e.toString());
            }
            r.model = m;
        }
        return m instanceof Model ? (Model) m : null;
    }

    private static final Object NONE = new Object();
    /** Resources whose model couldn't be read, and why (for tests and logs). */
    public static final Map<String, String> bad = Collections.synchronizedMap(new HashMap<String, String>());

    /** The texture a material uses, if it's in this resource: a "tex" layer, else an "image" layer. */
    public Object localTexture(Res r, int id) {
        Tex t = texs.get(id);
        if (t != null)
            return t;
        return r.image(id);
    }

    /** The meshes an object shows for its sprite data, as the desktop's StaticSprite chooses them. */
    public List<Mesh> staticMeshes(int fl) {
        List<Mesh> l = new ArrayList<Mesh>();
        for (Mesh m : meshes)
            if (m.mat != null && (m.id < 0 || ((1 << m.id) & fl) != 0))
                l.add(m);
        return l;
    }

    /** Sprite data as the number StaticSprite reads (little-endian bytes); none means all the usual parts. */
    public static int spriteFlags(byte[] sdt) {
        if (sdt == null || sdt.length == 0)
            return 0xffff0000;
        int r = 0;
        for (int i = 0; i < sdt.length && i < 4; i++)
            r |= (sdt[i] & 0xff) << (i * 8);
        return r;
    }

    /* ---------------------------------------------------------------- materials */

    private static void mat2(Res r, byte[] b, Map<Integer, Mat> mats) {
        Msg m = new Msg(0, b);
        Mat mat = new Mat(m.uint16());
        while (!m.eom()) {
            String nm = m.string();
            Object[] a = m.list();
            switch (nm) {
                case "tex": {
                    int k = 0;
                    if (a.length > 2 && a[0] instanceof String) {
                        mat.tex = new TexRef((String) a[0], num(a[1]), num(a[2]));
                        k = 3;
                    } else if (a.length > 0) {
                        mat.tex = new TexRef(null, -1, num(a[0]));
                        k = 1;
                    }
                    for (; k < a.length; k++)
                        if ("a".equals(a[k]))
                            mat.clip = false;
                    break;
                }
                case "col":
                    if (a.length >= 4) {
                        mat.amb = col(a[0]);
                        mat.dif = col(a[1]);
                        mat.spc = col(a[2]);
                        mat.emi = col(a[3]);
                        mat.shine = a.length > 4 ? (float) fnum(a[4]) : 0;
                        mat.colours = true;
                    }
                    break;
                case "vcol":
                    if (a.length > 0 && a[0] instanceof Integer)
                        mat.vcol = (Integer) a[0];
                    break;
                case "nofacecull":
                    mat.noCull = true;
                    break;
                case "order":
                    if (a.length > 0 && ("last".equals(a[0]) || "eye".equals(a[0]) || "pfx".equals(a[0])))
                        mat.late = true;
                    break;
                case "light":
                    if (a.length > 0 && "n".equals(a[0]))
                        mat.unlit = true;
                    break;
                default:
                    /* mipmap, linear, cel, bump, pal, water...: not needed for drawing it plainly */
                    break;
            }
        }
        mats.put(mat.id, mat);
    }

    private static void oldMat(Res r, byte[] b, Map<Integer, Mat> mats) {
        Mat mat = new Mat(u16(b, 0));
        int[] o = {2};
        while (o[0] < b.length) {
            String th = strd(b, o);
            switch (th) {
                case "col": {
                    float[][] c = new float[5][];
                    for (int i = 0; i < 3; i++)
                        c[i] = col5(b, o);
                    float shine = (float) floatd(b, o[0]);
                    o[0] += 5;
                    c[3] = col5(b, o);
                    mat.amb = c[0];
                    mat.dif = c[1];
                    mat.spc = c[2];
                    mat.emi = c[3];
                    mat.shine = shine;
                    mat.colours = true;
                    break;
                }
                case "linear":
                case "mipmap":
                    break;
                case "nofacecull":
                    mat.noCull = true;
                    break;
                case "tex":
                    mat.tex = new TexRef(null, -1, u16(b, o[0]));
                    o[0] += 2;
                    break;
                case "texlink": {
                    String nm = strd(b, o);
                    int ver = u16(b, o[0]), tid = u16(b, o[0] + 2);
                    o[0] += 4;
                    mat.tex = new TexRef(nm, ver, tid);
                    break;
                }
                case "light":
                    if ("n".equals(strd(b, o)))
                        mat.unlit = true;
                    break;
                default:
                    o[0] = b.length; /* unknown: stop reading this material */
                    break;
            }
        }
        mats.put(mat.id, mat);
    }

    private static float[] col(Object o) {
        int c = o instanceof Integer ? (Integer) o : 0xffffffff;
        return new float[] {((c >> 16) & 0xff) / 255f, ((c >> 8) & 0xff) / 255f, (c & 0xff) / 255f, ((c >>> 24) & 0xff) / 255f};
    }

    private static float[] col5(byte[] b, int[] o) {
        float[] c = new float[4];
        for (int i = 0; i < 4; i++) {
            c[i] = (float) floatd(b, o[0]);
            o[0] += 5;
        }
        return c;
    }

    /* ---------------------------------------------------------------- skeletons */

    private static Bone[] skeleton(byte[] b) {
        List<Bone> l = new ArrayList<Bone>();
        int[] o = {0};
        while (o[0] < b.length) {
            String nm = strd(b, o);
            float[] p = {(float) floatd(b, o[0]), (float) floatd(b, o[0] + 5), (float) floatd(b, o[0] + 10)};
            o[0] += 15;
            float[] ax = {(float) floatd(b, o[0]), (float) floatd(b, o[0] + 5), (float) floatd(b, o[0] + 10)};
            o[0] += 15;
            float rang = (float) floatd(b, o[0]);
            o[0] += 5;
            String par = strd(b, o);
            float al = (float) Math.sqrt(ax[0] * ax[0] + ax[1] * ax[1] + ax[2] * ax[2]);
            if (al > 0)
                for (int i = 0; i < 3; i++)
                    ax[i] /= al;
            l.add(new Bone(nm, p, ax, rang, par));
        }
        /* parents before children */
        List<Bone> sorted = new ArrayList<Bone>();
        Map<String, Bone> byName = new HashMap<String, Bone>();
        for (Bone x : l)
            byName.put(x.name, x);
        while (sorted.size() < l.size()) {
            boolean moved = false;
            for (Bone x : l) {
                if (sorted.contains(x))
                    continue;
                Bone p = x.parentName.isEmpty() ? null : byName.get(x.parentName);
                if (p == null || sorted.contains(p)) {
                    x.idx = sorted.size();
                    x.parent = p == null ? -1 : p.idx;
                    sorted.add(x);
                    moved = true;
                }
            }
            if (!moved)
                break; /* a loop: leave the rest out */
        }
        return sorted.toArray(new Bone[0]);
    }

    /** A bone's number by name, or -1. */
    public int bone(String name) {
        if (skel != null)
            for (Bone b : skel)
                if (b.name.equals(name))
                    return b.idx;
        return -1;
    }

    private static Anim anim(byte[] b) {
        int id = s16(b, 0);
        int fl = b[2];
        int mode = b[3];
        float len = (float) floatd(b, 4);
        int[] o = {9};
        double nspeed = -1;
        if ((fl & 1) != 0) {
            nspeed = floatd(b, o[0]);
            o[0] += 5;
        }
        List<Track> tracks = new ArrayList<Track>();
        while (o[0] < b.length) {
            String bnm = strd(b, o);
            if (bnm.equals("{ctl}")) {
                int ne = u16(b, o[0]);
                o[0] += 2;
                for (int i = 0; i < ne; i++) {
                    o[0] += 5;
                    int t = b[o[0]++] & 0xff;
                    if (t != 0)
                        return new Anim(id, mode, len, nspeed, tracks);
                    strd(b, o);
                    o[0] += 2;
                    o[0] += 1 + (b[o[0]] & 0xff);
                }
                continue;
            }
            int nf = u16(b, o[0]);
            o[0] += 2;
            float[][] frames = new float[nf][];
            for (int i = 0; i < nf; i++) {
                float tm = (float) floatd(b, o[0]);
                float tx = (float) floatd(b, o[0] + 5), ty = (float) floatd(b, o[0] + 10), tz = (float) floatd(b, o[0] + 15);
                float rang = (float) floatd(b, o[0] + 20);
                float ax = (float) floatd(b, o[0] + 25), ay = (float) floatd(b, o[0] + 30), az = (float) floatd(b, o[0] + 35);
                o[0] += 40;
                float al = (float) Math.sqrt(ax * ax + ay * ay + az * az);
                float s = (float) Math.sin(rang / 2), c = (float) Math.cos(rang / 2);
                if (al > 0) {
                    ax /= al;
                    ay /= al;
                    az /= al;
                }
                frames[i] = new float[] {tm, tx, ty, tz, c, ax * s, ay * s, az * s};
            }
            tracks.add(new Track(bnm, frames));
        }
        return new Anim(id, mode, len, nspeed, tracks);
    }

    private static BoneOff boneOff(byte[] b) {
        int[] o = {0};
        String nm = strd(b, o);
        List<Object[]> prog = new ArrayList<Object[]>();
        while (o[0] < b.length) {
            int op = b[o[0]++] & 0xff;
            switch (op) {
                case 0:
                    prog.add(new Object[] {0, (float) floatd(b, o[0]), (float) floatd(b, o[0] + 5), (float) floatd(b, o[0] + 10)});
                    o[0] += 15;
                    break;
                case 1:
                    prog.add(new Object[] {1, (float) floatd(b, o[0]), (float) floatd(b, o[0] + 5), (float) floatd(b, o[0] + 10),
                        (float) floatd(b, o[0] + 15)});
                    o[0] += 20;
                    break;
                case 2:
                    prog.add(new Object[] {2, strd(b, o)});
                    break;
                case 3: {
                    float x = (float) floatd(b, o[0]), y = (float) floatd(b, o[0] + 5), z = (float) floatd(b, o[0] + 10);
                    o[0] += 15;
                    prog.add(new Object[] {3, x, y, z, strd(b, o), strd(b, o)});
                    break;
                }
                default:
                    return null;
            }
        }
        return new BoneOff(nm, prog);
    }

    /* ---------------------------------------------------------------- code */

    /** Whether a codeentry names a sprite factory ("spr"). */
    static boolean entryHasSprite(List<byte[]> ces) {
        for (byte[] b : ces) {
            int[] o = {0};
            while (o[0] < b.length) {
                int t = b[o[0]++];
                if (t == 1) {
                    while (true) {
                        String en = strd(b, o), cn = strd(b, o);
                        if (en.isEmpty())
                            break;
                        if (en.equals("spr"))
                            return true;
                    }
                } else if (t == 2) {
                    while (true) {
                        String ln = strd(b, o);
                        if (ln.isEmpty())
                            break;
                        o[0] += 2;
                    }
                } else {
                    break;
                }
            }
        }
        return false;
    }

    /**
     * The number a crop's factory passes to the plant library (how many plants per square). Its constructor is
     * `aload_0; bipush N (or sipush N); invokespecial`: found in the class file's bytes.
     */
    static int constructorConstant(byte[] cls) {
        for (int i = 0; i + 3 < cls.length; i++) {
            if ((cls[i] & 0xff) == 0x2a && (cls[i + 1] & 0xff) == 0x10 && (cls[i + 3] & 0xff) == 0xb7)
                return cls[i + 2];
            if (i + 4 < cls.length && (cls[i] & 0xff) == 0x2a && (cls[i + 1] & 0xff) == 0x11 && (cls[i + 4] & 0xff) == 0xb7)
                return (short) (((cls[i + 2] & 0xff) << 8) | (cls[i + 3] & 0xff));
        }
        return 1;
    }

    /* ---------------------------------------------------------------- reading numbers */

    static List<byte[]> list(Res r, String n) {
        List<byte[]> l = r.raw.get(n);
        return l == null ? Collections.<byte[]>emptyList() : l;
    }

    static int u16(byte[] b, int o) {
        return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8);
    }

    static int s16(byte[] b, int o) {
        return (short) u16(b, o);
    }

    /** The game's 5-byte float: a signed exponent byte, then a sign bit and 31 bits of mantissa. */
    static double floatd(byte[] b, int o) {
        int e = b[o];
        long t = (b[o + 1] & 0xffL) | ((b[o + 2] & 0xffL) << 8) | ((b[o + 3] & 0xffL) << 16) | ((b[o + 4] & 0xffL) << 24);
        int m = (int) (t & 0x7fffffffL);
        boolean s = (t & 0x80000000L) != 0;
        if (e == -128)
            return 0;
        double v = m / 2147483648.0 + 1.0;
        if (s)
            v = -v;
        return Math.scalb(v, e);
    }

    static String strd(byte[] b, int[] o) {
        int i = o[0];
        while (i < b.length && b[i] != 0)
            i++;
        String s = new String(b, o[0], i - o[0], StandardCharsets.UTF_8);
        o[0] = i + 1;
        return s;
    }

    static int num(Object o) {
        return o instanceof Number ? ((Number) o).intValue() : -1;
    }

    static double fnum(Object o) {
        return o instanceof Number ? ((Number) o).doubleValue() : 0;
    }
}
