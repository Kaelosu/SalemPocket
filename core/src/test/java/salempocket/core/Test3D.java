/*
 *  Salem Pocket core tests. Licensed under the GNU Lesser General Public License, version 3.
 */
package salempocket.core;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

/**
 * The 3D view: models read from resource files (a made-up one always, the game's own when given), a scene built
 * over a hilly map with objects, the camera's sums, tapping, and pictures drawn by a small software renderer that
 * draws the same lists the phone's OpenGL renderer draws.
 */
public class Test3D {
    static void check(boolean ok, String what) {
        CoreTest.check(ok, what);
    }

    /* ---------------------------------------------------------------- writing resources */

    /** The game's 5-byte float. */
    static byte[] f5(double v) {
        byte[] b = new byte[5];
        if (v == 0) {
            b[0] = (byte) -128;
            return b;
        }
        boolean s = v < 0;
        double a = Math.abs(v);
        int e = Math.getExponent(a);
        double mant = a / Math.scalb(1.0, e) - 1;
        long m = Math.round(mant * 2147483648.0);
        if (m >= 2147483648L) {
            m = 0;
            e++;
        }
        long t = (s ? 0x80000000L : 0) | m;
        b[0] = (byte) e;
        for (int i = 0; i < 4; i++)
            b[1 + i] = (byte) (t >> (i * 8));
        return b;
    }

    static byte[] cat(byte[]... parts) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (byte[] p : parts)
            o.write(p);
        return o.toByteArray();
    }

    static byte[] u16(int v) {
        return new byte[] {(byte) v, (byte) (v >> 8)};
    }

    /** A cube resource: 24 vertices, one mesh, a material with a texture of its own. */
    static byte[] cubeRes(int size, int argb) throws Exception {
        float[][] faces = {{0, 0, 1}, {0, 0, -1}, {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}};
        ByteArrayOutputStream pos = new ByteArrayOutputStream(), nrm = new ByteArrayOutputStream(), uv = new ByteArrayOutputStream();
        ByteArrayOutputStream idx = new ByteArrayOutputStream();
        int v = 0;
        float h = size / 2f;
        for (float[] n : faces) {
            /* two axes across the face */
            float[] u = Math.abs(n[2]) > 0 ? new float[] {1, 0, 0} : new float[] {0, 0, 1};
            float[] w = {n[1] * u[2] - n[2] * u[1], n[2] * u[0] - n[0] * u[2], n[0] * u[1] - n[1] * u[0]};
            float[][] cs = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}};
            for (float[] c : cs) {
                for (int k = 0; k < 3; k++)
                    pos.write(f5(n[k] * h + u[k] * c[0] * h + w[k] * c[1] * h + (k == 2 ? h : 0)));
                for (int k = 0; k < 3; k++)
                    nrm.write(f5(n[k]));
                uv.write(f5((c[0] + 1) / 2));
                uv.write(f5((c[1] + 1) / 2));
            }
            for (int t : new int[] {0, 1, 2, 0, 2, 3})
                idx.write(u16(v + t));
            v += 4;
        }
        byte[] vbuf = cat(new byte[] {0}, u16(24), new byte[] {0}, pos.toByteArray(), new byte[] {1}, nrm.toByteArray(), new byte[] {2},
                          uv.toByteArray());
        byte[] mesh = cat(new byte[] {0}, u16(12), u16(1), idx.toByteArray());
        Msg mat = new Msg(0);
        mat.adduint16(1).addstring("tex").addlist(0).adduint8(Msg.T_END);
        byte[] png = CoreTest.png(16, 16, argb, true);
        Msg tex = new Msg(0);
        tex.adduint16(0).adduint16(0).adduint16(0).adduint16(16).adduint16(16).adduint8(0).addint32(png.length).addbytes(png);
        return CoreTest.res("vbuf", vbuf, "mesh", mesh, "mat2", mat.blob, "tex", tex.blob);
    }

    /* ---------------------------------------------------------------- the software renderer */

    /** Draws a frame the way the phone's OpenGL renderer does: lit, textured, depth-tested, holes cut out. */
    static final class Soft {
        final int w, h;
        final BufferedImage img;
        final float[] depth;
        final int[] px;
        final Map<Object, BufferedImage> texs = new IdentityHashMap<Object, BufferedImage>();
        final Map<Long, BufferedImage> grounds = new HashMap<Long, BufferedImage>();
        final Scene3.Painted painted = new Scene3.Painted();
        int tris;

        Soft(int w, int h) {
            this.w = w;
            this.h = h;
            img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            depth = new float[w * h];
            px = new int[w * h];
        }

        BufferedImage decode(Object t) throws Exception {
            BufferedImage i = texs.get(t);
            if (i != null)
                return i;
            if (t instanceof Model.Tex) {
                Model.Tex mt = (Model.Tex) t;
                BufferedImage c = ImageIO.read(new ByteArrayInputStream(mt.png));
                i = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_ARGB);
                i.createGraphics().drawImage(c, 0, 0, null);
                if (mt.mask != null) {
                    BufferedImage m = ImageIO.read(new ByteArrayInputStream(mt.mask));
                    for (int y = 0; y < i.getHeight(); y++)
                        for (int x = 0; x < i.getWidth(); x++) {
                            int a = m.getRaster().getSample(x * m.getWidth() / i.getWidth(), y * m.getHeight() / i.getHeight(), 0);
                            i.setRGB(x, y, (i.getRGB(x, y) & 0xffffff) | (a << 24));
                        }
                }
            } else {
                BufferedImage c = ImageIO.read(new ByteArrayInputStream(((Res.Pic) t).png));
                i = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_ARGB);
                i.createGraphics().drawImage(c, 0, 0, null);
            }
            texs.put(t, i);
            return i;
        }

        void draw(Scene3 s, Scene3.Frame f, MapPainter painter) throws Exception {
            Arrays.fill(depth, Float.MAX_VALUE);
            Arrays.fill(px, 0xff0d1117);
            for (Scene3.Ground g : f.ground) {
                BufferedImage t = grounds.get(g.key());
                if (t == null || painted.needs(g, s.looks.generation)) {
                    int gen = s.looks.generation;
                    int n = MapPainter.CHUNK * f.det;
                    t = new BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB);
                    Graphics2D g2 = t.createGraphics();
                    boolean complete = painter.paintChunk(new CoreTest.J2D(g2), s.world, g.kx, g.ky, f.det);
                    g2.dispose();
                    grounds.put(g.key(), t);
                    painted.painted(g, complete, gen);
                    if (System.getProperty("debug3d") != null) System.out.println("ground " + g.kx + "," + g.ky + " complete=" + complete + " gen=" + gen);
                }
                mesh(f, g.geom, g.idx, M4.id(), t, false, false, 1, null);
            }
            for (Scene3.Part p : f.solid)
                part(s, f, p);
            for (Scene3.Part p : f.late)
                part(s, f, p);
            img.setRGB(0, 0, w, h, px, 0, w);
        }

        void part(Scene3 s, Scene3.Frame f, Scene3.Part p) throws Exception {
            Object t = s.texture(p);
            if (p.mat.tex != null && t == null)
                return;
            mesh(f, p.geom, p.idx, p.xf, t == null ? null : decode(t), p.mat.clip, p.mat.late, p.mat.unlit ? 2 : 1, p.mat.tex == null ? p.mat.dif : null);
        }

        void mesh(Scene3.Frame f, Model.Geom g, short[] idx, float[] xf, BufferedImage tex, boolean clip, boolean blend, int light, float[] colour) {
            float[] m = M4.mul(f.vp, xf);
            int n = g.nv;
            float[] sx = new float[n], sy = new float[n], sz = new float[n], li = new float[n];
            for (int i = 0; i < n; i++) {
                float[] c = M4.apply(m, g.pos[i * 3], g.pos[i * 3 + 1], g.pos[i * 3 + 2], 1);
                sx[i] = (c[0] / c[3] + 1) / 2 * w;
                sy[i] = (1 - c[1] / c[3]) / 2 * h;
                sz[i] = c[2] / c[3];
                float[] nn = M4.apply(xf, g.nrm[i * 3], g.nrm[i * 3 + 1], g.nrm[i * 3 + 2], 0);
                float l = (float) Math.sqrt(nn[0] * nn[0] + nn[1] * nn[1] + nn[2] * nn[2]);
                float d = l == 0 ? 0 : (nn[0] * f.sun[0] + nn[1] * f.sun[1] + nn[2] * f.sun[2]) / l;
                li[i] = light == 2 ? 1 : f.ambient + f.diffuse * Math.max(0, d);
            }
            int tw = tex == null ? 0 : tex.getWidth(), th = tex == null ? 0 : tex.getHeight();
            int[] tp = tex == null ? null : tex.getRGB(0, 0, tw, th, null, 0, tw);
            for (int k = 0; k + 2 < idx.length; k += 3) {
                int a = idx[k] & 0xffff, b = idx[k + 1] & 0xffff, c = idx[k + 2] & 0xffff;
                float area = (sx[b] - sx[a]) * (sy[c] - sy[a]) - (sx[c] - sx[a]) * (sy[b] - sy[a]);
                if (area == 0)
                    continue;
                int x0 = Math.max(0, (int) Math.floor(Math.min(sx[a], Math.min(sx[b], sx[c]))));
                int x1 = Math.min(w - 1, (int) Math.ceil(Math.max(sx[a], Math.max(sx[b], sx[c]))));
                int y0 = Math.max(0, (int) Math.floor(Math.min(sy[a], Math.min(sy[b], sy[c]))));
                int y1 = Math.min(h - 1, (int) Math.ceil(Math.max(sy[a], Math.max(sy[b], sy[c]))));
                if (x0 > x1 || y0 > y1)
                    continue;
                tris++;
                for (int y = y0; y <= y1; y++)
                    for (int x = x0; x <= x1; x++) {
                        float qx = x + 0.5f, qy = y + 0.5f;
                        float wa = ((sx[b] - qx) * (sy[c] - qy) - (sx[c] - qx) * (sy[b] - qy)) / area;
                        float wb = ((sx[c] - qx) * (sy[a] - qy) - (sx[a] - qx) * (sy[c] - qy)) / area;
                        float wc = 1 - wa - wb;
                        if (wa < 0 || wb < 0 || wc < 0)
                            continue;
                        float z = wa * sz[a] + wb * sz[b] + wc * sz[c];
                        int o = y * w + x;
                        if (z >= depth[o] || z < -1 || z > 1)
                            continue;
                        int col;
                        if (tex != null) {
                            float u = wa * g.uv[a * 2] + wb * g.uv[b * 2] + wc * g.uv[c * 2];
                            float v = wa * g.uv[a * 2 + 1] + wb * g.uv[b * 2 + 1] + wc * g.uv[c * 2 + 1];
                            int ux = Math.floorMod((int) Math.floor(u * tw), tw), vy = Math.floorMod((int) Math.floor(v * th), th);
                            col = tp[vy * tw + ux];
                        } else {
                            float[] cc = colour == null ? new float[] {0.8f, 0.8f, 0.8f, 1} : colour;
                            col = 0xff000000 | ((int) (cc[0] * 255) << 16) | ((int) (cc[1] * 255) << 8) | (int) (cc[2] * 255);
                        }
                        int al = col >>> 24;
                        if (clip && al < 128)
                            continue;
                        if (!clip && !blend && al < 8)
                            continue;
                        float L = wa * li[a] + wb * li[b] + wc * li[c];
                        int r = Math.min(255, (int) (((col >> 16) & 0xff) * L)), gg = Math.min(255, (int) (((col >> 8) & 0xff) * L)),
                            bb = Math.min(255, (int) ((col & 0xff) * L));
                        if (blend && al < 255) {
                            int dst = px[o];
                            r = (r * al + ((dst >> 16) & 0xff) * (255 - al)) / 255;
                            gg = (gg * al + ((dst >> 8) & 0xff) * (255 - al)) / 255;
                            bb = (bb * al + (dst & 0xff) * (255 - al)) / 255;
                        } else {
                            depth[o] = z;
                        }
                        px[o] = 0xff000000 | (r << 16) | (gg << 8) | bb;
                    }
            }
        }
    }

    /* ---------------------------------------------------------------- the tests */

    static World.Gob gob(World w, long id, int res, int x, int y, double angle, byte[] sdt) {
        synchronized (w) {
            World.Gob g = w.gobFor(id, 1);
            g.resId = res;
            g.rc = new Coord(x, y);
            g.angle = angle;
            g.sdt = sdt;
            return g;
        }
    }

    static void run(File dir, String base) throws Exception {
        System.out.println("D1. 3D models from resource files");
        Res cube = Res.parse("test/cube", cubeRes(10, 0xffc04030));
        Model cm = Model.of(cube);
        check(cm != null && cm.nv == 24 && cm.meshes.size() == 1 && cm.meshes.get(0).idx.length == 36, "a made-up cube: 24 vertices, 12 triangles");
        check(Math.abs(cm.bounds[0] + 5) < 1e-3 && Math.abs(cm.bounds[5] - 10) < 1e-3, "its size, from the vertices: " + Arrays.toString(cm.bounds));
        check(cm.meshes.get(0).mat != null && cm.meshes.get(0).mat.tex != null && cm.texs.containsKey(0), "its material and texture");
        check(Math.abs(Model.floatd(f5(-3.25), 0) + 3.25) < 1e-9 && Model.floatd(f5(0), 0) == 0 && Math.abs(Model.floatd(f5(1e-5), 0) - 1e-5) < 1e-12,
              "the game's 5-byte floats, both ways");
        byte[] fact = {0x2a, 0x10, 45, (byte) 0xb7, 0, 1};
        check(Model.constructorConstant(fact) == 45, "a crop's plant count read from its code");
        check(Model.spriteFlags(null) == 0xffff0000 && Model.spriteFlags(new byte[] {5}) == 5, "sprite data as the desktop reads it");

        System.out.println("D2. the camera: the desktop's default view, turned and zoomed");
        World world = new World();
        World.Grid gr = new World.Grid(new Coord(0, 0));
        for (int y = 0; y < World.GRID; y++)
            for (int x = 0; x < World.GRID; x++) {
                double d = Math.hypot(x - 40, y - 45);
                gr.tiles[x + y * World.GRID] = d < 8 ? 1 : d < 11 ? 2 : 0;
                gr.z[x + y * World.GRID] = (int) Math.round(18 * Math.sin(x / 7.0) * Math.cos(y / 9.0) + (d < 11 ? -10 : 0));
            }
        world.putGrid(gr);
        world.tilemap(new Msg(0, new Msg(0).adduint8(0).addstring("gfx/tiles/grass").adduint16(1).adduint8(1).addstring("gfx/tiles/water")
            .adduint16(1).adduint8(2).addstring("gfx/tiles/beach").adduint16(1).blob));
        ResLoader looks = new ResLoader(base, null);
        MapPainter painter = new MapPainter();
        painter.looks = looks;
        Scene3 s = new Scene3(world, looks, painter);
        s.w = 720;
        s.h = 1280;
        s.cx = 300;
        s.cy = 330;
        s.updateCamera();
        float[] mid = s.toScreen(300, 330, s.height(300, 330) + 15);
        check(Math.abs(mid[0] - 360) < 1 && Math.abs(mid[1] - 640) < 1, "the target is in the middle of the screen");
        float[] e = s.toScreen(400, 330, s.height(300, 330) + 15), sth = s.toScreen(300, 430, s.height(300, 330) + 15);
        check(e[0] > mid[0] && e[1] > mid[1] && sth[0] < mid[0] && sth[1] > mid[1], "east goes down-right, south goes down-left (turned 45 degrees)");
        check(Math.abs((e[0] - mid[0]) - 360 / 141.42f * 100 * (float) Math.cos(Math.PI / 4)) < 2, "the zoom: half the width is 141 units");
        float[] up = s.toScreen(300, 330, s.height(300, 330) + 15 + 20);
        check(up[1] < mid[1] && Math.abs(up[0] - mid[0]) < 0.01, "up is up");
        Coord back = s.groundAt(mid[0], mid[1]);
        check(back != null && Math.hypot(back.x - 300, back.y - 330) < 40, "a tap in the middle finds the ground near the target: " + back);
        float[] onG = s.toScreen(350, 300, s.height(350, 300));
        Coord g2 = s.groundAt(onG[0], onG[1]);
        check(g2 != null && Math.hypot(g2.x - 350, g2.y - 300) < 2, "a tap on a point of the hilly ground finds that point: " + g2);
        s.angle += Math.PI / 2;
        s.updateCamera();
        float[] e2 = s.toScreen(400, 330, s.height(300, 330) + 15);
        check(Math.abs(e2[0] - e[0]) > 50, "turning the camera moves things round");
        s.angle = Scene3.DEFANGLE;
        s.zoom(2);
        s.updateCamera();
        float[] e3 = s.toScreen(400, 330, s.height(300, 330) + 15);
        check(Math.abs((e3[0] - 360) / (e[0] - 360) - 2) < 0.01, "zooming in twice as close doubles distances");
        s.field = (float) (100 * Math.sqrt(2));
        s.updateCamera();
        double[] upDir = s.screenToGround(0, -1);
        check(upDir[0] < 0 && upDir[1] < 0 && Math.abs(Math.abs(upDir[0]) - Math.abs(upDir[1])) < 0.05 * Math.abs(upDir[0]),
              "the stick pushed up walks away from the camera (north-west in the usual view): " + Arrays.toString(upDir));
        double[] rightDir = s.screenToGround(1, 0);
        check(rightDir[0] > 0 && rightDir[1] < 0, "pushed right: north-east");

        System.out.println("D3. a scene: ground, made-up cubes, and the game's own models if given");
        CoreTest.served.put("test/cube", cubeRes(10, 0xffc04030));
        CoreTest.served.put("test/bigcube", cubeRes(30, 0xff3070c0));
        world.resId(10, "test/cube", 1);
        world.resId(11, "test/bigcube", 1);
        gob(world, 1, 10, 300, 330, 0, null);
        gob(world, 2, 11, 380, 300, 0.5, null);
        String real = System.getProperty("salempocket.realres");
        String[] models = {"gfx/terobjs/barn", "gfx/terobjs/tree/rpine/rtrunk", "gfx/terobjs/tree/chestnut/rtrunk", "gfx/terobjs/tree/rspruce/rtrunk",
            "gfx/terobjs/plants/maize", "gfx/terobjs/plants/potato", "gfx/terobjs/blackberrybush", "gfx/terobjs/stonetower", "gfx/terobjs/goose",
            "gfx/terobjs/bigbarrel", "gfx/terobjs/pinnseg", "gfx/terobjs/bumling/stonebumling0", "gfx/terobjs/cask", "gfx/terobjs/herbs/daisy",
            "gfx/kritter/goatmale/goatmale", "gfx/kritter/crow/crow", "gfx/kritter/stallion/stallion", "gfx/terobjs/tree/rwalnut/rtrunk",
            "gfx/kritter/goatmale/walking", "gfx/kritter/crow/idle", "gfx/kritter/mare/walking"};
        java.util.Map<String, String> walks = new java.util.HashMap<String, String>();
        walks.put("gfx/kritter/goatmale/goatmale", "gfx/kritter/goatmale/walking");
        walks.put("gfx/kritter/crow/crow", "gfx/kritter/crow/idle");
        walks.put("gfx/kritter/stallion/stallion", "gfx/kritter/mare/walking");
        java.util.Map<String, Integer> rids = new java.util.HashMap<String, Integer>();
        int realOnes = 0;
        if (real != null) {
            for (String dirn : real.split(File.pathSeparator)) {
                File rd = new File(dirn);
                for (String n : models) {
                    File fl = new File(rd, n + ".res");
                    if (fl.isFile() && !CoreTest.served.containsKey(n)) {
                        CoreTest.served.put(n, Files.readAllBytes(fl.toPath()));
                        realOnes++;
                    }
                }
                for (String n : new String[] {"gfx/tiles/grass", "gfx/tiles/water", "gfx/tiles/beach", "gfx/tiles/mine-iron", "gfx/tiles/mountain",
                    "gfx/tiles/ridges/soil1", "gfx/tiles/ridges/soil-cl1", "gfx/tiles/ridges/soil-cr1", "gfx/tiles/dirt"}) {
                    File fl = new File(rd, n + ".res");
                    if (fl.isFile())
                        CoreTest.served.put(n, Files.readAllBytes(fl.toPath()));
                }
            }
        }
        int[][] place = {{150, 190, 0}, {200, 380, 85}, {420, 420, 100}, {460, 250, 70}, {330, 470, 4}, {372, 470, 3}, {270, 330, 0},
            {520, 360, 0}, {330, 300, 0}, {345, 352, 0}, {300, 420, 0}, {240, 300, 0}, {355, 320, 0}, {315, 360, 0}, {390, 380, 0},
            {320, 345, 0}, {410, 340, 0}, {180, 280, 60}, {0, 0, 0}, {0, 0, 0}, {0, 0, 0}};
        int id = 100, rid = 20;
        for (int i = 0; i < models.length; i++)
            if (CoreTest.served.containsKey(models[i]) && walks.containsValue(models[i])) {
                world.resId(rid, models[i], 1);
                rids.put(models[i], rid++);
            }
        for (int i = 0; i < models.length; i++) {
            if (!CoreTest.served.containsKey(models[i]) || walks.containsValue(models[i]))
                continue;
            world.resId(rid, models[i], 1);
            if (models[i].contains("kritter")) {
                /* creatures are composites: a skeleton, a model painted with a texture resource */
                World.Gob g = gob(world, id++, rid, place[i][0], place[i][1], 1.0 + i, null);
                g.composite = true;
                g.mods = Arrays.asList(new World.Mod(rid, new int[] {rid}));
                Integer w = rids.get(walks.get(models[i]));
                if (w != null)
                    g.poses = Arrays.asList(new int[][] {{w}});
            } else {
                gob(world, id++, rid, place[i][0], place[i][1], i * 0.7, place[i][2] > 0 ? new byte[] {(byte) place[i][2]} : null);
            }
            rid++;
        }
        check(real == null || realOnes >= 10, "the game's own models found: " + realOnes);
        Scene3.Frame f = s.build(-1, System.currentTimeMillis());
        check(looks.idle(10000), "the models and textures arrived");
        f = s.build(-1, System.currentTimeMillis());
        check(f.ground.size() >= 4, "ground pieces in view: " + f.ground.size());
        check(f.solid.size() >= 2, "model parts: " + f.solid.size() + " solid, " + f.late.size() + " see-through; waiting: " + f.waiting.size());
        int notex = 0;
        for (Scene3.Part p : f.solid)
            if (s.textureMissing(p))
                notex++;
        check(notex == 0, "every part's texture found: " + notex + " missing");
        for (Scene3.Part p : f.solid)
            if (p.gob == 1)
                check(Math.abs(p.xf[12] - 300) < 1e-3 && Math.abs(p.xf[13] + 330) < 1e-3 && Math.abs(p.xf[14] - s.height(300, 330)) < 1e-3,
                      "the cube stands on the ground at its place (GL y turned round)");
        System.out.println("D3b. people: a body's mesh painted with texture-only resources (skin, then clothes over it)");
        Msg tmat = new Msg(0);
        tmat.adduint16(1).addstring("tex").addlist(0).adduint8(Msg.T_END);
        byte[] tpng = CoreTest.png(16, 16, 0x8020a040, true);
        Msg ttex = new Msg(0);
        ttex.adduint16(0).adduint16(0).adduint16(0).adduint16(16).adduint16(16).adduint8(0).addint32(tpng.length).addbytes(tpng);
        CoreTest.served.put("test/shirt", CoreTest.res("tex", ttex.blob, "mat2", tmat.blob));
        world.resId(12, "test/shirt", 1);
        World.Gob person = gob(world, 3, 10, 260, 360, 0, null);
        person.composite = true;
        person.mods = Arrays.asList(new World.Mod(10, new int[] {10, 12}));
        s.build(-1, System.currentTimeMillis());
        looks.idle(5000);
        Scene3.Frame fp = s.build(-1, System.currentTimeMillis());
        int layers = 0;
        for (Scene3.Part p : fp.solid)
            if (p.gob == 3 && s.texture(p) != null)
                layers++;
        check(layers == 2 && Res.parse("x", CoreTest.served.get("test/shirt")).is3d(), "the mesh drawn twice, once per texture resource, both textures found: " + layers);
        check(!fp.waiting.stream().anyMatch(g -> g.id == 3), "so the person isn't left waiting as a marker");
        synchronized (world) {
            world.remove(3, 2);
        }

        /* tapping */
        float[] cubeTop = s.toScreen(300, 330, s.height(300, 330) + 5);
        World.Gob picked = s.pick(cubeTop[0], cubeTop[1], -1);
        check(picked != null && picked.id == 1, "a tap on the cube picks the cube: " + (picked == null ? "nothing" : picked.id + " " + world.resName(picked.resId)));
        World.Gob none = s.pick(5, 5, -1);
        check(none == null || none.id != 1, "a tap in a corner doesn't");

        if (real != null) {
            for (String n : models) {
                Res r = looks.get(n);
                Model m = Model.of(r);
                if (r != null && m == null)
                    check(false, "model " + n + " reads: " + Model.bad.get(n));
            }
            /* a house's door: the part the server wants clicked to go in */
            World.Gob barn = null;
            for (World.Gob g : world.gobs())
                if ("gfx/terobjs/barn".equals(world.resName(g.resId)))
                    barn = g;
            if (barn != null) {
                Scene3.Hit door = s.nearestPart(barn.id, barn.rc.x + 200, barn.rc.y);
                check(door != null && door.part == 16, "the barn's door is its part 16, found for the use button: " + (door == null ? "none" : door.part + " at " + door.at));
            }
            int plants = 0;
            for (Scene3.Part p : f.solid)
                if (p.geom.nv > 2000)
                    plants++;
            check(realOnes < 5 || plants > 0, "crops are fields of many plants: " + plants + " big parts");
        }
        if (real != null && rids.containsKey("gfx/kritter/goatmale/walking")) {
            System.out.println("D4. creatures move: their skeleton plays the server's animation");
            long goat = -1;
            for (World.Gob g : world.gobs())
                if ("gfx/kritter/goatmale/goatmale".equals(world.resName(g.resId)))
                    goat = g.id;
            Scene3.Part gp = null;
            for (Scene3.Part p : f.solid)
                if (p.gob == goat)
                    gp = p;
            check(gp != null, "the goat is drawn");
            synchronized (world) {
                /* walking: animations made for a walking speed only play while it walks */
                World.Gob wg = world.live(goat);
                wg.ls = wg.rc;
                wg.lt = new Coord(wg.rc.x + 200, wg.rc.y);
                wg.lc = 100;
                wg.la = 0;
                wg.lAt = System.currentTimeMillis();
            }
            s.build(-1, System.currentTimeMillis() + 100);
            looks.idle(5000); /* the animation resources are asked for when first needed */
            s.build(-1, System.currentTimeMillis() + 100);
            float[] a = gp.geom.pos.clone();
            int v0 = gp.geom.version;
            Scene3.Frame f2 = s.build(-1, System.currentTimeMillis() + 300);
            Scene3.Part gp2 = null;
            for (Scene3.Part p : f2.solid)
                if (p.gob == goat)
                    gp2 = p;
            float moved = 0;
            for (int i = 0; i < a.length; i++)
                moved = Math.max(moved, Math.abs(a[i] - gp2.geom.pos[i]));
            check(gp2.geom == gp.geom && gp2.geom.version > v0, "its vertices are moved in place (the renderer sends them again)");
            check(moved > 0.2f && moved < 15, "a third of a second later its legs have moved: up to " + moved + " units");
            Model gm = Model.of(looks.get("gfx/kritter/goatmale/goatmale"));
            Pose rest = new Pose(gm);
            Model.Geom same = rest.skin(gm, rest, null);
            float d = 0;
            for (int i = 0; i < same.pos.length; i++)
                d = Math.max(d, Math.abs(same.pos[i] - gm.pos[i]));
            check(d < 1e-3, "in the resting pose, vertices stay where the file has them: " + d);
            /* climbing: the game's climbing effect takes over the pose and lifts the body */
            File climbFile = null;
            for (String dn : real.split(File.pathSeparator))
                if (new File(dn, "gfx/fx/climb-crawl.res").isFile())
                    climbFile = new File(dn, "gfx/fx/climb-crawl.res");
            if (climbFile != null) {
                CoreTest.served.put("gfx/fx/climb-crawl", Files.readAllBytes(climbFile.toPath()));
                world.resId(90, "gfx/fx/climb-crawl", 1);
                Scene3.Part before = null;
                for (Scene3.Part p : s.build(-1, System.currentTimeMillis()).solid)
                    if (p.gob == goat)
                        before = p;
                synchronized (world) {
                    World.Gob wg = world.live(goat);
                    java.util.Map<Integer, Object[]> ol = new java.util.HashMap<Integer, Object[]>();
                    ol.put(1, new Object[] {90, new byte[] {22, 0, 10, 0}, System.currentTimeMillis() - 1500});
                    wg.overlays = ol;
                }
                s.build(-1, System.currentTimeMillis());
                looks.idle(5000);
                Scene3.Part during = null;
                for (Scene3.Part p : s.build(-1, System.currentTimeMillis()).solid)
                    if (p.gob == goat)
                        during = p;
                check(during != null && before != null && during.xf[14] > before.xf[14] + 3, "climbing lifts the body as it goes: "
                      + (during == null || before == null ? "?" : (during.xf[14] - before.xf[14])));
                synchronized (world) {
                    world.live(goat).overlays = java.util.Collections.emptyMap();
                }
            }
            /* a strip of the goat and the horse walking, close up */
            BufferedImage strip = new BufferedImage(4 * 300, 2 * 300, BufferedImage.TYPE_INT_ARGB);
            Graphics2D sg = strip.createGraphics();
            double ox = s.cx, oy = s.cy;
            float of = s.field;
            int row = 0;
            for (String who : new String[] {"gfx/kritter/goatmale/goatmale", "gfx/kritter/stallion/stallion"}) {
                World.Gob wg = null;
                for (World.Gob g : world.gobs())
                    if (who.equals(world.resName(g.resId)))
                        wg = g;
                if (wg == null)
                    continue;
                synchronized (world) {
                    World.Gob x = world.live(wg.id);
                    /* walking on the spot at a walking pace (from A to A+300 over many steps, but drawn at A) */
                    x.ls = x.rc;
                    x.lt = new Coord(x.rc.x + 300, x.rc.y);
                    x.lc = 100;
                    x.la = 0;
                    x.lAt = System.currentTimeMillis();
                }
                s.cx = wg.rc.x;
                s.cy = wg.rc.y;
                s.field = 16;
                s.w = 300;
                s.h = 300;
                long t0w = System.currentTimeMillis();
                s.build(-1, t0w);
                looks.idle(5000);
                for (int k = 0; k < 4; k++) {
                    long tk = t0w + 100 + k * 130L;
                    double[] pp = world.gob(wg.id).pos(tk);
                    s.cx = pp[0];
                    s.cy = pp[1];
                    Scene3.Frame fk = s.build(-1, tk);
                    /* force walking speed for the animation regardless of the tiny walk above */
                    Soft sk = new Soft(300, 300);
                    sk.draw(s, fk, painter);
                    sg.drawImage(sk.img, k * 300, row * 300, null);
                }
                row++;
            }
            sg.dispose();
            ImageIO.write(strip, "PNG", new File(dir, "walk.png"));
            s.cx = ox;
            s.cy = oy;
            s.field = of;
            s.w = 720;
            s.h = 1280;
            f = s.build(-1, System.currentTimeMillis());
        }
        Soft soft = new Soft(720, 1280);
        soft.draw(s, f, painter);
        looks.idle(10000); /* the tile textures are asked for when the ground is first painted */
        long t0 = System.currentTimeMillis();
        soft.draw(s, f, painter);
        ImageIO.write(soft.img, "PNG", new File(dir, "scene3d.png"));
        check(soft.tris > 100, "drawn: " + soft.tris + " triangles in " + (System.currentTimeMillis() - t0) + " ms");
        /* turned and zoomed in */
        s.angle = Scene3.DEFANGLE + (float) Math.PI * 0.75f;
        s.zoom(1.8f);
        f = s.build(-1, System.currentTimeMillis());
        soft = new Soft(720, 1280);
        soft.draw(s, f, painter);
        ImageIO.write(soft.img, "PNG", new File(dir, "scene3d-turned.png"));
        check(new File(dir, "scene3d-turned.png").length() > 5000, "and turned and zoomed in");

        if (CoreTest.served.containsKey("gfx/tiles/mine-iron")) {
            System.out.println("D7. a mine: walls stand where the dug-out floor meets the rock, as tall as the cave says");
            Res mi = Res.parse("gfx/tiles/mine-iron", CoreTest.served.get("gfx/tiles/mine-iron"));
            check(Scene3.caveHeight(mi) == 25, "mine tiles are caves 25 tall: " + Scene3.caveHeight(mi));
            if (CoreTest.served.containsKey("gfx/tiles/grass"))
                check(Scene3.caveHeight(Res.parse("gfx/tiles/grass", CoreTest.served.get("gfx/tiles/grass"))) == 0, "grass isn't");
            World mw = new World();
            World.Grid mg = new World.Grid(new Coord(0, 0));
            /* rock (1) everywhere, a corridor of mine floor (0) along y = 20, x 10..29 */
            for (int y = 0; y < World.GRID; y++)
                for (int x = 0; x < World.GRID; x++)
                    mg.tiles[x + y * World.GRID] = y == 20 && x >= 10 && x < 30 ? 0 : 1;
            mw.putGrid(mg);
            mw.tilemap(new Msg(0, new Msg(0).adduint8(0).addstring("gfx/tiles/mine-iron").adduint16(1).adduint8(1).addstring("gfx/tiles/mountain")
                .adduint16(1).blob));
            MapPainter mp = new MapPainter();
            mp.looks = looks;
            Scene3 ms = new Scene3(mw, looks, mp);
            ms.w = 720;
            ms.h = 1280;
            ms.cx = 20 * World.TILE;
            ms.cy = 20 * World.TILE;
            ms.updateCamera();
            int walls = 0, quads = 0;
            for (int k = 0; k < 40; k++) {
                walls = 0;
                quads = 0;
                for (Scene3.Part p : ms.build(-1, System.currentTimeMillis()).solid)
                    if (p.gob == 0 && p.mat.tex != null && p.mat.tex.res == null) {
                        walls++;
                        quads += p.idx.length / 6;
                    }
                if (quads >= 42)
                    break;
                looks.idle(500);
            }
            /* the corridor: 20 tiles, rock on both long sides (40 walls) and at both ends (2) */
            check(quads == 42, "walls along both sides and the two ends of the corridor: " + quads + " in " + walls + " meshes");
            Soft ws = new Soft(720, 1280);
            ws.draw(ms, ms.build(-1, System.currentTimeMillis()), mp);
            ImageIO.write(ws.img, "PNG", new File(dir, "mine.png"));
        }
        if (CoreTest.served.containsKey("gfx/tiles/ridges/soil1") && CoreTest.served.containsKey("gfx/tiles/dirt")) {
            System.out.println("D8. cliffs: ridge ground steps where it drops, with rock walls between, as the desktop draws it");
            check(Scene3.ridgeBreak(Res.parse("gfx/tiles/dirt", CoreTest.served.get("gfx/tiles/dirt"))) == 12, "dirt is ridge ground, breaking at 12");
            World cw = new World();
            World.Grid cg = new World.Grid(new Coord(0, 0));
            /* a plateau 33 high: x >= 20 and y < 30, with a corner; the rest low */
            for (int y = 0; y < World.GRID; y++)
                for (int x = 0; x < World.GRID; x++) {
                    cg.tiles[x + y * World.GRID] = 0;
                    cg.z[x + y * World.GRID] = (x >= 20 && y < 30) ? 33 : 0;
                }
            cw.putGrid(cg);
            cw.tilemap(new Msg(0, new Msg(0).adduint8(0).addstring("gfx/tiles/dirt").adduint16(1).blob));
            MapPainter cp = new MapPainter();
            cp.looks = looks;
            cp.cliffRock = false;
            cp.bakeLight = false;
            Scene3 cs = new Scene3(cw, looks, cp);
            cs.w = 720;
            cs.h = 1280;
            cs.cx = 20 * World.TILE;
            cs.cy = 28 * World.TILE;
            cs.updateCamera();
            int wallTris = 0;
            Scene3.Frame cf = null;
            for (int k = 0; k < 40; k++) {
                cf = cs.build(-1, System.currentTimeMillis());
                wallTris = 0;
                for (Scene3.Part p : cf.solid)
                    if (p.gob == 0)
                        wallTris += p.idx.length / 3;
                if (wallTris > 0 && k > 2)
                    break;
                looks.idle(500);
            }
            check(wallTris > 1000, "rock walls stand along the cliff: " + wallTris + " triangles");
            float top = cs.height(25 * World.TILE, 10 * World.TILE), low = cs.height(10 * World.TILE, 10 * World.TILE);
            check(top == 33 && low == 0, "the plateau and the low ground keep their heights");
            Soft csf = new Soft(720, 1280);
            csf.draw(cs, cf, cp);
            ImageIO.write(csf.img, "PNG", new File(dir, "cliffs.png"));
            cs.angle = Scene3.DEFANGLE + (float) Math.PI;
            cs.updateCamera();
            csf = new Soft(720, 1280);
            csf.draw(cs, cs.build(-1, System.currentTimeMillis()), cp);
            ImageIO.write(csf.img, "PNG", new File(dir, "cliffs-turned.png"));
        }
        looks.close();
    }
}
