/*
 *  Salem Pocket core. Licensed under the GNU Lesser General Public License, version 3 (see LGPL-3 at the project root).
 */
package salempocket.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Your things, as the server describes them with widgets: your inventory, the containers you have open (windows
 * with an inventory or a stockpile in them), your equipment, the item on your cursor, and the right-click menu.
 * {@link Client} feeds it the widget messages; the screen reads a {@link View}, a copy that doesn't change.
 */
public final class Panels {
    /** Equipment slot names, by the server's slot number (as the desktop client lays them out). */
    public static final String[] SLOTS = {"Head", "Face", "Shirt", "Armor", "Keys", "Belt", "Left hand", "Right hand", null, "Wallet",
        "Coat", "Cape", "Pants", "Extra", "Back", "Feet", "Costume head", "Costume face", "Costume shirt", "Costume armor",
        "Costume coat", "Costume cape", "Costume pants", "Costume feet"};

    public static String slotName(int n) {
        return n >= 0 && n < SLOTS.length && SLOTS[n] != null ? SLOTS[n] : "Slot " + n;
    }

    /** An item: in an inventory (at a slot), equipped (in slots), or on your cursor. */
    public static final class Item {
        public final int id;
        public int resId = -1;
        /** Its square in its inventory, or null. */
        public Coord slot;
        /** Equipment slots it fills, or null. */
        public int[] eq;
        /** How many (a stack), or -1. */
        public int num = -1;
        /** Progress (0-100) of something happening to it, or -1. */
        public int meter = -1;
        /** Its name from the game's description of it, or null (then the resource's own name is used). */
        public String name;
        /** The other text lines of its description. */
        public List<String> info = Collections.emptyList();
        /** Its purity (the aether of its four elements, 0-1), or -1 if it has none or it isn't known yet. */
        public double purity = -1;
        /** Its four elements (aether, mercury, sulphur, lead; 0-1), or null. */
        public double[] alchemy;
        /** Uses left (a tool's, a flask's), an amount, or -1; and what it holds (a bucket's water), or null. */
        public int uses = -1, amount = -1;
        public String contents;
        /** Its attribute bonuses ("ui/tt/dattr": "Common combat defence" +5), its own, in order. */
        public Map<String, Integer> bonuses = Collections.emptyMap();
        /** Clothing's slots ("ui/tt/slots"): how many (-1 none), what's in them, the gilding difficulty (0-1) and kinds. */
        public int slots = -1;
        public List<Slotted> slotted = Collections.emptyList();
        public double gildMin = -1, gildMax = -1;
        public List<String> gildKinds = Collections.emptyList();
        /** An item that can go into a slot ("ui/tt/slot"): its difficulty, else -1 (its bonuses are in bonuses). */
        public double slotMin = -1, slotMax = -1;

        Item(int id) {
            this.id = id;
        }

        Item copy() {
            Item c = new Item(id);
            c.resId = resId;
            c.slot = slot;
            c.eq = eq;
            c.num = num;
            c.meter = meter;
            c.name = name;
            c.info = info;
            c.purity = purity;
            c.alchemy = alchemy;
            c.uses = uses;
            c.amount = amount;
            c.contents = contents;
            c.bonuses = bonuses;
            c.slots = slots;
            c.slotted = slotted;
            c.gildMin = gildMin;
            c.gildMax = gildMax;
            c.gildKinds = gildKinds;
            c.slotMin = slotMin;
            c.slotMax = slotMax;
            return c;
        }
    }

    /** An inventory: a grid of squares with items in some. */
    /** Something in a slot of a piece of clothing: what it is and the bonuses it gives. */
    public static final class Slotted {
        public final int resId;
        public final Map<String, Integer> bonuses;

        Slotted(int resId, Map<String, Integer> bonuses) {
            this.resId = resId;
            this.bonuses = bonuses;
        }
    }

    /** "ui/tt/dattr" arguments (from 1): attribute name, value, name, value... */
    private static void bonuses(Object[] a, int from, Map<String, Integer> into) {
        for (int i = from; i + 1 < a.length; i += 2)
            if (a[i] instanceof String && a[i + 1] instanceof Number)
                into.merge((String) a[i], ((Number) a[i + 1]).intValue(), Integer::sum);
    }

    /** The bonuses in a list of tooltip parts (a slotted thing's, or "ui/tt/slot"'s own). */
    private static Map<String, Integer> bonusesIn(Object[] tt, Names names) {
        Map<String, Integer> m = new java.util.LinkedHashMap<String, Integer>();
        for (Object o : tt)
            if (o instanceof Object[]) {
                Object[] a = (Object[]) o;
                String rn = names != null && a.length > 0 && a[0] instanceof Number ? names.name(((Number) a[0]).intValue()) : null;
                if ("ui/tt/dattr".equals(rn))
                    bonuses(a, 1, m);
            }
        return m;
    }

    public static final class Inv {
        public final int id;
        public Coord size = new Coord(0, 0);
        public final List<Item> items = new ArrayList<Item>();

        Inv(int id) {
            this.id = id;
        }

        /** The item at a square, or null. */
        public Item at(Coord sq) {
            for (Item i : items)
                if (sq.equals(i.slot))
                    return i;
            return null;
        }

        /** The first empty square (row by row), or null if full. */
        public Coord free() {
            for (int y = 0; y < size.y; y++)
                for (int x = 0; x < size.x; x++)
                    if (at(new Coord(x, y)) == null)
                        return new Coord(x, y);
            return null;
        }
    }

    /** A stockpile (a stack of one kind of thing in a container): what's left in it, what you have, and the room. */
    public static final class Bin {
        public final int id;
        public String res;
        public int rem, av, bi;

        Bin(int id) {
            this.id = id;
        }
    }

    /** An open window with something in it: a chest, a cupboard, a cart... */
    public static final class Win {
        public final int id;
        public String caption;
        public final List<Inv> invs = new ArrayList<Inv>();
        public final List<Bin> bins = new ArrayList<Bin>();
        /** Its buttons (a question's answers: "Yes", "Travel", "Cancel"...), and the lines of text in it. */
        public final List<Button> buttons = new ArrayList<Button>();
        public final List<Label> labels = new ArrayList<Label>();
        public final List<Shop> shops = new ArrayList<Shop>();
        public final List<Meter> meters = new ArrayList<Meter>();
        public final List<Input> inputs = new ArrayList<Input>();
        /** Things shown with a count ("spbox": what a quest wants or gives): resource id, count. */
        public final List<int[]> specs = new ArrayList<int[]>();
        /** Tick boxes and one-of-several choices (a claim's or a village member's rights). */
        public final List<Check> checks = new ArrayList<Check>();
        public final List<Picker> pickers = new ArrayList<Picker>();
        /** For a window the app made (no window of the game's): the widget its things are in, to close; else -1. */
        public int holder = -1;
        /** Text it shows (an NPC's words, a record's lines), oldest first; and an NPC's answers to choose from. */
        public final List<String> lines = new ArrayList<String>();
        public final List<String> choices = new ArrayList<String>();
        /** Whether it is an NPC's conversation ("npc": its choices are sent back as "btn"). */
        public boolean npc;
        /** Kinds of things in it the app can't show (for the log, and to say so). */
        public final List<String> unknown = new ArrayList<String>();
        /** Whether it was made just to hold a stack's or a bag's things (no window of its own in the game). */
        public boolean loose;

        Win(int id) {
            this.id = id;
        }
    }

    /** A tick box in a window (a right to give or take away): what it says, whether it's ticked, whether you may. */
    public static final class Check {
        public final int id;
        public final String text;
        /** What it is: "perm" (a village member's right: bit), "land" (a claim's right for a kin group: bit), "home". */
        public final String kind;
        public final int bit;
        public boolean on, enabled = true;

        Check(int id, String text, String kind, int bit) {
            this.id = id;
            this.text = text;
            this.kind = kind;
            this.bit = bit;
        }

        Check copy() {
            Check c = new Check(id, text, kind, bit);
            c.on = on;
            c.enabled = enabled;
            return c;
        }
    }

    /** A choice of one of several (a claim's kin group): its options and which is chosen. */
    public static final class Picker {
        public final int id;
        public final String text;
        public final String[] options;
        public int sel;

        Picker(int id, String text, String[] options) {
            this.id = id;
            this.text = text;
            this.options = options;
        }
    }

    /** A claim's window ("ui/land"): its land (tiles), the land being staked out, rights by kin group, authority. */
    static final class Land {
        final int id;
        Coord c1, c2, cc1, cc2;
        final int[] flags = new int[8];
        int group, auth, acap, drain;
        boolean offline, home;

        Land(int id) {
            this.id = id;
        }
    }

    /** A village member's rights ("ui/townmemb"): the member, the rights (bits) and whether you may change them. */
    static final class Member {
        final int id, kin;
        int perms;
        boolean admin, canKick;

        Member(int id, int kin) {
            this.id = id;
            this.kin = kin;
        }
    }

    /** The desktop's names for a village member's rights, by bit. */
    public static final String[] MEMBER_RIGHTS = {"Grant citizenship", "Assign permissions", "Manage claims", "Revoke citizenship", "Claim private land",
                                                  "Theft", "Vandalism", "Building"};
    /** The order the desktop shows them in. */
    static final int[] MEMBER_ORDER = {0, 3, 1, 4, 2, 5, 7, 6};
    public static final String[] KIN_GROUPS = {"White", "Green", "Red", "Blue", "Cyan", "Yellow", "Purple", "Orange"};

    /** A button in a window: pressing it sends "activate". */
    public static final class Button {
        public final int id;
        public String text;
        /** A button the game wants confirmed first ("cpbtn": Purge, Abandon market stand). */
        public boolean confirm;
        /** What pressing it sends: "activate", or "cl" (a colony to choose, "ui/srv"); and with what. */
        public String msg = "activate";
        public Object[] args = new Object[0];
        /** A village member's button: their kin id, whose name is its text (-1 for other buttons). */
        public int kin = -1;
        /** A button the app handles itself ("n", "e", "s", "w", "reset", "buy": staking a claim), or null. */
        public String local;

        Button(int id, String text) {
            this.id = id;
            this.text = text;
        }
    }

    /**
     * Goods in a stall: an NPC's ("ui/shopbox": what it sells, for how much, a Buy button), what an NPC buys
     * ("ui/sellbox": the thing and its price), or a player's stall box ("ui/pshopbox": the goods, price, how many).
     */
    public static final class Shop {
        public final int id;
        /** "buy" (you can buy it), "sell" (the trader buys this), or "stall" (a player's stall box). */
        public final String kind;
        public int resId = -1;
        /** Price in silver (0 none), for how many (1 usually), and how many there are (-1 unknown). */
        public int price, per = 1, count = -1;
        /** The goods' name from their description, or null. */
        public String name;
        public List<String> info = Collections.emptyList();
        public double purity = -1;
        /**
         * The stall owner's controls that the desktop draws on this box's row, in order: a price box, "for", an
         * amount box, and "Delete all items in this pile" (Inputs, Labels and Buttons).
         */
        public List<Object> parts = new ArrayList<Object>();

        Shop(int id, String kind) {
            this.id = id;
            this.kind = kind;
        }

        Shop copy() {
            Shop c = new Shop(id, kind);
            c.resId = resId;
            c.price = price;
            c.per = per;
            c.count = count;
            c.name = name;
            c.info = info;
            c.purity = purity;
            for (Object o : parts) {
                if (o instanceof Input)
                    c.parts.add(new Input(((Input) o).id, ((Input) o).text));
                else if (o instanceof Label)
                    c.parts.add(new Label(((Label) o).id, ((Label) o).text));
                else if (o instanceof Button) {
                    Button b = (Button) o, n = new Button(b.id, b.text);
                    n.confirm = b.confirm;
                    n.msg = b.msg;
                    n.args = b.args;
                    c.parts.add(n);
                }
            }
            return c;
        }
    }

    /** A meter in a window: a stove's fuel, a kiln's heat (percent, with colours), and what it is. */
    public static final class Meter {
        public final int id;
        public String name;
        public int[] values = new int[0], colours = new int[0];
        /** A single bar ("vm") rather than a set of them ("im"). */
        boolean vertical;

        Meter(int id) {
            this.id = id;
        }

        Meter copy() {
            Meter m = new Meter(id);
            m.name = name;
            m.values = values.clone();
            m.colours = colours.clone();
            m.vertical = vertical;
            return m;
        }
    }

    /** A box to type in, in a window (a name to give): its text. */
    public static final class Input {
        public final int id;
        public String text;

        Input(int id, String text) {
            this.id = id;
            this.text = text;
        }
    }

    /** A line of text in a window. */
    public static final class Label {
        public final int id;
        public String text;

        Label(int id, String text) {
            this.id = id;
            this.text = text;
        }
    }

    /** The game's rich text ($col[..]{..}, $b{..}, $img[..]) as plain words. */
    static String plain(String s) {
        if (s == null || s.indexOf('$') < 0)
            return s;
        return s.replaceAll("\\$img\\[[^\\]]*\\]", "").replaceAll("\\$[a-z]+(\\[[^\\]]*\\])?\\{", "").replace("}", "");
    }

    /** Resource names for the ids the server uses (an item's description names its parts by resource). */
    public interface Names {
        String name(int resId);
    }

    /** The right-click menu. */
    public static final class Menu {
        public final int id;
        public final List<String> options;

        Menu(int id, List<String> options) {
            this.id = id;
            this.options = Collections.unmodifiableList(options);
        }
    }

    /** All of it at one moment. */
    public static final class View {
        public final Inv inventory;
        public final List<Win> windows;
        public final Item hand;
        /** Equipped items by slot number (an item filling two slots is in both). */
        public final Map<Integer, Item> equipment;
        public final boolean hasEquipment;
        public final int version;

        View(Inv inventory, List<Win> windows, Item hand, Map<Integer, Item> equipment, boolean hasEquipment, int version) {
            this.inventory = inventory;
            this.windows = windows;
            this.hand = hand;
            this.equipment = equipment;
            this.hasEquipment = hasEquipment;
            this.version = version;
        }
    }

    /* ---------------------------------------------------------------- the state */

    private final Map<Integer, Item> items = new HashMap<Integer, Item>();
    private final Map<Integer, Inv> invs = new HashMap<Integer, Inv>();
    private final Map<Integer, Bin> bins = new HashMap<Integer, Bin>();
    private final Map<Integer, Win> wins = new LinkedHashMap<Integer, Win>();
    /** Where things are: item -> inventory or equipment, inventory/bin -> window. */
    private final Map<Integer, Integer> parents = new HashMap<Integer, Integer>();
    int mainInv = -1, equipory = -1, hand = -1;
    /** Every widget's parent (to find the window something is in, however deep). */
    private final Map<Integer, Integer> tree = new HashMap<Integer, Integer>();
    private final Map<Integer, Button> buttons = new HashMap<Integer, Button>();
    private final Map<Integer, Label> labels = new HashMap<Integer, Label>();
    private final Map<Integer, Shop> shops = new HashMap<Integer, Shop>();
    private final Map<Integer, Meter> meters = new HashMap<Integer, Meter>();
    private final Map<Integer, Input> inputs = new HashMap<Integer, Input>();

    /** "im" meter values: colour and percent pairs. */
    private static void meterValues(Meter m, Object[] a, int from) {
        int n = Math.max(0, (a.length - from) / 2);
        m.colours = new int[n];
        m.values = new int[n];
        for (int i = 0; i < n; i++) {
            m.colours[i] = a[from + i * 2] instanceof Number ? ((Number) a[from + i * 2]).intValue() : 0xffc0a050;
            m.values[i] = num(a[from + i * 2 + 1]);
        }
    }
    /** Text logs in windows: log widget -> its window. */
    private final Map<Integer, Integer> logs = new HashMap<Integer, Integer>();
    /** Widget kinds shown (or deliberately left out) inside windows. */
    static final java.util.Set<String> KNOWN = new java.util.HashSet<String>(java.util.Arrays.asList(
        "inv", "isbox", "item", "btn", "cpbtn", "ui/srv", "lbl", "ui/rtext", "spbox", "log", "im", "vm", "text", "ui/shopbox", "ui/sellbox", "ui/pshopbox", "img", "scr", "hscr", "cnt", "fcnt", "ibtn",
        "sm", "make", "epry", "ui/mailbox", "ui/land", "ui/townmemb"));

    private void describeShop(Shop sh, Object[] tt) {
        if (tt == null)
            return;
        Item tmp = new Item(-1);
        describe(tmp, tt, names);
        sh.name = tmp.name;
        sh.info = tmp.info;
        sh.purity = tmp.purity;
    }
    Names names;
    /** Kin names by id (for a village's members), or null. */
    java.util.function.Function<Integer, String> kinName;
    /** Villages ("pol"): window id -> the authority line's label and the meter; death windows ("ui/deadbox"). */
    private final java.util.Set<Integer> villages = new java.util.HashSet<Integer>(), deathWins = new java.util.HashSet<Integer>();
    /** Mail ("ui/mailbox"): widget -> its count, shown as a spec. */
    private final Map<Integer, int[]> mail = new HashMap<Integer, int[]>();
    final Map<Integer, Land> lands = new HashMap<Integer, Land>();
    final Map<Integer, Member> members = new HashMap<Integer, Member>();

    private static Button local(int id, String text, String what) {
        Button b = new Button(id, text);
        b.local = what;
        return b;
    }

    /** Fills a claim window from its state. */
    void landWin(Land l) {
        Win w = wins.get(l.id);
        if (w == null)
            return;
        w.labels.clear();
        w.buttons.clear();
        w.checks.clear();
        w.pickers.clear();
        w.meters.clear();
        int ow = l.c2.x - l.c1.x + 1, oh = l.c2.y - l.c1.y + 1, nw = l.cc2.x - l.cc1.x + 1, nh = l.cc2.y - l.cc1.y + 1;
        w.labels.add(new Label(-1, "Area: " + (ow * oh) + " m\u00b2 (" + ow + " \u00d7 " + oh + ")"
                                   + (nw * nh != ow * oh ? "  \u2192  " + (nw * nh) + " m\u00b2 (" + nw + " \u00d7 " + nh + ")" : "")));
        w.labels.add(new Label(-1, "Cost: " + (nw * nh - ow * oh)));
        w.buttons.add(local(l.id, "Extend north", "n"));
        w.buttons.add(local(l.id, "Extend east", "e"));
        w.buttons.add(local(l.id, "Extend south", "s"));
        w.buttons.add(local(l.id, "Extend west", "w"));
        w.buttons.add(local(l.id, "Reset", "reset"));
        w.buttons.add(local(l.id, "Buy", "buy"));
        Button dc = button(l.id, "Declaim", "declaim");
        dc.confirm = true;
        w.buttons.add(dc);
        if (l.acap > 0) {
            Meter m = new Meter(-3);
            m.name = "Upkeep " + l.auth + "/" + l.acap + (l.offline ? " (offline)" : "") + " \u00b7 hold silver and use the claim stone to add more";
            m.values = new int[] {Math.round(100f * l.auth / l.acap)};
            m.colours = new int[] {l.offline ? 0xffc03030 : 0xff802020};
            w.meters.add(m);
        }
        Picker p = new Picker(l.id, "Rights for the people in your kin list's group:", KIN_GROUPS);
        p.sel = l.group;
        w.pickers.add(p);
        String[] names = {"Trespassing", "Theft", "Vandalism"};
        for (int i = 0; i < 3; i++) {
            Check c = new Check(l.id, names[i], "land", 1 << i);
            c.on = (l.flags[l.group] & (1 << i)) != 0;
            w.checks.add(c);
        }
        Check h = new Check(l.id, "Use as homestead", "home", 0);
        h.on = l.home;
        h.enabled = !l.home;
        w.checks.add(h);
        version++;
    }

    /** Puts a village member's rights into the village window. */
    void memberWin(Win w, Member m) {
        w.checks.removeIf(c -> c.id == m.id);
        w.buttons.removeIf(b -> b.id == m.id);
        w.labels.removeIf(l -> l.id == m.id);
        String who = m.kin >= 0 && kinName != null ? kinName.apply(m.kin) : null;
        w.labels.add(new Label(m.id, "Rights of " + (who != null ? who : "this member") + (m.admin ? "" : " (only an administrator may change them)")));
        for (int b : MEMBER_ORDER) {
            Check c = new Check(m.id, MEMBER_RIGHTS[b], "perm", 1 << b);
            c.on = (m.perms & (1 << b)) != 0;
            c.enabled = m.admin;
            w.checks.add(c);
        }
        if (m.canKick) {
            Button k = button(m.id, "Revoke citizenship", "kick");
            k.confirm = true;
            w.buttons.add(k);
        }
        version++;
    }
    /** The last stall box made in each window (its owner controls follow it), and the box each control is on. */
    private final Map<Integer, Shop> lastStall = new HashMap<Integer, Shop>(), partOf = new HashMap<Integer, Shop>();
    /** Windows the game keeps but shows only when asked (the village window, as the desktop's Town button). */
    private final java.util.Set<Integer> shut = new java.util.HashSet<Integer>();

    /** The village window's id, or -1 if you have no village. */
    int village() {
        for (int v : villages)
            return v;
        return -1;
    }

    boolean isVillage(int id) {
        return villages.contains(id);
    }

    /** Shows or puts away a window the game keeps. */
    void shut(int id, boolean s) {
        if (s ? shut.add(id) : shut.remove(id))
            version++;
    }

    private static Button button(int id, String text, String msg, Object... args) {
        Button b = new Button(id, text);
        b.msg = msg;
        b.args = args;
        return b;
    }

    /** The window a widget is in (its parent's, its grandparent's...), or null. */
    private Win windowOf(int parent) {
        for (int i = 0, p = parent; i < 12; i++) {
            Win w = wins.get(p);
            if (w != null)
                return w;
            Integer up = tree.get(p);
            if (up == null)
                return null;
            p = up;
        }
        return null;
    }
    Menu menu;
    int version;

    /* ---------------------------------------------------------------- the widgets (called by Client, holding its lock) */

    /** A new widget; `gameui` and `parentType` tell where it goes. Returns true if it's one of these. */
    boolean created(int id, String type, int parent, String parentType, boolean underGameUi, Object[] pargs, Object[] cargs) {
        tree.put(id, parent);
        if (!type.equals("wnd") && !type.equals("npc")) {
            /* something in a window: remembered as unknown until a case below takes it */
            Win in = windowOf(parent);
            if (in != null && !KNOWN.contains(type) && !in.unknown.contains(type) && in.unknown.size() < 10)
                in.unknown.add(type);
        }
        if (type.equals("text") || type.equals("lbl") || type.equals("cpbtn")) {
            /* a stall owner's controls after a stall box: they belong on that box's row, as the desktop draws them */
            Win w = windowOf(parent);
            Shop st = w == null ? null : lastStall.get(w.id);
            if (st != null) {
                Object part;
                if (type.equals("text")) {
                    Input in = new Input(id, cargs.length > 1 && cargs[1] instanceof String ? (String) cargs[1] : "");
                    inputs.put(id, in);
                    part = in;
                } else if (type.equals("lbl")) {
                    Label l = new Label(id, plain(cargs.length > 0 && cargs[0] instanceof String ? (String) cargs[0] : ""));
                    labels.put(id, l);
                    part = l;
                } else {
                    Button b = new Button(id, cargs.length > 1 && cargs[1] instanceof String ? (String) cargs[1] : "Delete pile");
                    b.confirm = true;
                    buttons.put(id, b);
                    part = b;
                }
                st.parts.add(part);
                partOf.put(id, st);
                version++;
                return true;
            }
        } else if (!type.equals("ui/pshopbox")) {
            Win w = windowOf(parent);
            if (w != null)
                lastStall.remove(w.id);
        }
        switch (type) {
            case "npc": {
                /* talking to an NPC: a log of what's said and buttons to answer */
                Win w = new Win(id);
                w.caption = cargs.length > 1 && cargs[1] instanceof String ? (String) cargs[1] : "Talk";
                w.npc = true;
                wins.put(id, w);
                version++;
                return true;
            }
            case "text": {
                Win w = windowOf(parent);
                if (w == null)
                    return false;
                Input in = new Input(id, cargs.length > 1 && cargs[1] instanceof String ? (String) cargs[1] : "");
                inputs.put(id, in);
                w.inputs.add(in);
                parents.put(id, w.id);
                version++;
                return true;
            }
            case "im":
            case "vm": {
                /* a fuel or heat meter */
                Win w = windowOf(parent);
                if (w == null)
                    return false;
                Meter m = new Meter(id);
                if (type.equals("im")) {
                    String bg = cargs.length > 0 ? String.valueOf(cargs[0]) : "";
                    m.name = bg.contains("/") ? bg.substring(bg.lastIndexOf('/') + 1) : bg;
                    meterValues(m, cargs, 1);
                } else {
                    m.name = "";
                    m.vertical = true;
                    m.values = new int[] {cargs.length > 0 ? num(cargs[0]) : 0};
                    m.colours = new int[] {cargs.length > 1 && cargs[1] instanceof Number && cargs.length <= 2 ? num(cargs[1]) : 0xffc0a050};
                }
                meters.put(id, m);
                w.meters.add(m);
                parents.put(id, w.id);
                version++;
                return true;
            }
            case "log": {
                /* a log of text in a window (a record, a register) */
                Win w = windowOf(parent);
                if (w == null)
                    return false;
                logs.put(id, w.id);
                parents.put(id, w.id);
                version++;
                return true;
            }
            case "ui/shopbox":
            case "ui/sellbox":
            case "ui/pshopbox": {
                Win w = windowOf(parent);
                if (w == null) {
                    /* goods in no window we know: shown as a stall of their own */
                    w = wins.get(-parent - 100000);
                    if (w == null) {
                        w = new Win(-parent - 100000);
                        w.caption = "Stall";
                        w.loose = true;
                        wins.put(w.id, w);
                    }
                }
                Shop sh = new Shop(id, type.equals("ui/shopbox") ? "buy" : type.equals("ui/sellbox") ? "sell" : "stall");
                sh.resId = cargs.length > 0 ? num(cargs[0]) : -1;
                if (type.equals("ui/pshopbox")) {
                    /* resource, how many are in it, price, for how many (hay: 322 left, 10 silver for 1) */
                    sh.count = cargs.length > 1 ? num(cargs[1]) : -1;
                    sh.price = cargs.length > 2 ? num(cargs[2]) : 0;
                    sh.per = cargs.length > 3 ? Math.max(1, num(cargs[3])) : 1;
                    describeShop(sh, cargs.length > 4 && cargs[4] instanceof Object[] ? (Object[]) cargs[4] : null);
                } else {
                    sh.price = cargs.length > 1 ? num(cargs[1]) : 0;
                    describeShop(sh, cargs.length > 2 && cargs[2] instanceof Object[] ? (Object[]) cargs[2] : null);
                }
                if (type.equals("ui/pshopbox"))
                    lastStall.put(w.id, sh);
                shops.put(id, sh);
                w.shops.add(sh);
                parents.put(id, w.id);
                version++;
                return true;
            }
            case "spbox": {
                Win w = windowOf(parent);
                if (w == null)
                    return false;
                w.specs.add(new int[] {cargs.length > 0 ? num(cargs[0]) : -1, cargs.length > 2 ? num(cargs[2]) : -1});
                parents.put(id, w.id);
                version++;
                return true;
            }
            case "ui/srv": {
                /* a colony to choose (the tutorial's end): its name, and how many are there */
                Win w = windowOf(parent);
                if (w == null)
                    return false;
                String nm = cargs.length > 1 ? String.valueOf(cargs[1]) : "Colony";
                Button b = new Button(id, nm);
                b.msg = "cl";
                buttons.put(id, b);
                w.buttons.add(b);
                parents.put(id, w.id);
                version++;
                return true;
            }
            case "cpbtn":
            case "btn": {
                Win w = windowOf(parent);
                if (w == null)
                    return false;
                Button b = new Button(id, cargs.length > 1 && cargs[1] instanceof String ? (String) cargs[1] : "OK");
                b.confirm = type.equals("cpbtn");
                buttons.put(id, b);
                w.buttons.add(b);
                parents.put(id, w.id);
                version++;
                return true;
            }
            case "ui/rtext":
            case "lbl": {
                Win w = windowOf(parent);
                if (w == null)
                    return false;
                String lt = "";
                for (Object o : cargs)
                    if (o instanceof String) {
                        lt = (String) o;
                        break;
                    }
                Label l = new Label(id, plain(lt));
                labels.put(id, l);
                w.labels.add(l);
                parents.put(id, w.id);
                version++;
                return true;
            }
            case "sm": {
                List<String> o = new ArrayList<String>();
                for (Object a : cargs)
                    o.add(String.valueOf(a));
                menu = new Menu(id, o);
                return true;
            }
            case "pol": {
                /* your village: its name, authority, and members (tap one for their rights, as the desktop's list) */
                Win w = new Win(id);
                w.caption = "Village";
                String nm = cargs.length > 0 ? String.valueOf(cargs[0]) : "";
                w.labels.add(new Label(-1, nm));
                wins.put(id, w);
                villages.add(id);
                shut.add(id);
                version++;
                return true;
            }
            case "ui/deadbox": {
                /* "Notarius Publicus": colonists who willed you their things; inherit from one */
                Win w = new Win(id);
                w.caption = "Notarius Publicus";
                w.labels.add(new Label(-1, "The following colonists have willed their property to you:"));
                wins.put(id, w);
                deathWins.add(id);
                version++;
                return true;
            }
            case "ui/land": {
                /* a claim: its land, made bigger a tile at a time, bought; rights for kin groups; upkeep */
                Win w = new Win(id);
                w.caption = "Claim";
                Land l = new Land(id);
                l.c1 = cargs.length > 0 && cargs[0] instanceof Coord ? (Coord) cargs[0] : new Coord(0, 0);
                l.c2 = cargs.length > 1 && cargs[1] instanceof Coord ? (Coord) cargs[1] : l.c1;
                l.cc1 = l.c1;
                l.cc2 = l.c2;
                l.home = cargs.length > 2 && num(cargs[2]) != 0;
                lands.put(id, l);
                wins.put(id, w);
                landWin(l);
                return true;
            }
            case "ui/townmemb": {
                /* a village member's rights, under the village window's member list */
                Win w = windowOf(parent);
                if (w == null)
                    return false;
                Member m = new Member(id, cargs.length > 0 ? num(cargs[0]) : -1);
                members.put(id, m);
                parents.put(id, w.id);
                memberWin(w, m);
                return true;
            }
            case "ui/mailbox": {
                /* something sent to you: what, how many, and a Receive button */
                Win w = windowOf(parent);
                if (w == null) {
                    w = new Win(-id);
                    w.caption = "Mail";
                    w.loose = true;
                    w.holder = id;
                    wins.put(-id, w);
                }
                int[] sp = {cargs.length > 0 ? num(cargs[0]) : -1, cargs.length > 1 ? num(cargs[1]) : 0};
                mail.put(id, sp);
                w.specs.add(sp);
                Button b = button(id, "Receive", "recv");
                buttons.put(id, b);
                w.buttons.add(b);
                parents.put(id, w.id);
                version++;
                return true;
            }
            case "wnd": {
                Win w = new Win(id);
                w.caption = cargs.length > 1 && cargs[1] instanceof String ? (String) cargs[1] : null;
                wins.put(id, w);
                return true;
            }
            case "inv": {
                Inv v = new Inv(id);
                if (cargs.length > 0 && cargs[0] instanceof Coord)
                    v.size = (Coord) cargs[0];
                invs.put(id, v);
                Win in = underGameUi ? null : windowOf(parent);
                if (in != null) {
                    in.invs.add(v);
                    parents.put(id, in.id);
                } else if (underGameUi && pargs.length > 0 && "inv".equals(pargs[0]) && !(pargs.length > 1 && pargs[1] instanceof String)
                           && mainInv < 0) {
                    mainInv = id;
                } else {
                    /* an inventory in no window: a second one of yours with a name (a backpack), or what a stack or a
                     * bag holds (opening a stack of bones or lard): shown like a container */
                    Win w = new Win(-id);
                    w.caption = pargs.length > 1 && pargs[1] instanceof String ? (String) pargs[1] : "Contents";
                    w.loose = !(pargs.length > 1 && pargs[1] instanceof String);
                    w.holder = parent;
                    wins.put(-id, w);
                    w.invs.add(v);
                    parents.put(id, -id);
                }
                version++;
                return true;
            }
            case "isbox": {
                Bin b = new Bin(id);
                b.res = cargs.length > 0 ? String.valueOf(cargs[0]) : null;
                b.rem = cargs.length > 1 ? num(cargs[1]) : 0;
                b.av = cargs.length > 2 ? num(cargs[2]) : 0;
                b.bi = cargs.length > 3 ? num(cargs[3]) : 0;
                bins.put(id, b);
                Win w = windowOf(parent);
                if (w != null) {
                    w.bins.add(b);
                    parents.put(id, w.id);
                }
                version++;
                return true;
            }
            case "epry":
                equipory = id;
                version++;
                return true;
            case "item": {
                Item it = new Item(id);
                it.resId = cargs.length > 0 ? num(cargs[0]) : -1;
                Inv v = invs.get(parent);
                if (v != null) {
                    if (pargs.length > 0 && pargs[0] instanceof Coord)
                        it.slot = (Coord) pargs[0];
                    v.items.add(it);
                } else if (parent == equipory && equipory >= 0) {
                    int[] eq = new int[pargs.length];
                    for (int i = 0; i < pargs.length; i++)
                        eq[i] = num(pargs[i]);
                    it.eq = eq;
                } else if (underGameUi && pargs.length > 0 && "hand".equals(pargs[0])) {
                    hand = id;
                } else {
                    return false; /* an item somewhere else (a recipe, a trade): not shown */
                }
                items.put(id, it);
                parents.put(id, parent);
                version++;
                return true;
            }
            default:
                return false;
        }
    }

    /** A message to a widget; returns true if this was about one of these (then the screen should look again). */
    boolean message(int id, String name, Object[] args) {
        Land ld = lands.get(id);
        if (ld != null) {
            if (name.equals("upd") && args.length > 1 && args[0] instanceof Coord && args[1] instanceof Coord) {
                ld.c1 = ld.cc1 = (Coord) args[0];
                ld.c2 = ld.cc2 = (Coord) args[1];
            } else if (name.equals("shared") && args.length > 1) {
                int g = num(args[0]);
                if (g >= 0 && g < 8)
                    ld.flags[g] = num(args[1]);
            } else if (name.equals("auth") && args.length > 3) {
                ld.auth = num(args[0]);
                ld.acap = num(args[1]);
                ld.drain = num(args[2]);
                ld.offline = num(args[3]) != 0;
            } else {
                return false;
            }
            landWin(ld);
            return true;
        }
        Member mb = members.get(id);
        if (mb != null) {
            if (name.equals("perm") && args.length > 0)
                mb.perms = num(args[0]);
            else if (name.equals("adm") && args.length > 0) {
                mb.admin = (num(args[0]) & 1) != 0;
                mb.canKick = (num(args[0]) & 2) != 0;
            } else
                return false;
            Integer p = parents.get(id);
            if (p != null && wins.get(p) != null)
                memberWin(wins.get(p), mb);
            return true;
        }
        if (villages.contains(id) && wins.get(id) != null) {
            Win w = wins.get(id);
            if (name.equals("auth") && args.length > 3) {
                int auth = num(args[0]), cap = num(args[1]), drain = num(args[2]);
                boolean off = num(args[3]) != 0;
                w.meters.removeIf(m -> m.id == -2);
                Meter m = new Meter(-2);
                m.name = "Authority " + auth + "/" + cap + " \u00b7 drain " + drain + (off ? " (offline)" : "");
                m.values = new int[] {cap > 0 ? Math.round(100f * auth / cap) : 0};
                m.colours = new int[] {off ? 0xffc03030 : 0xff802020};
                w.meters.add(m);
            } else if (name.equals("add") && args.length > 0) {
                Button b = button(id, "", "sel", num(args[0]));
                b.kin = num(args[0]);
                w.buttons.add(b);
            } else if (name.equals("rm") && args.length > 0) {
                int k = num(args[0]);
                w.buttons.removeIf(b -> b.kin == k);
            } else {
                return false;
            }
            version++;
            return true;
        }
        if (deathWins.contains(id) && wins.get(id) != null && name.equals("add") && args.length > 0) {
            String who = String.valueOf(args[0]);
            Button b = button(id, "Inherit from " + who, "ch", who);
            b.confirm = true;
            wins.get(id).buttons.add(b);
            version++;
            return true;
        }
        if (mail.containsKey(id) && name.equals("num") && args.length > 0) {
            mail.get(id)[1] = num(args[0]);
            version++;
            return true;
        }
        if (menu != null && id == menu.id) {
            if (name.equals("cancel") || name.equals("act"))
                menu = null;
            return true;
        }
        Item it = items.get(id);
        if (it != null) {
            switch (name) {
                case "num":
                    it.num = args.length > 0 ? num(args[0]) : -1;
                    break;
                case "chres":
                    it.resId = args.length > 0 ? num(args[0]) : it.resId;
                    break;
                case "meter":
                    it.meter = args.length > 0 ? num(args[0]) : -1;
                    break;
                case "tt":
                    describe(it, args, names);
                    break;
                default:
                    return false;
            }
            version++;
            return true;
        }
        Win nw = wins.get(id);
        if (nw != null && nw.npc) {
            if (name.equals("log") && args.length > 0) {
                nw.lines.add(String.valueOf(args[0]));
                while (nw.lines.size() > 200)
                    nw.lines.remove(0);
            } else if (name.equals("btns")) {
                nw.choices.clear();
                for (Object a : args)
                    nw.choices.add(String.valueOf(a));
            } else {
                return false;
            }
            version++;
            return true;
        }
        Integer lw = logs.get(id);
        if (lw != null && name.equals("apnd") && args.length > 0) {
            Win w = wins.get(lw);
            if (w != null) {
                w.lines.add(String.valueOf(args[0]));
                while (w.lines.size() > 500)
                    w.lines.remove(0);
            }
            version++;
            return true;
        }
        Input inp = inputs.get(id);
        if (inp != null) {
            if (name.equals("settext") && args.length > 0) {
                inp.text = String.valueOf(args[0]);
                version++;
            }
            return true;
        }
        Meter mt = meters.get(id);
        if (mt != null) {
            if (name.equals("set")) {
                if (mt.vertical) {
                    mt.values = new int[] {args.length > 0 ? num(args[0]) : 0};
                    if (args.length > 1 && args[1] instanceof Number)
                        mt.colours = new int[] {num(args[1])};
                } else {
                    meterValues(mt, args, 0);
                }
            } else if (name.equals("col") && mt.vertical && args.length > 0) {
                mt.colours = new int[] {num(args[0])};
            } else if (name.equals("tt") && args.length > 0 && args[0] instanceof String) {
                mt.name = (String) args[0];
            } else {
                return false;
            }
            version++;
            return true;
        }
        Shop sh = shops.get(id);
        if (sh != null) {
            switch (name) {
                case "res":
                    sh.resId = args.length > 0 ? num(args[0]) : -1;
                    if (sh.resId < 0) {
                        sh.name = null;
                        sh.info = Collections.emptyList();
                        sh.purity = -1;
                    }
                    break;
                case "tt":
                    describeShop(sh, args);
                    break;
                case "cost":
                    sh.price = args.length > 0 ? num(args[0]) : 0;
                    sh.per = args.length > 1 ? Math.max(1, num(args[1])) : 1;
                    break;
                case "n":
                    sh.count = args.length > 0 ? num(args[0]) : -1;
                    break;
                default:
                    return false;
            }
            version++;
            return true;
        }
        Label lb = labels.get(id);
        if (lb != null && args.length > 0 && args[0] instanceof String) {
            lb.text = plain((String) args[0]);
            version++;
            return true;
        }
        Button bt = buttons.get(id);
        if (bt != null && name.equals("tip") && partOf.containsKey(id)) {
            /* "Delete all items in this pile.": said shortly on the button */
            String tip = args.length > 0 ? String.valueOf(args[0]) : "";
            bt.text = tip.toLowerCase(java.util.Locale.ROOT).startsWith("delete") ? "Delete pile" : tip;
            version++;
            return true;
        }
        if (bt != null && name.equals("ch") && args.length > 0) {
            bt.text = String.valueOf(args[0]);
            version++;
            return true;
        }
        Inv v = invs.get(id);
        if (v != null && name.equals("sz") && args.length > 0 && args[0] instanceof Coord) {
            v.size = (Coord) args[0];
            version++;
            return true;
        }
        Bin b = bins.get(id);
        if (b != null && name.equals("chnum") && args.length > 2) {
            b.rem = num(args[0]);
            b.av = num(args[1]);
            b.bi = num(args[2]);
            version++;
            return true;
        }
        Win w = wins.get(id);
        if (w != null && name.equals("pack"))
            return false;
        return false;
    }

    /** A widget went away; returns true if it was one of these. */
    boolean destroyed(int id) {
        tree.remove(id);
        lands.remove(id);
        Member gone = members.remove(id);
        if (gone != null) {
            Integer p = parents.remove(id);
            Win w = p == null ? null : wins.get(p);
            if (w != null) {
                w.checks.removeIf(c -> c.id == id);
                w.buttons.removeIf(b -> b.id == id);
                w.labels.removeIf(l -> l.id == id);
            }
            version++;
            return true;
        }
        Shop owner = partOf.remove(id);
        if (owner != null) {
            Object o = inputs.remove(id);
            if (o == null)
                o = labels.remove(id);
            if (o == null)
                o = buttons.remove(id);
            owner.parts.remove(o);
            version++;
            return true;
        }
        lastStall.remove(id);
        villages.remove(id);
        shut.remove(id);
        deathWins.remove(id);
        int[] ml = mail.remove(id);
        if (ml != null) {
            Integer p = parents.get(id);
            Win w = p == null ? null : wins.get(p);
            if (w != null)
                w.specs.remove(ml);
            if (wins.containsKey(-id) && wins.get(-id).holder == id) {
                wins.remove(-id);
                parents.remove(id);
                buttons.remove(id);
                version++;
                return true;
            }
        }
        if (menu != null && id == menu.id) {
            menu = null;
            return true;
        }
        boolean was = false;
        if (logs.remove(id) != null)
            parents.remove(id);
        Button bt = buttons.remove(id);
        Label lb = labels.remove(id);
        Shop shp = shops.remove(id);
        Meter mtr = meters.remove(id);
        Input inr = inputs.remove(id);
        if (bt != null || lb != null || shp != null || mtr != null || inr != null) {
            Integer p = parents.remove(id);
            Win w = p == null ? null : wins.get(p);
            if (w != null) {
                w.buttons.remove(bt);
                w.labels.remove(lb);
                w.shops.remove(shp);
                w.meters.remove(mtr);
                w.inputs.remove(inr);
            }
            was = true;
        }
        Item it = items.remove(id);
        if (it != null) {
            Integer p = parents.remove(id);
            Inv v = p == null ? null : invs.get(p);
            if (v != null)
                v.items.remove(it);
            if (id == hand)
                hand = -1;
            was = true;
        }
        Inv v = invs.remove(id);
        if (v != null) {
            for (Item i : v.items) {
                items.remove(i.id);
                parents.remove(i.id);
            }
            Integer p = parents.remove(id);
            Win w = p == null ? null : wins.get(p);
            if (w != null)
                w.invs.remove(v);
            if (wins.containsKey(-id))
                wins.remove(-id);
            if (id == mainInv)
                mainInv = -1;
            was = true;
        }
        Bin b = bins.remove(id);
        if (b != null) {
            Integer p = parents.remove(id);
            Win w = p == null ? null : wins.get(p);
            if (w != null)
                w.bins.remove(b);
            was = true;
        }
        Win w = wins.remove(id);
        if (w != null)
            was = true;
        if (wins.remove(-id - 100000) != null)
            was = true;
        if (id == equipory) {
            equipory = -1;
            for (java.util.Iterator<Item> i = items.values().iterator(); i.hasNext();) {
                Item x = i.next();
                if (x.eq != null) {
                    parents.remove(x.id);
                    i.remove();
                }
            }
            was = true;
        }
        if (was)
            version++;
        return was;
    }

    /** The item's description: lists of [resource id, values...] and plain strings. Its name is the first text value. */
    static void describe(Item it, Object[] tt) {
        describe(it, tt, null);
    }

    static void describe(Item it, Object[] tt, Names names) {
        double[] al = names == null ? null : alchemy(tt, names, 0);
        it.alchemy = al;
        it.purity = al == null ? -1 : al[0];
        String name = null;
        List<String> info = new ArrayList<String>();
        it.uses = -1;
        it.amount = -1;
        it.contents = null;
        Map<String, Integer> bon = new java.util.LinkedHashMap<String, Integer>();
        it.bonuses = bon;
        it.slots = -1;
        it.slotted = Collections.emptyList();
        it.gildMin = it.gildMax = it.slotMin = it.slotMax = -1;
        it.gildKinds = Collections.emptyList();
        for (Object o : tt) {
            if (o instanceof Object[]) {
                Object[] a = (Object[]) o;
                String rn = names != null && a.length > 0 && a[0] instanceof Number ? names.name(((Number) a[0]).intValue()) : null;
                if (rn != null && rn.equals("ui/tt/uses")) {
                    it.uses = a.length > 1 ? num(a[1]) : -1;
                    continue;
                }
                if (rn != null && rn.equals("ui/tt/dattr")) {
                    bonuses(a, 1, bon);
                    continue;
                }
                if (rn != null && rn.equals("ui/tt/slots")) {
                    /* slots: how many, gilding difficulty (hundredths), the kinds that suit it, a number, then each
                     * slot's (index, resource, its description) */
                    try {
                        int i = 1;
                        it.slots = num(a[i++]);
                        it.gildMin = num(a[i++]) / 100.0;
                        it.gildMax = num(a[i++]) / 100.0;
                        List<String> kinds = new ArrayList<String>();
                        while (i < a.length && a[i] instanceof String)
                            kinds.add((String) a[i++]);
                        it.gildKinds = kinds;
                        i++;
                        List<Slotted> sl = new ArrayList<Slotted>();
                        while (i + 2 < a.length) {
                            i++;
                            int res = num(a[i++]);
                            Object[] sub = a[i] instanceof Object[] ? (Object[]) a[i] : new Object[0];
                            i++;
                            sl.add(new Slotted(res, bonusesIn(sub, names)));
                        }
                        it.slotted = sl;
                    } catch (RuntimeException e) {
                        /* a shape we don't know: shown as no slots */
                    }
                    continue;
                }
                if (rn != null && rn.equals("ui/tt/slot")) {
                    /* can go into a slot: difficulty (hundredths), kinds, then its bonuses' description */
                    int i = 1;
                    it.slotMin = a.length > i ? num(a[i++]) / 100.0 : -1;
                    it.slotMax = a.length > i ? num(a[i++]) / 100.0 : -1;
                    while (i < a.length && a[i] instanceof String)
                        i++;
                    if (i < a.length && a[i] instanceof Object[])
                        bon.putAll(bonusesIn((Object[]) a[i], names));
                    continue;
                }
                if (rn != null && rn.equals("ui/tt/amount")) {
                    it.amount = a.length > 1 ? num(a[1]) : -1;
                    continue;
                }
                if (rn != null && rn.equals("ui/tt/cont")) {
                    /* what it holds: its own description inside (a bucket's water, so many litres) */
                    if (a.length > 1 && a[1] instanceof Object[]) {
                        Item in = new Item(-1);
                        describe(in, (Object[]) a[1], names);
                        it.contents = in.name != null ? in.name : !in.info.isEmpty() ? in.info.get(0) : null;
                        if (in.amount >= 0 && it.amount < 0)
                            it.amount = in.amount;
                        if (in.purity >= 0 && it.purity < 0) {
                            it.purity = in.purity;
                            it.alchemy = in.alchemy;
                        }
                    }
                    continue;
                }
                if (rn != null && (rn.equals("ui/tt/curio") || rn.startsWith("ui/tt/alch") || rn.equals("ui/tt/gobble") || rn.equals("ui/tt/gobble2")
                                   || rn.equals("ui/tt/food")))
                    continue; /* numbers and codes ("natp", "thread"): not words to show as lines */
                if (rn != null) {
                    /* what made this part of the description: "ui/tt/cn" is a name of its own (a named item), "ui/tt/defn"
                     * the item's usual name (its resource's), "ui/tt/adhoc" a line of text; others carry numbers */
                    /* "ui/tt/defn": the item's usual name (its resource's). Everything else with words is a line about it:
                     * on the live server "ui/tt/cn" carries "Weight: 0.60 kg", not a name */
                    if (!rn.equals("ui/tt/defn")) {
                        for (int i = 1; i < a.length; i++)
                            if (a[i] instanceof String && !((String) a[i]).isEmpty() && ((String) a[i]).indexOf('/') < 0 && info.size() < 8) {
                                info.add((String) a[i]);
                                break;
                            }
                    }
                    continue;
                }
                for (int i = 1; i < a.length; i++) {
                    if (a[i] instanceof String && !((String) a[i]).isEmpty()) {
                        String str = (String) a[i];
                        /* a name starts with a capital; short lower-case words are codes (an inspiration's "natp") */
                        if (name == null && Character.isUpperCase(str.charAt(0)))
                            name = str;
                        else if (info.size() < 8 && str.indexOf('/') < 0 && (str.indexOf(' ') >= 0 || Character.isUpperCase(str.charAt(0))))
                            info.add(str);
                        break;
                    }
                }
            } else if (o instanceof String) {
                /* a bare line ("1st degree", "Thermal: 8") */
                if (info.size() < 8 && !((String) o).isEmpty())
                    info.add((String) o);
            }
        }
        it.name = name;
        it.info = info;
    }

    /**
     * An item's four elements from its description: the part made by "ui/tt/alch2" (four fractions) or "ui/tt/alch"
     * (four numbers, ten-thousandths),
     * its own or that of what it holds (a bucket's water), as the desktop's WItem finds it. Null if none.
     */
    static double[] alchemy(Object[] tt, Names names, int depth) {
        if (depth > 4)
            return null;
        for (Object o : tt) {
            if (!(o instanceof Object[]))
                continue;
            Object[] a = (Object[]) o;
            String nm = a.length >= 5 && a[0] instanceof Number ? names.name(((Number) a[0]).intValue()) : null;
            if ("ui/tt/alch".equals(nm) || "ui/tt/alch2".equals(nm)) {
                /* "alch2" (the live server's) sends fractions (floats); the older "alch" ten-thousandths */
                double[] r = new double[4];
                for (int i = 0; i < 4; i++) {
                    Object v = a[i + 1];
                    r[i] = !(v instanceof Number) ? 0 : (v instanceof Float || v instanceof Double) ? ((Number) v).doubleValue()
                                                                                                   : ((Number) v).doubleValue() / 10000.0;
                }
                return r;
            }
        }
        /* inside: lists within lists (what a container holds) */
        for (Object o : tt) {
            if (!(o instanceof Object[]))
                continue;
            Object[] a = (Object[]) o;
            for (Object x : a)
                if (x instanceof Object[]) {
                    double[] r = alchemy((Object[]) x, names, depth + 1);
                    if (r != null)
                        return r;
                }
        }
        return null;
    }

    static int num(Object o) {
        return o instanceof Number ? ((Number) o).intValue() : -1;
    }

    /* ---------------------------------------------------------------- reading */

    Inv inv(int id) {
        return invs.get(id);
    }

    Item item(int id) {
        return items.get(id);
    }

    Bin bin(int id) {
        return bins.get(id);
    }

    Win window(int id) {
        return wins.get(id);
    }

    Integer parentOf(int id) {
        return parents.get(id);
    }

    boolean isWindow(int id) {
        return wins.containsKey(id);
    }

    /** Which inventory an item is in (-1 if none). */
    int invOf(int item) {
        Integer p = parents.get(item);
        return p != null && invs.containsKey(p) ? p : -1;
    }

    View view() {
        Inv main = mainInv >= 0 ? copy(invs.get(mainInv)) : null;
        List<Win> ws = new ArrayList<Win>();
        for (Win w : wins.values()) {
            if (shut.contains(w.id))
                continue;
            if (w.invs.isEmpty() && w.bins.isEmpty() && w.buttons.isEmpty() && w.shops.isEmpty() && w.lines.isEmpty() && w.choices.isEmpty()
                && !w.npc && w.unknown.isEmpty() && w.labels.isEmpty() && w.inputs.isEmpty() && w.specs.isEmpty() && w.checks.isEmpty())
                continue;
            Win c = new Win(w.id);
            c.caption = w.caption;
            c.loose = w.loose;
            for (Button b : w.buttons) {
                Button nb = new Button(b.id, b.text);
                nb.confirm = b.confirm;
                nb.msg = b.msg;
                nb.args = b.args;
                nb.kin = b.kin;
                nb.local = b.local;
                if (b.kin >= 0 && kinName != null) {
                    String kn = kinName.apply(b.kin);
                    nb.text = kn != null ? kn : "(someone not in your kin list)";
                }
                c.buttons.add(nb);
            }
            for (int[] sp : w.specs)
                c.specs.add(sp.clone());
            for (Check x : w.checks)
                c.checks.add(x.copy());
            for (Picker x : w.pickers) {
                Picker np = new Picker(x.id, x.text, x.options);
                np.sel = x.sel;
                c.pickers.add(np);
            }
            for (Label l : w.labels)
                c.labels.add(new Label(l.id, l.text));
            for (Shop x : w.shops)
                c.shops.add(x.copy());
            for (Meter x : w.meters)
                c.meters.add(x.copy());
            for (Input x : w.inputs)
                c.inputs.add(new Input(x.id, x.text));
            c.holder = w.holder;
            c.lines.addAll(w.lines);
            c.choices.addAll(w.choices);
            c.npc = w.npc;
            c.unknown.addAll(w.unknown);
            for (Inv v : w.invs)
                c.invs.add(copy(v));
            for (Bin b : w.bins) {
                Bin x = new Bin(b.id);
                x.res = b.res;
                x.rem = b.rem;
                x.av = b.av;
                x.bi = b.bi;
                c.bins.add(x);
            }
            ws.add(c);
        }
        Item h = hand >= 0 && items.get(hand) != null ? items.get(hand).copy() : null;
        Map<Integer, Item> eq = new java.util.TreeMap<Integer, Item>();
        for (Item i : items.values())
            if (i.eq != null)
                for (int s : i.eq)
                    eq.put(s, i.copy());
        return new View(main, Collections.unmodifiableList(ws), h, Collections.unmodifiableMap(eq), equipory >= 0, version);
    }

    static Inv copy(Inv v) {
        if (v == null)
            return null;
        Inv c = new Inv(v.id);
        c.size = v.size;
        for (Item i : v.items)
            c.items.add(i.copy());
        return c;
    }
}
