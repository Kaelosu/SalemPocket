/*
 *  Salem Pocket core. Adapted from the Salem game client (haven.MCache, haven.OCache, haven.LinMove, haven.Defrag),
 *  Copyright (C) 2009 Fredrik Tolf and Björn Johannessen, via DonnEssime's Custom-Salem.
 *  Licensed under the GNU Lesser General Public License, version 3 (see LGPL-3 at the project root).
 */
package salempocket.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * What the client knows of the world: the map grids around you (tile types and heights), the tile types' names,
 * resource names, and every object in view with where it is and where it's walking. Filled by {@link Session} from
 * the network; read by the screen. All public reads take the lock and return copies.
 */
public final class World {
    public static final int TILE = 11, GRID = 100;

    /** One 100 x 100 tile map grid. */
    public static final class Grid {
        public final Coord gc;
        public final int[] tiles = new int[GRID * GRID];
        public final int[] z = new int[GRID * GRID];
        /** Claims on each tile (bits, as the desktop's map overlays): 1 someone's land, 2 yours, 4 a village's, 8 your
         *  village's, 16 a realm's. */
        public final int[] ol = new int[GRID * GRID];
        public long id;
        public String name;
        /** Different for every grid that arrives (a grid sent again is a new one): for the screen's picture caches. */
        public int seq;

        Grid(Coord gc) {
            this.gc = gc;
        }

        public int tile(int x, int y) {
            return tiles[x + y * GRID];
        }

        public int height(int x, int y) {
            return z[x + y * GRID];
        }
    }

    /** An object: a creature, a person, a tree, a building, an item on the ground... */
    public static final class Gob {
        public final long id;
        public int frame;
        /** Its place in game units, and facing (radians). */
        public Coord rc = new Coord(0, 0);
        public double angle;
        /** Its look: a resource id (a plain drawable, or a composite's base for people and creatures). */
        public int resId = -1;
        public boolean composite;
        /** Walking: from s to t over c steps of 60 ms, a fraction a of the way so far (when it started, for between steps). */
        Coord ls, lt;
        int lc;
        double la;
        long lAt;
        public String speech;
        public String buddy;
        public int health = 4;
        /** Sprite data that came with its resource (a growth stage, a size...), or null. */
        public byte[] sdt;
        /** Raised by this much (game units). */
        public float zoff;
        /** A composite's parts: models with their textures ({@link Mod}), things held or worn ({@link Equ}), and poses. */
        public List<Mod> mods = java.util.Collections.emptyList();
        public List<Equ> equ = java.util.Collections.emptyList();
        /** Pose resources (animations) and their sprite data; the changing pose sequence number. */
        public List<int[]> poses = java.util.Collections.emptyList();
        public int poseSeq = -1;
        /** A one-off move (a swing, an attack) played once over the others, at least `ttime` seconds; and a count
         *  that goes up each time one comes. */
        public List<int[]> tposes = java.util.Collections.emptyList();
        public float ttime;
        public int tposeCount;
        /** Goes up with every change to its looks. */
        public int looks;
        /** Effects on it (climbing, a glow, a sound...): overlay id to [resource id, sprite data bytes..., start time]. */
        public java.util.Map<Integer, Object[]> overlays = java.util.Collections.emptyMap();
        /** OD_LUMIN: it gives light (a fire, a torch): offset x, y, size, strength; or null. */
        public int[] lumin;

        /** A thing that isn't in the world (a building's outline while placing it). */
        public static Gob ghost(int resId, byte[] sdt, Coord rc, double angle) {
            Gob g = new Gob(-1, 0);
            g.resId = resId;
            g.sdt = sdt;
            g.rc = rc;
            g.angle = angle;
            return g;
        }

        Gob(long id, int frame) {
            this.id = id;
            this.frame = frame;
        }

        /** Where it is now, game units: on its walk if it is walking. */
        public double[] pos(long now) {
            if (ls == null || lc <= 0)
                return new double[] {rc.x, rc.y};
            double a = la + ((now - lAt) / 1000.0) / (lc * 0.06) * 0.9;
            if (a > 1)
                a = 1;
            return new double[] {ls.x + (lt.x - ls.x) * a, ls.y + (lt.y - ls.y) * a};
        }

        public boolean moving() {
            return ls != null;
        }

        /** The way it is walking (a unit vector), or null. */
        public double[] heading() {
            if (ls == null || lt == null)
                return null;
            double dx = lt.x - ls.x, dy = lt.y - ls.y, l = Math.hypot(dx, dy);
            return l < 1e-6 ? null : new double[] {dx / l, dy / l};
        }

        Gob copy() {
            Gob g = new Gob(id, frame);
            g.rc = rc;
            g.angle = angle;
            g.resId = resId;
            g.composite = composite;
            g.ls = ls;
            g.lt = lt;
            g.lc = lc;
            g.la = la;
            g.lAt = lAt;
            g.speech = speech;
            g.buddy = buddy;
            g.health = health;
            g.sdt = sdt;
            g.zoff = zoff;
            g.mods = mods;
            g.equ = equ;
            g.poses = poses;
            g.poseSeq = poseSeq;
            g.tposes = tposes;
            g.ttime = ttime;
            g.tposeCount = tposeCount;
            g.looks = looks;
            g.overlays = overlays;
            g.lumin = lumin;
            return g;
        }
    }

    /** A composite's model: a mesh resource and the resources whose materials paint it. */
    public static final class Mod {
        public final int res;
        public final int[] tex;

        public Mod(int res, int[] tex) {
            this.res = res;
            this.tex = tex;
        }
    }

    /** Something a composite holds or wears: a kind (0 a model, 1 a light), the bone it's at, its resource, an offset. */
    public static final class Equ {
        public final int type, res;
        public final String at;
        public final float[] off;

        public Equ(int type, String at, int res, float[] off) {
            this.type = type;
            this.at = at;
            this.res = res;
            this.off = off;
        }
    }

    private final Map<Coord, Grid> grids = new HashMap<Coord, Grid>();
    private final Map<Coord, long[]> requests = new HashMap<Coord, long[]>();
    private final String[] tilesets = new String[256];
    private final int[] tilesetVers = new int[256];
    /** Goes up whenever the server names tile types (so ground painted before that is painted again). */
    public volatile int tilemapSeq;
    private final Map<Integer, Integer> resVers = new HashMap<Integer, Integer>();
    private int gridSeq;
    private final Map<Integer, String> resNames = new HashMap<Integer, String>();
    private final Map<Long, Gob> gobs = new HashMap<Long, Gob>();
    private final Map<Long, Integer> deleted = new HashMap<Long, Integer>();
    private final Map<Integer, Defrag> frags = new HashMap<Integer, Defrag>();
    /** Goes up when anything the screen shows changes. */
    public volatile int version;

    /* ---------------------------------------------------------------- reads, for the screen */

    public synchronized Grid grid(Coord gc) {
        return grids.get(gc);
    }

    public synchronized List<Grid> grids() {
        return new ArrayList<Grid>(grids.values());
    }

    public synchronized String tileset(int id) {
        return id >= 0 && id < 256 ? tilesets[id] : null;
    }

    public synchronized String resName(int id) {
        return resNames.get(id);
    }

    public synchronized int tilesetVersion(int id) {
        return id >= 0 && id < 256 && tilesets[id] != null ? tilesetVers[id] : -1;
    }

    public synchronized int resVersion(int id) {
        Integer v = resVers.get(id);
        return v == null ? -1 : v;
    }

    /** The tile type number at a tile position (tiles, not game units), or -1 if that grid isn't here. */
    public synchronized int tileNum(int tx, int ty) {
        Grid g = grids.get(new Coord(Math.floorDiv(tx, GRID), Math.floorDiv(ty, GRID)));
        if (g == null)
            return -1;
        return g.tile(tx - g.gc.x * GRID, ty - g.gc.y * GRID);
    }

    /** The object itself, not a copy (for tests, holding the lock). */
    Gob live(long id) {
        return gobs.get(id);
    }

    public synchronized Gob gob(long id) {
        Gob g = gobs.get(id);
        return g == null ? null : g.copy();
    }

    public synchronized List<Gob> gobs() {
        List<Gob> l = new ArrayList<Gob>(gobs.size());
        for (Gob g : gobs.values())
            l.add(g.copy());
        return l;
    }

    /** The tile type's name under a game-unit position, or null if that grid isn't here. */
    public synchronized String tileAt(int x, int y) {
        Coord tc = new Coord(x, y).div(TILE);
        Grid g = grids.get(tc.div(GRID));
        if (g == null)
            return null;
        return tilesets[g.tile(tc.x - g.gc.x * GRID, tc.y - g.gc.y * GRID)];
    }

    /* ---------------------------------------------------------------- the map */

    synchronized void tilemap(Msg m) {
        while (!m.eom()) {
            int id = m.uint8();
            String name = m.string();
            tilesetVers[id] = m.uint16();
            tilesets[id] = name;
        }
        tilemapSeq++;
        version++;
    }

    synchronized void resId(int id, String name, int ver) {
        resNames.put(id, name);
        resVers.put(id, ver);
        version++;
    }

    /** Asks for the grids around a place (game units) that aren't here: within `radius` grids. */
    public synchronized void want(Coord pos, int radius) {
        Coord gc = pos.div(TILE * GRID);
        for (int dy = -radius; dy <= radius; dy++)
            for (int dx = -radius; dx <= radius; dx++) {
                Coord c = new Coord(gc.x + dx, gc.y + dy);
                if (!grids.containsKey(c) && !requests.containsKey(c))
                    requests.put(c, new long[] {0, 0});
            }
    }

    /** The map requests due now (each grid asked at most once a second, 5 times): to send as MSG_MAPREQ. */
    synchronized List<Coord> dueRequests(long now) {
        List<Coord> out = new ArrayList<Coord>();
        for (Iterator<Map.Entry<Coord, long[]>> it = requests.entrySet().iterator(); it.hasNext();) {
            Map.Entry<Coord, long[]> e = it.next();
            long[] r = e.getValue();
            if (now - r[0] > 1000) {
                r[0] = now;
                if (++r[1] > 5)
                    it.remove();
                else
                    out.add(e.getKey());
            }
        }
        return out;
    }

    /** A map-data packet (part of a grid, the parts put back together by offset). */
    synchronized void mapdata(Msg m, long now) {
        int pkt = m.int32();
        int off = m.uint16();
        int len = m.uint16();
        Defrag d = frags.get(pkt);
        if (d == null)
            frags.put(pkt, d = new Defrag(len));
        d.add(m.blob, 8, m.blob.length - 8, off);
        d.last = now;
        if (d.done()) {
            frags.remove(pkt);
            grid(new Msg(0, d.blob));
        }
        for (Iterator<Defrag> it = frags.values().iterator(); it.hasNext();)
            if (now - it.next().last > 10000)
                it.remove();
    }

    private void grid(Msg m) {
        Coord gc = m.coord();
        if (!requests.containsKey(gc) && !grids.containsKey(gc))
            return; /* not asked for (any more) */
        requests.remove(gc);
        Grid g = new Grid(gc);
        String mm = m.string();
        g.name = mm.isEmpty() ? null : mm;
        int[] pfl = new int[256];
        while (true) {
            int p = m.uint8();
            if (p == 255)
                break;
            pfl[p] = m.uint8();
        }
        Msg b = m.inflate();
        g.id = b.int64();
        for (int i = 0; i < g.tiles.length; i++)
            g.tiles[i] = b.uint8();
        for (int i = 0; i < g.z.length; i++)
            g.z[i] = b.int16();
        /* claims: plots of land, each a rectangle of tiles */
        while (!b.eom()) {
            int pidx = b.uint8();
            if (pidx == 255)
                break;
            int fl = pfl[pidx], type = b.uint8();
            int x1 = b.uint8(), y1 = b.uint8(), x2 = b.uint8(), y2 = b.uint8();
            int bit = type == 0 ? ((fl & 1) == 1 ? 2 : 1) : type == 1 ? ((fl & 1) == 1 ? 8 : 4) : 16;
            for (int y = y1; y <= y2 && y < GRID; y++)
                for (int x = x1; x <= x2 && x < GRID; x++)
                    g.ol[x + y * GRID] |= bit;
        }
        g.seq = ++gridSeq;
        grids.put(gc, g);
        version++;
    }

    synchronized void invalidate(Msg m) {
        int t = m.uint8();
        if (t == 0) {
            Coord c = m.coord();
            grids.remove(c);
            requests.put(c, new long[] {0, 0});
        } else if (t == 1) {
            Coord ul = m.coord(), lr = m.coord();
            for (Iterator<Coord> it = grids.keySet().iterator(); it.hasNext();) {
                Coord c = it.next();
                if (c.x < ul.x || c.y < ul.y || c.x > lr.x || c.y > lr.y)
                    it.remove();
            }
            for (Iterator<Coord> it = requests.keySet().iterator(); it.hasNext();) {
                Coord c = it.next();
                if (c.x < ul.x || c.y < ul.y || c.x > lr.x || c.y > lr.y)
                    it.remove();
            }
        } else if (t == 2) {
            grids.clear();
            requests.clear();
        }
        version++;
    }

    /* ---------------------------------------------------------------- your actions and attributes */

    /** An action the game lets you use (a button of its action menu): its resource, and whether it's usable now. */
    public static final class Pagina {
        public final String res;
        public final int ver;
        public boolean enabled = true;
        /** A cooldown or progress: how far along (thousandths) and over how long, or 0. */
        public int meter, dtime;

        Pagina(String res, int ver) {
            this.res = res;
            this.ver = ver;
        }
    }

    /** A buff or debuff on you (shown as small icons): its picture, its own text, a meter, a number, a countdown. */
    public static final class Buff {
        public final int id;
        public int resId;
        /** Its text if the server gave one (else the resource's name). */
        public String tt;
        /** A meter (percent, -1 none), a number to show on it (-1 none), and a countdown (cmeter percent left over cticks). */
        public int ameter = -1, nmeter = -1, cmeter = -1, cticks = -1;
        public boolean major;
        public long gettime;

        Buff(int id) {
            this.id = id;
        }

        Buff copy() {
            Buff b = new Buff(id);
            b.resId = resId;
            b.tt = tt;
            b.ameter = ameter;
            b.nmeter = nmeter;
            b.cmeter = cmeter;
            b.cticks = cticks;
            b.major = major;
            b.gettime = gettime;
            return b;
        }
    }

    /** The sun or moon: ambient, diffuse and specular colours (0xAARRGGBB) and its direction, in turns. */
    public static final class Light {
        public int amb = 0xff808080, dif = 0xffffffff, spc = 0xffffffff;
        public double ang = 0.125, elev = 0.15;
        /** The season (0 spring ... 3 winter) and server time in seconds, if told. */
        public int season = -1;
        public long time;

        Light copy() {
            Light l = new Light();
            l.amb = amb; l.dif = dif; l.spc = spc; l.ang = ang; l.elev = elev; l.season = season; l.time = time;
            return l;
        }
    }

    private Light light = new Light();
    public volatile int lightVersion;

    /** RMSG_GLOBLOB: time, astronomy (skipped), light and sky (skipped). */
    synchronized void globlob(Msg m) {
        m.uint8();
        while (!m.eom()) {
            int t = m.uint8();
            if (t == 0) {
                light.time = m.int32();
                light.season = m.uint8();
            } else if (t == 2) {
                light.amb = m.color();
                light.dif = m.color();
                light.spc = m.color();
                light.ang = m.int32() / 1000000.0;
                light.elev = m.int32() / 1000000.0;
            } else if (t == 3) {
                if (m.uint16() != 65535 && m.uint16() != 65535)
                    m.int32();
            } else if (t == 1) {
                /* astronomy: day and year fractions, moon phase... we don't use it; it's the rest of the blob */
                return;
            } else {
                return;
            }
            lightVersion++;
        }
    }

    public synchronized Light light() {
        return light.copy();
    }

    /** Your party: its members' object ids, the leader, and each member's colour and place (null when out of sight). */
    public static final class Member {
        public final long id;
        public int color = 0xff000000;
        public Coord c;

        Member(long id) {
            this.id = id;
        }
    }

    private Map<Long, Member> party = new java.util.LinkedHashMap<Long, Member>();
    private long leader = -1;
    public volatile int partyVersion;

    /** RMSG_PARTY: the member list, the leader, or one member's colour and place. */
    synchronized void party(Msg m) {
        while (!m.eom()) {
            int t = m.uint8();
            if (t == 0) {
                Map<Long, Member> n = new java.util.LinkedHashMap<Long, Member>();
                while (true) {
                    long id = m.int32();
                    if (id < 0)
                        break;
                    Member old = party.get(id);
                    n.put(id, old != null ? old : new Member(id));
                }
                party = n;
            } else if (t == 1) {
                leader = m.int32();
            } else if (t == 2) {
                Member mb = party.get((long) m.int32());
                Coord c = m.uint8() == 1 ? m.coord() : null;
                int col = m.color();
                if (mb != null) {
                    mb.c = c;
                    mb.color = col;
                }
            } else {
                break;
            }
        }
        partyVersion++;
    }

    public synchronized List<Member> party() {
        List<Member> l = new ArrayList<Member>();
        for (Member mb : party.values()) {
            Member c = new Member(mb.id);
            c.color = mb.color;
            c.c = mb.c;
            l.add(c);
        }
        return l;
    }

    public synchronized long leader() {
        return leader;
    }

    private final Map<Integer, Buff> buffs = new java.util.TreeMap<Integer, Buff>();
    public volatile int buffVersion;

    /** RMSG_BUFF: "clear", "set" (id, resource, text, meters, major) or "rm" (id). */
    synchronized void buff(Msg m) {
        String what = m.string();
        if (what.equals("clear")) {
            buffs.clear();
        } else if (what.equals("set")) {
            int id = m.int32();
            Buff b = buffs.get(id);
            if (b == null)
                buffs.put(id, b = new Buff(id));
            b.resId = m.uint16();
            String tt = m.string();
            b.tt = tt.isEmpty() ? null : tt;
            b.ameter = m.int32();
            b.nmeter = m.int32();
            b.cmeter = m.int32();
            b.cticks = m.int32();
            b.major = m.uint8() != 0;
            b.gettime = System.currentTimeMillis();
        } else if (what.equals("rm")) {
            buffs.remove(m.int32());
        }
        buffVersion++;
    }

    /** Your buffs, copied. */
    public synchronized List<Buff> buffs() {
        List<Buff> l = new ArrayList<Buff>();
        for (Buff b : buffs.values())
            l.add(b.copy());
        return l;
    }

    private final Map<String, Pagina> paginae = new java.util.LinkedHashMap<String, Pagina>();
    private final Map<String, int[]> cattr = new HashMap<String, int[]>();
    /** Goes up when the actions or attributes change. */
    public volatile int paginaeVersion;

    synchronized void paginae(Msg m) {
        while (!m.eom()) {
            int act = m.uint8();
            String nm = m.string();
            int ver = m.uint16();
            if (act == '+') {
                Pagina p = new Pagina(nm, ver);
                int t;
                while ((t = m.uint8()) != 0) {
                    if (t == '!') {
                        p.enabled = false;
                    } else if (t == '*') {
                        p.meter = m.int32();
                        p.dtime = m.int32();
                    }
                }
                paginae.put(nm, p);
            } else if (act == '-') {
                paginae.remove(nm);
            }
        }
        paginaeVersion++;
    }

    synchronized void cattr(Msg m) {
        while (!m.eom()) {
            String nm = m.string();
            int base = m.int32(), comp = m.int32();
            cattr.put(nm, new int[] {base, comp});
        }
        paginaeVersion++;
    }

    /** The actions you have, in the order the game gave them. */
    public synchronized List<Pagina> paginae() {
        return new ArrayList<Pagina>(paginae.values());
    }

    /** A character attribute: its base and its value now (with bonuses), or null. */
    public synchronized int[] attr(String name) {
        int[] a = cattr.get(name);
        return a == null ? null : a.clone();
    }

    /** Puts a grid in directly (tests, previews). */
    synchronized void putGrid(Grid g) {
        g.seq = ++gridSeq;
        grids.put(g.gc, g);
        version++;
    }

    /* ---------------------------------------------------------------- objects */

    /** The object an object-delta is about (made if new), or null if it was removed in a later frame. */
    Gob gobFor(long id, int frame) {
        Gob g = gobs.get(id);
        if (g == null) {
            Integer del = deleted.get(id);
            if (del != null) {
                if (del >= frame)
                    return null;
                deleted.remove(id);
            }
            g = new Gob(id, frame);
            gobs.put(id, g);
            return g;
        }
        /* a change the object has already had (the server sends some again, and they can come late): an old
         * position or facing must not undo a newer one */
        if (g.frame >= frame)
            return null;
        return g;
    }

    void remove(long id, int frame) {
        if (gobs.containsKey(id)) {
            Integer del = deleted.get(id);
            if (del == null || del < frame) {
                gobs.remove(id);
                deleted.put(id, frame);
            }
        }
    }

    void linbeg(Gob g, Coord s, Coord t, int c, long now) {
        g.ls = s;
        g.lt = t;
        g.lc = c;
        g.la = 0;
        g.lAt = now;
    }

    void linstep(Gob g, int l, long now) {
        if (g.ls == null)
            return;
        if (l < 0 || l >= g.lc) {
            g.ls = null;
        } else {
            double a = (double) l / g.lc;
            if (a > g.la) {
                g.la = a;
                g.lAt = now;
            }
        }
    }

    void changed() {
        version++;
    }

    /** Puts a fragmented packet back together. */
    static final class Defrag {
        final byte[] blob;
        long last;
        private final int[] m1 = new int[20], m2 = new int[20];

        Defrag(int len) {
            blob = new byte[len];
            m1[0] = 0;
            m2[0] = len;
            for (int i = 1; i < 20; i++)
                m1[i] = -1;
        }

        private void addm(int a, int b) {
            for (int i = 0; i < m1.length; i++)
                if (m1[i] == -1) {
                    m1[i] = a;
                    m2[i] = b;
                    return;
                }
            throw new IllegalStateException("too many missing pieces");
        }

        void add(byte[] src, int soff, int slen, int off) {
            System.arraycopy(src, soff, blob, off, slen);
            for (int i = 0; i < m1.length; i++) {
                if (m1[i] == -1)
                    continue;
                int a = m1[i], b = m2[i], s1 = off, s2 = off + slen;
                if (a >= s1 && b <= s2)
                    m1[i] = -1;
                else if (a >= s1 && a < s2 && b >= s2)
                    m1[i] = s2;
                else if (a < s1 && b >= s1 && b <= s2)
                    m2[i] = s1;
                else if (a < s1 && b > s2) {
                    m2[i] = s1;
                    addm(s2, b);
                }
            }
        }

        boolean done() {
            for (int v : m1)
                if (v != -1)
                    return false;
            return true;
        }
    }
}
