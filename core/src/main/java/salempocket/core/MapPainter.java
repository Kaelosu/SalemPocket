/*
 *  Salem Pocket core. Licensed under the GNU Lesser General Public License, version 3 (see LGPL-3 at the project root).
 */
package salempocket.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Draws the map from above: tiles coloured by type and shaded by height, objects as markers (you, people, creatures,
 * trees, buildings, items), names and speech. Draws through {@link Gfx}, so the phone (Android's Canvas) and the
 * desktop previews (Java 2D) share it.
 */
public final class MapPainter {
    /** The few drawing calls the painter needs. Colours are 0xAARRGGBB; sizes and widths are in pixels. */
    public interface Gfx {
        void rect(float x, float y, float w, float h, int color);

        void circle(float cx, float cy, float r, int color);

        void ring(float cx, float cy, float r, float width, int color);

        void line(float x1, float y1, float x2, float y2, float width, int color);

        /** Text with its left baseline at (x, y). */
        void text(String s, float x, float y, float size, int color, boolean bold);

        float textWidth(String s, float size);

        /** Draws a picture from a resource, scaled into the rectangle (decoding it the first time); false if it can't. */
        boolean image(Res.Pic pic, float x, float y, float w, float h);

        /** Draws the kept picture made under `key` with {@link #record}, scaled into the rectangle; false if there's none. */
        boolean picture(Object key, float x, float y, float w, float h);

        /** Starts a picture of w x h pixels to keep under `key` (replacing any old one); draw on what it returns. */
        Gfx record(Object key, int w, int h);

        /** Finishes a picture started with {@link #record}. */
        void done(Gfx rec);
    }

    /** Where the game's looks come from (tile textures, item pictures); null draws plain colours. */
    public ResLoader looks;
    /** Pictures of the map made this way: by tile type textures when there are, else colours. */
    public boolean textures = true;
    /** Land claims shown on the ground (their colours and borders), and a claim being staked out (tiles x1, y1, x2, y2). */
    public volatile boolean claims = true;
    public volatile int[] proposal;
    /** Claim colours by bit: someone's land, yours, a village's, your village's, a realm's (the desktop's, stronger). */
    static final int[] CLAIM_COLOURS = {0xffff0080, 0xff3070ff, 0xffff3030, 0xffa040ff, 0xffd02020};
    /** Names and speech over things (off for a minimap). */
    public boolean labels = true;

    /** Where the view looks: centre in game units, pixels per game unit, and the view's size in pixels. */
    public double cx, cy, scale = 1.2;
    public int w, h;
    /** Pixels per density-independent pixel (about 3 on a phone, 1 on a PC): sizes of markers, labels and lines. */
    public float dp = 1;

    public float sx(double x) {
        return (float) ((x - cx) * scale + w / 2.0);
    }

    public float sy(double y) {
        return (float) ((y - cy) * scale + h / 2.0);
    }

    /** The game-unit position of a point on the screen. */
    public Coord toWorld(float x, float y) {
        return new Coord((int) Math.round((x - w / 2.0) / scale + cx), (int) Math.round((y - h / 2.0) / scale + cy));
    }

    /* ---------------------------------------------------------------- colours */

    private final Map<String, Integer> tileColours = new HashMap<String, Integer>();

    /** A tile type's colour, from words in its name (water, sand, grass...); others get a steady earthy colour. */
    public int tileColour(String name) {
        if (name == null)
            return 0xff1b1f24;
        Integer c = tileColours.get(name);
        if (c != null)
            return c;
        String n = name.toLowerCase(Locale.ROOT);
        int col;
        if (n.contains("deep"))
            col = 0xff1e4f7a;
        else if (n.contains("water") || n.contains("lake") || n.contains("river") || n.contains("sea"))
            col = 0xff3b7cb0;
        else if (n.contains("beach") || n.contains("sand"))
            col = 0xffd8c38a;
        else if (n.contains("swamp") || n.contains("bog") || n.contains("marsh") || n.contains("fen"))
            col = 0xff4d5f3a;
        else if (n.contains("plow") || n.contains("field") || n.contains("farm"))
            col = 0xff7a5a36;
        else if (n.contains("dirt") || n.contains("mud") || n.contains("clay") || n.contains("path"))
            col = 0xff8a6a45;
        else if (n.contains("wald") || n.contains("forest") || n.contains("leaf") || n.contains("pine") || n.contains("wood"))
            col = 0xff2f5a32;
        else if (n.contains("grass") || n.contains("meadow") || n.contains("moor") || n.contains("heath") || n.contains("savanna")
                 || n.contains("prairie") || n.contains("field"))
            col = 0xff5e8a3e;
        else if (n.contains("mountain") || n.contains("rock") || n.contains("cliff") || n.contains("stone") || n.contains("gravel"))
            col = 0xff7d7f82;
        else if (n.contains("mine") || n.contains("cave") || n.contains("nil"))
            col = 0xff3a3530;
        else if (n.contains("floor") || n.contains("plank") || n.contains("board") || n.contains("brick") || n.contains("paving")
                 || n.contains("cobble"))
            col = 0xff9a8466;
        else if (n.contains("snow") || n.contains("ice"))
            col = 0xffe6eef2;
        else {
            int hsh = n.hashCode();
            int r = 90 + (hsh & 0x3f), g = 90 + ((hsh >> 6) & 0x3f), b = 60 + ((hsh >> 12) & 0x2f);
            col = 0xff000000 | (r << 16) | (g << 8) | b;
        }
        tileColours.put(name, col);
        return col;
    }

    static int shade(int c, double f) {
        int r = (c >> 16) & 0xff, g = (c >> 8) & 0xff, b = c & 0xff;
        r = (int) Math.max(0, Math.min(255, r * f));
        g = (int) Math.max(0, Math.min(255, g * f));
        b = (int) Math.max(0, Math.min(255, b * f));
        return (c & 0xff000000) | (r << 16) | (g << 8) | b;
    }

    /** What kind of object a resource name is, for its marker. */
    public enum Kind {YOU, PERSON, CREATURE, TREE, BUSH, BUILDING, ITEM, OTHER}

    public static Kind kind(String res, boolean you) {
        if (you)
            return Kind.YOU;
        if (res == null)
            return Kind.OTHER;
        if (res.contains("/borka/"))
            return Kind.PERSON;
        if (res.contains("/kritter/"))
            return Kind.CREATURE;
        if (res.contains("/trees/") || res.contains("tree"))
            return Kind.TREE;
        if (res.contains("/bushes/") || res.contains("bush") || res.contains("/herbs/"))
            return Kind.BUSH;
        if (res.contains("/invobjs/"))
            return Kind.ITEM;
        if (res.contains("/terobjs/arch/") || res.contains("house") || res.contains("palisade") || res.contains("wall")
            || res.contains("gate") || res.contains("fence"))
            return Kind.BUILDING;
        return Kind.OTHER;
    }

    static final int[] KIND_COLOUR = {0xffffffff, 0xff7dd3fc, 0xfff87171, 0xff166534, 0xff4d7c0f, 0xffa8a29e, 0xfffacc15, 0xffcbd5e1};

    /** A short name for an object: the last part of its resource name. */
    public static String shortName(String res) {
        if (res == null)
            return "?";
        String s = res;
        int i = s.lastIndexOf('/');
        if (i >= 0 && i < s.length() - 1)
            s = s.substring(i + 1);
        return s;
    }

    /* ---------------------------------------------------------------- drawing */

    /** Draws everything; `selected` (an object id, or -1) gets a ring and its name. */
    public void paint(Gfx g, World world, long player, long selected, long now) {
        g.rect(0, 0, w, h, 0xff0d1117);
        double px = scale * World.TILE;
        /* the tiles in view */
        int tx0 = (int) Math.floor((cx - w / 2.0 / scale) / World.TILE) - 1, tx1 = (int) Math.ceil((cx + w / 2.0 / scale) / World.TILE) + 1;
        int ty0 = (int) Math.floor((cy - h / 2.0 / scale) / World.TILE) - 1, ty1 = (int) Math.ceil((cy + h / 2.0 / scale) / World.TILE) + 1;
        if (looks != null && textures) {
            paintChunks(g, world, tx0, ty0, tx1, ty1, px);
        } else {
            Tiles ts = new Tiles(world);
            for (int ty = ty0; ty <= ty1; ty++)
                for (int tx = tx0; tx <= tx1; tx++)
                    if (ts.num(tx, ty) >= 0)
                        g.rect(sx(tx * World.TILE), sy(ty * World.TILE), (float) px + 0.6f, (float) px + 0.6f, shade(tileColour(ts.name(tx, ty)), ts.light(tx, ty)));
            /* grid lines when close */
            if (px >= 14 * dp) {
                for (int tx = tx0; tx <= tx1; tx++)
                    g.line(sx(tx * World.TILE), 0, sx(tx * World.TILE), h, dp, 0x18000000);
                for (int ty = ty0; ty <= ty1; ty++)
                    g.line(0, sy(ty * World.TILE), w, sy(ty * World.TILE), dp, 0x18000000);
            }
        }
        /* objects: big ones first, you last */
        List<World.Gob> gobs = world.gobs();
        List<Object[]> draw = new ArrayList<Object[]>();
        for (World.Gob o : gobs) {
            String res = world.resName(o.resId);
            Kind k = kind(res, o.id == player);
            draw.add(new Object[] {o, res, k});
        }
        Collections.sort(draw, (a, b) -> ((Kind) b[2]).ordinal() - ((Kind) a[2]).ordinal());
        float u = (float) Math.max(3 * dp, Math.min(12 * dp, scale * 4));
        for (Object[] d : draw) {
            World.Gob o = (World.Gob) d[0];
            Kind k = (Kind) d[2];
            double[] p = o.pos(now);
            float x = sx(p[0]), y = sy(p[1]);
            if (x < -30 || y < -30 || x > w + 30 || y > h + 30)
                continue;
            int col = KIND_COLOUR[k.ordinal()];
            Res.Image icon = k == Kind.ITEM ? icon((String) d[1], world.resVersion(o.resId)) : null;
            if (icon != null) {
                float s = (float) Math.max(18 * dp, Math.min(48 * dp, px * 1.1));
                g.circle(x, y, s * 0.62f, 0x66000000);
                if (g.image(icon, x - s / 2, y - s / 2, s, s)) {
                    if (o.id == selected)
                        g.ring(x, y, s * 0.75f, 2 * dp, 0xfffacc15);
                    continue;
                }
            }
            switch (k) {
                case TREE:
                    g.circle(x, y, u * 1.5f, 0xcc14532d);
                    g.circle(x, y, u * 0.9f, col);
                    break;
                case BUSH:
                    g.circle(x, y, u * 0.8f, col);
                    break;
                case BUILDING:
                    g.rect(x - u * 1.2f, y - u * 1.2f, u * 2.4f, u * 2.4f, col);
                    break;
                case ITEM:
                    g.rect(x - u * 0.4f, y - u * 0.4f, u * 0.8f, u * 0.8f, col);
                    break;
                case OTHER:
                    g.rect(x - u * 0.6f, y - u * 0.6f, u * 1.2f, u * 1.2f, col);
                    break;
                default: {
                    /* you, people and creatures: a dot with a facing tick */
                    float r = k == Kind.YOU ? u * 1.1f : u;
                    g.circle(x, y, r + 1.5f * dp, 0xaa000000);
                    g.circle(x, y, r, col);
                    g.line(x, y, (float) (x + Math.cos(o.angle) * r * 1.8), (float) (y + Math.sin(o.angle) * r * 1.8), 2 * dp, col);
                    if (k == Kind.YOU)
                        g.ring(x, y, r + 5 * dp, 2 * dp, 0xff2dd4bf);
                    break;
                }
            }
            if (!labels)
                continue;
            String label = o.buddy != null ? o.buddy : (k == Kind.PERSON || o.id == selected) ? shortName((String) d[1]) : null;
            float ts = 12 * dp;
            if (label != null) {
                float tw = g.textWidth(label, ts);
                g.rect(x - tw / 2 - 4 * dp, y - u - 22 * dp, tw + 8 * dp, 16 * dp, 0xaa0d1117);
                g.text(label, x - tw / 2, y - u - 10 * dp, ts, 0xffe6edf3, false);
            }
            if (o.speech != null) {
                float tw = g.textWidth(o.speech, ts);
                g.rect(x - tw / 2 - 6 * dp, y - u - 44 * dp, tw + 12 * dp, 18 * dp, 0xeefaf7f0);
                g.text(o.speech, x - tw / 2, y - u - 31 * dp, ts, 0xff111111, false);
            }
            if (o.id == selected)
                g.ring(x, y, u * 2.2f, 2 * dp, 0xfffacc15);
        }
    }

    /* ---------------------------------------------------------------- the game's own looks */

    /** An item's picture (for things lying on the ground), if its resource is here. */
    Res.Image icon(String res, int ver) {
        if (looks == null || res == null || !res.startsWith("gfx/invobjs/"))
            return null;
        Res r = looks.get(res, ver);
        return r == null ? null : r.image();
    }

    /** The tile numbers around, read straight from the grids (they don't change once here). */
    static final class Tiles {
        final World world;
        World.Grid last;

        Tiles(World world) {
            this.world = world;
        }

        World.Grid grid(int tx, int ty) {
            int gx = Math.floorDiv(tx, World.GRID), gy = Math.floorDiv(ty, World.GRID);
            if (last == null || last.gc.x != gx || last.gc.y != gy)
                last = world.grid(new Coord(gx, gy));
            return last;
        }

        int num(int tx, int ty) {
            World.Grid g = grid(tx, ty);
            return g == null ? -1 : g.tile(tx - g.gc.x * World.GRID, ty - g.gc.y * World.GRID);
        }

        int ol(int tx, int ty) {
            World.Grid g = grid(tx, ty);
            return g == null ? 0 : g.ol[tx - g.gc.x * World.GRID + (ty - g.gc.y * World.GRID) * World.GRID];
        }

        int z(int tx, int ty, int dflt) {
            World.Grid g = grid(tx, ty);
            return g == null ? dflt : g.height(tx - g.gc.x * World.GRID, ty - g.gc.y * World.GRID);
        }

        String name(int tx, int ty) {
            int n = num(tx, ty);
            return n < 0 ? null : world.tileset(n);
        }

        /** Light from the north-west: brighter where the ground rises towards it. */
        double light(int tx, int ty) {
            int z = z(tx, ty, 0);
            int zw = z(tx - 1, ty, z), zn = z(tx, ty - 1, z);
            return 1.0 + Math.max(-0.35, Math.min(0.35, ((z - zw) + (z - zn)) * 0.012));
        }
    }

    /** A height difference across one tile at least this big is a cliff (game units; a tile is 11 wide). */
    public static final int CLIFF = 16;
    /** Steep ground painted as rock (the flat map); the 3D view stands real cliff walls up instead. */
    public boolean cliffRock = true;
    /** Slopes shaded into the picture (the flat map); the 3D view lights its ground itself. */
    public boolean bakeLight = true;
    /** The texture cliffs are painted with. */
    static final String ROCK = "gfx/tiles/mountain";

    /** Tiles per side of a kept map picture (a grid is 4 x 4 of them). */
    public static final int CHUNK = 25;
    /** At most this many map pictures are made per frame (the rest show their old picture until their turn). */
    public int chunkBudget = 2;
    /** How many map pictures have been made (tests, and the phone's frame-time notes). */
    public int chunksMade;

    /** What a kept map picture was made from, to know when it's out of date. */
    static final class ChunkInfo {
        long base;
        boolean complete;
        int gen;
    }

    private final Map<Long, ChunkInfo> chunks = new java.util.LinkedHashMap<Long, ChunkInfo>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, ChunkInfo> e) {
            return size() > 400;
        }
    };

    /** Pixels per tile in kept pictures, for the zoom: a power of two from 4 to 32. */
    static int detail(double px) {
        int d = 4;
        while (d < 32 && d < px * 0.9)
            d <<= 1;
        return d;
    }

    private void paintChunks(Gfx g, World world, int tx0, int ty0, int tx1, int ty1, double px) {
        int det = detail(px);
        int gen = looks.generation;
        int budget = chunkBudget;
        Tiles ts = new Tiles(world);
        for (int ky = Math.floorDiv(ty0, CHUNK); ky <= Math.floorDiv(ty1, CHUNK); ky++) {
            for (int kx = Math.floorDiv(tx0, CHUNK); kx <= Math.floorDiv(tx1, CHUNK); kx++) {
                int ctx = kx * CHUNK, cty = ky * CHUNK;
                World.Grid grid = ts.grid(ctx, cty);
                if (grid == null)
                    continue;
                long key = ((long) kx << 32) | (ky & 0xffffffffL);
                long base = chunkBase(world, grid, det);
                ChunkInfo ci = chunks.get(key);
                boolean fresh = ci != null && ci.base == base && (ci.complete || ci.gen == gen);
                float x = sx(ctx * World.TILE), y = sy(cty * World.TILE), sz = (float) (CHUNK * px);
                if (!fresh && budget > 0) {
                    budget--;
                    if (ci == null)
                        chunks.put(key, ci = new ChunkInfo());
                    ci.base = base;
                    ci.gen = gen;
                    Gfx r = g.record(key, CHUNK * det, CHUNK * det);
                    ci.complete = drawChunk(r, ts, ctx, cty, det);
                    g.done(r);
                    chunksMade++;
                }
                if (!g.picture(key, x, y, sz + 0.5f, sz + 0.5f)) {
                    chunks.remove(key);
                    /* not made yet: plain colours for now */
                    for (int ty = cty; ty < cty + CHUNK; ty++)
                        for (int tx = ctx; tx < ctx + CHUNK; tx++)
                            g.rect(sx(tx * World.TILE), sy(ty * World.TILE), (float) px + 0.6f, (float) px + 0.6f,
                                   shade(tileColour(ts.name(tx, ty)), ts.light(tx, ty)));
                }
            }
        }
    }

    /** The grids a chunk's picture depends on (its own and the neighbours, for blends at the edges) and its detail. */
    long chunkBase(World world, World.Grid grid, int det) {
        long b = det * 31L + world.tilemapSeq + (claims ? 7 : 0) + (proposal == null ? 0 : java.util.Arrays.hashCode(proposal) * 131L);
        for (int dy = -1; dy <= 1; dy++)
            for (int dx = -1; dx <= 1; dx++) {
                World.Grid n = dx == 0 && dy == 0 ? grid : world.grid(new Coord(grid.gc.x + dx, grid.gc.y + dy));
                b = b * 1000003L + (n == null ? 0 : n.seq);
            }
        return b;
    }

    private static final int[] BX = {0, 1, 2, 1}, BY = {1, 0, 1, 2}, CX = {0, 2, 2, 0}, CY = {0, 0, 2, 2};

    /**
     * Draws CHUNK x CHUNK tiles at `det` pixels each: every tile's ground texture, then the blends of lower-numbered
     * neighbouring tile types over it (edges and corners, as the desktop client lays them), then the light.
     * Returns false if some texture wasn't here yet (so the picture is made again when more arrive).
     */
    boolean drawChunk(Gfx g, Tiles ts, int ctx, int cty, int det) {
        boolean complete = true;
        Res[] byNum = new Res[256];
        boolean[] asked = new boolean[256];
        int[][] tr = new int[3][3];
        for (int ly = 0; ly < CHUNK; ly++) {
            for (int lx = 0; lx < CHUNK; lx++) {
                int tx = ctx + lx, ty = cty + ly;
                float x = lx * det, y = ly * det;
                int t = ts.num(tx, ty);
                if (t < 0) {
                    g.rect(x, y, det, det, 0xff0d1117);
                    continue;
                }
                if (!asked[t]) {
                    asked[t] = true;
                    byNum[t] = tileRes(ts.world, t);
                    if (byNum[t] == null && missing(ts.world.tileset(t)))
                        complete = false;
                }
                Res r = byNum[t];
                Res.Tile gt = r == null ? null : r.ground(Res.hash(tx, ty, 0));
                if (gt == null || !g.image(gt, x, y, det, det))
                    g.rect(x, y, det, det, tileColour(ts.world.tileset(t)));
                /* blends from the neighbours */
                int max = -1;
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int n = dx == 0 && dy == 0 ? -1 : ts.num(tx + dx, ty + dy);
                        tr[dx + 1][dy + 1] = n;
                        if (n > max)
                            max = n;
                    }
                for (int i = Math.min(max, t - 1); i >= 0; i--) {
                    int bm = 0, cm = 0;
                    for (int o = 0; o < 4; o++)
                        if (tr[BX[o]][BY[o]] == i)
                            bm |= 1 << o;
                    for (int o = 0; o < 4; o++) {
                        if ((bm & ((1 << o) | (1 << ((o + 1) % 4)))) != 0)
                            continue;
                        if (tr[CX[o]][CY[o]] == i)
                            cm |= 1 << o;
                    }
                    if (bm == 0 && cm == 0)
                        continue;
                    if (!asked[i]) {
                        asked[i] = true;
                        byNum[i] = tileRes(ts.world, i);
                        if (byNum[i] == null && missing(ts.world.tileset(i)))
                            complete = false;
                    }
                    Res ri = byNum[i];
                    if (ri == null)
                        continue;
                    Res.Tile e = ri.edge(bm, Res.hash(tx, ty, i * 2 + 1)), c = ri.corner(cm, Res.hash(tx, ty, i * 2 + 2));
                    if (e != null)
                        g.image(e, x, y, det, det);
                    if (c != null)
                        g.image(c, x, y, det, det);
                }
                /* a cliff: the ground drops more than a tile's worth here: painted as rock, not stretched grass */
                int z0 = ts.z(tx, ty, 0), z1 = ts.z(tx + 1, ty, z0), z2 = ts.z(tx, ty + 1, z0), z3 = ts.z(tx + 1, ty + 1, z0);
                int drop = Math.max(Math.max(z0, z1), Math.max(z2, z3)) - Math.min(Math.min(z0, z1), Math.min(z2, z3));
                if (cliffRock && drop >= CLIFF) {
                    Res rock = looks.get(ROCK);
                    Res.Tile rt = rock == null ? null : rock.ground(Res.hash(tx, ty, 77));
                    if (rock == null && looks.failure(ROCK) == null)
                        complete = false;
                    if (rt == null || !g.image(rt, x, y, det, det))
                        g.rect(x, y, det, det, 0xff6b6156);
                    /* darker the steeper, with streaks down the face */
                    int a = Math.min(150, 50 + drop * 2);
                    g.rect(x, y, det, det, a << 24);
                    for (int k = 1; k < 4; k++)
                        g.rect(x + det * k / 4f, y, Math.max(1, det / 16f), det, 0x30000000);
                }
                /* the game's water textures are the bottom: the surface goes over them */
                int tint = waterTint(ts.world.tileset(t));
                if (tint != 0)
                    g.rect(x, y, det, det, tint);
                if (claims)
                    claim(g, ts, tx, ty, x, y, det);
                double f = bakeLight ? ts.light(tx, ty) : 1;
                if (f < 0.99)
                    g.rect(x, y, det, det, ((int) ((1 - f) * 255) << 24));
                else if (f > 1.01)
                    g.rect(x, y, det, det, ((int) ((f - 1) * 150) << 24) | 0xffffff);
            }
        }
        return complete;
    }

    /** A tile's claims: tinted in each claim's colour, with a line where the claim ends. */
    private void claim(Gfx g, Tiles ts, int tx, int ty, float x, float y, int det) {
        int o = ts.ol(tx, ty);
        float w = Math.max(1, det / 7f);
        for (int b = 0; b < 5; b++) {
            if ((o & (1 << b)) == 0)
                continue;
            int c = CLAIM_COLOURS[b];
            g.rect(x, y, det, det, (c & 0xffffff) | 0x30000000);
            int edge = (c & 0xffffff) | 0xd0000000;
            if ((ts.ol(tx, ty - 1) & (1 << b)) == 0)
                g.rect(x, y, det, w, edge);
            if ((ts.ol(tx, ty + 1) & (1 << b)) == 0)
                g.rect(x, y + det - w, det, w, edge);
            if ((ts.ol(tx - 1, ty) & (1 << b)) == 0)
                g.rect(x, y, w, det, edge);
            if ((ts.ol(tx + 1, ty) & (1 << b)) == 0)
                g.rect(x + det - w, y, w, det, edge);
        }
        int[] pr = proposal;
        if (pr != null && tx >= pr[0] && tx <= pr[2] && ty >= pr[1] && ty <= pr[3]) {
            g.rect(x, y, det, det, 0x40ffe040);
            int edge = 0xe0ffe040;
            if (ty == pr[1])
                g.rect(x, y, det, w * 1.5f, edge);
            if (ty == pr[3])
                g.rect(x, y + det - w * 1.5f, det, w * 1.5f, edge);
            if (tx == pr[0])
                g.rect(x, y, w * 1.5f, det, edge);
            if (tx == pr[2])
                g.rect(x + det - w * 1.5f, y, w * 1.5f, det, edge);
        }
    }

    /** The colour of the water's surface over a tile type, or 0 if it isn't water. */
    static int waterTint(String name) {
        if (name == null)
            return 0;
        String n = name.toLowerCase(Locale.ROOT);
        if (n.contains("deep") || n.contains("sea") || n.contains("ocean"))
            return 0xb01a4a72;
        if (n.contains("water") || n.contains("lake") || n.contains("river") || n.contains("pond"))
            return 0x8a2f6f9e;
        return 0;
    }

    /** What chunk (kx, ky)'s picture depends on at a detail, or 0 if its grid isn't here (for the 3D view's ground). */
    public long chunkStamp(World world, int kx, int ky, int det) {
        World.Grid g = world.grid(new Coord(Math.floorDiv(kx * CHUNK, World.GRID), Math.floorDiv(ky * CHUNK, World.GRID)));
        return g == null ? 0 : chunkBase(world, g, det);
    }

    /** Draws chunk (kx, ky)'s ground picture, CHUNK x CHUNK tiles at `det` pixels each; false if textures are missing. */
    public boolean paintChunk(Gfx g, World world, int kx, int ky, int det) {
        return drawChunk(g, new Tiles(world), kx * CHUNK, ky * CHUNK, det);
    }

    /**
     * Whether a tile type's look is still on its way. A type the server hasn't named yet isn't: the chunk's stamp
     * changes when it does. (Counting it made every chunk "incomplete" for good, so the whole world was painted
     * again each time any download finished, action icons included.)
     */
    private boolean missing(String tileset) {
        return tileset != null && looks.failure(tileset) == null;
    }

    Res tileRes(World world, int t) {
        String n = world.tileset(t);
        return n == null ? null : looks.get(n, world.tilesetVersion(t));
    }

    /** The object nearest a screen point, within `slop` pixels, or null. */
    public World.Gob pick(World world, float x, float y, float slop, long now) {
        World.Gob best = null;
        double bd = slop;
        for (World.Gob o : world.gobs()) {
            double[] p = o.pos(now);
            double d = Math.hypot(sx(p[0]) - x, sy(p[1]) - y);
            if (d < bd) {
                bd = d;
                best = o;
            }
        }
        return best;
    }
}
