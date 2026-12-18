/*
 *  Salem Pocket core. Licensed under the GNU Lesser General Public License, version 3 (see LGPL-3 at the project root).
 */
package salempocket.core;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Fetches the game's resources the way the desktop client does: from the game's resource server over HTTP
 * (http://game.salemthegame.com/res/NAME.res), keeping a copy on disk so each is fetched once per version.
 *
 * {@link #get} never waits: it answers with the resource if it's here, and otherwise starts fetching it in the
 * background and answers null. {@link #generation} goes up whenever one arrives, so the screen knows to draw again.
 * Resources that can't be had (missing on the server, not a resource) are remembered and not asked for again.
 */
public final class ResLoader {
    public static final String DEFAULT_BASE = "http://game.salemthegame.com/res/";

    private final String base;
    private final File dir;
    private final ExecutorService pool;
    /**
     * The resources in memory, least recently used first. Kept by size, not count: the action menu alone asks for
     * hundreds of small icons, and with a count limit (600) opening it pushed the ground, the models and their
     * textures out, so the whole world was loaded and drawn again.
     */
    private final LinkedHashMap<String, Res> got = new LinkedHashMap<String, Res>(256, 0.75f, true);
    private long gotBytes;
    /** How much to keep in memory (bytes of resource files). */
    public long keepBytes = 80L << 20;

    private void keep(String name, Res r) {
        Res old = got.put(name, r);
        if (old != null)
            gotBytes -= old.bytes;
        gotBytes += r.bytes;
        for (java.util.Iterator<Map.Entry<String, Res>> i = got.entrySet().iterator(); gotBytes > keepBytes && got.size() > 1 && i.hasNext();) {
            Map.Entry<String, Res> e = i.next();
            if (e.getKey().equals(name))
                continue;
            gotBytes -= e.getValue().bytes;
            i.remove();
        }
    }
    private final Set<String> loading = new HashSet<String>();
    private final Map<String, String> failed = new HashMap<String, String>();
    /** Goes up each time a resource arrives. */
    public volatile int generation;
    /** Counts, for the screen's status and the tests. */
    public volatile int fetched, fromDisk, failures;

    /** `dir` holds the copies on disk (made if needed); null keeps nothing on disk. */
    public ResLoader(String base, File dir) {
        this.base = base.endsWith("/") ? base : base + "/";
        this.dir = dir;
        if (dir != null)
            dir.mkdirs();
        pool = Executors.newFixedThreadPool(3, r -> {
            Thread t = new Thread(r, "salempocket-res");
            t.setDaemon(true);
            return t;
        });
    }

    /** The resource if it's here; otherwise null, and it's on its way (unless it can't be had). */
    public Res get(String name) {
        return get(name, -1);
    }

    /** As {@link #get(String)}, for a known version (a newer version than the copy on disk is fetched again). */
    public Res get(final String name, final int ver) {
        if (name == null)
            return null;
        synchronized (this) {
            Res r = got.get(name);
            if (r != null)
                return r;
            if (failed.containsKey(name) || loading.contains(name))
                return null;
            loading.add(name);
        }
        pool.execute(() -> {
            Res r = null;
            String why = null;
            try {
                r = load(name, ver);
            } catch (Exception e) {
                why = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            synchronized (ResLoader.this) {
                loading.remove(name);
                if (r != null)
                    keep(name, r);
                else {
                    failed.put(name, why);
                    failures++;
                }
            }
            generation++;
        });
        return null;
    }

    /** Why a resource couldn't be had, or null. */
    public synchronized String failure(String name) {
        return failed.get(name);
    }

    /** Waits until nothing is being fetched (tests). */
    public boolean idle(long ms) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        while (true) {
            synchronized (this) {
                if (loading.isEmpty())
                    return true;
            }
            if (System.currentTimeMillis() > end)
                return false;
            Thread.sleep(10);
        }
    }

    public void close() {
        pool.shutdownNow();
    }

    /* ---------------------------------------------------------------- fetching */

    File file(String name, int ver) {
        StringBuilder b = new StringBuilder();
        for (char c : name.toCharArray())
            b.append(Character.isLetterOrDigit(c) || c == '-' || c == '_' ? c : c == '/' ? '~' : '_');
        if (ver >= 0)
            b.append('@').append(ver);
        return new File(dir, b.append(".res").toString());
    }

    private Res load(String name, int ver) throws IOException {
        if (dir != null) {
            File f = file(name, ver);
            if (f.isFile()) {
                try {
                    Res r = Res.parse(name, read(new FileInputStream(f)));
                    fromDisk++;
                    return r;
                } catch (IOException e) {
                    f.delete();
                }
            }
        }
        byte[] b = fetch(name);
        Res r = Res.parse(name, b);
        fetched++;
        if (dir != null) {
            File f = file(name, ver), tmp = new File(f.getPath() + ".tmp");
            try (FileOutputStream o = new FileOutputStream(tmp)) {
                o.write(b);
            }
            if (!tmp.renameTo(f))
                tmp.delete();
        }
        return r;
    }

    private byte[] fetch(String name) throws IOException {
        IOException last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            HttpURLConnection c = (HttpURLConnection) new URL(base + encode(name) + ".res").openConnection();
            c.setRequestProperty("User-Agent", "Haven/1.0");
            c.setConnectTimeout(10000);
            c.setReadTimeout(20000);
            try {
                int code = c.getResponseCode();
                if (code == 404)
                    throw new IOException("not on the server");
                if (code != 200) {
                    last = new IOException("the server answered " + code);
                    continue;
                }
                return read(c.getInputStream());
            } catch (IOException e) {
                if ("not on the server".equals(e.getMessage()))
                    throw e;
                last = e;
            } finally {
                c.disconnect();
            }
            try {
                Thread.sleep(500L << attempt);
            } catch (InterruptedException e) {
                throw new IOException("stopped");
            }
        }
        throw last;
    }

    static String encode(String name) {
        StringBuilder b = new StringBuilder();
        for (char c : name.toCharArray()) {
            if (Character.isLetterOrDigit(c) && c < 128 || c == '/' || c == '-' || c == '_' || c == '.')
                b.append(c);
            else
                for (byte x : String.valueOf(c).getBytes(java.nio.charset.StandardCharsets.UTF_8))
                    b.append('%').append(String.format("%02X", x & 0xff));
        }
        return b.toString();
    }

    static byte[] read(InputStream in) throws IOException {
        try (InputStream i = in) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = i.read(buf)) > 0)
                o.write(buf, 0, n);
            return o.toByteArray();
        }
    }
}
