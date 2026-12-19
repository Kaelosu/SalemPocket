/*
 *  Salem Pocket core tests. Licensed under the GNU Lesser General Public License, version 3.
 */
package salempocket.core;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.zip.Deflater;

import javax.imageio.ImageIO;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;

/**
 * The core against fake servers that speak the game's protocols: a TLS login server, and a UDP game server that
 * hands out a character list, a game screen, a map grid in fragments and some objects, and checks what the client
 * sends back (session request, acknowledgements, "play", map requests, object acknowledgements, a walk).
 * Usage: CoreTest <folder for keystore and pictures>
 */
public class CoreTest {
    static int checks, fails;

    /** The first folder of the game's own files (-Dsalempocket.realres=folder[:folder...]), or null. */
    static String realres() {
        String r = System.getProperty("salempocket.realres");
        return r == null ? null : r.split(File.pathSeparator)[0];
    }

    static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("  FAIL: " + what);
        } else {
            System.out.println("  ok:   " + what);
        }
    }

    public static void main(String[] a) throws Exception {
        File dir = new File(a[0]);
        dir.mkdirs();
        messages();
        resources(dir);
        Test3D.run(dir, resBase);
        login(dir);
        game(dir);
        System.out.println(fails == 0 ? "ALL " + checks + " CHECKS PASSED" : fails + " OF " + checks + " CHECKS FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }

    /* ---------------------------------------------------------------- encodings */

    static void messages() {
        System.out.println("M1. the game's encodings, both ways");
        Msg m = new Msg(0);
        m.adduint8(200).adduint16(65000).addint32(-5).adduint32(4000000000L).addstring("Salem \u00e9").addcoord(new Coord(-3, 7));
        m.addlist(1, "two", new Coord(3, 4), null, new byte[] {9, 8}, new Object[] {"in", 5});
        Msg r = new Msg(0, m.blob);
        check(r.uint8() == 200 && r.uint16() == 65000 && r.int32() == -5 && r.uint32() == 4000000000L, "numbers");
        check(r.string().equals("Salem \u00e9") && r.coord().equals(new Coord(-3, 7)), "text and places");
        Object[] l = r.list();
        check(l.length == 6 && l[0].equals(1) && l[1].equals("two") && l[2].equals(new Coord(3, 4)) && l[3] == null
              && Arrays.equals((byte[]) l[4], new byte[] {9, 8}) && ((Object[]) l[5])[1].equals(5), "a typed list: " + Arrays.deepToString(l));
        Msg e = new Msg(0);
        e.addint32(0x01020304);
        e.addint32(0x05060708);
        Msg e2 = new Msg(0, new byte[] {0, 0, 0, 4, 3, 2, 1, 8, 7, 6, 5});
        e2.off = 3;
        check(e2.int64() == 0x0506070801020304L, "a 64-bit number read from the middle of a message");
        check(Session.seqLE(65535, 2) && !Session.seqLE(3, 1), "sequence numbers wrap");
        check(new Coord(-1, -1).div(11).equals(new Coord(-1, -1)) && new Coord(10, 11).div(11).equals(new Coord(0, 1)), "tiles round down");
    }

    /* ---------------------------------------------------------------- the login server */

    static void login(File dir) throws Exception {
        System.out.println("L1. logging in over TLS with the server's certificate pinned");
        File ks = new File(dir, "auth.p12");
        ks.delete();
        Process p = new ProcessBuilder("keytool", "-genkeypair", "-alias", "auth", "-keyalg", "RSA", "-keysize", "2048", "-validity", "2",
                                       "-dname", "CN=Test Auth", "-keystore", ks.getPath(), "-storetype", "PKCS12", "-storepass", "secret",
                                       "-keypass", "secret").redirectErrorStream(true).start();
        p.getInputStream().readAllBytes();
        p.waitFor();
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (InputStream in = new FileInputStream(ks)) {
            store.load(in, "secret".toCharArray());
        }
        X509Certificate cert = (X509Certificate) store.getCertificate("auth");
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(store, "secret".toCharArray());
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), null, null);
        final SSLServerSocket ss = (SSLServerSocket) ctx.getServerSocketFactory().createServerSocket(0, 5, InetAddress.getLoopbackAddress());
        final List<String> seen = new CopyOnWriteArrayList<String>();
        Thread srv = new Thread(() -> {
            try {
                for (int conn = 0; conn < 2; conn++) {
                    try (SSLSocket s = (SSLSocket) ss.accept()) {
                        InputStream in = s.getInputStream();
                        OutputStream out = s.getOutputStream();
                        while (true) {
                            byte[] h = new byte[2];
                            if (in.readNBytes(h, 0, 2) < 2)
                                break;
                            byte[] b = in.readNBytes(((h[0] & 0xff) << 8) | (h[1] & 0xff));
                            Msg m = new Msg(0, b);
                            String cmd = m.string();
                            Msg rep = new Msg(0);
                            if (cmd.equals("pw")) {
                                String user = m.string();
                                byte[] hash = m.bytes(32);
                                seen.add("pw " + user + " " + Arrays.equals(hash, Auth.sha256("hunter2")));
                                if (Arrays.equals(hash, Auth.sha256("hunter2")))
                                    rep.addstring("ok").addstring("acct-" + user);
                                else
                                    rep.addstring("no").addstring("Wrong password");
                            } else if (cmd.equals("cookie")) {
                                rep.addstring("ok").addbytes(new byte[32]);
                            } else if (cmd.equals("mktoken")) {
                                byte[] t = new byte[32];
                                Arrays.fill(t, (byte) 7);
                                rep.addstring("ok").addbytes(t);
                            }
                            byte[] o = new byte[rep.blob.length + 2];
                            o[0] = (byte) (rep.blob.length >> 8);
                            o[1] = (byte) rep.blob.length;
                            System.arraycopy(rep.blob, 0, o, 2, rep.blob.length);
                            out.write(o);
                            out.flush();
                        }
                    } catch (Exception e) {
                        seen.add("server: " + e.getClass().getSimpleName());
                    }
                }
            } catch (Exception e) {
                /* done */
            }
        });
        srv.setDaemon(true);
        srv.start();
        String host = "127.0.0.1";
        int port = ss.getLocalPort();
        try (Auth au = new Auth(host, port, Collections.singletonList(cert))) {
            String acct = au.password("conne", "hunter2");
            byte[] cookie = au.cookie();
            byte[] token = au.newToken();
            check(acct.equals("acct-conne") && cookie.length == 32 && token[0] == 7, "logged in: " + acct + ", cookie and token");
            check(seen.contains("pw conne true"), "the password went as its SHA-256");
            boolean refused = false;
            try {
                au.password("conne", "wrong");
            } catch (Auth.Refused r) {
                refused = r.getMessage().equals("Wrong password");
            }
            check(refused, "a wrong password gives the server's reason");
        }
        System.out.println("L2. a server whose certificate isn't the game's is refused");
        boolean rejected = false;
        try (Auth au = new Auth(host, port)) {
            au.password("conne", "hunter2");
        } catch (Exception e) {
            rejected = true;
        }
        check(rejected, "refused with the game's own certificates pinned");
        check(Auth.defaultPins().size() == 2, "the game's certificates ship with the app: " + Auth.defaultPins().size());
        ss.close();
    }

    /* ---------------------------------------------------------------- the game server */

    static final class Fake {
        final DatagramSocket sk;
        SocketAddress client;
        int seq;
        final List<Msg> got = new CopyOnWriteArrayList<Msg>();
        volatile String sessUser;
        volatile byte[] sessCookie;

        Fake() throws Exception {
            sk = new DatagramSocket(0, InetAddress.getLoopbackAddress());
            Thread t = new Thread(() -> {
                byte[] buf = new byte[65536];
                while (!sk.isClosed()) {
                    try {
                        DatagramPacket p = new DatagramPacket(buf, buf.length);
                        sk.receive(p);
                        client = p.getSocketAddress();
                        Msg m = new Msg(buf[0] & 0xff, buf, 1, p.getLength() - 1);
                        got.add(m);
                        if (m.type == Session.MSG_SESS && sessUser == null) {
                            Msg c = new Msg(0, m.blob);
                            int v = c.uint16();
                            String game = c.string();
                            int pver = c.uint16();
                            sessUser = v + " " + game + " " + pver + " " + c.string();
                            sessCookie = c.bytes(c.uint16());
                            send(new byte[] {Session.MSG_SESS, 0});
                        }
                    } catch (Exception e) {
                        /* closed */
                    }
                }
            });
            t.setDaemon(true);
            t.start();
        }

        void send(byte[] b) throws Exception {
            sk.send(new DatagramPacket(b, b.length, client));
        }

        /** Several reliable messages in one packet (each but the last with its length). */
        void rel(int firstSeq, Msg... ms) throws Exception {
            Msg p = new Msg(Session.MSG_REL);
            p.adduint16(firstSeq);
            for (int i = 0; i < ms.length; i++) {
                if (i < ms.length - 1) {
                    p.adduint8(ms[i].type | 0x80);
                    p.adduint16(ms[i].blob.length);
                } else {
                    p.adduint8(ms[i].type);
                }
                p.addbytes(ms[i].blob);
            }
            byte[] b = new byte[p.blob.length + 1];
            b[0] = (byte) p.type;
            System.arraycopy(p.blob, 0, b, 1, p.blob.length);
            send(b);
        }

        List<Msg> of(int type) {
            List<Msg> l = new ArrayList<Msg>();
            for (Msg m : got)
                if (m.type == type)
                    l.add(m);
            return l;
        }

        /** The widget messages the client sent (from its reliable packets): "id name args...". */
        List<String> wdgmsgs() {
            List<String> l = new ArrayList<String>();
            for (Msg m : of(Session.MSG_REL)) {
                Msg c = new Msg(0, m.blob);
                c.uint16();
                int t = c.uint8();
                if (t == Msg.RMSG_WDGMSG) {
                    String s = c.uint16() + " " + c.string() + " " + Arrays.deepToString(c.list());
                    if (!l.contains(s))
                        l.add(s);
                }
            }
            return l;
        }
    }

    static Msg newwdg(int id, String type, int parent, Object[] pargs, Object... cargs) {
        Msg m = new Msg(Msg.RMSG_NEWWDG);
        m.adduint16(id).addstring(type).adduint16(parent).addlist(pargs).adduint8(Msg.T_END).addlist(cargs).adduint8(Msg.T_END);
        return m;
    }

    static Msg wdgmsg(int id, String name, Object... args) {
        Msg m = new Msg(Msg.RMSG_WDGMSG);
        m.adduint16(id).addstring(name).addlist(args);
        return m;
    }

    static Msg resid(int id, String name) {
        return new Msg(Msg.RMSG_RESID).adduint16(id).addstring(name).adduint16(1);
    }

    static boolean waitFor(java.util.function.BooleanSupplier c, long ms) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end)
                return false;
            Thread.sleep(20);
        }
        return true;
    }

    static void game(File dir) throws Exception {
        System.out.println("G1. connecting: the session request carries the account and cookie");
        Fake f = new Fake();
        final List<List<String>> charLists = new CopyOnWriteArrayList<List<String>>();
        final List<String> said = new CopyOnWriteArrayList<String>();
        final List<String> soundsHeard = new CopyOnWriteArrayList<String>();
        final boolean[] inGame = {false};
        final int[] panelNews = {0}, statusNews = {0};
        final List<String> menus = new CopyOnWriteArrayList<String>();
        Client.Events ev = new Client.Events() {
            public void characters(List<String> names) {
                charLists.add(names);
            }

            public void inGame() {
                inGame[0] = true;
            }

            public void message(String text) {
                said.add(text);
            }

            public void ended(String why) {
                said.add("ended: " + why);
            }

            public void panels() {
                panelNews[0]++;
            }

            public void menu(Panels.Menu m) {
                menus.add(m == null ? "closed" : String.join("|", m.options));
            }

            public void status() {
                statusNews[0]++;
            }

            public void itemOptions(int item, List<String> options) {
                menus.add("options of " + item + ": " + String.join("|", options));
            }

            public void sound(String res, double vol, double speed) {
                soundsHeard.add(res);
            }

            public void music(String res, boolean loop) {
                soundsHeard.add("music:" + res + (loop ? ":loop" : ""));
            }
        };
        byte[] cookie = new byte[32];
        cookie[0] = 42;
        Session s = new Session(new InetSocketAddress(InetAddress.getLoopbackAddress(), f.sk.getLocalPort()), "acct-conne", cookie);
        Client c = Client.start(s, ev);
        check(("2 Salem " + Session.PVER + " acct-conne").equals(f.sessUser) && f.sessCookie[0] == 42, "session request: " + f.sessUser);

        System.out.println("G2. the character list, with the second packet arriving first");
        f.rel(5, wdgmsg(2, "add", "Bob", 10, 11));
        f.rel(0, resid(5, "gfx/borka/body"), resid(6, "gfx/terobjs/trees/oak"), new Msg(Msg.RMSG_TILES).adduint8(0).addstring("gfx/tiles/grass")
              .adduint16(1).adduint8(1).addstring("gfx/tiles/water").adduint16(1).adduint8(2).addstring("gfx/tiles/beach").adduint16(1));
        f.rel(4, wdgmsg(2, "add", "Alice", 10));
        Thread.sleep(150);
        check(c.characters().isEmpty(), "nothing shown while the list's start is missing");
        f.rel(3, newwdg(2, "charlist:1", 0, new Object[] {new Coord(0, 0)}, 3));
        check(waitFor(() -> c.characters().size() == 2, 2000), "then both, in order: " + c.characters());
        check(c.characters().equals(Arrays.asList("Alice", "Bob")), "Alice before Bob");
        check(waitFor(() -> !f.of(Session.MSG_ACK).isEmpty() && new Msg(0, f.of(Session.MSG_ACK).get(f.of(Session.MSG_ACK).size() - 1).blob).uint16() == 5, 2000), "the client acknowledged them");
        Msg lastAck = f.of(Session.MSG_ACK).get(f.of(Session.MSG_ACK).size() - 1);
        check(new Msg(0, lastAck.blob).uint16() == 5, "up to message 5");
        check("gfx/tiles/water".equals(s.world.tileset(1)) && "gfx/terobjs/trees/oak".equals(s.world.resName(6)), "tile types and resource names kept");

        System.out.println("G3. playing a character: the game screen and the map view");
        c.play("Bob");
        check(waitFor(() -> f.wdgmsgs().contains("2 play [Bob]"), 2000), "\"play Bob\" sent to the character list: " + f.wdgmsgs());
        Msg dst = new Msg(Msg.RMSG_DSTWDG).adduint16(2);
        f.rel(6, dst, newwdg(3, "gameui", 0, new Object[0], "Bob", 777), newwdg(4, "mapview", 3, new Object[] {new Coord(0, 0)},
                                                                                new Coord(800, 600), new Coord(1100, 1100), 777),
              wdgmsg(3, "msg", "Welcome to New England."));
        check(waitFor(() -> inGame[0] && c.inGame(), 2000) && c.player() == 777, "in the game as object 777");
        check(waitFor(() -> said.contains("Welcome to New England."), 2000), "the game's message shown");
        check(c.where().equals(new Coord(1100, 1100)), "where: the map view's centre until your object arrives");

        System.out.println("G4. the map grid arrives in two pieces, the second first");
        check(waitFor(() -> !f.of(Session.MSG_MAPREQ).isEmpty(), 3000), "the client asks for the grid it's in");
        Coord want = new Coord(1, 1);
        check(waitFor(() -> f.of(Session.MSG_MAPREQ).stream().anyMatch(m -> new Msg(0, m.blob).coord().equals(want)), 3000),
              "including grid (1, 1), the one around the map view's centre");
        /* the grid: plain tiles, a pond, a beach; heights rising to the east */
        Msg raw = new Msg(0);
        raw.addint32(1234).addint32(0);
        byte[] tiles = new byte[100 * 100];
        for (int y = 0; y < 100; y++)
            for (int x = 0; x < 100; x++) {
                double d = Math.hypot(x - 30, y - 40);
                tiles[x + y * 100] = (byte) (d < 12 ? 1 : d < 15 ? 2 : 0);
            }
        raw.addbytes(tiles);
        for (int y = 0; y < 100; y++)
            for (int x = 0; x < 100; x++)
                raw.adduint16(x / 3);
        /* a claim of yours: plot 0 (flag 1: yours), personal, tiles (10, 10) to (12, 11) */
        raw.adduint8(0).adduint8(0).adduint8(10).adduint8(10).adduint8(12).adduint8(11).adduint8(255);
        Deflater dfl = new Deflater();
        dfl.setInput(raw.blob);
        dfl.finish();
        byte[] zb = new byte[200000];
        int zn = dfl.deflate(zb);
        Msg body = new Msg(0);
        body.addcoord(want).addstring("").adduint8(0).adduint8(1).adduint8(255).addbytes(zb, 0, zn);
        int half = body.blob.length / 2;
        for (int part = 1; part >= 0; part--) {
            int o = part == 0 ? 0 : half, l = part == 0 ? half : body.blob.length - half;
            Msg md = new Msg(Session.MSG_MAPDATA);
            md.addint32(99).adduint16(o).adduint16(body.blob.length).addbytes(body.blob, o, l);
            byte[] b = new byte[md.blob.length + 1];
            b[0] = (byte) md.type;
            System.arraycopy(md.blob, 0, b, 1, md.blob.length);
            f.send(b);
        }
        check(waitFor(() -> s.world.grid(want) != null, 2000), "grid (1, 1) put back together");
        World.Grid cg = s.world.grid(want);
        check(cg.ol[10 + 10 * 100] == 2 && cg.ol[12 + 11 * 100] == 2 && cg.ol[13 + 11 * 100] == 0 && cg.ol[10 + 12 * 100] == 0,
              "your claim's tiles are marked yours, and only those");
        World.Grid g = s.world.grid(want);
        check(g != null && g.id == 1234 && g.tile(30, 40) == 1 && g.tile(30, 54) == 2 && g.height(60, 0) == 20, "its tiles and heights");
        check("gfx/tiles/water".equals(s.world.tileAt(1100 + 30 * 11 + 5, 1100 + 40 * 11 + 5)), "the pond is water");

        System.out.println("G5. objects: you, a tree, a walking deer, a removed rock");
        Msg od = new Msg(Session.MSG_OBJDATA);
        od.adduint8(0).adduint32(777).addint32(1);
        od.adduint8(Session.OD_MOVE).addcoord(new Coord(1400, 1500)).adduint16(16384);
        od.adduint8(Session.OD_COMPOSE).adduint16(5);
        od.adduint8(Session.OD_CMPPOSE).adduint8(2 | 4).adduint8(1).adduint16(5).adduint16(0x8000 | 6).adduint8(2).adduint8(1).adduint8(2)
            .adduint16(65535).adduint16(5).adduint16(65535).adduint8(10);
        od.adduint8(Session.OD_BUDDY).addstring("Bob").adduint8(1).adduint8(2);
        od.adduint8(Session.OD_END);
        od.adduint8(0).adduint32(900).addint32(1);
        od.adduint8(Session.OD_MOVE).addcoord(new Coord(1300, 1450)).adduint16(0);
        od.adduint8(Session.OD_RES).adduint16(0x8000 | 6).adduint8(3).adduint8(1).adduint8(2).adduint8(3);
        od.adduint8(Session.OD_OVERLAY).addint32(3).adduint16(0x8000 | 5).adduint8(1).adduint8(9);
        od.adduint8(Session.OD_END);
        od.adduint8(0).adduint32(901).addint32(1);
        od.adduint8(Session.OD_MOVE).addcoord(new Coord(1500, 1400)).adduint16(0);
        od.adduint8(Session.OD_RES).adduint16(7);
        od.adduint8(Session.OD_LINBEG).addcoord(new Coord(1500, 1400)).addcoord(new Coord(1700, 1400)).addint32(40);
        od.adduint8(Session.OD_LINSTEP).addint32(20);
        od.adduint8(Session.OD_SPEECH).adduint16(0).addstring("Grr");
        od.adduint8(Session.OD_END);
        od.adduint8(0).adduint32(902).addint32(1);
        od.adduint8(Session.OD_RES).adduint16(8);
        od.adduint8(Session.OD_REM);
        od.adduint8(Session.OD_END);
        f.rel(10, resid(7, "gfx/kritter/deer/deer"), resid(8, "gfx/terobjs/rock"));
        byte[] ob = new byte[od.blob.length + 1];
        ob[0] = (byte) od.type;
        System.arraycopy(od.blob, 0, ob, 1, od.blob.length);
        f.send(ob);
        check(waitFor(() -> s.world.gob(901) != null, 2000), "objects arrived");
        World.Gob me = s.world.gob(777), tree = s.world.gob(900), deer = s.world.gob(901);
        check(me != null && me.rc.equals(new Coord(1400, 1500)) && me.composite && me.resId == 5 && "Bob".equals(me.buddy), "you: place, looks, name");
        check(Math.abs(me.angle - Math.PI / 2) < 1e-6, "your facing");
        check(tree != null && tree.resId == 6 && tree.rc.equals(new Coord(1300, 1450)), "the tree (its data and overlay skipped right)");
        check(deer != null && deer.moving() && "Grr".equals(deer.speech), "the deer walking and talking");
        double[] dp = deer.pos(System.currentTimeMillis());
        check(dp[0] >= 1600 && dp[0] <= 1700 && dp[1] == 1400, "the deer half-way along its walk: " + (int) dp[0]);
        check(s.world.gob(902) == null, "the rock removed");
        check(c.where().equals(new Coord(1400, 1500)), "where: your object now");
        check(waitFor(() -> !f.of(Session.MSG_OBJACK).isEmpty(), 2000), "objects acknowledged");
        Msg oa = new Msg(0, f.of(Session.MSG_OBJACK).get(0).blob);
        check(oa.blob.length % 8 == 0 && oa.blob.length >= 8, "object acknowledgements: id and frame pairs");

        System.out.println("G6. walking: a click on the map view");
        c.walk(new Coord(1450, 1520));
        check(waitFor(() -> f.wdgmsgs().stream().anyMatch(x -> x.startsWith("4 click") && x.contains("(1450, 1520), 1, 0")), 2000),
              "\"click\" with the place sent to the map view: " + f.wdgmsgs());

        System.out.println("G7. the map, drawn as the phone draws it");
        MapPainter mp = new MapPainter();
        mp.w = 720;
        mp.h = 1280;
        mp.scale = 1.6;
        mp.cx = 1400;
        mp.cy = 1500;
        BufferedImage img = new BufferedImage(mp.w, mp.h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = img.createGraphics();
        mp.paint(new J2D(g2), s.world, 777, 900, System.currentTimeMillis());
        g2.dispose();
        ImageIO.write(img, "PNG", new File(dir, "map.png"));
        check(new File(dir, "map.png").length() > 1000, "drawn");
        World.Gob picked = mp.pick(s.world, mp.sx(1300), mp.sy(1450), 30, System.currentTimeMillis());
        check(picked != null && picked.id == 900, "a tap on the tree picks the tree");
        Coord back = mp.toWorld(mp.sx(1234), mp.sy(1567));
        check(Math.abs(back.x - 1234) <= 1 && Math.abs(back.y - 1567) <= 1, "screen and map positions agree");

        things(f, s, c, panelNews, menus);

        System.out.println("G11. a message the app can't read is skipped, and the ones after it still arrive");
        Msg bad = new Msg(Msg.RMSG_NEWWDG);
        bad.adduint16(50).addstring("weird").adduint16(3).adduint8(99).adduint8(1).adduint8(2);
        f.rel(33, bad, wdgmsg(3, "msg", "After a bad one."));
        check(waitFor(() -> said.contains("After a bad one."), 3000), "the next message still came through");
        check(Client.traceLog().stream().anyMatch(x -> x.contains("couldn't be read; skipped")), "and the bad one is in the app's log");

        System.out.println("G12. the stick, the use button, and moving things in bulk");
        c.walkToward(1, 0, 33);
        check(waitFor(() -> f.wdgmsgs().stream().anyMatch(x -> x.startsWith("4 click") && x.contains("(1433, 1500), 1, 0")), 2000),
              "pushing the stick east walks 3 tiles east of you");
        c.stop();
        check(waitFor(() -> f.wdgmsgs().stream().anyMatch(x -> x.startsWith("4 click") && x.contains("(1404, 1500), 1, 0")), 2000),
              "letting go stops you a step ahead, so you keep facing east");
        List<World.Gob> near = c.nearby(55);
        check(!near.isEmpty() && near.get(0).id == 903, "the nearest thing to use: the carrot on the ground, not you: " + near.size());
        check(c.nearby(200).stream().anyMatch(o -> o.id == 900) && c.nearby(200).stream().noneMatch(o -> o.id == 777), "further out, the tree too");
        f.rel(35, newwdg(30, "item", 10, new Object[] {new Coord(2, 0)}, 21), newwdg(31, "item", 10, new Object[] {new Coord(3, 0)}, 21),
              newwdg(32, "item", 10, new Object[] {new Coord(0, 1)}, 20));
        check(waitFor(() -> c.panels().inventory.items.size() == 4, 2000), "three more things in your inventory");
        Panels.Item carrot = c.panels().inventory.at(new Coord(1, 0));
        check(c.transferAllLike(carrot) == 3, "moving all carrots moves the three of them");
        check(waitFor(() -> f.wdgmsgs().containsAll(Arrays.asList("12 transfer [(0, 0)]", "30 transfer [(0, 0)]", "31 transfer [(0, 0)]")), 2000)
              && !f.wdgmsgs().contains("32 transfer [(0, 0)]"), "and not the axe");
        c.drop(c.panels().inventory.at(new Coord(0, 1)));
        check(waitFor(() -> f.wdgmsgs().contains("32 drop [(0, 0)]"), 2000), "dropping an item on the ground");
        int before = menus.size();
        c.open(c.panels().inventory.at(new Coord(2, 0)));
        f.rel(38, newwdg(40, "sm", 3, new Object[] {new Coord(-1, -1)}, "Split", "Open stack"));
        check(waitFor(() -> f.wdgmsgs().contains("40 cl [1, 0]"), 2000), "\"Open\" answers the item's menu by itself: " + f.wdgmsgs());
        check(menus.size() == before && c.menu() == null, "without showing it");
        f.rel(39, newwdg(41, "sm", 3, new Object[] {new Coord(-1, -1)}, "Eat"));
        check(waitFor(() -> menus.contains("Eat"), 2000), "the next menu shows as usual");

        System.out.println("G13. actions, speed, humours, aiming, crafting, fighting, an item's own options");
        Msg pag = new Msg(Msg.RMSG_PAGINAE);
        pag.adduint8('+').addstring("paginae/act/dig").adduint16(1).adduint8(0);
        pag.adduint8('+').addstring("paginae/atk/bullrun").adduint16(1).adduint8('!').adduint8(0);
        pag.adduint8('+').addstring("paginae/act/old").adduint16(1).adduint8(0);
        pag.adduint8('-').addstring("paginae/act/old").adduint16(1);
        Msg ca = new Msg(Msg.RMSG_CATTR);
        for (String an : new String[] {"blood", "phlegm", "ybile", "bbile"})
            ca.addstring(an).addint32(5000).addint32(6000);
        f.rel(40, pag, ca, newwdg(50, "cnt", 3, new Object[] {"menu"}), newwdg(51, "speedget", 3, new Object[] {new Coord(0, 0)}, 1, 2),
              wdgmsg(3, "stm", 1000, 2000, 3000, 4000), wdgmsg(3, "htm", 500, 1500, 2500, 3500),
              newwdg(52, "make", 3, new Object[] {"craft"}, "Board"), wdgmsg(52, "inpop", 20, 1, 21, 2), wdgmsg(52, "opop", 20, 1),
              wdgmsg(4, "curs", "gfx/hud/curs/dig", 1), newwdg(53, "frv", 3, new Object[] {"fight"}), wdgmsg(53, "new", 901, 0),
              wdgmsg(53, "cur", 901));
        /* seq 40-52 */
        check(waitFor(() -> c.foe() == 901, 3000), "it all arrived");
        List<World.Pagina> pgs = s.world.paginae();
        check(pgs.size() == 2 && pgs.get(0).res.equals("paginae/act/dig") && pgs.get(0).enabled && !pgs.get(1).enabled,
              "your actions: dig, and bullrun (not usable now); one given and taken away");
        float[][] hm = c.humours();
        check(hm != null && hm[0][0] == 0.5f && hm[0][1] == 1f && hm[3][2] == 6f, "humours: hard, soft and most for each");
        check(c.speed() == 1 && c.speedMax() == 2, "speed: walking, may run");
        check("gfx/hud/curs/dig".equals(c.cursor()), "the dig cursor is on: taps aim it");
        check(c.make() != null && c.make().name.equals("Board") && c.make().inputs.size() == 2 && c.make().outputs.get(0)[0] == 20,
              "the recipe: what goes in and what comes out");
        check(c.foes().equals(Arrays.asList(901L)), "fighting the deer");
        check(statusNews[0] > 0, "the screen was told");
        c.act("dig");
        c.setSpeed(2);
        c.clickGob(s.world.gob(900));
        c.craft(true);
        c.cancelCursor();
        c.interact(s.world.gob(900), 16, new Coord(1310, 1440));
        for (String w : new String[] {"3 act [dig]", "51 set [2]", "4 click [(0, 0), (1300, 1450), 1, 0, 0, 900, (1300, 1450), 0, -1]", "52 make [1]",
            "4 click [(0, 0), (1400, 1500), 3, 0]", "4 click [(0, 0), (1310, 1440), 3, 0, 0, 900, (1300, 1450), 0, 16]"})
            check(waitFor(() -> f.wdgmsgs().contains(w), 2000), "sent " + w);
        c.peekMenu(c.panels().inventory.at(new Coord(3, 0)));
        check(waitFor(() -> f.wdgmsgs().contains("31 iact [(0, 0)]"), 2000), "an item's options asked for");
        f.rel(53, newwdg(54, "sm", 3, new Object[] {new Coord(-1, -1)}, "Eat", "Study"), wdgmsg(4, "curs"), wdgmsg(53, "del", 901),
              dst(52));
        check(waitFor(() -> menus.contains("options of 31: Eat|Study"), 2000) && !menus.contains("Eat|Study"), "they come as the item's options, not as a menu");
        c.choosePeeked(1);
        check(waitFor(() -> f.wdgmsgs().contains("54 cl [1, 0]"), 2000), "\"Study\" chosen");
        check(waitFor(() -> c.cursor() == null && c.foes().isEmpty() && c.make() == null, 2000), "cursor back to normal, the fight and the recipe over");
        texturedMap(dir, s);

        System.out.println("G8. logging out");
        f.rel(57, wdgmsg(3, "err", "You are too tired."));
        check(waitFor(() -> said.contains("You are too tired."), 2000), "an error message shown");

        System.out.println("G10. purity, a question with buttons, a stack's own inventory, inventories deep in windows, old object news");
        f.rel(58, resid(40, "ui/tt/alch"),
              newwdg(60, "item", 10, new Object[] {new Coord(3, 3)}, 21),
              wdgmsg(60, "tt", new Object[] {30, "Carrot"}, new Object[] {40, 7525, 1000, 900, 575}),
              newwdg(61, "wnd", 3, new Object[] {new Coord(50, 50)}, new Coord(200, 100), "Travel"),
              newwdg(62, "lbl", 61, new Object[] {new Coord(0, 0)}, "Travel to the colony capitol?"),
              newwdg(63, "btn", 61, new Object[] {new Coord(0, 20)}, 100, "Travel"),
              newwdg(64, "inv", 3, new Object[] {new Coord(10, 10)}, new Coord(3, 1)),
              newwdg(65, "cnt", 61, new Object[] {new Coord(0, 40)}),
              newwdg(66, "inv", 65, new Object[] {new Coord(0, 0)}, new Coord(2, 1)));
        /* seq 58-66 */
        check(waitFor(() -> {
            Panels.View vw = c.panels();
            if (vw.windows.size() != 2)
                return false;
            for (Panels.Win w : vw.windows)
                if (w.id == 61 && w.invs.size() == 1)
                    return true;
            return false;
        }, 2000), "two windows: the question and the stack's contents");
        Panels.View v10 = c.panels();
        Panels.Item pure = v10.inventory.at(new Coord(3, 3));
        check(pure != null && Math.abs(pure.purity - 0.7525) < 1e-9 && pure.alchemy[3] == 0.0575, "its purity: 75.25%");
        check(v10.inventory.at(new Coord(1, 0)).purity < 0, "a carrot with no elements has no purity");
        {
            Panels.Item a2 = new Panels.Item(99);
            Panels.describe(a2, new Object[] {new Object[] {30, "Salt"}, new Object[] {41, 0.4125f, 0.2f, 0.1f, 0.05f}},
                            r -> r == 41 ? "ui/tt/alch2" : null);
            check(Math.abs(a2.purity - 0.4125) < 1e-6, "the live server's purity (\"alch2\", fractions): " + a2.purity);
            java.util.Map<Integer, String> nm = new java.util.HashMap<Integer, String>();
            nm.put(50, "ui/tt/defn");
            nm.put(51, "ui/tt/curio");
            nm.put(52, "ui/tt/uses");
            nm.put(53, "ui/tt/cont");
            nm.put(54, "ui/tt/cn");
            Panels.Item cu = new Panels.Item(98);
            Panels.describe(cu, new Object[] {new Object[] {50}, new Object[] {51, 300, "natp", "thread"}, new Object[] {52, 7}}, nm::get);
            check(cu.name == null && cu.info.isEmpty() && cu.uses == 7, "an inspirational: its usual name (not \"natp\"), no codes as lines, 7 uses left");
            Panels.Item bk = new Panels.Item(97);
            Panels.describe(bk, new Object[] {new Object[] {50}, new Object[] {53, new Object[] {new Object[] {54, "3.50 l of Water"}}}}, nm::get);
            check("3.50 l of Water".equals(bk.contents), "a bucket's contents: " + bk.contents);
            Panels.Item un = new Panels.Item(96);
            Panels.describe(un, new Object[] {new Object[] {999, "natp"}}, r -> null);
            check(un.name == null, "an unknown part's lower-case code isn't taken for a name");
        }
        Panels.Win q = null, loose = null;
        for (Panels.Win w : v10.windows) {
            if (w.id == 61)
                q = w;
            if (w.id == -64)
                loose = w;
        }
        check(q != null && q.labels.size() == 1 && q.labels.get(0).text.startsWith("Travel to") && q.buttons.size() == 1
              && q.buttons.get(0).text.equals("Travel") && q.invs.size() == 1 && q.invs.get(0).id == 66,
              "the question: its text, its button, and the inventory inside a part of it");
        check(loose != null && loose.loose && loose.invs.get(0).size.equals(new Coord(3, 1)), "an inventory in no window is shown as one");
        c.press(q.buttons.get(0));
        check(waitFor(() -> f.wdgmsgs().contains("63 activate []"), 2000), "pressing the button tells the server");
        f.rel(67, wdgmsg(62, "set", "Off you go"));
        check(waitFor(() -> {
            for (Panels.Win w : c.panels().windows)
                if (w.id == 61 && w.labels.get(0).text.equals("Off you go"))
                    return true;
            return false;
        }, 2000), "a label's text changes");
        f.rel(68, dst(61), dst(64));
        check(waitFor(() -> c.panels().windows.isEmpty(), 2000), "both go away");
        for (int[] fa : new int[][] {{5, 16384}, {3, 0}}) {
            Msg m = new Msg(Session.MSG_OBJDATA);
            m.adduint8(0).adduint32(903).addint32(fa[0]);
            m.adduint8(Session.OD_MOVE).addcoord(new Coord(1460, 1480)).adduint16(fa[1]);
            m.adduint8(Session.OD_END);
            byte[] mb = new byte[m.blob.length + 1];
            mb[0] = (byte) m.type;
            System.arraycopy(m.blob, 0, mb, 1, m.blob.length);
            f.send(mb);
            Thread.sleep(150);
        }
        System.out.println("G14. stalls, buffs, the feast, walking straight with the stick");
        f.rel(70, newwdg(70, "wnd", 3, new Object[] {new Coord(50, 50)}, new Coord(300, 200), "Trader"),
              newwdg(71, "ui/shopbox:2", 70, new Object[] {new Coord(0, 0)}, 21, 15, new Object[] {new Object[] {30, "Carrot"}}),
              newwdg(72, "ui/sellbox", 70, new Object[] {new Coord(0, 40)}, 20, 4),
              newwdg(73, "ui/pshopbox", 70, new Object[] {new Coord(0, 80)}, 20, 5, 30, 2),
              wdgmsg(73, "n", 4),
              new Msg(Msg.RMSG_BUFF).addstring("set").addint32(7).adduint16(21).addstring("Well fed").addint32(50).addint32(3).addint32(-1)
                  .addint32(-1).adduint8(1),
              wdgmsg(3, "gavail", 1), wdgmsg(3, "cravail", 21), wdgmsg(3, "gobble", 1, 1), wdgmsg(3, "gtm", 1000, 2000, 0, 500),
              wdgmsg(3, "gtypemod", 20, 135), wdgmsg(3, "glvls", 3));
        /* seq 70-81 */
        check(waitFor(() -> c.feast().points == 3, 2000), "it all arrived");
        Panels.Win trader = null;
        for (Panels.Win w : c.panels().windows)
            if (w.id == 70)
                trader = w;
        check(trader != null && trader.shops.size() == 3, "the trader's window has its three boxes");
        Panels.Shop sb = trader.shops.get(0), sl = trader.shops.get(1), ps = trader.shops.get(2);
        check(sb.kind.equals("buy") && sb.price == 15 && "Carrot".equals(sb.name) && "gfx/invobjs/carrot".equals(s.world.resName(sb.resId)),
              "a carrot for sale at 15 silver");
        check(sl.kind.equals("sell") && sl.price == 4, "the trader buys axes at 4");
        check(ps.kind.equals("stall") && ps.price == 30 && ps.per == 2 && ps.count == 4, "a player's stall: 2 for 30 silver, 4 left");
        c.buy(sb);
        c.shopTake(ps);
        c.shopPut(ps);
        List<World.Buff> bl = s.world.buffs();
        check(bl.size() == 1 && bl.get(0).nmeter == 3 && bl.get(0).ameter == 50 && "Well fed".equals(bl.get(0).tt) && bl.get(0).major, "a buff: well fed, 3");
        Client.Feast fe = c.feast();
        check(fe.available && fe.craving == 21 && fe.feasting && fe.levels[1] == 2000 && fe.typeMods.get(0) == 1.35, "the fork, the craving, the feast");
        c.dwalk(0, -5);
        c.dwalk(0.01, -5);
        c.dwalkStop();
        for (String w : new String[] {"71 buy []", "73 take []", "73 drop []", "3 dwalk [750]", "3 dwalk []"})
            check(waitFor(() -> f.wdgmsgs().contains(w), 2000), "sent " + w);
        check(f.wdgmsgs().stream().filter(x -> x.startsWith("3 dwalk [")).count() == 2, "nearly the same way isn't sent again");
        System.out.println("G15. chat channels, an NPC's talk, a record's log, the plain cursor, item names as the game builds them");
        f.rel(82, newwdg(90, "buddy", 3, new Object[] {new Coord(0, 0)}), wdgmsg(90, "add", 77, "Abigail", 1, 0, 1),
              newwdg(91, "mchat", 3, new Object[] {new Coord(0, 0)}, "Area Chat", 0),
              wdgmsg(91, "msg", 77, "Hello there"),
              newwdg(92, "pmchat", 3, new Object[] {new Coord(0, 0)}, 77),
              wdgmsg(92, "msg", "in", "psst"),
              newwdg(93, "npc", 3, new Object[] {new Coord(0, 0)}, new Coord(300, 200), "Town Clerk"),
              wdgmsg(93, "log", "Welcome to the register."), wdgmsg(93, "btns", "View register", "Goodbye"),
              newwdg(94, "wnd", 3, new Object[] {new Coord(0, 0)}, new Coord(300, 200), "Court Record"),
              newwdg(95, "log", 94, new Object[] {new Coord(0, 0)}, new Coord(280, 180)), wdgmsg(95, "apnd", "Case 1: theft"),
              newwdg(96, "weirdthing", 94, new Object[] {new Coord(0, 0)}),
              wdgmsg(4, "curs", "gfx/hud/curs/arw"),
              resid(42, "ui/tt/defn"), resid(43, "ui/tt/cn"), resid(44, "ui/tt/adhoc"),
              newwdg(97, "item", 10, new Object[] {new Coord(2, 3)}, 21),
              wdgmsg(97, "tt", new Object[] {42}, new Object[] {44, "Made from Wheat"}),
              newwdg(98, "item", 10, new Object[] {new Coord(3, 2)}, 21),
              wdgmsg(98, "tt", new Object[] {42}, new Object[] {43, "Weight: 0.60 kg"}, new Object[] {44, "gfx/invobjs/carrot"}));
        /* seq 82-102 */
        check(waitFor(() -> c.chats().size() == 2 && c.chats().get(1).lines.size() == 1, 2000), "two chat channels");
        List<Client.Chat> chs = c.chats();
        check(chs.get(0).name.equals("Area Chat") && chs.get(0).lines.get(0)[0].equals("Abigail") && chs.get(0).lines.get(0)[1].equals("Hello there"),
              "area chat: who said what, by the buddy list's names");
        check(chs.get(1).kind.equals("private") && chs.get(1).name.equals("Abigail") && chs.get(1).unread == 1, "a private talk named for the person, unread");
        check(c.unreadChat() == 2, "two lines unread");
        c.chatSeen(chs.get(1).id);
        check(c.unreadChat() == 1, "seen");
        c.say(91, "Hi Abigail");
        check(waitFor(() -> f.wdgmsgs().contains("91 msg [Hi Abigail]"), 2000), "saying something");
        check(waitFor(() -> c.panels().windows.size() >= 2, 2000), "the clerk and the record");
        Panels.Win clerk = null, record = null;
        for (Panels.Win w : c.panels().windows) {
            if (w.id == 93)
                clerk = w;
            if (w.id == 94)
                record = w;
        }
        check(clerk != null && clerk.npc && clerk.lines.get(0).startsWith("Welcome") && clerk.choices.size() == 2, "an NPC's words and answers");
        check(record != null && record.lines.size() == 1 && record.unknown.contains("weirdthing"), "a record's lines, and what the app can't show");
        c.answer(clerk, 0);
        check(waitFor(() -> f.wdgmsgs().contains("93 btn [0]"), 2000), "answering the NPC");
        check(c.cursor() == null, "the plain arrow cursor isn't an action waiting");
        check(waitFor(() -> c.panels().inventory.at(new Coord(3, 2)) != null && c.panels().inventory.at(new Coord(3, 2)).info.contains("Weight: 0.60 kg"), 2000),
              "the live server's \"cn\" is a line (its weight), not the name");
        check(c.panels().inventory.at(new Coord(3, 2)).name == null, "the name is the item's own (its resource's)");
        Panels.Item plain = c.panels().inventory.at(new Coord(2, 3));
        check(plain != null && plain.name == null && plain.info.equals(Arrays.asList("Made from Wheat")),
              "an ordinary item: no name of its own (its resource's is used), its lines kept: " + (plain == null ? null : plain.name + " " + plain.info));
        check(c.panels().inventory.at(new Coord(3, 2)).info.size() == 1, "resource names aren't shown as lines");
        System.out.println("G16. naming your colonist (a text box in a window), the game's hints, sounds");
        f.rel(103, newwdg(110, "wnd", 0, new Object[] {new Coord(200, 100)}, new Coord(0, 0), "Change Name"),
              newwdg(111, "lbl", 110, new Object[] {new Coord(0, 0)}, "What's your name, pilgrim?"),
              newwdg(112, "text", 110, new Object[] {new Coord(0, 20)}, new Coord(200, 20), ""),
              newwdg(113, "ui/gamehint:27", 3, new Object[] {"misc", new Coord(0, 0)}, "Give the Captain your name."),
              resid(45, "sfx/hit"), new Msg(Msg.RMSG_SFX).adduint16(45).adduint16(256).adduint16(256));
        /* seq 103-108 */
        check(waitFor(() -> "Give the Captain your name.".equals(c.hint()), 2000), "the game's hint");
        Panels.Win nmw = null;
        for (Panels.Win w : c.panels().windows)
            if (w.id == 110)
                nmw = w;
        check(nmw != null && nmw.inputs.size() == 1 && nmw.labels.get(0).text.startsWith("What's your name"), "the name window: its question and its box");
        c.submit(nmw.inputs.get(0), "Prudence");
        check(waitFor(() -> f.wdgmsgs().contains("112 activate [Prudence]"), 2000), "the name sent");
        check(waitFor(() -> soundsHeard.contains("sfx/hit"), 2000), "a sound to play: " + soundsHeard);
        f.rel(109, wdgmsg(113, "rm"));
        check(waitFor(() -> c.hint() == null, 2000), "the hint goes");
        f.rel(110, newwdg(114, "chr", 3, new Object[] {"chr"}), wdgmsg(114, "exp", "law", 500, 320, 0, "natp", 500, 600, 1),
              wdgmsg(114, "nsk", 0, "childthings", 21, "law", 300, ""), wdgmsg(114, "csk", 0, "walking", 20, ""), wdgmsg(114, "tmexp", 415000));
        /* seq 110-114 */
        check(waitFor(() -> c.sheet().inspiration == 415000, 2000), "the character sheet arrived");
        Client.Sheet sh = c.sheet();
        check(sh.exp.get("law")[1] == 320 && sh.exp.get("natp")[2] == 1, "proficiencies: learning points, and which can be raised");
        check(sh.learnable.size() == 1 && sh.learnable.get(0).name.equals("childthings") && sh.learnable.get(0).costAttr[0].equals("law")
              && sh.learnable.get(0).costPts[0] == 300 && sh.known.size() == 1, "skills to learn with their costs, and known ones");
        c.raise("natp");
        c.learn(sh.learnable.get(0));
        check(waitFor(() -> f.wdgmsgs().contains("114 sattr [natp]") && f.wdgmsgs().contains("114 buy [childthings]"), 2000), "raising and learning");
        f.rel(115, wdgmsg(4, "place", 20));
        /* seq 115 */
        check(waitFor(() -> c.placing() != null, 2000), "building: the game asks where to put it");
        c.placeAt(new Coord(1503, 1497));
        Client.Placing plc = c.placing();
        check(plc.rc.equals(new Coord(1501, 1501)), "on the tile grid: the tile's middle " + plc.rc);
        c.turnPlacing(2);
        check(Math.abs(Math.abs(plc.angle) % (Math.PI / 4)) < 1e-9 && plc.turned, "turned by an eighth at a time");
        c.place(true);
        check(waitFor(() -> f.wdgmsgs().stream().anyMatch(x -> x.startsWith("4 place [(1501, 1501), ") && x.endsWith(", 1, 0]")), 2000), "put down there");
        f.rel(116, wdgmsg(4, "unplace"));
        check(waitFor(() -> c.placing() == null, 2000), "the game says it's placed");
        f.rel(117, newwdg(120, "wnd", 3, new Object[] {"misc", new Coord(200, 100)}, new Coord(482, 411), "Choose Colony"),
              newwdg(121, "ui/srv:7", 120, new Object[] {new Coord(290, 75)}, 0, "New Haven", 1, 17));
        /* seq 117-118 */
        check(waitFor(() -> {
            for (Panels.Win w : c.panels().windows)
                if (w.id == 120 && w.buttons.size() == 1 && w.buttons.get(0).text.equals("New Haven"))
                    return true;
            return false;
        }, 2000), "choosing a colony: New Haven to press");
        for (Panels.Win w : c.panels().windows)
            if (w.id == 120)
                c.press(w.buttons.get(0));
        check(waitFor(() -> f.wdgmsgs().contains("121 cl []"), 2000), "pressing it chooses it");
        System.out.println("G17. kin, village, party, homestead pointer, will, mail, light, music");
        int pme = (int) c.player();
        Msg party = new Msg(Msg.RMSG_PARTY).adduint8(0).addint32(pme).addint32(55).addint32(-1).adduint8(1).addint32(pme)
            .adduint8(2).addint32(55).adduint8(1).addcoord(new Coord(2000, 1000)).adduint8(255).adduint8(0).adduint8(0).adduint8(255);
        Msg glob = new Msg(Msg.RMSG_GLOBLOB).adduint8(0).adduint8(0).addint32(1000).adduint8(1).adduint8(2)
            .adduint8(40).adduint8(40).adduint8(60).adduint8(255).adduint8(200).adduint8(180).adduint8(160).adduint8(255)
            .adduint8(255).adduint8(255).adduint8(255).adduint8(255).addint32(250000).addint32(100000);
        f.rel(119, newwdg(130, "buddy", 3, new Object[] {"buddy"}), wdgmsg(130, "add", 7, "Anne", 1, 2, 1), wdgmsg(130, "add", 8, "Bob", 0, 0, 1),
              newwdg(131, "pol", 3, new Object[] {"pol"}, "Plymouth"), wdgmsg(131, "auth", 50, 100, 2, 0), wdgmsg(131, "add", 7),
              newwdg(132, "pv", 3, new Object[] {"party"}, pme), party, glob,
              new Msg(Msg.RMSG_MUSIC).addstring("sfx/music/day").adduint16(1).adduint8(1),
              newwdg(133, "ui/hrtptr:1", 3, new Object[] {"misc"}), wdgmsg(133, "upd", new Coord(5000, 5000)),
              newwdg(134, "ui/deadbox:1", 3, new Object[] {"misc"}), wdgmsg(134, "add", "Old Tom"),
              newwdg(135, "ui/mailbox:1", 3, new Object[] {"misc"}, 45, 3));
        /* seq 119-133 */
        check(waitFor(() -> c.kin().size() >= 2 && c.home() != null && c.world.party().size() == 2 && c.world.lightVersion > 0
                      && soundsHeard.contains("music:sfx/music/day:loop"), 3000), "kin, pointer, party, light and music arrived: " + c.kin().size() + " " + c.home()
              + " " + c.world.party().size() + " " + c.world.lightVersion + " " + soundsHeard);
        check(c.kin().get(0).name.equals("Anne") && c.kin().get(0).online && c.kin().get(0).group == 2, "kin: online first, with group: " + c.kin().get(0).name + " " + c.kin().get(0).online + " " + c.kin().get(0).group);
        check(c.home().equals(new Coord(5000, 5000)), "the homestead pointer");
        World.Light lt = c.world.light();
        check(lt.amb == 0xff28283c && Math.abs(lt.ang - 0.25) < 1e-9 && lt.season == 1, "the light: " + Integer.toHexString(lt.amb) + " " + lt.ang);
        World.Member m55 = null;
        for (World.Member m : c.world.party())
            if (m.id == 55)
                m55 = m;
        check(m55 != null && m55.c.equals(new Coord(2000, 1000)) && m55.color == 0xffff0000 && c.world.leader() == pme, "party: a member's place and colour, the leader");
        check(c.hasVillage(), "you have a village");
        boolean polShown = false;
        for (Panels.Win w : c.panels().windows)
            polShown |= w.id == 131;
        check(!polShown, "the village window is put away until asked for");
        c.showVillage();
        Panels.Win pol = null, dead = null, mailw = null;
        for (Panels.Win w : c.panels().windows) {
            if (w.id == 131)
                pol = w;
            if (w.id == 134)
                dead = w;
            if (w.id == -135)
                mailw = w;
        }
        check(pol != null && pol.labels.get(0).text.equals("Plymouth") && pol.buttons.size() == 1 && pol.buttons.get(0).text.equals("Anne")
              && pol.meters.size() == 1 && pol.meters.get(0).values[0] == 50, "the village: name, a member by kin name, authority");
        c.press(pol.buttons.get(0));
        check(waitFor(() -> f.wdgmsgs().contains("131 sel [7]"), 2000), "tapping a member selects them");
        c.close(pol);
        boolean polGone = true;
        for (Panels.Win w : c.panels().windows)
            polGone &= w.id != 131;
        check(polGone && c.hasVillage(), "closing puts it away (it stays the game's)");
        check(dead != null && dead.buttons.size() == 1 && dead.buttons.get(0).confirm, "the will: inherit, with a confirmation");
        c.press(dead.buttons.get(0));
        check(waitFor(() -> f.wdgmsgs().contains("134 ch [Old Tom]"), 2000), "inheriting sends the name");
        check(mailw != null && mailw.specs.size() == 1 && mailw.specs.get(0)[1] == 3 && mailw.buttons.get(0).text.equals("Receive"), "mail: what and how many, Receive");
        c.press(mailw.buttons.get(0));
        c.kinDo(7, "inv");
        c.leaveParty();
        check(waitFor(() -> f.wdgmsgs().contains("135 recv []") && f.wdgmsgs().contains("130 inv [7]") && f.wdgmsgs().contains("132 leave []"), 2000),
              "receiving mail, inviting kin, leaving the party");
        System.out.println("G18. your stall's rows (price boxes on each), clothing slots and bonuses");
        f.rel(134, newwdg(140, "wnd", 3, new Object[] {"misc", new Coord(0, 0)}, new Coord(0, 0), "Buy"),
              newwdg(141, "ui/pshopbox:22", 140, new Object[] {"0_c"}, 45, 31, 10, 1, new Object[] {}),
              newwdg(142, "text", 140, new Object[] {new Coord(0, 0)}, 40, "31"), newwdg(143, "lbl", 140, new Object[] {"x", 142}, "for"),
              newwdg(144, "text", 140, new Object[] {new Coord(0, 0)}, 40, "10"), newwdg(145, "cpbtn", 140, new Object[] {new Coord(0, 0)}),
              wdgmsg(145, "tip", "Delete all items in this pile."), newwdg(146, "ui/pshopbox:22", 140, new Object[] {"0!w", 141}, -1, 0, 0, 1));
        /* seq 134-141 */
        check(waitFor(() -> {
            for (Panels.Win w : c.panels().windows)
                if (w.id == 140 && w.shops.size() == 2)
                    return true;
            return false;
        }, 2000), "the stall window with its two boxes");
        Panels.Win stall = null;
        for (Panels.Win w : c.panels().windows)
            if (w.id == 140)
                stall = w;
        Panels.Shop stb = stall.shops.get(0);
        check(stb.parts.size() == 4 && stb.parts.get(0) instanceof Panels.Input && ((Panels.Input) stb.parts.get(0)).text.equals("31")
              && stb.parts.get(1) instanceof Panels.Label && ((Panels.Label) stb.parts.get(1)).text.equals("for") && stb.parts.get(2) instanceof Panels.Input
              && stb.parts.get(3) instanceof Panels.Button && ((Panels.Button) stb.parts.get(3)).text.equals("Delete pile"),
              "the box's own controls are on its row: " + stb.parts.size());
        check(stb.count == 31 && stb.price == 10 && stb.per == 1, "the box: 31 left, 10 silver for 1");
        check(stall.inputs.isEmpty() && stall.labels.isEmpty() && stall.buttons.isEmpty() && stall.shops.get(1).parts.isEmpty(),
              "not loose in the window");
        c.submit((Panels.Input) stb.parts.get(0), "25");
        check(waitFor(() -> f.wdgmsgs().contains("142 activate [25]"), 2000), "setting the price");
        java.util.Map<Integer, String> nm = new java.util.HashMap<Integer, String>();
        nm.put(60, "ui/tt/slots");
        nm.put(61, "ui/tt/dattr");
        nm.put(62, "ui/tt/defn");
        nm.put(64, "ui/tt/slot");
        Panels.Item coat = new Panels.Item(-1);
        Panels.describe(coat, new Object[] {new Object[] {62},
            new Object[] {60, 3, 80, 95, "thread", "spice", 1, 0, 63, new Object[] {new Object[] {61, "Common combat defence", 5, "Feasting", 12}}},
            new Object[] {61, "Productivity", 4}}, nm::get);
        check(coat.slots == 3 && coat.slotted.size() == 1 && coat.slotted.get(0).resId == 63 && coat.slotted.get(0).bonuses.get("Feasting") == 12
              && Math.abs(coat.gildMin - 0.8) < 1e-9 && coat.gildKinds.equals(Arrays.asList("thread", "spice")) && coat.bonuses.get("Productivity") == 4,
              "clothing: 3 slots, what's in one and its bonuses, gilding, its own bonus");
        Panels.Item gem = new Panels.Item(-1);
        Panels.describe(gem, new Object[] {new Object[] {64, 80, 95, "thread", new Object[] {new Object[] {61, "Feasting", 12}}}}, nm::get);
        check(gem.slotMin == 0.8 && gem.bonuses.get("Feasting") == 12, "a thing to slot: its difficulty and bonuses");
        System.out.println("G19. effects: fire, sparks, smoke and firelight on what gives light");
        Effects fx = new Effects(null, new World());
        World.Gob burning = new World.Gob(5000, 0);
        burning.lumin = new int[] {0, 0, 30, 255};
        World.Gob cold = new World.Gob(5001, 0);
        List<Object[]> spots = new ArrayList<Object[]>();
        spots.add(new Object[] {burning, new float[] {100, -100, 5, 8}});
        spots.add(new Object[] {cold, new float[] {200, -100, 5, 8}});
        long t0 = 1000000;
        for (int i = 0; i <= 30; i++)
            fx.step(spots, t0 + i * 33);
        check(fx.count > 10 && fx.lightCount == 1 && Math.abs(fx.lights[0] - 100) < 1e-3, "a fire burns where light is given, not elsewhere: " + fx.count);
        boolean byIt = true;
        for (int i = 0; i < fx.count; i++)
            byIt &= Math.abs(fx.points[i * Effects.STRIDE] - 100) < 30;
        check(byIt, "its particles stay by it");
        check(!Effects.lit(new byte[] {0}) && Effects.lit(new byte[] {1}) && Effects.fireName("gfx/terobjs/fireplace"), "lit or not, and a fire's name");
        System.out.println("G20. a claim's window (making it bigger, buying, rights by kin group) and a village member's rights");
        f.rel(142, newwdg(150, "ui/land:3", 3, new Object[] {"misc"}, new Coord(100, 100), new Coord(104, 103), 0),
              wdgmsg(150, "shared", 2, 3), wdgmsg(150, "auth", 40, 80, 1, 0),
              newwdg(151, "ui/townmemb:2", 131, new Object[] {"m"}, 7), wdgmsg(151, "perm", 1 | 32), wdgmsg(151, "adm", 3));
        /* seq 142-147 */
        check(waitFor(() -> {
            for (Panels.Win w : c.panels().windows)
                if (w.id == 150 && !w.meters.isEmpty())
                    return true;
            return false;
        }, 2000), "the claim window with its upkeep");
        Panels.Win land = null;
        for (Panels.Win w : c.panels().windows)
            if (w.id == 150)
                land = w;
        check(land.labels.get(0).text.startsWith("Area: 20 m") && land.checks.size() == 4 && land.pickers.size() == 1, "its area, rights and kin groups");
        check(Arrays.equals(c.claimProposal(), new int[] {100, 100, 104, 103}), "the land shown on the ground");
        Panels.Button north = null, buy = null;
        for (Panels.Button b : land.buttons) {
            if ("n".equals(b.local))
                north = b;
            if ("buy".equals(b.local))
                buy = b;
        }
        c.press(north);
        c.press(buy);
        check(waitFor(() -> f.wdgmsgs().contains("150 take [(100, 99), (104, 103)]"), 2000), "made a row bigger to the north, then bought");
        Panels.Win land2 = null;
        for (Panels.Win w : c.panels().windows)
            if (w.id == 150)
                land2 = w;
        check(land2.labels.get(1).text.equals("Cost: 5"), "the cost of the new row: " + land2.labels.get(1).text);
        c.pick(land2.pickers.get(0), 2);
        for (Panels.Win w : c.panels().windows)
            if (w.id == 150)
                land2 = w;
        check(land2.checks.get(0).on && land2.checks.get(1).on && !land2.checks.get(2).on, "the red group may trespass and take");
        c.toggle(land2.checks.get(2));
        check(waitFor(() -> f.wdgmsgs().contains("150 shared [2, 7]"), 2000), "and now vandalise too");
        c.showVillage();
        Panels.Win vil = null;
        for (Panels.Win w : c.panels().windows)
            if (w.id == 131)
                vil = w;
        check(vil != null && vil.checks.size() == 8 && vil.checks.get(0).on && vil.checks.get(0).enabled, "a member's rights in the village window");
        Panels.Check theft = null;
        for (Panels.Check ch : vil.checks)
            if (ch.text.equals("Theft"))
                theft = ch;
        check(theft != null && theft.on, "theft allowed");
        c.toggle(theft);
        check(waitFor(() -> f.wdgmsgs().contains("151 perm [1]"), 2000), "taken away");
        boolean kick = false;
        for (Panels.Button b : vil.buttons)
            kick |= b.id == 151 && b.msg.equals("kick") && b.confirm;
        check(kick, "you may revoke their citizenship (asked first)");
        World.Gob g903 = s.world.gob(903);
        check(g903 != null && Math.abs(g903.angle - Math.PI / 2) < 1e-6, "news older than what an object already has doesn't turn it back: " + (g903 == null ? null : g903.angle));
        c.logout();
        check(waitFor(() -> !f.of(Session.MSG_CLOSE).isEmpty(), 3000), "the server is told");
        f.sk.close();
    }

    /* ---------------------------------------------------------------- resources */

    static byte[] png(int w, int h, int argb, boolean speckle) throws Exception {
        BufferedImage i = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        java.util.Random r = new java.util.Random(argb);
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                i.setRGB(x, y, speckle && r.nextInt(5) == 0 ? (argb & 0xff000000) | ((argb & 0xfefefe) >> 1) : argb);
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        ImageIO.write(i, "PNG", o);
        return o.toByteArray();
    }

    /** A resource file: version 3, then name/data layer pairs. */
    static byte[] res(Object... layers) throws Exception {
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        o.write(Res.SIG);
        o.write(3);
        o.write(0);
        for (int i = 0; i < layers.length; i += 2) {
            o.write(((String) layers[i]).getBytes("US-ASCII"));
            o.write(0);
            byte[] d = (byte[]) layers[i + 1];
            o.write(d.length & 0xff);
            o.write((d.length >> 8) & 0xff);
            o.write((d.length >> 16) & 0xff);
            o.write((d.length >> 24) & 0xff);
            o.write(d);
        }
        return o.toByteArray();
    }

    static byte[] tileLayer(char t, int id, int weight, byte[] png) {
        byte[] b = new byte[4 + png.length];
        b[0] = (byte) t;
        b[1] = (byte) id;
        b[2] = (byte) weight;
        b[3] = (byte) (weight >> 8);
        System.arraycopy(png, 0, b, 4, png.length);
        return b;
    }

    static byte[] imageLayer(int ox, int oy, byte[] png) {
        byte[] b = new byte[11 + png.length];
        b[5] = (byte) 0xff;
        b[6] = (byte) 0xff;
        b[7] = (byte) ox;
        b[9] = (byte) oy;
        System.arraycopy(png, 0, b, 11, png.length);
        return b;
    }

    /** The resource server: names to files; counts the requests. */
    static final java.util.Map<String, byte[]> served = new java.util.concurrent.ConcurrentHashMap<String, byte[]>();
    static final java.util.List<String> asked = new CopyOnWriteArrayList<String>();
    static String resBase;

    static void resources(File dir) throws Exception {
        System.out.println("R1. reading resource files");
        byte[] g1 = png(32, 32, 0xff3a7a2a, true), g2 = png(32, 32, 0xff4a8a3a, true), e1 = png(32, 32, 0x80202020, false);
        byte[] grass = res("tile", tileLayer('g', 0, 10, g1), "tile", tileLayer('g', 0, 1, g2), "tile", tileLayer('b', 1, 1, e1),
                           "tile", tileLayer('c', 4, 1, e1), "image", imageLayer(0, 0, g1), "neg", new byte[] {1, 2, 3});
        Res r = Res.parse("gfx/tiles/grass", grass);
        check(r.version == 3 && r.layers.equals(Arrays.asList("tile", "tile", "tile", "tile", "image", "neg")), "layers: " + r.layers);
        check(r.ground.size() == 2 && r.edges[0].size() == 1 && r.corners[3].size() == 1 && r.edge(2, 5) == null, "ground variants and blends by mask");
        check(r.ground.get(0).w == 32 && r.ground.get(0).h == 32 && r.ground.get(0).weight == 10, "picture size and weight from the PNG");
        int heavy = 0;
        for (int i = 0; i < 1100; i++)
            if (r.ground(Res.hash(i, i * 7, 0)) == r.ground.get(0))
                heavy++;
        check(heavy > 900 && heavy < 1050, "variants picked by weight (10 to 1): " + heavy + " of 1100");
        check(r.ground(Res.hash(5, 9, 0)) == r.ground(Res.hash(5, 9, 0)), "the same tile always gets the same variant");
        byte[] axe = res("image", imageLayer(0, 0, png(40, 40, 0xff888888, false)), "tooltip", "Axe".getBytes("UTF-8"));
        Res ra = Res.parse("gfx/invobjs/axe", axe);
        check(ra.image() != null && ra.image().w == 40 && "Axe".equals(ra.tooltip), "an item: its picture and name");
        boolean bad = false;
        try {
            Res.parse("x", "Not a resource at all".getBytes("US-ASCII"));
        } catch (java.io.IOException e) {
            bad = true;
        }
        check(bad, "a file that isn't a resource is refused");
        byte[] cut = Arrays.copyOf(grass, grass.length - 10);
        bad = false;
        try {
            Res.parse("x", cut);
        } catch (java.io.IOException e) {
            bad = true;
        }
        check(bad, "a cut-off file is refused");

        /* the real game's files, if given (-Dsalempocket.realres=folder holding gfx/...) */
        String real = realres();
        if (real != null && new File(real, "gfx/tiles/grass.res").isFile()) {
            Res rg = Res.parse("gfx/tiles/grass", java.nio.file.Files.readAllBytes(new File(real, "gfx/tiles/grass.res").toPath()));
            int edges = 0, corners = 0;
            for (int i = 0; i < 15; i++) {
                edges += rg.edges[i].isEmpty() ? 0 : 1;
                corners += rg.corners[i].isEmpty() ? 0 : 1;
            }
            check(!rg.ground.isEmpty() && edges == 15 && corners == 15, "the game's grass: " + rg.ground.size() + " ground textures, blends for all 15 edge and corner masks");
            Res rx = Res.parse("gfx/invobjs/axe", java.nio.file.Files.readAllBytes(new File(real, "gfx/invobjs/axe.res").toPath()));
            check(rx.image() != null && rx.image().w == 40 && "Axe".equals(rx.tooltip), "the game's axe: a 40 x 40 picture named " + rx.tooltip);
            int n = 0, ok = 0;
            for (File f : new File(real, "gfx/invobjs").listFiles()) {
                if (!f.getName().endsWith(".res"))
                    continue;
                n++;
                Res x = Res.parse(f.getName(), java.nio.file.Files.readAllBytes(f.toPath()));
                if (x.image() != null)
                    ok++;
            }
            check(n > 100 && ok >= n - 1, "every item resource of the game reads; all but a menu entry have a picture: " + ok + " of " + n);
        } else {
            System.out.println("  (no -Dsalempocket.realres: the game's own files not checked)");
        }

        System.out.println("R2. fetching resources over HTTP, keeping them on disk");
        com.sun.net.httpserver.HttpServer hs = com.sun.net.httpserver.HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        hs.createContext("/res/", x -> {
            String n = x.getRequestURI().getPath().substring(5);
            asked.add(n + " " + x.getRequestHeaders().getFirst("User-Agent"));
            byte[] b = n.endsWith(".res") ? served.get(n.substring(0, n.length() - 4)) : null;
            if (b == null) {
                x.sendResponseHeaders(404, -1);
            } else {
                x.sendResponseHeaders(200, b.length);
                x.getResponseBody().write(b);
            }
            x.close();
        });
        hs.start();
        resBase = "http://127.0.0.1:" + hs.getAddress().getPort() + "/res/";
        served.put("gfx/tiles/grass", grass);
        served.put("gfx/invobjs/axe", axe);
        File cache = new File(dir, "rescache");
        if (cache.isDirectory())
            for (File x : cache.listFiles())
                x.delete();
        ResLoader l = new ResLoader(resBase, cache);
        int g0 = l.generation;
        check(l.get("gfx/tiles/grass", 3) == null, "the first ask answers at once (nothing yet)");
        l.get("gfx/invobjs/axe");
        l.get("gfx/nothing/here");
        check(l.idle(5000), "the fetches finish");
        check(l.get("gfx/tiles/grass", 3) != null && l.get("gfx/invobjs/axe") != null && l.generation >= g0 + 3, "then they're here, and the generation went up");
        check(l.get("gfx/nothing/here") == null && "not on the server".equals(l.failure("gfx/nothing/here")), "a missing one is remembered as missing");
        int before = asked.size();
        l.get("gfx/nothing/here");
        Thread.sleep(100);
        check(asked.size() == before, "and not asked for again");
        check(asked.contains("gfx/tiles/grass.res Haven/1.0"), "asked for as the desktop client asks: " + asked);
        check(cache.list().length == 2, "two copies on disk: " + Arrays.toString(cache.list()));
        l.close();
        ResLoader l2 = new ResLoader(resBase, cache);
        before = asked.size();
        l2.get("gfx/tiles/grass", 3);
        l2.idle(5000);
        check(l2.get("gfx/tiles/grass", 3) != null && asked.size() == before && l2.fromDisk == 1, "a second start reads the copy on disk, not the server");
        l2.get("gfx/tiles/grass", 4);
        l2.close();
        ResLoader l3 = new ResLoader(resBase, cache);
        l3.get("gfx/tiles/grass", 4);
        l3.idle(5000);
        check(asked.size() == before + 1, "a newer version is fetched again");
        l3.close();
        check(ResLoader.encode("gfx/a b+c").equals("gfx/a%20b%2Bc"), "odd characters in names are escaped");
    }

    /* ---------------------------------------------------------------- your things */

    static Msg dst(int id) {
        return new Msg(Msg.RMSG_DSTWDG).adduint16(id);
    }

    static void things(Fake f, Session s, Client c, int[] panelNews, List<String> menus) throws Exception {
        System.out.println("G9. your inventory, a chest, a stockpile, your equipment, the held item, the right-click menu");
        int news = panelNews[0];
        f.rel(12, resid(20, "gfx/invobjs/axe"), resid(21, "gfx/invobjs/carrot"),
              newwdg(10, "inv", 3, new Object[] {"inv"}, new Coord(4, 4)),
              newwdg(11, "item", 10, new Object[] {new Coord(0, 0)}, 20),
              newwdg(12, "item", 10, new Object[] {new Coord(1, 0)}, 21),
              wdgmsg(12, "num", 5),
              wdgmsg(12, "tt", new Object[] {30, "Carrot"}, new Object[] {31, "Quality 10"}));
        /* seq 12-18 */
        f.rel(19, newwdg(13, "wnd", 3, new Object[] {new Coord(100, 100)}, new Coord(200, 200), "Chest"),
              newwdg(14, "inv", 13, new Object[] {new Coord(0, 0)}, new Coord(2, 2)),
              newwdg(15, "item", 14, new Object[] {new Coord(1, 1)}, 20),
              newwdg(16, "isbox", 13, new Object[] {new Coord(0, 50)}, "gfx/invobjs/carrot", 3, 7, 20),
              newwdg(17, "epry", 3, new Object[] {"equ"}, 777),
              newwdg(18, "item", 17, new Object[] {6, 7}, 20),
              newwdg(19, "item", 3, new Object[] {"hand", new Coord(15, 15)}, 21));
        /* seq 19-25 */
        check(waitFor(() -> c.panels().hand != null, 2000), "it all arrived");
        Panels.View v = c.panels();
        check(panelNews[0] > news, "the screen was told");
        check(v.inventory != null && v.inventory.size.equals(new Coord(4, 4)) && v.inventory.items.size() == 2, "your inventory: 4 x 4, two items");
        Panels.Item carrot = v.inventory.at(new Coord(1, 0));
        check(carrot != null && carrot.num == 5 && "Carrot".equals(carrot.name) && carrot.info.equals(Arrays.asList("Quality 10"))
              && "gfx/invobjs/carrot".equals(s.world.resName(carrot.resId)), "five carrots, with their name and quality");
        check(v.windows.size() == 1 && "Chest".equals(v.windows.get(0).caption) && v.windows.get(0).invs.get(0).items.size() == 1
              && v.windows.get(0).bins.size() == 1, "the chest: its inventory and stockpile");
        Panels.Bin bin = v.windows.get(0).bins.get(0);
        check(bin.rem == 3 && bin.av == 7 && bin.bi == 20, "the stockpile's counts");
        check(v.hasEquipment && v.equipment.get(6) != null && v.equipment.get(7) != null && v.equipment.get(6).id == 18, "the axe in both hands");
        check(v.hand != null && v.hand.id == 19, "a carrot on your cursor");
        check(Panels.slotName(6).equals("Left hand") && Panels.slotName(15).equals("Feet"), "slot names");

        f.rel(26, newwdg(20, "sm", 3, new Object[] {new Coord(-1, -1)}, "Chop", "Inspect"));
        check(waitFor(() -> menus.contains("Chop|Inspect"), 2000) && c.menu() != null, "the right-click menu opened with its options");

        Panels.Item axe = v.inventory.at(new Coord(0, 0));
        c.choose(c.menu(), 0);
        c.take(axe);
        c.transfer(axe);
        c.itemMenu(carrot);
        c.useHeldOn(carrot);
        c.place(v.inventory.id, null);
        c.equip(-1);
        c.dropHeld();
        c.useHeldOn(s.world.gob(900));
        c.binTake(bin);
        c.binMove(bin, -1, 2);
        c.close(v.windows.get(0));
        String[] want = {"20 cl [0, 0]", "11 take [(0, 0)]", "11 transfer [(0, 0)]", "12 iact [(0, 0)]", "12 itemact [0]", "10 drop [(2, 0)]",
            "17 drop [-1]", "4 drop [(0, 0), (1400, 1500), 0]", "4 itemact [(0, 0), (1300, 1450), 0, 900, (1300, 1450), -1]", "16 click []",
            "16 xfer2 [-1, 1]", "13 close []"};
        for (String w : want)
            check(waitFor(() -> f.wdgmsgs().contains(w), 2000), "sent " + w);
        check(c.menu() == null, "choosing closed the menu at once");

        f.rel(27, wdgmsg(16, "chnum", 2, 8, 20), dst(19), dst(13), newwdg(21, "sm", 3, new Object[] {new Coord(-1, -1)}, "Eat"), wdgmsg(21, "cancel"));
        /* seq 27-31 */
        check(waitFor(() -> c.panels().hand == null && c.panels().windows.isEmpty(), 2000), "the carrot left your cursor; the chest closed");
        check(waitFor(() -> menus.contains("Eat") && "closed".equals(menus.get(menus.size() - 1)), 2000), "a menu the server cancels closes: " + menus);
        f.rel(32, dst(11));
        check(waitFor(() -> c.panels().inventory.items.size() == 1, 2000), "an item that goes away leaves the inventory");
        /* an item lying on the ground */
        Msg od = new Msg(Session.MSG_OBJDATA);
        od.adduint8(0).adduint32(903).addint32(1);
        od.adduint8(Session.OD_MOVE).addcoord(new Coord(1450, 1480)).adduint16(0);
        od.adduint8(Session.OD_RES).adduint16(21);
        od.adduint8(Session.OD_END);
        byte[] ob = new byte[od.blob.length + 1];
        ob[0] = (byte) od.type;
        System.arraycopy(od.blob, 0, ob, 1, od.blob.length);
        f.send(ob);
        check(waitFor(() -> s.world.gob(903) != null, 2000), "a carrot on the ground");
    }

    /* ---------------------------------------------------------------- the textured map */

    static void texturedMap(File dir, Session s) throws Exception {
        System.out.println("G10. the map in the game's own textures");
        String real = realres();
        boolean haveReal = real != null && new File(real, "gfx/tiles/grass.res").isFile();
        for (String n : new String[] {"gfx/tiles/grass", "gfx/tiles/water", "gfx/tiles/beach", "gfx/invobjs/carrot"}) {
            if (haveReal && new File(real, n + ".res").isFile())
                served.put(n, java.nio.file.Files.readAllBytes(new File(real, n + ".res").toPath()));
            else if (n.contains("invobjs"))
                served.put(n, res("image", imageLayer(0, 0, png(40, 40, 0xffe07020, false))));
            else
                served.put(n, res("tile", tileLayer('g', 0, 1, png(32, 32, n.contains("water") ? 0xff2060a0 : n.contains("beach") ? 0xffd0c080 : 0xff408030, true)),
                                  "tile", tileLayer('b', 1, 1, png(32, 32, 0x60000000, false))));
        }
        ResLoader l = new ResLoader(resBase, null);
        MapPainter mp = new MapPainter();
        mp.looks = l;
        mp.w = 720;
        mp.h = 1280;
        mp.scale = 3.0;
        mp.cx = 1420;
        mp.cy = 1560;
        mp.chunkBudget = 100;
        BufferedImage img = new BufferedImage(mp.w, mp.h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = img.createGraphics();
        mp.paint(new J2D(g2), s.world, 777, -1, System.currentTimeMillis());
        int made = mp.chunksMade;
        check(made > 0, "kept pictures made the first time: " + made);
        check(l.idle(5000), "the textures arrived");
        J2D.images = 0;
        mp.paint(new J2D(g2), s.world, 777, -1, System.currentTimeMillis());
        check(mp.chunksMade > made && J2D.images > 0, "the pictures were made again with textures, and an item's picture drawn: " + J2D.images);
        made = mp.chunksMade;
        mp.paint(new J2D(g2), s.world, 777, -1, System.currentTimeMillis());
        check(mp.chunksMade == made, "then kept: nothing made again while nothing changes");
        mp.chunkBudget = 1;
        mp.scale = 1.0;
        int before = mp.chunksMade;
        mp.paint(new J2D(g2), s.world, 777, -1, System.currentTimeMillis());
        check(mp.chunksMade == before + 1, "zooming out: one picture made per frame, the rest shown from the old ones");
        mp.scale = 3.0;
        mp.chunkBudget = 100;
        mp.paint(new J2D(g2), s.world, 777, -1, System.currentTimeMillis());
        g2.dispose();
        ImageIO.write(img, "PNG", new File(dir, "map-textured.png"));
        check(new File(dir, "map-textured.png").length() > 5000, "drawn" + (haveReal ? " with the game's own textures" : ""));
        l.close();
    }

    /** Draws MapPainter's calls with Java 2D, for the pictures. */
    static final class J2D implements MapPainter.Gfx {
        final Graphics2D g;

        J2D(Graphics2D g) {
            this.g = g;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        }

        static Color c(int argb) {
            return new Color(argb, true);
        }

        public void rect(float x, float y, float w, float h, int color) {
            g.setColor(c(color));
            g.fill(new java.awt.geom.Rectangle2D.Float(x, y, w, h));
        }

        public void circle(float cx, float cy, float r, int color) {
            g.setColor(c(color));
            g.fill(new Ellipse2D.Float(cx - r, cy - r, r * 2, r * 2));
        }

        public void ring(float cx, float cy, float r, float width, int color) {
            g.setColor(c(color));
            g.setStroke(new BasicStroke(width));
            g.draw(new Ellipse2D.Float(cx - r, cy - r, r * 2, r * 2));
        }

        public void line(float x1, float y1, float x2, float y2, float width, int color) {
            g.setColor(c(color));
            g.setStroke(new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new Line2D.Float(x1, y1, x2, y2));
        }

        public void text(String s, float x, float y, float size, int color, boolean bold) {
            g.setFont(new Font("SansSerif", bold ? Font.BOLD : Font.PLAIN, Math.round(size)));
            g.setColor(c(color));
            g.drawString(s, x, y);
        }

        public float textWidth(String s, float size) {
            return g.getFontMetrics(new Font("SansSerif", Font.PLAIN, Math.round(size))).stringWidth(s);
        }

        static final java.util.Map<Res.Pic, BufferedImage> decoded = new java.util.IdentityHashMap<Res.Pic, BufferedImage>();
        static final java.util.Map<Object, BufferedImage> kept = new java.util.HashMap<Object, BufferedImage>();
        static int images;

        public boolean image(Res.Pic p, float x, float y, float w, float h) {
            BufferedImage i = decoded.get(p);
            if (i == null) {
                try {
                    i = ImageIO.read(new java.io.ByteArrayInputStream(p.png));
                } catch (Exception e) {
                    return false;
                }
                decoded.put(p, i);
            }
            images++;
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(i, Math.round(x), Math.round(y), Math.round(x + w) - Math.round(x), Math.round(y + h) - Math.round(y), null);
            return true;
        }

        public boolean picture(Object key, float x, float y, float w, float h) {
            BufferedImage i = kept.get(key);
            if (i == null)
                return false;
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(i, Math.round(x), Math.round(y), Math.round(x + w) - Math.round(x), Math.round(y + h) - Math.round(y), null);
            return true;
        }

        public MapPainter.Gfx record(Object key, int w, int h) {
            BufferedImage i = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            kept.put(key, i);
            return new J2D(i.createGraphics());
        }

        public void done(MapPainter.Gfx rec) {
            ((J2D) rec).g.dispose();
        }
    }
}
