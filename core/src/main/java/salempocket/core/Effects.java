package salempocket.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Visual effects drawn over the world: fire (flames, sparks and smoke rising from things that burn), and the light
 * they give at night. The desktop's effects are code inside the game's resources, which a phone can't run, so these
 * are made here: what burns is found from the game's own signs (a thing the server says gives light, OD_LUMIN; a
 * model with a light in it and a fire's name), and drawn as glowing points.
 *
 * Each frame, {@link #step} looks at what's drawn, moves the particles, and leaves them in {@link #points} (x, y, z,
 * size, r, g, b, a, additive: 9 floats each, GL space) and the lights in {@link #lights} (x, y, z, radius, r, g, b).
 */
public final class Effects {
    public static final int STRIDE = 9, MAX = 1500, MAX_LIGHTS = 4;
    public final float[] points = new float[MAX * STRIDE];
    public int count;
    public final float[] lights = new float[MAX_LIGHTS * 7];
    public int lightCount;
    public boolean on = true;

    private final ResLoader looks;
    private final World world;
    private final Random rnd = new Random();

    /* the particles: place, speed, age, life, kind */
    private final float[] px = new float[MAX], py = new float[MAX], pz = new float[MAX], vx = new float[MAX], vy = new float[MAX],
        vz = new float[MAX], age = new float[MAX], life = new float[MAX], sz = new float[MAX];
    private final byte[] kind = new byte[MAX];
    private int n;
    private static final byte FLAME = 0, SPARK = 1, SMOKE = 2;
    private final Map<Long, float[]> spawn = new HashMap<Long, float[]>();
    private long last;

    public Effects(ResLoader looks, World world) {
        this.looks = looks;
        this.world = world;
    }

    /** What a thing gives off: a fire's size (0 nothing), cached by resource and its data. */
    private final Map<String, Float> fireOf = new HashMap<String, Float>();
    /** Things already described in the log (what effects there are to make). */
    private final java.util.Set<String> told = new java.util.HashSet<String>();

    private static final String[] FIRE_WORDS = {"fire", "torch", "candle", "brazier", "lamp", "lantern", "kiln", "oven", "smelter", "forge",
                                                "stove", "furnace", "pyre", "bonfire", "smokehouse", "cauldron", "beacon"};

    static boolean fireName(String res) {
        if (res == null)
            return false;
        String s = res.toLowerCase(java.util.Locale.ROOT);
        for (String w : FIRE_WORDS)
            if (s.contains(w))
                return true;
        return false;
    }

    /** How big a fire a thing has (0 none). */
    float fire(World.Gob g) {
        if (g.lumin != null)
            return Math.max(0.5f, Math.min(3f, g.lumin[2] / 15f));
        String rn = world.resName(g.resId);
        if (rn == null)
            return 0;
        String key = rn + ":" + hex(g.sdt);
        Float f = fireOf.get(key);
        if (f != null)
            return f;
        Res r = looks == null ? null : looks.get(rn);
        if (r == null)
            return 0;
        boolean light = r.raw.containsKey("light");
        describe(rn, g, r);
        /* a model with a light in it and a fire's name: lit when its data isn't all zero (an unlit fireplace's is) */
        float v = light && fireName(rn) && lit(g.sdt) ? 1f : 0f;
        fireOf.put(key, v);
        return v;
    }

    static boolean lit(byte[] sdt) {
        if (sdt == null || sdt.length == 0)
            return true;
        for (byte b : sdt)
            if (b != 0)
                return true;
        return false;
    }

    private void describe(String rn, World.Gob g, Res r) {
        String key = rn + ":" + hex(g.sdt);
        if (!(r.raw.containsKey("light") || r.raw.containsKey("code") || g.lumin != null) || !told.add(key) || told.size() > 400)
            return;
        StringBuilder b = new StringBuilder("fx: " + rn + " data " + hex(g.sdt));
        if (r.raw.containsKey("light"))
            b.append(" lights ").append(r.raw.get("light").size());
        if (g.lumin != null)
            b.append(" gives light ").append(java.util.Arrays.toString(g.lumin));
        List<byte[]> code = r.raw.get("code");
        if (code != null) {
            b.append(" code");
            for (byte[] c : code) {
                int e = 0;
                while (e < c.length && c[e] != 0)
                    e++;
                b.append(' ').append(new String(c, 0, e, java.nio.charset.StandardCharsets.UTF_8));
            }
        }
        if (!g.overlays.isEmpty()) {
            b.append(" overlays");
            for (Object[] o : g.overlays.values())
                b.append(' ').append(world.resName((Integer) o[0]));
        }
        Client.trace(b.toString());
    }

    static String hex(byte[] b) {
        if (b == null)
            return "-";
        StringBuilder s = new StringBuilder();
        for (byte x : b)
            s.append(String.format("%02x", x & 0xff));
        return s.length() == 0 ? "-" : s.toString();
    }

    /** Moves the particles on to `now`, making new ones at what burns among what's drawn. */
    public void step(List<Object[]> spots, long now) {
        float dt = last == 0 ? 0 : Math.min(0.1f, (now - last) / 1000f);
        last = now;
        lightCount = 0;
        /* age and move */
        for (int i = 0; i < n; i++) {
            age[i] += dt;
            if (age[i] >= life[i]) {
                n--;
                copy(n, i);
                i--;
                continue;
            }
            px[i] += vx[i] * dt;
            py[i] += vy[i] * dt;
            pz[i] += vz[i] * dt;
            if (kind[i] == SMOKE) {
                vx[i] += (rnd.nextFloat() - 0.5f) * 4 * dt + 1.5f * dt;
                vy[i] += (rnd.nextFloat() - 0.5f) * 4 * dt;
            } else if (kind[i] == SPARK) {
                vz[i] -= 6 * dt;
            }
        }
        if (on) {
            java.util.Set<Long> seen = new java.util.HashSet<Long>();
            for (Object[] s : spots) {
                World.Gob g = (World.Gob) s[0];
                float f = fire(g);
                if (f <= 0)
                    continue;
                float[] p = (float[]) s[1];
                float x = p[0], y = p[1], z = p[2] + Math.min(p[3], 4f) * 0.5f + 1;
                if (g.lumin != null)
                    z = p[2] + Math.max(2, Math.min(p[3], 14));
                seen.add(g.id);
                float[] acc = spawn.get(g.id);
                if (acc == null)
                    spawn.put(g.id, acc = new float[3]);
                acc[0] += dt * 26 * f;
                acc[1] += dt * 2.5f * f;
                acc[2] += dt * 3.5f * f;
                while (acc[0] >= 1) {
                    acc[0]--;
                    add(FLAME, x + jit(1.6f * f), y + jit(1.6f * f), z, jit(1.5f), jit(1.5f), 9 + rnd.nextFloat() * 7, 0.45f + rnd.nextFloat() * 0.4f,
                        2.2f + rnd.nextFloat() * 1.8f * f);
                }
                while (acc[1] >= 1) {
                    acc[1]--;
                    add(SPARK, x + jit(1f), y + jit(1f), z + 2, jit(5), jit(5), 14 + rnd.nextFloat() * 10, 0.8f + rnd.nextFloat() * 0.6f, 0.9f);
                }
                while (acc[2] >= 1) {
                    acc[2]--;
                    add(SMOKE, x + jit(1.5f), y + jit(1.5f), z + 5, jit(1), jit(1), 5 + rnd.nextFloat() * 3, 2.5f + rnd.nextFloat() * 1.5f,
                        3.5f + rnd.nextFloat() * 2 * f);
                }
                if (lightCount < MAX_LIGHTS) {
                    float flick = 0.85f + 0.15f * (float) Math.sin(now / 90.0 + g.id) * (float) Math.sin(now / 37.0 + g.id * 3);
                    int k = lightCount++ * 7;
                    lights[k] = x;
                    lights[k + 1] = y;
                    lights[k + 2] = z + 3;
                    lights[k + 3] = 70 * f * flick;
                    lights[k + 4] = 1f * flick;
                    lights[k + 5] = 0.62f * flick;
                    lights[k + 6] = 0.28f * flick;
                }
            }
            spawn.keySet().retainAll(seen);
        }
        /* out for drawing */
        int c = 0;
        for (int i = 0; i < n; i++) {
            float t = age[i] / life[i];
            int o = c * STRIDE;
            points[o] = px[i];
            points[o + 1] = py[i];
            points[o + 2] = pz[i];
            switch (kind[i]) {
                case FLAME:
                    points[o + 3] = sz[i] * (1 - 0.6f * t);
                    points[o + 4] = 1f;
                    points[o + 5] = 0.75f - 0.5f * t;
                    points[o + 6] = 0.25f - 0.2f * t;
                    points[o + 7] = (1 - t) * 0.85f;
                    points[o + 8] = 1;
                    break;
                case SPARK:
                    points[o + 3] = sz[i];
                    points[o + 4] = 1f;
                    points[o + 5] = 0.8f;
                    points[o + 6] = 0.4f;
                    points[o + 7] = 1 - t;
                    points[o + 8] = 1;
                    break;
                default:
                    points[o + 3] = sz[i] * (1 + 1.5f * t);
                    points[o + 4] = 0.42f;
                    points[o + 5] = 0.4f;
                    points[o + 6] = 0.38f;
                    points[o + 7] = 0.38f * (t < 0.15f ? t / 0.15f : 1 - t);
                    points[o + 8] = 0;
                    break;
            }
            c++;
        }
        count = c;
    }

    private float jit(float r) {
        return (rnd.nextFloat() * 2 - 1) * r;
    }

    private void add(byte k, float x, float y, float z, float dx, float dy, float up, float lf, float size) {
        if (n >= MAX)
            return;
        px[n] = x;
        py[n] = y;
        pz[n] = z;
        vx[n] = dx;
        vy[n] = dy;
        vz[n] = up;
        age[n] = 0;
        life[n] = lf;
        sz[n] = size;
        kind[n] = k;
        n++;
    }

    private void copy(int from, int to) {
        px[to] = px[from];
        py[to] = py[from];
        pz[to] = pz[from];
        vx[to] = vx[from];
        vy[to] = vy[from];
        vz[to] = vz[from];
        age[to] = age[from];
        life[to] = life[from];
        sz[to] = sz[from];
        kind[to] = kind[from];
    }
}
