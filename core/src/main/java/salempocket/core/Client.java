/*
 *  Salem Pocket core. Licensed under the GNU Lesser General Public License, version 3 (see LGPL-3 at the project root).
 */
package salempocket.core;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The game as this app sees it, on top of a {@link Session}: the server builds its interface out of widgets (a
 * character list, then the game screen with a map view in it); this keeps track of the few that matter here and
 * offers what the phone can do: pick a character, walk to a place, see what the game says.
 *
 * Every other widget is remembered only by id, type and parent, so messages for it are understood and ignored.
 */
public final class Client implements Session.Listener {
    public static final String DEFAULT_HOST = "game.salemthegame.com";
    public static final int AUTH_PORT = 1871, GAME_PORT = 1870;

    /** What the app is told; called on the session's thread (the app moves it to its own). */
    public interface Events {
        void characters(List<String> names);

        void inGame();

        void message(String text);

        void ended(String why);

        /** Your inventory, open containers, equipment or held item changed: read {@link Client#panels()} again. */
        void panels();

        /** The right-click menu opened (its options), or closed (null). */
        void menu(Panels.Menu menu);

        /** Speed, humours, crafting window or progress changed: read them again. */
        void status();

        /** An item's own menu options, asked for with {@link Client#peekMenu}. */
        void itemOptions(int item, List<String> options);

        /** A sound to play: its resource's name, volume and speed. */
        default void sound(String res, double vol, double speed) {
        }

        /** Music to play ("" to stop), and whether it loops. */
        default void music(String res, boolean loop) {
        }

        /** A chat line came (from, text; `notice` if it should be pointed out), or a channel opened or closed (nulls). */
        default void chat(int channel, String from, String text, boolean notice) {
        }
    }

    /** What a login gives: the account, the cookie for the game server and, if asked for, a token for next time. */
    public static final class Login {
        public final String account;
        public final byte[] cookie, token;

        Login(String account, byte[] cookie, byte[] token) {
            this.account = account;
            this.cookie = cookie;
            this.token = token;
        }
    }

    /** Logs in with a password; asks for a token too if `keep` (so the password needn't be kept). */
    public static Login loginPassword(String host, String user, String password, boolean keep) throws IOException {
        trace("login: connecting to " + host + ":" + AUTH_PORT);
        try (Auth a = new Auth(host, AUTH_PORT)) {
            trace("login: TLS ok, sending the password");
            String acct = a.password(user, password);
            trace("login: ok, account " + acct);
            byte[] cookie = a.cookie();
            byte[] token = keep ? a.newToken() : null;
            return new Login(acct, cookie, token);
        }
    }

    /** Logs in with a token from an earlier login. */
    public static Login loginToken(String host, String account, byte[] token) throws IOException {
        trace("login: connecting to " + host + ":" + AUTH_PORT + " with a saved token");
        try (Auth a = new Auth(host, AUTH_PORT)) {
            String acct = a.token(account, token);
            trace("login: token ok, account " + acct);
            return new Login(acct, a.cookie(), token);
        }
    }

    /** Connects to the game server with a login; waits until the server has let it in. */
    public static Client connect(String host, Login login, Events events) throws IOException, InterruptedException {
        trace("game: connecting to " + host + ":" + GAME_PORT);
        Session s = new Session(new InetSocketAddress(InetAddress.getByName(host), GAME_PORT), login.account, login.cookie);
        return start(s, events);
    }

    /** Starts on a session (tests make their own). */
    public static Client start(Session s, Events events) throws IOException, InterruptedException {
        Client c = new Client(s, events);
        s.setListener(c);
        boolean ok = s.awaitConnected(15000);
        trace("game: " + (ok ? "connected" : "not connected, error " + s.error()));
        if (!ok) {
            int e = s.error();
            s.close();
            throw new IOException(e > 0 && e < Session.ERRORS.length ? Session.ERRORS[e] : "the game server didn't answer");
        }
        return c;
    }

    public final Session session;
    public final World world;
    private final Events events;
    private final Map<Integer, Object[]> widgets = new HashMap<Integer, Object[]>();
    private int charlist = -1, gameui = -1, mapview = -1;
    private final List<String> chars = new ArrayList<String>();
    private volatile long player = -1;
    private volatile Coord mapCentre;
    private final ArrayDeque<String> log = new ArrayDeque<String>();
    private final Panels panels = new Panels();

    private static final ArrayDeque<String> TRACE = new ArrayDeque<String>();

    /**
     * A line in the phone's log (Android Studio's Logcat, filter "salempocket"): how far a session got. The last few
     * hundred lines are also kept here, so the app can show them and you can copy them without a computer.
     */
    public static void trace(String s) {
        System.out.println("salempocket: " + s);
        String line = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(new java.util.Date()) + " " + s;
        synchronized (TRACE) {
            TRACE.addLast(line);
            while (TRACE.size() > 400)
                TRACE.removeFirst();
        }
    }

    /** A problem, with where in the code it happened (the first few lines of its stack). */
    public static void trace(String s, Throwable t) {
        StringBuilder b = new StringBuilder(s).append(": ").append(t);
        StackTraceElement[] st = t.getStackTrace();
        for (int i = 0; i < st.length && i < 8; i++)
            b.append("\n    at ").append(st[i]);
        trace(b.toString());
    }

    /** The kept log lines, oldest first. */
    public static List<String> traceLog() {
        synchronized (TRACE) {
            return new ArrayList<String>(TRACE);
        }
    }

    private Client(Session s, Events events) {
        this.session = s;
        this.world = s.world;
        this.events = events;
        widgets.put(0, new Object[] {"root", -1});
        panels.names = world::resName;
        panels.kinName = id -> buddyNames.get(id);
    }

    /* ---------------------------------------------------------------- what the app can do */

    public synchronized List<String> characters() {
        return new ArrayList<String>(chars);
    }

    /** Plays a character from the list. */
    /* ---------------------------------------------------------------- making a new character */

    /** A thing on the character screen the server put there: a button, a text box, a label, a tick box. */
    public static final class FormPart {
        public final int id;
        public final String type;
        public String text;

        FormPart(int id, String type, String text) {
            this.id = id;
            this.type = type;
            this.text = text;
        }
    }

    /** The character screen's "new character" button (an image button), or -1. */
    private int newCharButton = -1;
    private final java.util.LinkedHashMap<Integer, FormPart> form = new java.util.LinkedHashMap<Integer, FormPart>();

    public boolean canMakeCharacter() {
        return newCharButton >= 0;
    }

    /** Presses the character screen's button for a new character. */
    public synchronized void newCharacter() {
        if (newCharButton < 0)
            return;
        trace("new character");
        watchUntil = System.currentTimeMillis() + 60000;
        session.wdgmsg(newCharButton, "activate");
    }

    /** What the server has put on the character screen to fill in (when making a character). */
    public synchronized List<FormPart> form() {
        List<FormPart> l = new ArrayList<FormPart>();
        for (FormPart f : form.values())
            l.add(new FormPart(f.id, f.type, f.text));
        return l;
    }

    /** Presses a button, or sends a text box's text, or ticks a box, on the character screen. */
    public synchronized void formAct(FormPart f, String text, boolean tick) {
        trace("form " + f.type + " " + f.id);
        if (f.type.equals("text"))
            session.wdgmsg(f.id, "activate", text == null ? "" : text);
        else if (f.type.equals("chk"))
            session.wdgmsg(f.id, "ch", tick ? 1 : 0);
        else
            session.wdgmsg(f.id, "activate");
    }

    /** A widget before the game screen (the character screen's); true if it's kept for the form. */
    private boolean formWidget(int id, String t, Object[] cargs) {
        if (gameui >= 0)
            return false;
        switch (t) {
            case "ibtn":
                if (newCharButton < 0 && charlist >= 0) {
                    newCharButton = id;
                } else {
                    form.put(id, new FormPart(id, "btn", "Next"));
                }
                break;
            case "btn":
                form.put(id, new FormPart(id, "btn", cargs.length > 1 ? String.valueOf(cargs[1]) : "OK"));
                break;
            case "text":
                form.put(id, new FormPart(id, "text", cargs.length > 1 && cargs[1] instanceof String ? (String) cargs[1] : ""));
                break;
            case "lbl":
                form.put(id, new FormPart(id, "lbl", cargs.length > 0 ? String.valueOf(cargs[0]) : ""));
                break;
            case "chk":
                form.put(id, new FormPart(id, "chk", cargs.length > 0 ? String.valueOf(cargs[0]) : ""));
                break;
            default:
                return false;
        }
        events.characters(new ArrayList<String>(chars));
        return true;
    }

    public synchronized void play(String name) {
        if (charlist < 0)
            throw new IllegalStateException("no character list");
        trace("play " + name);
        session.wdgmsg(charlist, "play", name);
    }

    /** Your character's object id, or -1 before the game screen is up. */
    public long player() {
        return player;
    }

    public boolean inGame() {
        return mapview >= 0;
    }

    /** Where you are (game units), or the map view's centre if your object isn't known yet; null before the game. */
    public Coord where() {
        World.Gob g = world.gob(player);
        if (g != null) {
            double[] p = g.pos(System.currentTimeMillis());
            return new Coord((int) p[0], (int) p[1]);
        }
        return mapCentre;
    }

    /** Walks to a place (game units), as a left click on the ground does. */
    public synchronized void walk(Coord to) {
        if (mapview < 0)
            return;
        session.wdgmsg(mapview, "click", new Coord(0, 0), to, 1, 0);
    }

    /** Walks a distance in a direction (game units; the direction need not be of length one), as a joystick does. */
    public synchronized void walkToward(double dx, double dy, double dist) {
        Coord at = where();
        double l = Math.hypot(dx, dy);
        if (at == null || l < 1e-6)
            return;
        lastDx = dx / l;
        lastDy = dy / l;
        walk(new Coord((int) Math.round(at.x + dx / l * dist), (int) Math.round(at.y + dy / l * dist)));
    }

    /** The last direct walk sent (thousandths of a turn), or -1 if none. */
    private int dwalkAt = -1;

    /**
     * Walks straight on the way the stick points, as the desktop's W A S D keys do ("dwalk" to the game screen): no
     * target to click, so you can walk while an attack is aimed, and letting go just stops you, facing the way you went.
     * `dx`, `dy`: a direction in game units (y is south).
     */
    public synchronized void dwalk(double dx, double dy) {
        if (gameui < 0 || (dx == 0 && dy == 0))
            return;
        double a = Math.atan2(dy, dx) / (Math.PI * 2);
        int t = (int) Math.round((a - Math.floor(a)) * 1000) % 1000;
        if (dwalkAt >= 0) {
            int d = Math.abs(t - dwalkAt);
            if (Math.min(d, 1000 - d) < 6)
                return; /* about the same way: no need to say it again */
        }
        dwalkAt = t;
        lastDx = dx / Math.hypot(dx, dy);
        lastDy = dy / Math.hypot(dx, dy);
        session.wdgmsg(gameui, "dwalk", t);
    }

    /** Stops a direct walk. */
    public synchronized void dwalkStop() {
        if (gameui < 0 || dwalkAt < 0)
            return;
        dwalkAt = -1;
        session.wdgmsg(gameui, "dwalk");
    }

    /** The way the stick last pointed (a unit vector), or 0, 0. */
    private double lastDx, lastDy;

    /**
     * Stops walking: a click just ahead of you, the way you were going. (A click where you stand, rounded, could be a
     * step behind you or to the side, and the server turned you to face it: you snapped round when you let go.)
     */
    public synchronized void stop() {
        Coord at = where();
        if (at == null)
            return;
        double dx = lastDx, dy = lastDy;
        World.Gob me = world.gob(player);
        if (me != null && me.moving()) {
            /* the way it is actually going, if the server says */
            double[] v = me.heading();
            if (v != null) {
                dx = v[0];
                dy = v[1];
            }
        }
        if (dx == 0 && dy == 0 && me != null) {
            dx = Math.cos(me.angle);
            dy = Math.sin(me.angle);
        }
        walk(new Coord((int) Math.round(at.x + dx * 4), (int) Math.round(at.y + dy * 4)));
    }

    /** Resource names of things that aren't for using (effects, footprints...). */
    static boolean usable(String res) {
        if (res == null)
            return false;
        return !res.startsWith("gfx/fx/") && !res.contains("/fx/") && !res.startsWith("gfx/tiles/") && !res.contains("footprint")
               && !res.contains("/trail") && !res.endsWith("/sparkle");
    }

    /**
     * The things near you you could use, nearest first: within `radius` game units, not you, with a look the game
     * has told us. For the one-tap "use the nearest thing" button.
     */
    public List<World.Gob> nearby(double radius) {
        Coord me = where();
        List<World.Gob> l = new ArrayList<World.Gob>();
        if (me == null)
            return l;
        final long now = System.currentTimeMillis();
        final double mx = me.x, my = me.y;
        for (World.Gob g : world.gobs()) {
            if (g.id == player || !usable(world.resName(g.resId)))
                continue;
            double[] p = g.pos(now);
            if (Math.hypot(p[0] - mx, p[1] - my) <= radius)
                l.add(g);
        }
        java.util.Collections.sort(l, (a, b) -> {
            double[] pa = a.pos(now), pb = b.pos(now);
            return Double.compare(Math.hypot(pa[0] - mx, pa[1] - my), Math.hypot(pb[0] - mx, pb[1] - my));
        });
        return l;
    }

    /** Right-clicks an object (interact: open, pick, talk...), as the desktop client does. */
    public synchronized void interact(World.Gob g) {
        interact(g, -1, g.rc);
    }

    /**
     * Right-clicks a part of an object (`part`: the mesh id that was clicked, as the desktop sends it; a house's door,
     * a mine's entrance) at a place: some things only answer when the right part is clicked.
     */
    public synchronized void interact(World.Gob g, int part, Coord at) {
        watchUntil = System.currentTimeMillis() + 15000; /* what the game answers (a window) goes in the log */
        if (mapview < 0)
            return;
        trace("use " + g.id + " " + world.resName(g.resId) + " part " + part);
        session.wdgmsg(mapview, "click", new Coord(0, 0), at, 3, 0, 0, (int) g.id, g.rc, 0, part);
    }

    /* ---------------------------------------------------------------- your things */

    /** Your inventory, open containers, equipment and held item, as they are now. */
    public synchronized Panels.View panels() {
        return panels.view();
    }

    /** The right-click menu that's open, or null. */
    public synchronized Panels.Menu menu() {
        return panels.menu;
    }

    /** Chooses an option of the right-click menu (its number in the list). */
    public synchronized void choose(Panels.Menu m, int option) {
        if (panels.menu != m)
            return;
        session.wdgmsg(m.id, "cl", option, 0);
        panels.menu = null;
    }

    /** Closes the right-click menu without choosing. */
    public synchronized void cancelMenu(Panels.Menu m) {
        if (panels.menu != m)
            return;
        session.wdgmsg(m.id, "cl", -1);
        panels.menu = null;
    }

    /* ---------------------------------------------------------------- menus answered for you */

    private String[] autoWords;
    private long autoUntil;

    /**
     * The next right-click menu that opens within a few seconds is answered for you with the first option that
     * contains one of these words (case ignored): for one-tap buttons like "Open backpack". If none matches, the menu
     * is shown as usual.
     */
    public synchronized void answerNextMenu(String... words) {
        autoWords = words;
        autoUntil = System.currentTimeMillis() + 4000;
    }

    private boolean autoChoose(Panels.Menu m) {
        String[] w = autoWords;
        if (w == null || m == null || System.currentTimeMillis() > autoUntil)
            return false;
        autoWords = null;
        for (String word : w)
            for (int i = 0; i < m.options.size(); i++)
                if (m.options.get(i).toLowerCase(java.util.Locale.ROOT).contains(word.toLowerCase(java.util.Locale.ROOT))) {
                    trace("menu answered: " + m.options.get(i));
                    session.wdgmsg(m.id, "cl", i, 0);
                    panels.menu = null;
                    return true;
                }
        return false;
    }

    /** Opens something with its menu's "Open" (a backpack you wear, a stack of things, a basket). */
    public synchronized void open(Panels.Item it) {
        if (panels.item(it.id) == null)
            return;
        answerNextMenu("open", "look");
        session.wdgmsg(it.id, "iact", new Coord(0, 0));
    }

    /** Moves every item like this one (same kind) from its inventory to the other place, as ctrl-shift-click does. */
    public synchronized int transferAllLike(Panels.Item it) {
        return each(it, "transfer");
    }

    /** Drops every item like this one on the ground. */
    public synchronized int dropAllLike(Panels.Item it) {
        return each(it, "drop");
    }

    /** Moves everything in an inventory to the other place (out of a container into yours, or the other way). */
    public synchronized int transferAll(int inv) {
        Panels.Inv v = panels.inv(inv);
        if (v == null)
            return 0;
        for (Panels.Item i : v.items)
            session.wdgmsg(i.id, "transfer", new Coord(0, 0));
        return v.items.size();
    }

    /** Drops an item on the ground (from an inventory). */
    public synchronized void drop(Panels.Item it) {
        if (panels.item(it.id) != null)
            session.wdgmsg(it.id, "drop", new Coord(0, 0));
    }

    private int each(Panels.Item it, String what) {
        int inv = panels.invOf(it.id);
        Panels.Inv v = panels.inv(inv);
        Panels.Item me = panels.item(it.id);
        if (v == null || me == null)
            return 0;
        int n = 0;
        for (Panels.Item i : v.items)
            if (i.resId == me.resId && (me.name == null || i.name == null || me.name.equals(i.name))) {
                session.wdgmsg(i.id, what, new Coord(0, 0));
                n++;
            }
        return n;
    }

    /** Picks an item up onto your cursor (as a left click on it does); with something held, they swap or stack. */
    public synchronized void take(Panels.Item it) {
        if (panels.item(it.id) == null)
            return;
        if (cursor != null)
            trace("item " + it.id + " " + world.resName(it.resId) + " tapped with " + cursor);
        session.wdgmsg(it.id, "take", new Coord(0, 0));
    }

    /** Moves an item to the other place it can go: between your inventory and an open container (shift-click). */
    public synchronized void transfer(Panels.Item it) {
        if (panels.item(it.id) != null)
            session.wdgmsg(it.id, "transfer", new Coord(0, 0));
    }

    /** Opens an item's own right-click menu (eat, drink, open, split...). */
    public synchronized void itemMenu(Panels.Item it) {
        if (panels.item(it.id) != null)
            session.wdgmsg(it.id, "iact", new Coord(0, 0));
    }

    /** Uses the held item on an item (as a right click on it while holding something does). */
    public synchronized void useHeldOn(Panels.Item it) {
        if (panels.item(it.id) != null)
            session.wdgmsg(it.id, "itemact", 0);
    }

    /** Puts the held item into an inventory at a square (into the first empty one if `sq` is null). */
    public synchronized boolean place(int inv, Coord sq) {
        Panels.Inv v = panels.inv(inv);
        if (v == null)
            return false;
        if (sq == null)
            sq = v.free();
        if (sq == null)
            return false;
        session.wdgmsg(inv, "drop", sq);
        return true;
    }

    /** Puts the held item into your inventory's first empty square. */
    public synchronized boolean putAway() {
        return panels.mainInv >= 0 && place(panels.mainInv, null);
    }

    /** Equips the held item: in a slot, or wherever it goes (slot -1). */
    public synchronized void equip(int slot) {
        if (panels.equipory >= 0)
            session.wdgmsg(panels.equipory, "drop", slot);
    }

    /** Drops the held item on the ground where you stand. */
    public synchronized void dropHeld() {
        Coord at = where();
        if (mapview >= 0 && at != null)
            session.wdgmsg(mapview, "drop", new Coord(0, 0), at, 0);
    }

    /** Uses the held item on something in the world (as a right click on it while holding something does). */
    public synchronized void useHeldOn(World.Gob g) {
        if (mapview >= 0)
            session.wdgmsg(mapview, "itemact", new Coord(0, 0), g.rc, 0, (int) g.id, g.rc, -1);
    }

    /** Closes a container's window. */
    /** Presses a button in a window (answers a question such as whether to travel). */
    public synchronized void press(Panels.Button b) {
        if (b.local != null) {
            claimAction(b.id, b.local);
            return;
        }
        trace("press " + b.id + " \"" + b.text + "\" " + b.msg + " " + java.util.Arrays.toString(b.args));
        session.wdgmsg(b.id, b.msg, b.args);
    }

    /* ---------------------------------------------------------------- claims and rights */

    /** A claim window's buttons: make the land being staked out bigger, start again, or buy it. */
    private void claimAction(int id, String what) {
        Panels.Land l = panels.lands.get(id);
        if (l == null)
            return;
        switch (what) {
            case "n":
                l.cc1 = new Coord(l.cc1.x, l.cc1.y - 1);
                break;
            case "e":
                l.cc2 = new Coord(l.cc2.x + 1, l.cc2.y);
                break;
            case "s":
                l.cc2 = new Coord(l.cc2.x, l.cc2.y + 1);
                break;
            case "w":
                l.cc1 = new Coord(l.cc1.x - 1, l.cc1.y);
                break;
            case "reset":
                l.cc1 = l.c1;
                l.cc2 = l.c2;
                break;
            case "buy":
                trace("claim " + id + " take " + l.cc1 + " " + l.cc2);
                session.wdgmsg(id, "take", l.cc1, l.cc2);
                return;
            default:
                return;
        }
        panels.landWin(l);
        events.panels();
    }

    /** The land a claim window is staking out (tiles x1, y1, x2, y2), to show on the ground; null if none is open. */
    public synchronized int[] claimProposal() {
        for (Panels.Land l : panels.lands.values())
            return new int[] {l.cc1.x, l.cc1.y, l.cc2.x, l.cc2.y};
        return null;
    }

    /** Ticks or unticks a right: a village member's, a claim's for the chosen kin group, or making a claim your home. */
    public synchronized void toggle(Panels.Check c) {
        if (!c.enabled)
            return;
        switch (c.kind) {
            case "perm": {
                Panels.Member m = panels.members.get(c.id);
                if (m == null)
                    return;
                m.perms = c.on ? m.perms & ~c.bit : m.perms | c.bit;
                trace("rights " + c.id + " perm " + m.perms);
                session.wdgmsg(c.id, "perm", m.perms);
                Integer p = panels.parentOf(c.id);
                if (p != null && panels.isWindow(p))
                    panels.memberWin(panels.window(p), m);
                break;
            }
            case "land": {
                Panels.Land l = panels.lands.get(c.id);
                if (l == null)
                    return;
                l.flags[l.group] = c.on ? l.flags[l.group] & ~c.bit : l.flags[l.group] | c.bit;
                trace("claim " + c.id + " shared " + l.group + " " + l.flags[l.group]);
                session.wdgmsg(c.id, "shared", l.group, l.flags[l.group]);
                panels.landWin(l);
                break;
            }
            case "home": {
                Panels.Land l = panels.lands.get(c.id);
                if (l == null || l.home)
                    return;
                trace("claim " + c.id + " mkhome");
                session.wdgmsg(c.id, "mkhome");
                l.home = true;
                panels.landWin(l);
                break;
            }
            default:
                return;
        }
        events.panels();
    }

    /** Chooses one of a picker's options (a claim's kin group, whose rights are then shown). */
    public synchronized void pick(Panels.Picker p, int i) {
        Panels.Land l = panels.lands.get(p.id);
        if (l != null && i >= 0 && i < 8) {
            l.group = i;
            panels.landWin(l);
            events.panels();
        }
    }

    /** Answers an NPC: the choice's number. */
    public synchronized void answer(Panels.Win w, int choice) {
        trace("answer " + w.id + " " + choice);
        session.wdgmsg(w.id, "btn", choice);
    }

    public synchronized void close(Panels.Win w) {
        if (panels.isVillage(w.id)) {
            /* the village window stays, put away (as the desktop's Town button does) */
            panels.shut(w.id, true);
            events.panels();
        } else if (panels.isWindow(w.id) && w.id >= 0) {
            session.wdgmsg(w.id, "close");
        } else if (w.holder >= 0 && w.holder != gameui && widgets.containsKey(w.holder)) {
            /* a stack's or bag's things shown in a window of the app's: the widget holding them is asked to close */
            trace("close " + w.holder + " (holding " + w.id + ")");
            session.wdgmsg(w.holder, "close");
        }
    }

    /** Stockpile: takes one onto your cursor. */
    public synchronized void binTake(Panels.Bin b) {
        if (panels.bin(b.id) != null)
            session.wdgmsg(b.id, "click");
    }

    /** Stockpile: puts the held item in. */
    public synchronized void binPut(Panels.Bin b) {
        if (panels.bin(b.id) != null)
            session.wdgmsg(b.id, "drop");
    }

    /** Stockpile: moves `n` between it and your inventory: in (dir 1) or out (dir -1). */
    public synchronized void binMove(Panels.Bin b, int dir, int n) {
        if (panels.bin(b.id) == null)
            return;
        for (int i = 0; i < n; i++)
            session.wdgmsg(b.id, "xfer2", dir, 1);
    }

    /** Keeps the map around you coming: asks for the grids near you. Call every second or so. */
    public void keepMap() {
        Coord c = where();
        if (c != null)
            world.want(c, 1);
    }

    public synchronized List<String> recentMessages() {
        return new ArrayList<String>(log);
    }

    public void logout() {
        session.close();
    }

    private synchronized void say(String s) {
        log.addLast(s);
        while (log.size() > 50)
            log.removeFirst();
        events.message(s);
    }

    /* ---------------------------------------------------------------- the server's widgets */

    private static String clip(String s) {
        return s.length() > 200 ? s.substring(0, 200) + "\u2026" : s;
    }

    private static String base(String type) {
        int i = type.indexOf(':');
        return i < 0 ? type : type.substring(0, i);
    }

    @Override
    public synchronized void newWidget(int id, String type, int parent, Object[] pargs, Object[] cargs) {
        String t = base(type);
        widgets.put(id, new Object[] {t, parent});
        /* every widget but the many items and menus: what the game puts up (an NPC's window) shows in the log */
        if (!t.equals("item") && !t.equals("sm"))
            trace("widget " + id + " " + type + " (in " + parent + ")" + (t.equals("mapview") || t.equals("gameui") || t.equals("wnd") || t.equals("btn") || t.equals("lbl") || t.equals("inv")
                    || t.equals("npc") || t.contains("/") || !Panels.KNOWN.contains(t)
                    ? " " + clip(java.util.Arrays.deepToString(pargs) + " " + java.util.Arrays.deepToString(cargs)) : ""));
        Object[] pw = widgets.get(parent);
        try {
            if (panels.created(id, t, parent, pw == null ? null : (String) pw[0], parent == gameui && gameui >= 0, pargs, cargs)) {
                if (t.equals("sm")) {
                    if (!autoChoose(panels.menu) && !peekCatch(panels.menu))
                        events.menu(panels.menu);
                }
                else
                    events.panels();
                return;
            }
        } catch (RuntimeException e) {
            trace("widget " + id + " " + type + " " + java.util.Arrays.deepToString(pargs) + " " + java.util.Arrays.deepToString(cargs)
                  + " couldn't be read", e);
        }
        if (chatWidget(id, t, cargs))
            return;
        if (formWidget(id, t, cargs))
            return;
        if (t.equals("ui/gamehint")) {
            hints.put(id, cargs.length > 0 ? String.valueOf(cargs[0]) : "");
            events.status();
            return;
        }
        if (t.equals("buddy")) {
            /* a new kin list (after changing character): the old one's people go */
            buddyWidget = id;
            kin.clear();
            kinVersion++;
        }
        if (t.equals("pv")) {
            partyWidget = id;
            return;
        }
        if (t.equals("ui/hrtptr")) {
            pointers.put(id, NOWHERE);
            return;
        }
        switch (t) {
            case "charlist":
                charlist = id;
                chars.clear();
                break;
            case "gameui":
                gameui = id;
                if (cargs.length > 1 && cargs[1] instanceof Integer)
                    player = ((Integer) cargs[1]) & 0xffffffffL;
                break;
            case "mapview":
                mapview = id;
                if (cargs.length > 1 && cargs[1] instanceof Coord)
                    mapCentre = (Coord) cargs[1];
                if (cargs.length > 2 && cargs[2] instanceof Integer && (Integer) cargs[2] != -1)
                    player = ((Integer) cargs[2]) & 0xffffffffL;
                if (mapCentre != null)
                    world.want(mapCentre, 1);
                events.inGame();
                break;
            case "scm":
                menugrid = id;
                break;
            case "chr":
                charWidget = id;
                break;
            case "frv":
                fightview = id;
                foes.clear();
                foe = -1;
                events.status();
                break;
            case "speedget":
                speedget = id;
                speed = cargs.length > 0 ? Panels.num(cargs[0]) : 0;
                speedMax = cargs.length > 1 ? Panels.num(cargs[1]) : 3;
                events.status();
                break;
            case "make": {
                Make mk = new Make(id, cargs.length > 0 ? String.valueOf(cargs[0]) : "Crafting");
                make = mk;
                events.status();
                break;
            }
            default:
                break;
        }
    }

    /* ---------------------------------------------------------------- actions, speed, humours, crafting */

    private int menugrid = -1, speedget = -1, fightview = -1;
    /** The cursor an action put on (a resource name like "gfx/hud/curs/dig"), or null: then taps on the world are aimed. */
    private volatile String cursor;
    /** Whom you're fighting, and the one you're facing. */
    private final java.util.Set<Long> foes = java.util.Collections.synchronizedSet(new java.util.LinkedHashSet<Long>());
    private volatile long foe = -1;

    public String cursor() {
        return cursor;
    }

    /** The ones you're fighting (object ids); empty when not fighting. */
    public List<Long> foes() {
        synchronized (foes) {
            return new ArrayList<Long>(foes);
        }
    }

    public long foe() {
        return foe;
    }
    private volatile int speed = -1, speedMax = 3;
    /** Humours: hard and soft values (thousandths), madness; and crafting progress (percent, -1 for none). */
    private final int[] hardT = new int[4], softT = new int[4];
    private volatile int insanity, progress = -1, weight = -1;
    private volatile boolean tempers;

    /** A recipe window: what goes in and what comes out (resource ids and counts). */
    public static final class Make {
        public final int id;
        public final String name;
        public List<int[]> inputs = new ArrayList<int[]>(), outputs = new ArrayList<int[]>();

        Make(int id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    private volatile Make make;

    /** The recipe window that's open, or null. */
    public Make make() {
        return make;
    }

    /** Crafts once (or as many as you can). */
    public synchronized void craft(boolean all) {
        Make m = make;
        if (m != null)
            session.wdgmsg(m.id, "make", all ? 1 : 0);
    }

    public synchronized void closeMake() {
        Make m = make;
        if (m != null)
            session.wdgmsg(m.id, "close");
    }

    /** Your speed setting (0 crawl, 1 walk, 2 run, 3 sprint), the highest you may use now; -1 before the game says. */
    public int speed() {
        return speed;
    }

    public int speedMax() {
        return speedMax;
    }

    public synchronized void setSpeed(int s) {
        if (speedget >= 0)
            session.wdgmsg(speedget, "set", s);
    }

    /** The four humours (blood, phlegm, yellow bile, black bile): hard, soft and most, as numbers (not thousandths); null before the game says. */
    public float[][] humours() {
        if (!tempers)
            return null;
        String[] an = {"blood", "phlegm", "ybile", "bbile"};
        float[][] r = new float[4][3];
        for (int i = 0; i < 4; i++) {
            int[] a = world.attr(an[i]);
            r[i][0] = hardT[i] / 1000f;
            r[i][1] = softT[i] / 1000f;
            r[i][2] = a == null ? 0 : a[1] / 1000f;
        }
        return r;
    }

    public int insanity() {
        return insanity;
    }

    /** Progress of what you're doing (percent), or -1. */
    public int progress() {
        return progress;
    }

    /** How much you carry (the game's number), or -1. */
    public int weight() {
        return weight;
    }

    /** Uses an action from the game's action menu (what its button sends). */
    /* ---------------------------------------------------------------- feasting (gluttony) */

    /** The feast: whether the fork is offered, what you crave, whether you're feasting, and the feast's numbers. */
    public static final class Feast {
        /** The fork: you can start feasting (it sends "gobble"). */
        public boolean available;
        /** What you crave (a resource id), or -1. */
        public int craving = -1;
        /** Feasting now. */
        public boolean feasting;
        /** Gluttony levels per humour (thousandths: blood, phlegm, yellow bile, black bile), or null. */
        public int[] levels;
        /** Gobble points, or -1. */
        public int points = -1;
        /** Food type modifiers: resource id and factor. */
        public List<int[]> typeIds = new ArrayList<int[]>();
        public List<Double> typeMods = new ArrayList<Double>();
        /** Which humour last went up a level (0-3), and when; -1 if none. */
        public int levelUp = -1;
        public long levelUpAt;
    }

    private final Feast feast = new Feast();

    public synchronized Feast feast() {
        Feast f = new Feast();
        f.available = feast.available;
        f.craving = feast.craving;
        f.feasting = feast.feasting;
        f.levels = feast.levels == null ? null : feast.levels.clone();
        f.points = feast.points;
        f.typeIds = new ArrayList<int[]>(feast.typeIds);
        f.typeMods = new ArrayList<Double>(feast.typeMods);
        f.levelUp = feast.levelUp;
        f.levelUpAt = feast.levelUpAt;
        return f;
    }

    /** Takes the fork: starts feasting. */
    public synchronized void gobble() {
        act("gobble");
    }

    private boolean feastMessage(String name, Object[] args) {
        switch (name) {
            case "gavail":
                feast.available = args.length > 0 && Panels.num(args[0]) != 0;
                return true;
            case "cravail":
                feast.craving = args.length > 0 && args[0] instanceof Number ? Panels.num(args[0]) : -1;
                return true;
            case "gobble":
                feast.feasting = args.length > 0 && Panels.num(args[0]) != 0;
                if (!feast.feasting) {
                    feast.levels = null;
                    feast.points = -1;
                    feast.typeIds.clear();
                    feast.typeMods.clear();
                }
                return true;
            case "gtm": {
                int[] n = new int[4];
                for (int i = 0; i < 4 && i < args.length; i++)
                    n[i] = Panels.num(args[i]);
                feast.levels = n;
                return true;
            }
            case "glvlup":
                feast.levelUp = args.length > 0 ? Panels.num(args[0]) : -1;
                feast.levelUpAt = System.currentTimeMillis();
                return true;
            case "glvls":
                feast.points = args.length > 0 ? Panels.num(args[0]) : -1;
                return true;
            case "gtypemod": {
                if (args.length < 2)
                    return true;
                int r = Panels.num(args[0]);
                double a = Panels.num(args[1]) / 100.0;
                for (int i = 0; i < feast.typeIds.size(); i++)
                    if (feast.typeIds.get(i)[0] == r) {
                        feast.typeMods.set(i, a);
                        return true;
                    }
                feast.typeIds.add(new int[] {r});
                feast.typeMods.add(a);
                return true;
            }
            default:
                return false;
        }
    }

    /* ---------------------------------------------------------------- chat */

    /** A chat channel: area chat, the village's, party, a private talk with someone, or a log. */
    public static final class Chat {
        public final int id;
        /** "area" (and other named channels), "party", "private", "log". */
        public final String kind;
        public String name;
        /** Whether the game wants new lines here to be noticed (mention it), and whether you can write here. */
        public boolean notify, canSend;
        public final List<String[]> lines = new ArrayList<String[]>();
        /** Lines that came since you last looked. */
        public int unread;

        Chat(int id, String kind, String name) {
            this.id = id;
            this.kind = kind;
            this.name = name;
        }

        Chat copy() {
            Chat c = new Chat(id, kind, name);
            c.notify = notify;
            c.canSend = canSend;
            c.lines.addAll(lines);
            c.unread = unread;
            return c;
        }
    }

    private final java.util.LinkedHashMap<Integer, Chat> chats = new java.util.LinkedHashMap<Integer, Chat>();
    /** Your buddies' (memorised people's) names by id. */
    private final Map<Integer, String> buddyNames = new java.util.HashMap<Integer, String>();
    private int buddyWidget = -1, partyWidget = -1;

    /* ---------------------------------------------------------------- kin, party, the homestead pointer */

    /** Someone in your kin list: id, name, online (1) or not, their group (colour, 0-7), and whether you've met them. */
    public static final class Kin {
        public final int id;
        public String name;
        public boolean online, seen;
        public int group;

        Kin(int id) {
            this.id = id;
        }

        Kin copy() {
            Kin k = new Kin(id);
            k.name = name;
            k.online = online;
            k.seen = seen;
            k.group = group;
            return k;
        }
    }

    /** The desktop's kin group colours. */
    public static final int[] KIN_COLOURS = {0xffffffff, 0xff00ff00, 0xffff0000, 0xff0000ff, 0xff00ffff, 0xffffff00, 0xffff00ff, 0xffff8000};
    private final Map<Integer, Kin> kin = new java.util.LinkedHashMap<Integer, Kin>();
    public volatile int kinVersion;

    private void kinMessage(String name, Object[] a) {
        int id = a.length > 0 ? Panels.num(a[0]) : -1;
        Kin k = kin.get(id);
        switch (name) {
            case "add":
            case "upd":
                if (k == null)
                    kin.put(id, k = new Kin(id));
                if (a.length > 1)
                    k.name = String.valueOf(a[1]);
                if (a.length > 2)
                    k.online = Panels.num(a[2]) > 0;
                if (a.length > 3)
                    k.group = Panels.num(a[3]);
                if (a.length > 4)
                    k.seen = Panels.num(a[4]) != 0;
                buddyNames.put(id, k.name);
                break;
            case "chnm":
                if (k != null && a.length > 1)
                    k.name = String.valueOf(a[1]);
                if (a.length > 1)
                    buddyNames.put(id, String.valueOf(a[1]));
                break;
            case "rm":
                kin.remove(id);
                buddyNames.remove(id);
                break;
            case "chst":
                if (k != null && a.length > 1) {
                    k.online = Panels.num(a[1]) > 0;
                    events.message(k.name + " is " + (k.online ? "online" : "offline") + " now.");
                }
                break;
            default:
                trace("kin: " + name + " " + java.util.Arrays.deepToString(a));
                return;
        }
        kinVersion++;
        events.status();
    }

    /** Your kin, online ones first, then by name. */
    public synchronized List<Kin> kin() {
        List<Kin> l = new ArrayList<Kin>();
        for (Kin k : kin.values())
            l.add(k.copy());
        l.sort((x, y) -> x.online != y.online ? (x.online ? -1 : 1) : String.valueOf(x.name).compareToIgnoreCase(String.valueOf(y.name)));
        return l;
    }

    public synchronized String kinName(int id) {
        return buddyNames.get(id);
    }

    /** Kin list actions, as the desktop's buttons: "chat" (a private chat), "inv" (invite to your party), "rm". */
    public synchronized void kinDo(int id, String what) {
        if (buddyWidget >= 0) {
            trace("kin " + what + " " + id);
            session.wdgmsg(buddyWidget, what, id);
        }
    }

    /** Renames someone in your kin list (your name for them), or puts them in a group (0-7). */
    public synchronized void kinNick(int id, String nick) {
        if (buddyWidget >= 0)
            session.wdgmsg(buddyWidget, "nick", id, nick);
    }

    public synchronized void kinGroup(int id, int grp) {
        if (buddyWidget >= 0)
            session.wdgmsg(buddyWidget, "grp", id, grp);
    }

    /** Whether you have a village, and showing its window (members, authority). */
    public synchronized boolean hasVillage() {
        return panels.village() >= 0;
    }

    /** Shows the village window; returns its id (its tab), or -1. */
    public synchronized int showVillage() {
        int v = panels.village();
        if (v >= 0) {
            panels.shut(v, false);
            events.panels();
        }
        return v;
    }

    /** Whether you're in a party (with someone else), and leaving it. */
    public boolean inParty() {
        return partyWidget >= 0 && world.party().size() > 1;
    }

    public synchronized void leaveParty() {
        if (partyWidget >= 0) {
            trace("party: leave");
            session.wdgmsg(partyWidget, "leave");
        }
    }

    /** A party member's name: their kin name, the name over their head, or null. */
    public String memberName(long gob) {
        World.Gob g = world.gob(gob);
        if (g != null && g.buddy != null)
            return g.buddy;
        return gob == player() ? "You" : null;
    }

    private static final Coord NOWHERE = new Coord(Integer.MIN_VALUE, Integer.MIN_VALUE);
    /** Pointers the game shows ("ui/hrtptr": to your homestead): where they point, in game units. */
    private final Map<Integer, Coord> pointers = new java.util.LinkedHashMap<Integer, Coord>();

    /** Where your homestead's pointer points, or null. */
    public synchronized Coord home() {
        for (Coord c : pointers.values())
            if (c != NOWHERE)
                return c;
        return null;
    }
    public volatile int chatVersion;

    /** The chat channels, in the order they came. */
    public synchronized List<Chat> chats() {
        List<Chat> l = new ArrayList<Chat>();
        for (Chat c : chats.values())
            l.add(c.copy());
        return l;
    }

    /** Lines not yet looked at, over all channels that want noticing. */
    public synchronized int unreadChat() {
        int n = 0;
        for (Chat c : chats.values())
            n += c.unread;
        return n;
    }

    public synchronized void chatSeen(int id) {
        Chat c = chats.get(id);
        if (c != null && c.unread > 0) {
            c.unread = 0;
            chatVersion++;
        }
    }

    public synchronized void say(int chat, String text) {
        if (chats.containsKey(chat) && text != null && !text.trim().isEmpty())
            session.wdgmsg(chat, "msg", text);
    }

    private String who(Object from) {
        if (!(from instanceof Number))
            return "You";
        String n = buddyNames.get(((Number) from).intValue());
        return n != null ? n : "Someone";
    }

    private static String chatText(Object o) {
        /* the game's rich-text marks ($col[..]{...}, $b{...}): just the words */
        String s = String.valueOf(o);
        return s.replaceAll("\\$[a-z]+(\\[[^\\]]*\\])?\\{", "").replace("}", "");
    }

    private void chatLine(Chat c, String from, String text, boolean mine) {
        c.lines.add(new String[] {from, text, String.valueOf(System.currentTimeMillis()), mine ? "1" : "0"});
        while (c.lines.size() > 300)
            c.lines.remove(0);
        if (!mine)
            c.unread++;
        chatVersion++;
        events.chat(c.id, from, text, c.notify || c.kind.equals("private") || c.kind.equals("party"));
    }

    /** A new widget that is a chat channel; true if it was one. */
    private boolean chatWidget(int id, String t, Object[] cargs) {
        Chat c;
        switch (t) {
            case "mchat":
                c = new Chat(id, "area", cargs.length > 0 ? String.valueOf(cargs[0]) : "Chat");
                c.notify = cargs.length > 1 && Panels.num(cargs[1]) != 0;
                c.canSend = true;
                break;
            case "pchat":
                c = new Chat(id, "party", "Party");
                c.notify = true;
                c.canSend = true;
                break;
            case "pmchat": {
                int other = cargs.length > 0 ? Panels.num(cargs[0]) : -1;
                String n = buddyNames.get(other);
                c = new Chat(id, "private", n != null ? n : "Private");
                c.notify = true;
                c.canSend = true;
                break;
            }
            case "schan":
                c = new Chat(id, "log", cargs.length > 0 ? String.valueOf(cargs[0]) : "Log");
                break;
            default:
                return false;
        }
        chats.put(id, c);
        chatVersion++;
        events.chat(id, null, null, false);
        return true;
    }

    /** A message to a chat channel (or the buddy list); true if it was one. */
    private boolean chatMessage(int id, String name, Object[] args) {
        if (id == buddyWidget) {
            kinMessage(name, args);
            return true;
        }
        if (pointers.containsKey(id)) {
            if (name.equals("upd"))
                pointers.put(id, args.length > 0 && args[0] instanceof Coord ? (Coord) args[0] : NOWHERE);
            return true;
        }
        Chat c = chats.get(id);
        if (c == null || !(name.equals("msg") || name.equals("log")))
            return false;
        if (c.kind.equals("private")) {
            boolean in = args.length > 0 && "in".equals(args[0]);
            if (args.length > 1)
                chatLine(c, in ? c.name : "You", chatText(args[1]), !in);
        } else if (c.kind.equals("party")) {
            if (args.length > 2)
                chatLine(c, who(args[0]), chatText(args[2]), !(args[0] instanceof Number));
        } else if (c.kind.equals("log")) {
            if (args.length > 0)
                chatLine(c, "", chatText(args[0]), false);
        } else {
            if (args.length > 1)
                chatLine(c, who(args[0]), chatText(args[1]), !(args[0] instanceof Number));
        }
        return true;
    }

    /* ---------------------------------------------------------------- building: placing a thing */

    /**
     * A thing being placed (the game asked, after a building action): its look, where it would go (game units, a
     * tile's middle unless placed freely) and its turn (radians, as objects' are), or null.
     */
    public static final class Placing {
        public final int resId;
        public final byte[] sdt;
        public Coord rc;
        public double angle;
        /** Turned by hand (else it faces you, as the desktop's does). */
        public boolean turned;
        /** On the tile grid (a tile's middle). */
        public boolean snap = true;

        Placing(int resId, byte[] sdt) {
            this.resId = resId;
            this.sdt = sdt;
        }
    }

    private volatile Placing placing;

    public Placing placing() {
        return placing;
    }

    /** Moves the thing being placed to a spot (on the tile grid if it snaps), facing you unless turned by hand. */
    public synchronized void placeAt(Coord at) {
        Placing p = placing;
        if (p == null || at == null)
            return;
        Coord rc = at;
        if (p.snap)
            rc = new Coord(Math.floorDiv(at.x, World.TILE) * World.TILE + World.TILE / 2, Math.floorDiv(at.y, World.TILE) * World.TILE + World.TILE / 2);
        p.rc = rc;
        World.Gob me = world.gob(player);
        if (!p.turned && me != null && (me.rc.x != rc.x || me.rc.y != rc.y))
            p.angle = Math.atan2(me.rc.y - rc.y, me.rc.x - rc.x);
        events.status();
    }

    /** Turns the thing being placed by `steps` eighths of a turn. */
    public synchronized void turnPlacing(int steps) {
        Placing p = placing;
        if (p == null)
            return;
        p.turned = true;
        p.angle = Math.round((p.angle + steps * Math.PI / 4) / (Math.PI / 4)) * (Math.PI / 4);
        events.status();
    }

    public synchronized void snapPlacing(boolean on) {
        Placing p = placing;
        if (p != null) {
            p.snap = on;
            if (p.rc != null)
                placeAt(p.rc);
        }
    }

    /** Puts it down where it is (as a left click), or gives up (a right click). */
    public synchronized void place(boolean put) {
        Placing p = placing;
        if (p == null || mapview < 0)
            return;
        if (put && p.rc == null)
            return;
        Coord at = p.rc != null ? p.rc : where();
        if (at == null)
            return;
        trace((put ? "place " : "unplace ") + world.resName(p.resId) + " at " + at);
        session.wdgmsg(mapview, "place", at, (int) Math.round(p.angle * 180 / Math.PI), put ? 1 : 3, 0);
        if (!put)
            placing = null;
        events.status();
    }

    private boolean placeMessage(String name, Object[] args) {
        if (name.equals("place") && args.length > 0) {
            int a = 0;
            int res = Panels.num(args[a++]);
            byte[] sdt = args.length > a && args[a] instanceof byte[] ? (byte[]) args[a] : null;
            Placing p = new Placing(res, sdt);
            placing = p;
            /* to start, two tiles in front of you */
            World.Gob me = world.gob(player);
            if (me != null)
                placeAt(new Coord((int) (me.rc.x + Math.cos(me.angle) * 2 * World.TILE), (int) (me.rc.y + Math.sin(me.angle) * 2 * World.TILE)));
            trace("placing " + world.resName(res));
            events.status();
            return true;
        }
        if (name.equals("unplace")) {
            placing = null;
            events.status();
            return true;
        }
        return false;
    }

    /* ---------------------------------------------------------------- the character sheet */

    /** The proficiencies' full names, by the game's short names, in the desktop's order. */
    public static final String[][] PROFICIENCIES = {{"arts", "Arts & Crafts"}, {"cloak", "Cloak & Dagger"}, {"faith", "Faith & Wisdom"},
        {"wild", "Flora & Fauna"}, {"nail", "Hammer & Nail"}, {"hung", "Hunting & Hideworking"}, {"law", "Law & Lore"},
        {"mine", "Mines & Mountains"}, {"pots", "Herbs & Sprouts"}, {"fire", "Sparks & Embers"}, {"stock", "Stocks & Cultivars"},
        {"spice", "Sugar & Spice"}, {"thread", "Thread & Needle"}, {"natp", "Natural Philosophy"}, {"perp", "Perennial Philosophy"}};

    public static String proficiencyName(String code) {
        for (String[] p : PROFICIENCIES)
            if (p[0].equals(code))
                return p[1];
        return code;
    }

    /** A skill: its name, its resource (picture and full name), and what it costs (proficiency, points). */
    public static final class Skill {
        public final String name;
        public final int resId;
        public final String[] costAttr;
        public final int[] costPts;

        Skill(String name, int resId, String[] costAttr, int[] costPts) {
            this.name = name;
            this.resId = resId;
            this.costAttr = costAttr;
            this.costPts = costPts;
        }
    }

    /** The character sheet: proficiencies (code -> cap, learning points, buyable), skills known and to learn, inspiration. */
    public static final class Sheet {
        public final Map<String, int[]> exp = new java.util.LinkedHashMap<String, int[]>();
        public List<Skill> known = new ArrayList<Skill>(), learnable = new ArrayList<Skill>();
        public int inspiration = -1;
    }

    private int charWidget = -1;
    private int ttLogged;
    private final Sheet sheet = new Sheet();
    private List<Skill> cskAcc, nskAcc;

    public synchronized Sheet sheet() {
        Sheet c = new Sheet();
        for (Map.Entry<String, int[]> e : sheet.exp.entrySet())
            c.exp.put(e.getKey(), e.getValue().clone());
        c.known = new ArrayList<Skill>(sheet.known);
        c.learnable = new ArrayList<Skill>(sheet.learnable);
        c.inspiration = sheet.inspiration;
        return c;
    }

    /** A proficiency's level now (its attribute's base), or -1. */
    public int proficiency(String code) {
        int[] a = world.attr(code);
        return a == null ? -1 : a[0];
    }

    /** Raises a proficiency a level with its learning points. */
    public synchronized void raise(String code) {
        if (charWidget >= 0) {
            trace("raise " + code);
            session.wdgmsg(charWidget, "sattr", code);
        }
    }

    /** Learns a skill. */
    public synchronized void learn(Skill sk) {
        if (charWidget >= 0) {
            trace("learn " + sk.name);
            session.wdgmsg(charWidget, "buy", sk.name);
        }
    }

    private static List<Skill> skills(List<Skill> into, Object[] a, int i) {
        while (i < a.length) {
            String nm = String.valueOf(a[i++]);
            int res = i < a.length ? Panels.num(a[i++]) : -1;
            List<String> ca = new ArrayList<String>();
            List<Integer> cv = new ArrayList<Integer>();
            while (i < a.length && !"".equals(a[i])) {
                ca.add(String.valueOf(a[i]));
                cv.add(i + 1 < a.length ? Panels.num(a[i + 1]) : 0);
                i += 2;
            }
            i++;
            int[] v = new int[cv.size()];
            for (int k = 0; k < v.length; k++)
                v[k] = cv.get(k);
            into.add(new Skill(nm, res, ca.toArray(new String[0]), v));
        }
        return into;
    }

    private boolean sheetMessage(int id, String name, Object[] args) {
        if (id != charWidget || charWidget < 0)
            return false;
        switch (name) {
            case "exp":
                for (int i = 0; i + 3 < args.length; i += 4)
                    sheet.exp.put(String.valueOf(args[i]), new int[] {Panels.num(args[i + 1]), Panels.num(args[i + 2]), Panels.num(args[i + 3])});
                break;
            case "csk": {
                boolean more = args.length > 0 && Panels.num(args[0]) != 0;
                List<Skill> l = skills(cskAcc != null ? cskAcc : new ArrayList<Skill>(), args, 1);
                cskAcc = more ? l : null;
                if (!more)
                    sheet.known = l;
                break;
            }
            case "nsk": {
                boolean more = args.length > 0 && Panels.num(args[0]) != 0;
                List<Skill> l = skills(nskAcc != null ? nskAcc : new ArrayList<Skill>(), args, 1);
                nskAcc = more ? l : null;
                if (!more)
                    sheet.learnable = l;
                break;
            }
            case "tmexp":
                sheet.inspiration = args.length > 0 ? Panels.num(args[0]) : -1;
                break;
            default:
                return false;
        }
        events.status();
        return true;
    }

    /* ---------------------------------------------------------------- shops */

    /** Buys what a shop box (a stall's goods) offers. */
    public synchronized void buy(Panels.Shop s) {
        trace("buy " + s.id);
        session.wdgmsg(s.id, "buy");
    }

    /** Your own stall: takes the goods out of a box onto your cursor. */
    public synchronized void shopTake(Panels.Shop s) {
        session.wdgmsg(s.id, "take");
    }

    /** Your own stall: puts what you're holding in a box. */
    public synchronized void shopPut(Panels.Shop s) {
        session.wdgmsg(s.id, "drop");
    }

    /** Your own stall: moves goods between a box and your inventory (shift-click, -1 out; scrolling, +1 in). */
    public synchronized void shopMove(Panels.Shop s, int dir) {
        session.wdgmsg(s.id, "xf", dir);
    }

    /** Until when everything the server says about widgets goes in the log (after an action, to see its answer). */
    private volatile long watchUntil;

    private boolean watching() {
        return System.currentTimeMillis() < watchUntil;
    }

    public synchronized void act(String... ad) {
        /* Salem's action menu is made by the client itself, not sent by the server: its actions go to the game
         * screen (as the desktop's GameUI passes its menu's on). An older server's own "scm" menu, if one came. */
        int to = menugrid >= 0 ? menugrid : gameui;
        if (to < 0 || ad == null || ad.length == 0)
            return;
        trace("act " + java.util.Arrays.toString(ad) + " (to " + (menugrid >= 0 ? "menu " : "game screen ") + to + ")");
        watchUntil = System.currentTimeMillis() + 20000;
        session.wdgmsg(to, "act", (Object[]) ad);
    }

    /** A left click on something, for actions that want a target (attacks, lifting, digging at a spot). */
    public synchronized void clickGob(World.Gob g) {
        clickGob(g, -1, g.rc);
    }

    public synchronized void clickGob(World.Gob g, int part, Coord at) {
        if (mapview >= 0)
            session.wdgmsg(mapview, "click", new Coord(0, 0), at, 1, 0, 0, (int) g.id, g.rc, 0, part);
    }

    /** A left click on the ground at a place. */
    public synchronized void clickGround(Coord at) {
        walk(at);
    }

    /** A right click where you stand: drops whatever the last action put on your cursor (as on the desktop). */
    public synchronized void cancelCursor() {
        Coord at = where();
        if (mapview >= 0 && at != null)
            session.wdgmsg(mapview, "click", new Coord(0, 0), at, 3, 0);
    }

    /* ---------------------------------------------------------------- an item's own menu, shown in place */

    private volatile int peekItem = -1;
    private volatile Panels.Menu peeked;
    private long peekUntil;

    /**
     * Asks for an item's own menu (eat, study, split...) without showing it as a menu: the options come with
     * {@link Events#itemOptions}. Answer with {@link #choosePeeked} or close it with {@link #closePeeked}.
     */
    public synchronized void peekMenu(Panels.Item it) {
        closePeeked();
        if (panels.item(it.id) == null)
            return;
        peekItem = it.id;
        peekUntil = System.currentTimeMillis() + 3000;
        session.wdgmsg(it.id, "iact", new Coord(0, 0));
    }

    public synchronized void choosePeeked(int option) {
        Panels.Menu m = peeked;
        if (m != null && panels.menu == m) {
            session.wdgmsg(m.id, "cl", option, 0);
            panels.menu = null;
        }
        peeked = null;
        peekItem = -1;
    }

    public synchronized void closePeeked() {
        Panels.Menu m = peeked;
        if (m != null && panels.menu == m) {
            session.wdgmsg(m.id, "cl", -1);
            panels.menu = null;
        }
        peeked = null;
        peekItem = -1;
    }

    private boolean peekCatch(Panels.Menu m) {
        if (peekItem < 0 || System.currentTimeMillis() > peekUntil)
            return false;
        peeked = m;
        events.itemOptions(peekItem, m.options);
        return true;
    }

    @Override
    public synchronized void widgetMessage(int id, String name, Object[] args) {
        if (watching() && !name.equals("tt"))
            trace("< " + id + " " + name + " " + clip(java.util.Arrays.deepToString(args)));
        if (name.equals("tt") && ttLogged < 25) {
            /* what items' descriptions are made of (their parts by resource), to name them right */
            ttLogged++;
            StringBuilder b = new StringBuilder("tt " + id + ":");
            for (Object o : args)
                if (o instanceof Object[] && ((Object[]) o).length > 0 && ((Object[]) o)[0] instanceof Number) {
                    Object[] a = (Object[]) o;
                    b.append(" [").append(world.resName(((Number) a[0]).intValue()));
                    for (int i = 1; i < a.length && i < 4; i++)
                        b.append(' ').append(a[i] instanceof Object[] ? "[..]" : String.valueOf(a[i]));
                    b.append(']');
                }
            trace(clip(b.toString()));
        }
        if (hints.containsKey(id) && name.equals("rm")) {
            hints.remove(id);
            events.status();
            return;
        }
        if (id == mapview && mapview >= 0 && placeMessage(name, args))
            return;
        try {
            if (sheetMessage(id, name, args))
                return;
            if (chatMessage(id, name, args))
                return;
        } catch (RuntimeException e) {
            trace("chat message " + name + " couldn't be read", e);
        }
        Panels.Menu m = panels.menu;
        try {
            if (panels.message(id, name, args)) {
                if (m != null && panels.menu == null)
                    events.menu(null);
                else
                    events.panels();
                return;
            }
        } catch (RuntimeException e) {
            trace("message " + name + " to widget " + id + " " + java.util.Arrays.deepToString(args) + " couldn't be read", e);
        }
        if (id == charlist && name.equals("add") && args.length > 0) {
            chars.add(String.valueOf(args[0]));
            events.characters(new ArrayList<String>(chars));
        } else if (id == mapview && name.equals("move") && args.length > 0 && args[0] instanceof Coord) {
            mapCentre = (Coord) args[0];
        } else if (name.equals("curs") && (id == mapview || id == gameui || id == 0)) {
            cursor = args.length > 0 && args[0] instanceof String ? (String) args[0] : null;
            /* the plain arrow is the normal cursor: nothing armed */
            if (cursor != null && (cursor.isEmpty() || cursor.equals("gfx/hud/curs/arw") || cursor.endsWith("/arw")))
                cursor = null;
            events.status();
        } else if (fightview >= 0 && id == fightview) {
            if (name.equals("new") && args.length > 0)
                foes.add(Panels.num(args[0]) & 0xffffffffL);
            else if (name.equals("del") && args.length > 0)
                foes.remove(Panels.num(args[0]) & 0xffffffffL);
            else if (name.equals("cur"))
                foe = args.length > 0 ? Panels.num(args[0]) & 0xffffffffL : -1;
            events.status();
        } else if (id == gameui && (name.equals("stm") || name.equals("htm")) && args.length >= 4) {
            int[] t = name.equals("stm") ? softT : hardT;
            for (int i = 0; i < 4; i++)
                t[i] = Panels.num(args[i]);
            tempers = true;
            events.status();
        } else if (id == gameui && name.equals("ins") && args.length > 0) {
            insanity = Panels.num(args[0]);
            events.status();
        } else if (id == gameui && feastMessage(name, args)) {
            events.status();
        } else if (id == gameui && name.equals("prog")) {
            progress = args.length > 0 ? Panels.num(args[0]) : -1;
            events.status();
        } else if (id == gameui && name.equals("weight") && args.length > 0) {
            weight = Panels.num(args[0]);
            events.status();
        } else if (id == speedget && (name.equals("cur") || name.equals("max")) && args.length > 0) {
            if (name.equals("cur"))
                speed = Panels.num(args[0]);
            else
                speedMax = Panels.num(args[0]);
            events.status();
        } else if (make != null && id == make.id && (name.equals("inpop") || name.equals("opop"))) {
            List<int[]> l = new ArrayList<int[]>();
            for (int i = 0; i + 1 < args.length; i += 2)
                l.add(new int[] {Panels.num(args[i]), Panels.num(args[i + 1])});
            if (name.equals("inpop"))
                make.inputs = l;
            else
                make.outputs = l;
            events.status();
        } else if (id == gameui && (name.equals("err") || name.equals("msg")) && args.length > 0) {
            say(String.valueOf(args[0]));
        } else if (name.equals("msg") && args.length > 0 && args[0] instanceof String && isChat(id)) {
            say(args.length > 1 ? args[1] + ": " + args[0] : String.valueOf(args[0]));
        }
    }

    private boolean isChat(int id) {
        Object[] w = widgets.get(id);
        return w != null && ((String) w[0]).contains("chat");
    }

    @Override
    public void music(String res, int ver, boolean loop) {
        trace("music " + (res.isEmpty() ? "(stop)" : res) + (loop ? " loop" : ""));
        events.music(res, loop);
    }

    @Override
    public void sound(int resId, double vol, double speed) {
        String n = world.resName(resId);
        /* vol < 0: an overlay's resource, played only if it turns out to have sounds (not logged: most don't) */
        if (vol >= 0)
            trace("sound " + n + " vol " + String.format(java.util.Locale.ROOT, "%.2f", vol));
        if (n != null)
            events.sound(n, vol, speed);
    }

    /* ---------------------------------------------------------------- the game's hints (the tutorial's) */

    private final java.util.LinkedHashMap<Integer, String> hints = new java.util.LinkedHashMap<Integer, String>();

    /** The newest hint the game is showing ("Speak to the man or woman to choose your gender."), or null. */
    public synchronized String hint() {
        String h = null;
        for (String s : hints.values())
            h = s;
        return h;
    }

    /** Puts a hint away (as its close button does on the desktop). */
    public synchronized void dismissHint() {
        for (int id : new ArrayList<Integer>(hints.keySet()))
            session.wdgmsg(id, "cl");
        hints.clear();
        events.status();
    }

    /** Sends a text box's text (Enter on the desktop): a name, an answer. */
    public synchronized void submit(Panels.Input in, String text) {
        trace("text " + in.id);
        session.wdgmsg(in.id, "activate", text == null ? "" : text);
    }

    public synchronized void destroyWidget(int id) {
        if (hints.remove(id) != null)
            events.status();
        if (form.remove(id) != null)
            events.characters(new ArrayList<String>(chars));
        if (id == newCharButton)
            newCharButton = -1;
        if (id == partyWidget)
            partyWidget = -1;
        pointers.remove(id);
        if (chats.remove(id) != null) {
            chatVersion++;
            events.chat(id, null, null, false);
        }
        if (watching())
            trace("< destroy " + id);
        /* a widget's children go with it (the server only names the top one) */
        List<Integer> kids = new ArrayList<Integer>();
        for (Map.Entry<Integer, Object[]> e : widgets.entrySet())
            if (((Integer) e.getValue()[1]) == id && e.getKey() != id)
                kids.add(e.getKey());
        for (int k : kids)
            destroyWidget(k);
        widgets.remove(id);
        Panels.Menu m = panels.menu;
        try {
            if (panels.destroyed(id)) {
                if (m != null && panels.menu == null)
                    events.menu(null);
                else
                    events.panels();
            }
        } catch (RuntimeException e) {
            trace("removing widget " + id + " went wrong", e);
        }
        if (id == charlist)
            charlist = -1;
        if (id == mapview)
            mapview = -1;
        if (id == speedget)
            speedget = -1;
        if (id == fightview) {
            fightview = -1;
            foes.clear();
            foe = -1;
            events.status();
        }
        if (id == menugrid)
            menugrid = -1;
        if (make != null && id == make.id) {
            make = null;
            events.status();
        }
        if (peeked != null && id == peeked.id)
            peeked = null;
        if (id == gameui)
            gameui = -1;
    }

    @Override
    public void closed(int error) {
        trace("session ended, error " + error);
        events.ended(error == 0 ? "logged out" : error < Session.ERRORS.length ? Session.ERRORS[error] : "error " + error);
    }
}
