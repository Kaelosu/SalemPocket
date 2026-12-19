/*
 *  Salem Pocket core. Licensed under the GNU Lesser General Public License, version 3 (see LGPL-3 at the project root).
 */
package salempocket.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One of the game's resource files (".res"), as far as a flat map needs it: its pictures ("image" layers: item
 * icons and the like), its tile textures ("tile" layers: ground variants and the edge and corner blends a tile type
 * lays over its neighbours) and its name ("tooltip" layer). Pictures stay as PNG bytes here; the screen decodes them.
 *
 * The file: "Haven Resource 1", a 2-byte version, then layers, each a NUL-ended name, a 4-byte length and its data.
 */
public final class Res {
    static final byte[] SIG = "Haven Resource 1".getBytes(StandardCharsets.US_ASCII);

    /** A PNG picture inside a resource, with its size (read from the PNG's header). */
    public static class Pic {
        public final byte[] png;
        public final int w, h;

        Pic(byte[] png) throws IOException {
            this.png = png;
            if (png.length >= 4 && (png[0] & 0xff) == 0xff && (png[1] & 0xff) == 0xd8) {
                /* a JPEG (the login screen's painting): its size from its frame header */
                int[] wh = jpegSize(png);
                w = wh[0];
                h = wh[1];
                return;
            }
            if (png.length < 24 || (png[0] & 0xff) != 0x89 || png[1] != 'P' || png[2] != 'N' || png[3] != 'G')
                throw new IOException("not a PNG picture");
            w = be32(png, 16);
            h = be32(png, 20);
        }

        static int[] jpegSize(byte[] b) {
            int o = 2;
            while (o + 9 < b.length) {
                if ((b[o] & 0xff) != 0xff) {
                    o++;
                    continue;
                }
                int mk = b[o + 1] & 0xff;
                int len = ((b[o + 2] & 0xff) << 8) | (b[o + 3] & 0xff);
                if (mk >= 0xc0 && mk <= 0xcf && mk != 0xc4 && mk != 0xc8 && mk != 0xcc)
                    return new int[] {((b[o + 7] & 0xff) << 8) | (b[o + 8] & 0xff), ((b[o + 5] & 0xff) << 8) | (b[o + 6] & 0xff)};
                o += 2 + len;
            }
            return new int[] {1, 1};
        }

        static int be32(byte[] b, int o) {
            return ((b[o] & 0xff) << 24) | ((b[o + 1] & 0xff) << 16) | ((b[o + 2] & 0xff) << 8) | (b[o + 3] & 0xff);
        }
    }

    /** An "image" layer: a picture with its drawing order and offset. */
    public static final class Image extends Pic {
        public final int z, subz, id, ox, oy;

        Image(int z, int subz, int id, int ox, int oy, byte[] png) throws IOException {
            super(png);
            this.z = z;
            this.subz = subz;
            this.id = id;
            this.ox = ox;
            this.oy = oy;
        }
    }

    /** A "tile" layer: 'g' a ground texture, 'b' an edge blend, 'c' a corner blend; id is the blend's mask (1-15). */
    public static final class Tile extends Pic {
        public final char t;
        public final int id, weight;

        Tile(char t, int id, int weight, byte[] png) throws IOException {
            super(png);
            this.t = t;
            this.id = id;
            this.weight = weight;
        }
    }

    public final String name;
    public final int version;
    public final List<Image> images;
    public final List<Tile> ground;
    /** Edge and corner blends by mask - 1 (the mask's bits: 1 west, 2 north, 4 east, 8 south; corners 1 NW, 2 NE, 4 SE, 8 SW). */
    public final List<Tile>[] edges, corners;
    /** The "tooltip" layer: the thing's name, or null. */
    public final String tooltip;
    /** Names of the layers, in order (for tests and logs). */
    public final List<String> layers;
    /** The raw data of the layers a 3D model is made of (vbuf, mesh, mat2, tex, skel...), by layer name, in order. */
    public final java.util.Map<String, List<byte[]>> raw;
    /** An "action" layer (a button in the game's action menu): its category's resource, name, hotkey, and what using it sends. */
    public static final class Action {
        public final String parent, name;
        public final int parentVer;
        public final char key;
        public final String[] ad;

        Action(String parent, int parentVer, String name, char key, String[] ad) {
            this.parent = parent;
            this.parentVer = parentVer;
            this.name = name;
            this.key = key;
            this.ad = ad;
        }
    }

    /** Its "action" layer, or null. */
    public Action action;
    /** Its "pagina" layer: the description text of an action, or null. */
    public String pagina;

    /** The 3D model made from them, once asked for ({@link Model#of}). */
    volatile Object model;

    static final java.util.Set<String> MODEL_LAYERS = new java.util.HashSet<String>(java.util.Arrays.asList(
        "vbuf", "mesh", "mat", "mat2", "tex", "skel", "skan", "boneoff", "neg", "code", "codeentry", "rlink", "audio", "audio2", "light"));

    @SuppressWarnings("unchecked")
    private Res(String name, int version, List<Image> images, List<Tile> tiles, String tooltip, List<String> layers,
                java.util.Map<String, List<byte[]>> raw) {
        this.raw = raw;
        this.name = name;
        this.version = version;
        Collections.sort(images, (a, b) -> a.z != b.z ? a.z - b.z : a.subz - b.subz);
        this.images = Collections.unmodifiableList(images);
        this.tooltip = tooltip;
        this.layers = Collections.unmodifiableList(layers);
        List<Tile> g = new ArrayList<Tile>();
        List<Tile>[] e = new List[15], c = new List[15];
        for (int i = 0; i < 15; i++) {
            e[i] = new ArrayList<Tile>();
            c[i] = new ArrayList<Tile>();
        }
        for (Tile t : tiles) {
            if (t.t == 'g')
                g.add(t);
            else if (t.t == 'b' && t.id >= 1 && t.id <= 15)
                e[t.id - 1].add(t);
            else if (t.t == 'c' && t.id >= 1 && t.id <= 15)
                c[t.id - 1].add(t);
        }
        this.ground = Collections.unmodifiableList(g);
        this.edges = e;
        this.corners = c;
    }

    /** Whether this resource holds a 3D model (or a link to one). */
    /** The file's size (what keeping it in memory costs, roughly). */
    public int bytes;

    /** Its sounds: Ogg Vorbis data of each "audio" / "audio2" layer (one is picked at random to play), with volumes. */
    public List<Object[]> sounds() {
        List<Object[]> l = new ArrayList<Object[]>();
        List<byte[]> a = raw.get("audio");
        if (a != null)
            for (byte[] b : a)
                l.add(new Object[] {b, 1.0});
        List<byte[]> a2 = raw.get("audio2");
        if (a2 != null)
            for (byte[] b : a2) {
                int ver = b.length > 0 ? b[0] : 0;
                if (ver != 1 && ver != 2)
                    continue;
                int o = 1;
                while (o < b.length && b[o] != 0)
                    o++;
                o++;
                double vol = 1.0;
                if (ver == 2 && o + 1 < b.length) {
                    vol = ((b[o] & 0xff) | ((b[o + 1] & 0xff) << 8)) / 1000.0;
                    o += 2;
                }
                if (o < b.length)
                    l.add(new Object[] {java.util.Arrays.copyOfRange(b, o, b.length), vol});
            }
        return l;
    }

    public boolean is3d() {
        /* a texture-only resource counts too: clothes, skins and hair colours are textures laid over a body's mesh */
        return raw.containsKey("mesh") || raw.containsKey("skel") || raw.containsKey("skan") || raw.containsKey("rlink") || raw.containsKey("code")
               || raw.containsKey("mat2") || raw.containsKey("mat") || raw.containsKey("tex");
    }

    /** The picture layer with an id, or null. */
    public Image image(int id) {
        for (Image i : images)
            if (i.id == id)
                return i;
        return null;
    }

    /** The first picture (an item's icon), or null. */
    public Image image() {
        return images.isEmpty() ? null : images.get(0);
    }

    /** A ground texture, picked by weight with a number that is the same for the same tile every time. */
    public Tile ground(int hash) {
        return pick(ground, hash);
    }

    /** The edge blend for a mask (1-15), or null. */
    public Tile edge(int mask, int hash) {
        return mask < 1 || mask > 15 ? null : pick(edges[mask - 1], hash);
    }

    /** The corner blend for a mask (1-15), or null. */
    public Tile corner(int mask, int hash) {
        return mask < 1 || mask > 15 ? null : pick(corners[mask - 1], hash);
    }

    static Tile pick(List<Tile> l, int hash) {
        if (l.isEmpty())
            return null;
        int total = 0;
        for (Tile t : l)
            total += Math.max(1, t.weight);
        int r = Math.floorMod(hash, total);
        for (Tile t : l) {
            r -= Math.max(1, t.weight);
            if (r < 0)
                return t;
        }
        return l.get(l.size() - 1);
    }

    /** A steady mixing of a tile's position (and a salt), for picking variants. */
    public static int hash(int x, int y, int salt) {
        int h = x * 0x27d4eb2d ^ y * 0x165667b1 ^ salt * 0x9e3779b9;
        h ^= h >>> 15;
        h *= 0x85ebca6b;
        h ^= h >>> 13;
        h *= 0xc2b2ae35;
        h ^= h >>> 16;
        return h & 0x7fffffff;
    }

    /** Reads a resource file. Layers this app doesn't use are skipped. */
    public static Res parse(String name, byte[] b) throws IOException {
        if (b.length < SIG.length + 2)
            throw new IOException(name + ": too short to be a resource");
        for (int i = 0; i < SIG.length; i++)
            if (b[i] != SIG[i])
                throw new IOException(name + ": not a resource file");
        int ver = (b[SIG.length] & 0xff) | ((b[SIG.length + 1] & 0xff) << 8);
        int o = SIG.length + 2;
        List<Image> images = new ArrayList<Image>();
        List<Tile> tiles = new ArrayList<Tile>();
        List<String> layers = new ArrayList<String>();
        String tooltip = null;
        Action action = null;
        String pagina = null;
        java.util.Map<String, List<byte[]>> raw = new java.util.HashMap<String, List<byte[]>>();
        while (o < b.length) {
            int e = o;
            while (e < b.length && b[e] != 0)
                e++;
            if (e + 5 > b.length)
                throw new IOException(name + ": a layer is cut off");
            String ln = new String(b, o, e - o, StandardCharsets.US_ASCII);
            o = e + 1;
            int len = (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8) | ((b[o + 2] & 0xff) << 16) | ((b[o + 3] & 0xff) << 24);
            o += 4;
            if (len < 0 || o + len > b.length)
                throw new IOException(name + ": layer " + ln + " runs past the end");
            layers.add(ln);
            try {
                if (ln.equals("image") && len > 11) {
                    int z = s16(b, o), subz = s16(b, o + 2), id = s16(b, o + 5), ox = s16(b, o + 7), oy = s16(b, o + 9);
                    images.add(new Image(z, subz, id, ox, oy, slice(b, o + 11, len - 11)));
                } else if (ln.equals("tile") && len > 4) {
                    tiles.add(new Tile((char) (b[o] & 0xff), b[o + 1] & 0xff, (b[o + 2] & 0xff) | ((b[o + 3] & 0xff) << 8), slice(b, o + 4, len - 4)));
                } else if (ln.equals("tooltip")) {
                    tooltip = new String(b, o, len, StandardCharsets.UTF_8);
                } else if (ln.equals("action")) {
                    action = readAction(slice(b, o, len));
                } else if (ln.equals("pagina")) {
                    pagina = new String(b, o, len, StandardCharsets.UTF_8);
                } else if (MODEL_LAYERS.contains(ln)) {
                    List<byte[]> l = raw.get(ln);
                    if (l == null)
                        raw.put(ln, l = new ArrayList<byte[]>());
                    l.add(slice(b, o, len));
                }
            } catch (IOException x) {
                /* a picture that isn't a PNG: leave it out */
            }
            o += len;
        }
        Res r = new Res(name, ver, images, tiles, tooltip, layers, raw);
        r.bytes = b.length;
        r.action = action;
        r.pagina = pagina;
        return r;
    }

    static Action readAction(byte[] d) {
        int[] o = {0};
        String par = Model.strd(d, o);
        int pv = Model.u16(d, o[0]);
        o[0] += 2;
        String nm = Model.strd(d, o);
        Model.strd(d, o); /* a skill it needs */
        char hk = (char) Model.u16(d, o[0]);
        o[0] += 2;
        int na = Model.u16(d, o[0]);
        o[0] += 2;
        String[] ad = new String[na];
        for (int i = 0; i < na; i++)
            ad[i] = Model.strd(d, o);
        return new Action(par.isEmpty() ? null : par, pv, nm, hk, ad);
    }

    static int s16(byte[] b, int o) {
        return (short) ((b[o] & 0xff) | ((b[o + 1] & 0xff) << 8));
    }

    static byte[] slice(byte[] b, int o, int n) {
        byte[] r = new byte[n];
        System.arraycopy(b, o, r, 0, n);
        return r;
    }
}
