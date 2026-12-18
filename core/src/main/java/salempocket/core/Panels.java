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
            return c;
        }
    }

    /** An inventory: a grid of squares with items in some. */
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

        Win(int id) {
            this.id = id;
        }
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
    Menu menu;
    int version;

    /* ---------------------------------------------------------------- the widgets (called by Client, holding its lock) */

    /** A new widget; `gameui` and `parentType` tell where it goes. Returns true if it's one of these. */
    boolean created(int id, String type, int parent, String parentType, boolean underGameUi, Object[] pargs, Object[] cargs) {
        switch (type) {
            case "sm": {
                List<String> o = new ArrayList<String>();
                for (Object a : cargs)
                    o.add(String.valueOf(a));
                menu = new Menu(id, o);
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
                if (underGameUi && pargs.length > 0 && "inv".equals(pargs[0])) {
                    if (pargs.length > 1 && pargs[1] instanceof String) {
                        /* a second inventory of yours with a name (a backpack): shown like a container */
                        Win w = new Win(-id);
                        w.caption = (String) pargs[1];
                        wins.put(-id, w);
                        w.invs.add(v);
                        parents.put(id, -id);
                    } else {
                        mainInv = id;
                    }
                } else {
                    Win w = wins.get(parent);
                    if (w != null) {
                        w.invs.add(v);
                        parents.put(id, parent);
                    }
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
                Win w = wins.get(parent);
                if (w != null) {
                    w.bins.add(b);
                    parents.put(id, parent);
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
                    describe(it, args);
                    break;
                default:
                    return false;
            }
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
        if (menu != null && id == menu.id) {
            menu = null;
            return true;
        }
        boolean was = false;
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
        String name = null;
        List<String> info = new ArrayList<String>();
        for (Object o : tt) {
            if (o instanceof Object[]) {
                Object[] a = (Object[]) o;
                for (int i = 1; i < a.length; i++) {
                    if (a[i] instanceof String && !((String) a[i]).isEmpty()) {
                        if (name == null)
                            name = (String) a[i];
                        else if (info.size() < 8)
                            info.add((String) a[i]);
                        break;
                    }
                }
            } else if (o instanceof String) {
                if (name == null)
                    name = (String) o;
                else if (info.size() < 8)
                    info.add((String) o);
            }
        }
        it.name = name;
        it.info = info;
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
            if (w.invs.isEmpty() && w.bins.isEmpty())
                continue;
            Win c = new Win(w.id);
            c.caption = w.caption;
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
