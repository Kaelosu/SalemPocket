/*
 *  Salem Pocket core. Adapted from the Salem game client (haven.Session), Copyright (C) 2009 Fredrik Tolf and
 *  Björn Johannessen, via DonnEssime's Custom-Salem.
 *  Licensed under the GNU Lesser General Public License, version 3 (see LGPL-3 at the project root).
 */
package salempocket.core;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.SocketAddress;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.TreeMap;

/**
 * A connection to the game server: the game's own protocol over UDP. Reliable messages (widgets, resource names,
 * tile types...) arrive numbered and are acknowledged and put in order; map and object data come as plain packets.
 * Widget messages go to a {@link Listener}; map and objects go into the {@link World}.
 */
public final class Session {
    public static final int PVER = 36;
    static final int MSG_SESS = 0, MSG_REL = 1, MSG_ACK = 2, MSG_BEAT = 3, MSG_MAPREQ = 4, MSG_MAPDATA = 5, MSG_OBJDATA = 6,
        MSG_OBJACK = 7, MSG_CLOSE = 8;
    static final int OD_REM = 0, OD_MOVE = 1, OD_RES = 2, OD_LINBEG = 3, OD_LINSTEP = 4, OD_SPEECH = 5, OD_COMPOSE = 6, OD_ZOFF = 7,
        OD_LUMIN = 8, OD_AVATAR = 9, OD_FOLLOW = 10, OD_HOMING = 11, OD_OVERLAY = 12, OD_HEALTH = 14, OD_BUDDY = 15, OD_CMPPOSE = 16,
        OD_CMPMOD = 17, OD_CMPEQU = 18, OD_ICON = 19, OD_END = 255;
    public static final String[] ERRORS = {"", "the server didn't accept the login (try logging in again)", "the server is busy",
                                            "couldn't reach the game server", "this app's protocol is out of date", "the login has expired"};

    /** What the session tells the app; called on the session's own reader thread. */
    public interface Listener {
        void newWidget(int id, String type, int parent, Object[] pargs, Object[] cargs);

        void widgetMessage(int id, String name, Object[] args);

        void destroyWidget(int id);

        /** A sound to play: its resource id, volume and speed (1 normal). */
        default void sound(int resId, double vol, double speed) {
        }

        /** Music to play: a resource name ("" for silence), its version and whether it loops. */
        default void music(String res, int ver, boolean loop) {
        }

        /** The session ended: error is 0 for a normal end, else one of ERRORS' numbers. */
        void closed(int error);
    }

    public final World world = new World();
    private final DatagramSocket sk;
    private final SocketAddress server;
    private final String user;
    private final byte[] cookie;
    private final Object[] args;
    private volatile Listener listener;
    private volatile String state = "conn";
    private volatile int error;
    private int tseq, rseq, ackseq;
    private long acktime = -1;
    private final Map<Integer, Msg> waiting = new TreeMap<Integer, Msg>();
    private final LinkedList<Msg> pending = new LinkedList<Msg>();
    private final Map<Long, long[]> objacks = new TreeMap<Long, long[]>();
    private final Thread reader, writer;
    /** Messages read before a listener was set (the server talks at once). */
    private final List<Object[]> early = new ArrayList<Object[]>();

    public Session(SocketAddress server, String user, byte[] cookie, Object... args) throws SocketException {
        this.server = server;
        this.user = user;
        this.cookie = cookie;
        this.args = args;
        sk = new DatagramSocket();
        reader = new Thread(this::readLoop, "Salem session reader");
        reader.setDaemon(true);
        writer = new Thread(this::writeLoop, "Salem session writer");
        writer.setDaemon(true);
        reader.start();
        writer.start();
    }

    public void setListener(Listener l) {
        List<Object[]> todo;
        synchronized (early) {
            listener = l;
            todo = new ArrayList<Object[]>(early);
            early.clear();
        }
        for (Object[] e : todo)
            dispatch(l, e);
    }

    public String state() {
        return state;
    }

    public int error() {
        return error;
    }

    /** Waits until the server has accepted (true) or refused the session, or the time is up. */
    public synchronized boolean awaitConnected(long ms) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        while (state.equals("conn") && error == 0) {
            long left = end - System.currentTimeMillis();
            if (left <= 0)
                break;
            wait(left);
        }
        return !state.equals("conn") && error == 0 && !state.equals("dead");
    }

    /* ---------------------------------------------------------------- sending */

    private void send(byte[] b) {
        try {
            sk.send(new DatagramPacket(b, b.length, server));
        } catch (IOException e) {
            /* UDP: lost is lost */
        }
    }

    private void send(Msg m) {
        byte[] b = new byte[m.blob.length + 1];
        b[0] = (byte) m.type;
        System.arraycopy(m.blob, 0, b, 1, m.blob.length);
        send(b);
    }

    /** Queues a reliable message (sent until acknowledged). */
    void queue(Msg m) {
        synchronized (pending) {
            m.seq = tseq;
            tseq = (tseq + 1) % 65536;
            pending.add(m);
        }
        synchronized (writer) {
            writer.notifyAll();
        }
    }

    /** A widget message to the server: what a click on a button or the map sends. */
    public void wdgmsg(int id, String name, Object... args) {
        Msg m = new Msg(Msg.RMSG_WDGMSG);
        m.adduint16(id);
        m.addstring(name);
        m.addlist(args);
        queue(m);
    }

    public void close() {
        writer.interrupt();
    }

    /* ---------------------------------------------------------------- the reader */

    private void readLoop() {
        try {
            sk.setSoTimeout(1000);
            byte[] buf = new byte[65536];
            while (!state.equals("dead") && !state.equals("fin")) {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                try {
                    sk.receive(p);
                } catch (SocketTimeoutException e) {
                    continue;
                }
                if (!p.getSocketAddress().equals(server) || p.getLength() < 1)
                    continue;
                Msg msg = new Msg(buf[0] & 0xff, buf, 1, p.getLength() - 1);
                try {
                    packet(msg);
                } catch (RuntimeException e) {
                    /* a message this app doesn't understand: skip it rather than drop the session */
                    Client.trace("bad packet type " + msg.type, e);
                }
            }
        } catch (IOException e) {
            /* socket closed */
        } finally {
            synchronized (this) {
                if (!state.equals("fin"))
                    state = "dead";
                notifyAll();
            }
            Listener l = listener;
            if (l != null)
                l.closed(error);
            sk.close();
        }
    }

    private void packet(Msg msg) {
        if (msg.type == MSG_SESS) {
            synchronized (this) {
                if (state.equals("conn")) {
                    int err = msg.uint8();
                    if (err == 0) {
                        state = "";
                    } else {
                        error = err;
                        state = "dead";
                        writer.interrupt();
                    }
                    notifyAll();
                }
            }
            return;
        }
        if (state.equals("conn"))
            return;
        long now = System.currentTimeMillis();
        switch (msg.type) {
            case MSG_REL: {
                int seq = msg.uint16();
                while (!msg.eom()) {
                    int type = msg.uint8();
                    int len;
                    if ((type & 0x80) != 0) {
                        type &= 0x7f;
                        len = msg.uint16();
                    } else {
                        len = msg.blob.length - msg.off;
                    }
                    reliable(seq, new Msg(type, msg.blob, msg.off, len));
                    msg.off += len;
                    seq = (seq + 1) % 65536;
                }
                break;
            }
            case MSG_ACK:
                acked(msg.uint16());
                break;
            case MSG_MAPDATA:
                world.mapdata(msg, now);
                break;
            case MSG_OBJDATA:
                objdata(msg, now);
                break;
            case MSG_CLOSE:
                synchronized (this) {
                    state = "fin";
                    notifyAll();
                }
                writer.interrupt();
                break;
            default:
                break;
        }
    }

    private void acked(int seq) {
        synchronized (pending) {
            for (ListIterator<Msg> it = pending.listIterator(); it.hasNext();)
                if (seqLE(it.next().seq, seq))
                    it.remove();
        }
    }

    /** Sequence numbers wrap at 65536: a is at or before b. */
    static boolean seqLE(int a, int b) {
        return Math.floorMod(b - a, 65536) < 32768;
    }

    private void reliable(int seq, Msg m) {
        if (seq == rseq) {
            int last;
            safeHandle(m);
            while (true) {
                last = rseq;
                rseq = (rseq + 1) % 65536;
                Msg next = waiting.remove(rseq);
                if (next == null)
                    break;
                safeHandle(next);
            }
            synchronized (writer) {
                if (acktime < 0)
                    acktime = System.currentTimeMillis();
                ackseq = last;
                writer.notifyAll();
            }
        } else if (Math.floorMod(seq - rseq, 65536) < 32768) {
            waiting.put(seq, m);
        }
    }

    /**
     * Handles a reliable message; one this app can't read is logged and passed over. (Before, it stopped the queue:
     * the message was never acknowledged, so the server kept sending it and everything after it waited for ever.)
     */
    private void safeHandle(Msg m) {
        try {
            handle(m);
        } catch (RuntimeException e) {
            Client.trace("a message from the server (type " + m.type + ") couldn't be read; skipped", e);
        }
    }

    private void handle(Msg m) {
        switch (m.type) {
            case Msg.RMSG_NEWWDG: {
                int id = m.uint16();
                String type = m.string();
                int parent = m.uint16();
                Object[] pargs = m.list(), cargs = m.list();
                deliver(new Object[] {"new", id, type, parent, pargs, cargs});
                break;
            }
            case Msg.RMSG_WDGMSG: {
                int id = m.uint16();
                String name = m.string();
                deliver(new Object[] {"msg", id, name, m.list()});
                break;
            }
            case Msg.RMSG_DSTWDG:
                deliver(new Object[] {"dst", m.uint16()});
                break;
            case Msg.RMSG_MAPIV:
                world.invalidate(m);
                break;
            case Msg.RMSG_RESID: {
                int id = m.uint16();
                String name = m.string();
                world.resId(id, name, m.eom() ? -1 : m.uint16());
                break;
            }
            case Msg.RMSG_TILES:
                world.tilemap(m);
                break;
            case Msg.RMSG_PAGINAE:
                world.paginae(m);
                break;
            case Msg.RMSG_CATTR:
                world.cattr(m);
                break;
            case Msg.RMSG_SFX: {
                int resid = m.uint16();
                double vol = m.uint16() / 256.0, spd = m.uint16() / 256.0;
                deliver(new Object[] {"sfx", resid, vol, spd});
                break;
            }
            case Msg.RMSG_BUFF:
                world.buff(m);
                break;
            case Msg.RMSG_GLOBLOB:
                world.globlob(m);
                break;
            case Msg.RMSG_PARTY:
                world.party(m);
                break;
            case Msg.RMSG_MUSIC: {
                String name = m.string();
                int ver = m.eom() ? -1 : m.uint16();
                boolean loop = !m.eom() && m.uint8() != 0;
                deliver(new Object[] {"music", name, ver, loop});
                break;
            }
            default:
                /* time, buffs, sounds, music, party, character attributes, menus: not used here */
                break;
        }
    }

    private void deliver(Object[] e) {
        Listener l;
        synchronized (early) {
            l = listener;
            if (l == null) {
                early.add(e);
                return;
            }
        }
        dispatch(l, e);
    }

    private static void dispatch(Listener l, Object[] e) {
        switch ((String) e[0]) {
            case "new":
                l.newWidget((Integer) e[1], (String) e[2], (Integer) e[3], (Object[]) e[4], (Object[]) e[5]);
                break;
            case "msg":
                l.widgetMessage((Integer) e[1], (String) e[2], (Object[]) e[3]);
                break;
            case "sfx":
                l.sound((Integer) e[1], (Double) e[2], (Double) e[3]);
                break;
            case "music":
                l.music((String) e[1], (Integer) e[2], (Boolean) e[3]);
                break;
            default:
                l.destroyWidget((Integer) e[1]);
                break;
        }
    }

    /** Object data: for each object, a list of changes (moved, looks like, walking, said...). */
    private void objdata(Msg m, long now) {
        World w = world;
        synchronized (w) {
            while (m.off < m.blob.length) {
                int fl = m.uint8();
                long id = m.uint32();
                int frame = m.int32();
                if ((fl & 1) != 0)
                    w.remove(id, frame - 1);
                World.Gob g = w.gobFor(id, frame);
                if (g != null)
                    g.frame = frame;
                while (true) {
                    int t = m.uint8();
                    if (t == OD_END)
                        break;
                    switch (t) {
                        case OD_REM:
                            w.remove(id, frame);
                            break;
                        case OD_MOVE: {
                            Coord c = m.coord();
                            int ia = m.uint16();
                            if (g != null) {
                                g.rc = c;
                                g.angle = ia / 65536.0 * Math.PI * 2;
                            }
                            break;
                        }
                        case OD_RES: {
                            int resid = m.uint16();
                            byte[] sdt = null;
                            if ((resid & 0x8000) != 0) {
                                resid &= ~0x8000;
                                sdt = m.bytes(m.uint8());
                            }
                            if (g != null) {
                                g.resId = resid;
                                g.sdt = sdt;
                                g.composite = false;
                                g.looks++;
                            }
                            break;
                        }
                        case OD_LINBEG: {
                            Coord s = m.coord(), e = m.coord();
                            int c = m.int32();
                            if (g != null)
                                w.linbeg(g, s, e, c, now);
                            break;
                        }
                        case OD_LINSTEP: {
                            int l = m.int32();
                            if (g != null)
                                w.linstep(g, l, now);
                            break;
                        }
                        case OD_SPEECH: {
                            m.int16();
                            String text = m.string();
                            if (g != null)
                                g.speech = text.isEmpty() ? null : text;
                            break;
                        }
                        case OD_COMPOSE: {
                            int base = m.uint16();
                            if (g != null) {
                                if (!g.composite || g.resId != base) {
                                    g.mods = java.util.Collections.emptyList();
                                    g.equ = java.util.Collections.emptyList();
                                }
                                g.resId = base;
                                g.composite = true;
                                g.looks++;
                            }
                            break;
                        }
                        case OD_CMPPOSE: {
                            int pfl = m.uint8();
                            int seq = m.uint8();
                            List<int[]> poses = null, tposes = null;
                            float ttime = 0;
                            if ((pfl & 2) != 0)
                                poses = resList(m);
                            if ((pfl & 4) != 0) {
                                /* a one-off move (a cleave, a stab): played once, then back to the poses */
                                tposes = resList(m);
                                ttime = m.uint8() / 10f;
                            }
                            if (g != null && g.poseSeq != seq) {
                                g.poseSeq = seq;
                                if (poses != null)
                                    g.poses = poses;
                                if (tposes != null) {
                                    g.tposes = tposes;
                                    g.ttime = ttime;
                                    g.tposeCount++;
                                }
                                g.looks++;
                            }
                            break;
                        }
                        case OD_CMPMOD: {
                            List<World.Mod> mods = new ArrayList<World.Mod>();
                            while (true) {
                                int mod = m.uint16();
                                if (mod == 65535)
                                    break;
                                List<Integer> tex = new ArrayList<Integer>();
                                while (true) {
                                    int tr = m.uint16();
                                    if (tr == 65535)
                                        break;
                                    tex.add(tr);
                                }
                                int[] ta = new int[tex.size()];
                                for (int i = 0; i < ta.length; i++)
                                    ta[i] = tex.get(i);
                                mods.add(new World.Mod(mod, ta));
                            }
                            if (g != null) {
                                g.mods = mods;
                                g.looks++;
                            }
                            break;
                        }
                        case OD_CMPEQU: {
                            List<World.Equ> equ = new ArrayList<World.Equ>();
                            while (true) {
                                int h = m.uint8();
                                if (h == 255)
                                    break;
                                String at = m.string();
                                int resid = m.uint16();
                                float[] off = {0, 0, 0};
                                if ((h & 0x80) != 0) {
                                    off[0] = m.int16() / 1000f;
                                    off[1] = m.int16() / 1000f;
                                    off[2] = m.int16() / 1000f;
                                }
                                if (resid != 65535)
                                    equ.add(new World.Equ(h & 0x7f, at, resid, off));
                            }
                            if (g != null) {
                                g.equ = equ;
                                g.looks++;
                            }
                            break;
                        }
                        case OD_ZOFF: {
                            float z = m.int16() / 100f;
                            if (g != null)
                                g.zoff = z;
                            break;
                        }
                        case OD_LUMIN: {
                            Coord off = m.coord();
                            int sz = m.uint16(), str = m.uint8();
                            if (g != null) {
                                g.lumin = new int[] {off.x, off.y, sz, str};
                                g.looks++;
                            }
                            break;
                        }
                        case OD_AVATAR:
                            while (m.uint16() != 65535) {
                                /* layers */
                            }
                            break;
                        case OD_FOLLOW: {
                            long oid = m.uint32();
                            if (oid != 0xffffffffL) {
                                m.uint16();
                                m.string();
                            }
                            break;
                        }
                        case OD_HOMING: {
                            long oid = m.uint32();
                            if (oid != 0xffffffffL) {
                                m.coord();
                                m.uint16();
                            }
                            break;
                        }
                        case OD_OVERLAY: {
                            int olid = m.int32() >> 1;
                            int resid = m.uint16();
                            byte[] sdt = new byte[0];
                            if (resid != 65535 && (resid & 0x8000) != 0) {
                                resid &= ~0x8000;
                                sdt = m.bytes(m.uint8());
                            }
                            if (g != null) {
                                java.util.Map<Integer, Object[]> ol = new java.util.HashMap<Integer, Object[]>(g.overlays);
                                if (resid == 65535)
                                    ol.remove(olid);
                                else if (!ol.containsKey(olid) || (Integer) ol.get(olid)[0] != resid) {
                                    ol.put(olid, new Object[] {resid, sdt, now});
                                    /* a sound put on a thing (a swing's whoosh, a tool's knock): played as it comes */
                                    /* (any overlay: the app plays it if its resource has sounds) */
                                    deliver(new Object[] {"sfx", resid, -1.0, 1.0});
                                }
                                g.overlays = ol;
                                g.looks++;
                            }
                            break;
                        }
                        case OD_HEALTH: {
                            int hp = m.uint8();
                            if (g != null)
                                g.health = hp;
                            break;
                        }
                        case OD_BUDDY: {
                            String name = m.string();
                            if (!name.isEmpty()) {
                                m.uint8();
                                m.uint8();
                            }
                            if (g != null)
                                g.buddy = name.isEmpty() ? null : name;
                            break;
                        }
                        case OD_ICON: {
                            int resid = m.uint16();
                            if (resid != 65535)
                                m.uint8();
                            break;
                        }
                        default:
                            throw new IllegalStateException("unknown object change " + t);
                    }
                }
                synchronized (objacks) {
                    long[] a = objacks.get(id);
                    if (a == null)
                        objacks.put(id, new long[] {frame, now, 0});
                    else {
                        a[0] = frame;
                        a[1] = now;
                    }
                }
            }
            w.changed();
        }
        synchronized (writer) {
            writer.notifyAll();
        }
    }

    /** Skips n bytes (written so the length byte is read first: m.off += m.uint8() would lose it). */
    private static void skip(Msg m, int n) {
        m.off += n;
    }

    /** A list of resources, each with its sprite data: [resource id, data bytes...]. */
    private static List<int[]> resList(Msg m) {
        List<int[]> l = new ArrayList<int[]>();
        while (true) {
            int resid = m.uint16();
            if (resid == 65535)
                break;
            int[] e;
            if ((resid & 0x8000) != 0) {
                byte[] d = m.bytes(m.uint8());
                e = new int[1 + d.length];
                for (int i = 0; i < d.length; i++)
                    e[1 + i] = d[i] & 0xff;
            } else {
                e = new int[1];
            }
            e[0] = resid & ~0x8000;
            l.add(e);
        }
        return l;
    }

    private static void skipResList(Msg m) {
        while (true) {
            int resid = m.uint16();
            if (resid == 65535)
                break;
            if ((resid & 0x8000) != 0)
                skip(m, m.uint8());
        }
    }

    /* ---------------------------------------------------------------- the writer */

    private void writeLoop() {
        long last = 0, retries = 0;
        try {
            while (true) {
                long now = System.currentTimeMillis();
                if (state.equals("conn")) {
                    if (error != 0)
                        return;
                    if (now - last > 2000) {
                        if (++retries > 5) {
                            synchronized (this) {
                                error = 3;
                                state = "dead";
                                notifyAll();
                            }
                            return;
                        }
                        Msg m = new Msg(MSG_SESS);
                        m.adduint16(2);
                        m.addstring("Salem");
                        m.adduint16(PVER);
                        m.addstring(user);
                        m.adduint16(cookie.length);
                        m.addbytes(cookie);
                        m.addlist(args);
                        send(m);
                        last = now;
                    }
                    Thread.sleep(100);
                    continue;
                }
                if (state.equals("dead") || state.equals("fin"))
                    return;
                long to = 5000;
                synchronized (pending) {
                    if (!pending.isEmpty())
                        to = 60;
                }
                synchronized (objacks) {
                    if (!objacks.isEmpty() && to > 120)
                        to = 200;
                }
                synchronized (writer) {
                    if (acktime > 0)
                        to = acktime + 30 - now;
                    if (to > 0)
                        writer.wait(Math.min(to, 250));
                }
                now = System.currentTimeMillis();
                boolean beat = true;
                synchronized (pending) {
                    for (Msg m : pending) {
                        int tx = m.retx == 0 ? 0 : m.retx == 1 ? 80 : m.retx < 4 ? 200 : m.retx < 10 ? 620 : 2000;
                        if (now - m.last > tx) {
                            m.last = now;
                            m.retx++;
                            Msg r = new Msg(MSG_REL);
                            r.adduint16(m.seq);
                            r.adduint8(m.type);
                            r.addbytes(m.blob);
                            send(r);
                        }
                    }
                    if (!pending.isEmpty())
                        beat = false;
                }
                synchronized (objacks) {
                    Msg m = null;
                    for (Iterator<Map.Entry<Long, long[]>> it = objacks.entrySet().iterator(); it.hasNext();) {
                        Map.Entry<Long, long[]> e = it.next();
                        long[] a = e.getValue(); /* frame, when received, when last acknowledged */
                        boolean sendIt = now - a[2] > 200, del = now - a[1] > 120;
                        if (sendIt || del) {
                            if (m == null) {
                                m = new Msg(MSG_OBJACK);
                            } else if (m.blob.length > 1000 - 8) {
                                send(m);
                                m = new Msg(MSG_OBJACK);
                            }
                            m.adduint32(e.getKey());
                            m.addint32((int) a[0]);
                            a[2] = now;
                            beat = false;
                        }
                        if (del)
                            it.remove();
                    }
                    if (m != null)
                        send(m);
                }
                synchronized (writer) {
                    if (acktime > 0 && now - acktime >= 30) {
                        byte[] b = {MSG_ACK, (byte) ackseq, (byte) (ackseq >> 8)};
                        send(b);
                        acktime = -1;
                        beat = false;
                    }
                }
                for (Coord c : world.dueRequests(now)) {
                    Msg r = new Msg(MSG_MAPREQ);
                    r.addcoord(c);
                    send(r);
                }
                if (beat && now - last > 5000) {
                    send(new byte[] {MSG_BEAT});
                    last = now;
                }
            }
        } catch (InterruptedException e) {
            /* closing: tell the server, a few times */
            for (int i = 0; i < 5; i++) {
                send(new Msg(MSG_CLOSE));
                synchronized (this) {
                    if (state.equals("conn") || state.equals("fin") || state.equals("dead"))
                        break;
                    state = "close";
                    try {
                        wait(500);
                    } catch (InterruptedException e2) {
                        break;
                    }
                }
            }
        } finally {
            synchronized (this) {
                if (!state.equals("fin"))
                    state = "dead";
                notifyAll();
            }
            sk.close();
        }
    }
}
