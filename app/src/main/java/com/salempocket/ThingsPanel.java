package com.salempocket;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import salempocket.core.Client;
import salempocket.core.Coord;
import salempocket.core.Panels;

/**
 * Your things, made for fingers. A row of tabs: your inventory, every window that's open (your backpack, a chest, a
 * stack of things, a cart...), and your equipment. Tap an item to select it: a bar of what you can do with it shows
 * underneath (pick up, its menu, move it across, move all like it, open, drop). Double-tap moves it across at once;
 * long-press picks it up. With something on your cursor, tap any square or slot to put it there.
 */
final class ThingsPanel extends LinearLayout implements ItemGrid.Listener {
    interface Listener {
        void closePanel();

        void hint(String s);
    }

    /** Equipment slot of the backpack. */
    static final int BACK = 14;

    private final Listener listener;
    private final LinearLayout tabs, body, actions;
    private final HorizontalScrollView tabScroll, actionScroll;
    private final TextView selName;
    private Client client;
    private Panels.View view;
    /** The open tab: "inv", "equ", or "win:" and a window's id. */
    String tab = "inv";
    private int selected = -1;
    private final List<Integer> knownWindows = new ArrayList<Integer>();

    ThingsPanel(Context ctx, Listener l) {
        super(ctx);
        listener = l;
        setOrientation(VERTICAL);
        try {
            ItemGrid.sort = Math.max(0, Math.min(ItemGrid.SORTS.length - 1, ctx.getSharedPreferences("view", Context.MODE_PRIVATE).getInt("sort", 0)));
        } catch (RuntimeException e) {
            ItemGrid.sort = 0;
        }
        setBackground(Ui.box(ctx, Ui.alpha(Ui.PANEL, 248), Ui.LINE, 16));
        setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 8), Ui.dp(ctx, 10), Ui.dp(ctx, 8));

        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        tabScroll = new HorizontalScrollView(ctx);
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabs = new LinearLayout(ctx);
        tabs.setOrientation(HORIZONTAL);
        tabScroll.addView(tabs);
        top.addView(tabScroll, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        Button close = Ui.button(ctx, "\u2715", false);
        close.setTextSize(16);
        close.setPadding(0, 0, 0, 0);
        close.setOnClickListener(v -> listener.closePanel());
        LayoutParams cp = new LayoutParams(Ui.dp(ctx, 44), Ui.dp(ctx, 44));
        cp.setMargins(Ui.dp(ctx, 6), 0, 0, 0);
        top.addView(close, cp);
        addView(top);

        ScrollView sc = new ScrollView(ctx);
        body = new LinearLayout(ctx);
        body.setOrientation(VERTICAL);
        body.setPadding(0, Ui.dp(ctx, 6), 0, Ui.dp(ctx, 6));
        sc.addView(body);
        addView(sc, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));

        /* the selected item and what to do with it */
        selName = Ui.label(ctx, "", 13, Ui.TEXT, true);
        selName.setPadding(Ui.dp(ctx, 2), Ui.dp(ctx, 6), 0, Ui.dp(ctx, 4));
        selName.setSingleLine(true);
        addView(selName);
        actionScroll = new HorizontalScrollView(ctx);
        actionScroll.setHorizontalScrollBarEnabled(false);
        actions = new LinearLayout(ctx);
        actions.setOrientation(HORIZONTAL);
        actionScroll.addView(actions);
        addView(actionScroll, new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(ctx, 50)));
    }

    /** Shows a window's tab (when it has just opened). */
    void showWindow(int id) {
        tab = "win:" + id;
        selected = -1;
    }

    void show(Client c, Panels.View v) {
        if (v != null) {
            /* a window gone from the game: if it opens again, it shows again */
            java.util.Set<Integer> now = new java.util.HashSet<Integer>();
            for (Panels.Win w : v.windows)
                now.add(w.id);
            hidden.retainAll(now);
        }
        client = c;
        view = v;
        /* windows that have just opened get their tab shown */
        for (Panels.Win w : v.windows)
            if (!knownWindows.contains(w.id)) {
                knownWindows.add(w.id);
                tab = "win:" + w.id;
                selected = -1;
            }
        List<Integer> open = new ArrayList<Integer>();
        for (Panels.Win w : v.windows)
            open.add(w.id);
        knownWindows.retainAll(open);
        if (tab.startsWith("win:") && !open.contains(Integer.parseInt(tab.substring(4))))
            tab = "inv";
        if (find(selected) == null && selected >= 0)
            deselect();
        tabs();
        body();
        actions();
    }

    /* ---------------------------------------------------------------- tabs */

    private void tabs() {
        tabs.removeAllViews();
        tab("inv", "Inventory" + count(view.inventory));
        for (Panels.Win w : view.windows) {
            if (question(w) || hidden.contains(w.id))
                continue; /* asked as a dialog instead, or closed here */
            int n = 0;
            for (Panels.Inv i : w.invs)
                n += i.items.size();
            tab("win:" + w.id, caption(w) + (w.invs.isEmpty() ? "" : " (" + n + ")") + "  \u2715");
        }
        if (view.hasEquipment)
            tab("equ", "Equipment");
    }

    /** A window that only asks something (text and buttons): shown as a dialog, not a tab. */
    static boolean question(Panels.Win w) {
        /* text, a few buttons, boxes to type in, things with counts (the ledger, a trade order, a question) */
        return w.checks.isEmpty() && w.pickers.isEmpty() && w.invs.isEmpty() && w.bins.isEmpty() && w.shops.isEmpty() && !w.npc && w.unknown.isEmpty() && w.buttons.size() <= 4
               && w.meters.isEmpty() && (!w.buttons.isEmpty() || !w.inputs.isEmpty() || !w.labels.isEmpty() || !w.specs.isEmpty());
    }

    private static String count(Panels.Inv i) {
        return i == null ? "" : " (" + i.items.size() + ")";
    }

    static String caption(Panels.Win w) {
        return w.caption == null || w.caption.isEmpty() ? "Container" : w.caption;
    }

    private void tab(final String key, String label) {
        boolean on = key.equals(tab);
        Button b = Ui.button(getContext(), label, on);
        b.setTextSize(13);
        b.setPadding(Ui.dp(getContext(), 12), 0, Ui.dp(getContext(), 12), 0);
        b.setOnClickListener(v -> {
            /* a window's tab, already open: a second tap on it (its ✕) closes the window */
            if (key.equals(tab) && key.startsWith("win:")) {
                Panels.Win w = window(Integer.parseInt(key.substring(4)));
                if (w != null) {
                    closeWindow(w);
                    return;
                }
            }
            tab = key;
            deselect();
            show(client, view);
        });
        if (key.startsWith("win:"))
            b.setOnLongClickListener(v -> {
                Panels.Win w = window(Integer.parseInt(key.substring(4)));
                if (w != null)
                    closeWindow(w);
                return true;
            });
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(getContext(), 40));
        lp.setMargins(0, 0, Ui.dp(getContext(), 6), 0);
        tabs.addView(b, lp);
    }

    /* ---------------------------------------------------------------- the open tab */

    private void body() {
        body.removeAllViews();
        Context ctx = getContext();
        boolean holding = view.hand != null;
        if (tab.equals("inv")) {
            if (view.inventory == null) {
                body.addView(Ui.label(ctx, "Your inventory hasn't arrived yet.", 13, Ui.TEXT2, false));
                return;
            }
            grid(view.inventory, holding);
            LinearLayout row = row();
            row.addView(sortButton());
            Panels.Item pack = view.equipment.get(BACK);
            Panels.Win bw = backpackWindow();
            if (pack != null && (bw == null || hidden.contains(bw.id)))
                row.addView(small("Open backpack", v -> {
                    if (bw != null) {
                        hidden.remove(bw.id);
                        tab = "win:" + bw.id;
                        show(client, view);
                    } else {
                        client.open(pack);
                    }
                }));
            if (row.getChildCount() > 0)
                body.addView(row);
        } else if (tab.equals("equ")) {
            equipment(holding);
        } else {
            Panels.Win w = window(Integer.parseInt(tab.substring(4)));
            if (w == null)
                return;
            for (Panels.Inv inv : w.invs)
                grid(inv, holding);
            for (Panels.Bin b : w.bins)
                bin(b, holding);
            if (!w.meters.isEmpty())
                meters(w);
            if (!w.shops.isEmpty())
                shops(w, holding);
            if (!w.lines.isEmpty()) {
                /* what's said, or a record's lines: the latest at the bottom */
                StringBuilder t = new StringBuilder();
                for (int i = Math.max(0, w.lines.size() - 60); i < w.lines.size(); i++)
                    t.append(t.length() > 0 ? "\n" : "").append(w.lines.get(i));
                TextView tv = Ui.label(ctx, t.toString(), 14, Ui.TEXT, false);
                tv.setTextIsSelectable(true);
                tv.setPadding(0, Ui.dp(ctx, 4), 0, Ui.dp(ctx, 8));
                body.addView(tv);
            }
            for (int i = 0; i < w.choices.size(); i++) {
                final int k = i;
                Button b = Ui.button(ctx, w.choices.get(i), true);
                b.setTextSize(14);
                b.setAllCaps(false);
                b.setOnClickListener(v -> client.answer(w, k));
                LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                lp.setMargins(0, Ui.dp(ctx, 4), 0, 0);
                body.addView(b, lp);
            }
            if (!w.unknown.isEmpty() && w.invs.isEmpty() && w.shops.isEmpty() && w.lines.isEmpty() && w.choices.isEmpty())
                body.addView(Ui.label(ctx, "This window has things the app can't show yet (" + String.join(", ", w.unknown)
                                           + "). It's noted in the log.", 12, Ui.TEXT2, false));
            for (Panels.Label l : w.labels)
                if (l.text != null && !l.text.isEmpty())
                    body.addView(Ui.label(ctx, l.text, 13, Ui.TEXT, false));
            for (final Panels.Picker pk : w.pickers) {
                body.addView(Ui.label(ctx, pk.text, 12, Ui.TEXT2, true));
                HorizontalScrollView hs = new HorizontalScrollView(ctx);
                hs.setHorizontalScrollBarEnabled(false);
                LinearLayout pr = new LinearLayout(ctx);
                pr.setOrientation(HORIZONTAL);
                for (int i = 0; i < pk.options.length; i++) {
                    final int k = i;
                    Button ob = Ui.button(ctx, pk.options[i], i == pk.sel);
                    ob.setTextSize(12);
                    ob.setAllCaps(false);
                    ob.setOnClickListener(v -> client.pick(pk, k));
                    LayoutParams op = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(ctx, 38));
                    op.setMargins(0, 0, Ui.dp(ctx, 4), 0);
                    pr.addView(ob, op);
                }
                hs.addView(pr);
                body.addView(hs);
            }
            for (final Panels.Check ck : w.checks) {
                android.widget.CheckBox cb = new android.widget.CheckBox(ctx);
                cb.setText(ck.text);
                cb.setTextColor(ck.enabled ? Ui.TEXT : Ui.TEXT2);
                cb.setChecked(ck.on);
                cb.setEnabled(ck.enabled);
                cb.setOnClickListener(v -> client.toggle(ck));
                body.addView(cb);
            }
            LinearLayout row = row();
            if (!w.specs.isEmpty())
                body.addView(specRow(ctx, client, w.specs));
            /* a claim's Extend buttons, laid out as a compass; its other buttons in a row */
            java.util.Map<String, Panels.Button> compass = new java.util.HashMap<String, Panels.Button>();
            List<Panels.Button> rest = new ArrayList<Panels.Button>();
            for (Panels.Button b : w.buttons)
                if (b.local != null && "nesw".contains(b.local) && b.local.length() == 1)
                    compass.put(b.local, b);
                else
                    rest.add(b);
            if (compass.size() == 4) {
                body.addView(Ui.label(ctx, "Make the claim bigger (the yellow area on the ground):", 12, Ui.TEXT2, true));
                String[][] grid = {{null, "n", null}, {"w", null, "e"}, {null, "s", null}};
                for (String[] gr : grid) {
                    LinearLayout cr = new LinearLayout(ctx);
                    cr.setOrientation(HORIZONTAL);
                    for (String k : gr) {
                        if (k == null) {
                            cr.addView(new View(ctx), new LayoutParams(0, Ui.dp(ctx, 40), 1));
                            continue;
                        }
                        final Panels.Button cb = compass.get(k);
                        Button bb = Ui.button(ctx, cb.text.replace("Extend ", "").substring(0, 1).toUpperCase(Locale.ROOT) + cb.text.replace("Extend ", "").substring(1), false);
                        bb.setTextSize(13);
                        bb.setAllCaps(false);
                        bb.setOnClickListener(v -> client.press(cb));
                        LayoutParams lp = new LayoutParams(0, Ui.dp(ctx, 40), 1);
                        lp.setMargins(Ui.dp(ctx, 2), Ui.dp(ctx, 2), Ui.dp(ctx, 2), Ui.dp(ctx, 2));
                        cr.addView(bb, lp);
                    }
                    body.addView(cr);
                }
                for (final Panels.Button b : rest)
                    row.addView(small(b.text, v -> pressConfirmed(ctx, client, b)));
            } else if (w.buttons.size() <= 3) {
                for (final Panels.Button b : w.buttons)
                    row.addView(small(b.text, v -> pressConfirmed(ctx, client, b)));
            } else {
                /* many (a stall's Purge per row): one under the other, beside the line of text before each if there is one */
                for (int i = 0; i < w.buttons.size(); i++) {
                    final Panels.Button b = w.buttons.get(i);
                    Button bb = Ui.button(ctx, b.text, false);
                    bb.setTextSize(13);
                    bb.setAllCaps(false);
                    bb.setOnClickListener(v -> pressConfirmed(ctx, client, b));
                    LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(ctx, 40));
                    lp.setMargins(0, Ui.dp(ctx, 3), 0, 0);
                    body.addView(bb, lp);
                }
            }
            if (!w.invs.isEmpty())
                row.addView(sortButton());
            if (!w.invs.isEmpty())
                row.addView(small("Take everything", v -> {
                    for (Panels.Inv i : w.invs)
                        client.transferAll(i.id);
                }));
            row.addView(small("Close", v -> closeWindow(w)));
            body.addView(row);
        }
    }

    /** A stall's goods, a row each: the picture, name, price and stock, and what you can do. */
    private void shops(Panels.Win w, boolean holding) {
        Context ctx = getContext();
        String lastKind = null;
        for (final Panels.Shop sh : w.shops) {
            if (!sh.kind.equals(lastKind)) {
                lastKind = sh.kind;
                body.addView(Ui.label(ctx, sh.kind.equals("sell") ? "Buys from you" : sh.kind.equals("buy") ? "For sale" : "Stall", 12, Ui.TEXT2, true));
            }
            LinearLayout r = new LinearLayout(ctx);
            r.setOrientation(HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(0, Ui.dp(ctx, 3), 0, Ui.dp(ctx, 3));
            r.addView(new Pic(ctx, sh.resId >= 0 ? Icons.of(client, sh.resId) : null), new LayoutParams(Ui.dp(ctx, 40), Ui.dp(ctx, 40)));
            String name = sh.name != null ? sh.name : sh.resId >= 0 ? Icons.pretty(client.world.resName(sh.resId)) : "(empty)";
            StringBuilder t = new StringBuilder(name);
            if (sh.purity >= 0)
                t.append(" \u00b7 ").append(ItemGrid.purity(sh.purity));
            t.append('\n');
            if (sh.price > 0)
                t.append(sh.per > 1 ? sh.per + " for " : "").append(sh.price).append(" silver");
            else if (sh.kind.equals("stall"))
                t.append("no price set");
            if (sh.count >= 0)
                t.append(" \u00b7 ").append(sh.count).append(" left");
            TextView tv = Ui.label(ctx, t.toString(), 13, Ui.TEXT, false);
            tv.setPadding(Ui.dp(ctx, 8), 0, Ui.dp(ctx, 4), 0);
            r.addView(tv, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
            if (sh.kind.equals("buy") || (sh.kind.equals("stall") && sh.price > 0 && sh.resId >= 0))
                r.addView(small("Buy", v -> client.buy(sh)));
            if (sh.kind.equals("stall")) {
                if (holding)
                    r.addView(small("Put in", v -> client.shopPut(sh)));
                else if (sh.resId >= 0)
                    r.addView(small("Take", v -> client.shopTake(sh)));
            }
            LinearLayout card = new LinearLayout(ctx);
            card.setOrientation(VERTICAL);
            card.setBackground(Ui.box(ctx, Ui.FIELD, Ui.LINE, 10));
            card.setPadding(Ui.dp(ctx, 8), Ui.dp(ctx, 6), Ui.dp(ctx, 8), Ui.dp(ctx, 6));
            card.addView(r);
            if (!sh.parts.isEmpty())
                card.addView(ownerRow(sh));
            LayoutParams cp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            cp.setMargins(0, Ui.dp(ctx, 3), 0, Ui.dp(ctx, 3));
            body.addView(card, cp);
        }
    }

    /** Your own stall's controls for a box, as on the desktop's row: two boxes with 'for' between, and Delete pile. */
    private View ownerRow(Panels.Shop sh) {
        Context ctx = getContext();
        LinearLayout r = new LinearLayout(ctx);
        r.setOrientation(HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(ctx, 4), 0, 0);
        r.addView(Ui.label(ctx, "Price ", 13, Ui.TEXT2, false));
        int boxes = 0;
        for (Object o : sh.parts) {
            if (o instanceof Panels.Input) {
                final Panels.Input in = (Panels.Input) o;
                final android.widget.EditText e = new android.widget.EditText(ctx);
                e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
                e.setSingleLine(true);
                e.setText(in.text);
                e.setTextSize(14);
                e.setTextColor(Ui.TEXT);
                e.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
                e.setOnEditorActionListener((v, a, k) -> {
                    client.submit(in, e.getText().toString().trim());
                    return false;
                });
                e.setOnFocusChangeListener((v, f) -> {
                    if (!f && !e.getText().toString().trim().equals(in.text))
                        client.submit(in, e.getText().toString().trim());
                });
                e.setBackground(Ui.box(ctx, Ui.BG, Ui.LINE, 6));
                e.setPadding(Ui.dp(ctx, 6), 0, Ui.dp(ctx, 6), 0);
                r.addView(e, new LayoutParams(Ui.dp(ctx, 64), Ui.dp(ctx, 38)));
                boxes++;
            } else if (o instanceof Panels.Label) {
                TextView t = Ui.label(ctx, " " + ((Panels.Label) o).text + " ", 13, Ui.TEXT, false);
                r.addView(t);
            }
        }
        r.addView(new View(ctx), new LayoutParams(0, 1, 1));
        for (Object o : sh.parts)
            if (o instanceof Panels.Button) {
                final Panels.Button b = (Panels.Button) o;
                r.addView(small(b.text, v -> pressConfirmed(ctx, client, b)));
            }
        return r;
    }

    /** Presses a button, asking first if the game wants it confirmed (Purge, Abandon). */
    static void pressConfirmed(Context ctx, Client c, Panels.Button b) {
        if (!b.confirm) {
            c.press(b);
            return;
        }
        new android.app.AlertDialog.Builder(ctx).setTitle(b.text).setMessage("Are you sure?").setPositiveButton(b.text, (d, w) -> c.press(b))
            .setNegativeButton("No", null).show();
    }

    /** A row of things with counts (what a quest wants or gives). */
    static LinearLayout specRow(Context ctx, Client c, List<int[]> specs) {
        LinearLayout r = new LinearLayout(ctx);
        r.setOrientation(HORIZONTAL);
        r.setPadding(0, Ui.dp(ctx, 4), 0, Ui.dp(ctx, 4));
        for (int[] sp : specs) {
            android.widget.FrameLayout cell = new android.widget.FrameLayout(ctx);
            cell.addView(new Pic(ctx, sp[0] >= 0 ? Icons.of(c, sp[0]) : null));
            if (sp[1] >= 0) {
                TextView n = Ui.label(ctx, String.valueOf(sp[1]), 11, Ui.TEXT, true);
                n.setShadowLayer(3, 0, 0, 0xff000000);
                cell.addView(n, new android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                                                                           android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.RIGHT));
            }
            final int rid = sp[0];
            cell.setOnClickListener(v -> android.widget.Toast.makeText(ctx, Icons.name(c.world.resName(rid)), android.widget.Toast.LENGTH_SHORT).show());
            LayoutParams lp = new LayoutParams(Ui.dp(ctx, 44), Ui.dp(ctx, 44));
            lp.setMargins(0, 0, Ui.dp(ctx, 6), 0);
            r.addView(cell, lp);
        }
        return r;
    }

    /** Chooses how the items are laid out on screen (the game's squares stay as they are). */
    private Button sortButton() {
        return small("Sort: " + ItemGrid.SORTS[ItemGrid.sort], v -> {
            ItemGrid.sort = (ItemGrid.sort + 1) % ItemGrid.SORTS.length;
            try {
                getContext().getSharedPreferences("view", Context.MODE_PRIVATE).edit().putInt("sort", ItemGrid.sort).apply();
            } catch (RuntimeException e) {
                /* not kept: fine */
            }
            show(client, view);
        });
    }

    /** Windows closed here (a backpack's, a stack's): not shown until they open again. */
    private final java.util.Set<Integer> hidden = new java.util.HashSet<Integer>();

    private void closeWindow(Panels.Win w) {
        client.close(w);
        hidden.add(w.id);
        if (tab.equals("win:" + w.id))
            tab = "inv";
        deselect();
        show(client, view);
    }

    /** A window's meters (a stove's fuel): a bar each, with its percent. */
    private void meters(Panels.Win w) {
        Context ctx = getContext();
        for (Panels.Meter m : w.meters) {
            for (int i = 0; i < m.values.length; i++) {
                LinearLayout r = new LinearLayout(ctx);
                r.setOrientation(HORIZONTAL);
                r.setGravity(Gravity.CENTER_VERTICAL);
                r.setPadding(0, Ui.dp(ctx, 3), 0, Ui.dp(ctx, 3));
                String nm = m.name == null || m.name.isEmpty() ? "Fuel" : Icons.pretty(m.name);
                TextView l = Ui.label(ctx, nm, 13, Ui.TEXT2, true);
                r.addView(l, new LayoutParams(Ui.dp(ctx, 80), LayoutParams.WRAP_CONTENT));
                final int pct = Math.max(0, Math.min(100, m.values[i]));
                final int col = m.colours.length > i && (m.colours[i] >>> 24) != 0 ? m.colours[i] : 0xffc0a050;
                android.view.View bar = new android.view.View(ctx) {
                    final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                    final RectF rr = new RectF();

                    @Override
                    protected void onDraw(Canvas c) {
                        float d = getResources().getDisplayMetrics().density;
                        p.setColor(0xff0f151c);
                        rr.set(0, 0, getWidth(), getHeight());
                        c.drawRoundRect(rr, 4 * d, 4 * d, p);
                        p.setColor(col | 0xff000000);
                        rr.set(0, 0, getWidth() * pct / 100f, getHeight());
                        c.drawRoundRect(rr, 4 * d, 4 * d, p);
                    }
                };
                r.addView(bar, new LayoutParams(0, Ui.dp(ctx, 14), 1));
                TextView v = Ui.label(ctx, pct + "%", 13, Ui.TEXT, true);
                v.setPadding(Ui.dp(ctx, 8), 0, 0, 0);
                r.addView(v);
                body.addView(r);
            }
        }
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(getContext());
        r.setOrientation(HORIZONTAL);
        r.setPadding(0, Ui.dp(getContext(), 8), 0, 0);
        return r;
    }

    private Panels.Win window(int id) {
        for (Panels.Win w : view.windows)
            if (w.id == id)
                return w;
        return null;
    }

    private Panels.Win backpackWindow() {
        for (Panels.Win w : view.windows)
            if (w.caption != null && w.caption.toLowerCase(Locale.ROOT).contains("pack"))
                return w;
        return null;
    }

    private void grid(Panels.Inv inv, boolean holding) {
        ItemGrid g = new ItemGrid(getContext(), this);
        g.set(client, inv, holding);
        g.selected = selected;
        body.addView(g, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    private void bin(final Panels.Bin b, boolean holding) {
        Context ctx = getContext();
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(ctx, 6), 0, Ui.dp(ctx, 6));
        row.addView(new Pic(ctx, Icons.of(b.res)), new LayoutParams(Ui.dp(ctx, 40), Ui.dp(ctx, 40)));
        TextView t = Ui.label(ctx, Icons.name(b.res) + "\n" + b.rem + " / " + b.av + " / " + b.bi, 13, Ui.TEXT, false);
        t.setPadding(Ui.dp(ctx, 8), 0, Ui.dp(ctx, 4), 0);
        row.addView(t, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        row.addView(small(holding ? "Put" : "Take", v -> {
            if (view != null && view.hand != null)
                client.binPut(b);
            else
                client.binTake(b);
        }));
        row.addView(small("In", v -> client.binMove(b, 1, 1)));
        row.addView(small("Out", v -> client.binMove(b, -1, 1)));
        body.addView(row);
    }

    private Button small(String s, View.OnClickListener l) {
        Button b = Ui.button(getContext(), s, false);
        b.setTextSize(13);
        b.setPadding(Ui.dp(getContext(), 12), 0, Ui.dp(getContext(), 12), 0);
        b.setOnClickListener(l);
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(getContext(), 42));
        lp.setMargins(0, 0, Ui.dp(getContext(), 6), 0);
        b.setLayoutParams(lp);
        return b;
    }

    private void equipment(boolean holding) {
        Context ctx = getContext();
        List<Integer> slots = new ArrayList<Integer>();
        for (int i = 0; i < 16; i++)
            if (Panels.SLOTS[i] != null)
                slots.add(i);
        for (int i = 0; i < slots.size(); i += 2) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(HORIZONTAL);
            for (int k = i; k < Math.min(i + 2, slots.size()); k++)
                row.addView(slot(slots.get(k), view.equipment.get(slots.get(k)), holding), new LayoutParams(0, Ui.dp(ctx, 56), 1));
            body.addView(row);
        }
        /* what all you wear gives (the artifice bonuses), added up as the desktop's equipment tooltip does */
        java.util.Map<Integer, Panels.Item> worn = new java.util.LinkedHashMap<Integer, Panels.Item>();
        for (Panels.Item it : view.equipment.values())
            worn.put(it.id, it);
        java.util.Map<String, Integer> total = totalBonuses(worn.values());
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(VERTICAL);
        card.setBackground(Ui.box(ctx, Ui.FIELD, Ui.LINE, 8));
        card.setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 6), Ui.dp(ctx, 10), Ui.dp(ctx, 8));
        card.addView(Ui.label(ctx, "Bonuses from what you wear", 13, Ui.TEXT2, true));
        if (total.isEmpty()) {
            card.addView(Ui.label(ctx, "None. (Tap a piece of clothing, then \u201cSlots & bonuses\u201d, to see its slots.)", 12, Ui.TEXT2, false));
        } else {
            StringBuilder bt = new StringBuilder();
            bonusLines(bt, total, "");
            card.addView(Ui.label(ctx, bt.toString().trim(), 13, Ui.TEXT, false));
        }
        LayoutParams cdp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        cdp.setMargins(Ui.dp(ctx, 2), Ui.dp(ctx, 8), Ui.dp(ctx, 2), 0);
        body.addView(card, cdp);
        if (holding) {
            Button any = Ui.button(ctx, "Wear what you're holding", true);
            any.setOnClickListener(x -> client.equip(-1));
            LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(ctx, 46));
            lp.setMargins(0, Ui.dp(ctx, 8), 0, 0);
            body.addView(any, lp);
        }
    }

    private View slot(final int n, final Panels.Item it, final boolean holding) {
        Context ctx = getContext();
        LinearLayout cell = new LinearLayout(ctx);
        cell.setOrientation(HORIZONTAL);
        cell.setGravity(Gravity.CENTER_VERTICAL);
        cell.setPadding(Ui.dp(ctx, 4), Ui.dp(ctx, 2), Ui.dp(ctx, 4), Ui.dp(ctx, 2));
        boolean sel = it != null && it.id == selected;
        cell.setBackground(Ui.box(ctx, sel ? Ui.alpha(Ui.ACCENT, 70) : Ui.FIELD, sel ? Ui.ACCENT : holding ? Ui.alpha(Ui.ACCENT, 90) : Ui.LINE, 6));
        cell.addView(new Pic(ctx, it == null ? null : Icons.of(client, it.resId)), new LayoutParams(Ui.dp(ctx, 42), Ui.dp(ctx, 42)));
        TextView t = Ui.label(ctx, Panels.slotName(n) + "\n" + (it == null ? "\u2014" : Icons.name(client, it)), 11, it == null ? Ui.TEXT2 : Ui.TEXT, false);
        t.setPadding(Ui.dp(ctx, 6), 0, 0, 0);
        t.setMaxLines(2);
        cell.addView(t, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        cell.setOnClickListener(x -> {
            if (view != null && view.hand != null)
                client.equip(n);
            else if (it != null)
                select(it);
        });
        if (it != null)
            cell.setOnLongClickListener(x -> {
                client.take(it);
                return true;
            });
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setPadding(Ui.dp(ctx, 2), Ui.dp(ctx, 2), Ui.dp(ctx, 2), Ui.dp(ctx, 2));
        wrap.addView(cell, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        return wrap;
    }

    /* ---------------------------------------------------------------- selecting and acting */

    private void select(Panels.Item it) {
        selected = selected == it.id ? -1 : it.id;
        options = null;
        if (selected >= 0 && view.hand == null) {
            /* ask the game what can be done with it (eat, study, split...): shown as buttons below */
            optionsFor = selected;
            client.peekMenu(it);
        } else {
            optionsFor = -1;
            client.closePeeked();
        }
        show(client, view);
    }

    /** The selected item's own options from the game, once they come; null while asked for or if none. */
    private List<String> options;
    private int optionsFor = -1;

    /** The game answered with the options of an item's menu. */
    void itemOptions(int item, List<String> opts) {
        if (item != optionsFor || item != selected) {
            client.closePeeked();
            return;
        }
        options = opts;
        actions();
    }

    /** Leaving: the item's menu that was asked for is closed in the game. */
    void deselect() {
        if (selected >= 0 || optionsFor >= 0) {
            selected = -1;
            optionsFor = -1;
            options = null;
            if (client != null)
                client.closePeeked();
        }
    }

    /** The selected item as it is now, or null. */
    private Panels.Item find(int id) {
        if (id < 0 || view == null)
            return null;
        List<Panels.Inv> invs = new ArrayList<Panels.Inv>();
        if (view.inventory != null)
            invs.add(view.inventory);
        for (Panels.Win w : view.windows)
            invs.addAll(w.invs);
        for (Panels.Inv i : invs)
            for (Panels.Item it : i.items)
                if (it.id == id)
                    return it;
        for (Panels.Item it : view.equipment.values())
            if (it.id == id)
                return it;
        return null;
    }

    /** Whether something looks like it opens into a window of its own (a stack, a sack, a basket). */
    static boolean opens(String name, String res) {
        String s = ((name == null ? "" : name) + " " + (res == null ? "" : res)).toLowerCase(Locale.ROOT);
        for (String w : new String[] {"stack", "bundle", "sack", "basket", "pack", "box", "bag", "pouch", "chest", "bucket", "creel"})
            if (s.contains(w))
                return true;
        return false;
    }

    private void actions() {
        actions.removeAllViews();
        final Panels.Item it = find(selected);
        boolean holding = view.hand != null;
        if (it == null && !holding && client.cursor() != null) {
            selName.setText("Tap the item to " + GameActivity.cursorName(client.cursor()) + " (the gluttony fork: the food to feast on).");
            selName.setTextColor(Ui.ACCENT);
            selName.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            return;
        }
        if (it == null) {
            selName.setText(holding ? "Holding " + Icons.name(client, view.hand) + ": tap a square or slot to put it there."
                                    : "Tap an item to see what you can do with it. Double-tap moves it across; hold it to pick it up.");
            selName.setTextColor(Ui.TEXT2);
            selName.setTypeface(android.graphics.Typeface.DEFAULT);
            return;
        }
        String name = Icons.name(client, it);
        StringBuilder t = new StringBuilder(name);
        if (it.num >= 0)
            t.append(" \u00d7 ").append(it.num);
        if (it.purity >= 0)
            t.append(" \u00b7 Purity ").append(ItemGrid.purity(it.purity));
        if (it.uses >= 0)
            t.append(" \u00b7 ").append(it.uses).append(it.uses == 1 ? " use left" : " uses left");
        if (it.contents != null)
            t.append(" \u00b7 Holds ").append(it.contents);
        for (String i : it.info)
            t.append(" \u00b7 ").append(i);
        if (it.slots >= 0)
            t.append(" \u00b7 ").append(it.slotted.size()).append(" of ").append(it.slots).append(it.slots == 1 ? " slot" : " slots").append(" filled");
        selName.setText(t.toString());
        selName.setTextColor(Ui.TEXT);
        selName.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        boolean inContainer = !tab.equals("inv") && !tab.equals("equ");
        boolean anyOther = !view.windows.isEmpty() || it.eq != null;
        if (it.slots >= 0 || !it.bonuses.isEmpty() || it.slotMin >= 0)
            act(it.slots >= 0 ? "Slots & bonuses" : "Bonuses", false, () -> details(getContext(), client, it));
        if (holding)
            act("Use " + Icons.name(client, view.hand) + " on it", true, () -> client.useHeldOn(it));
        /* the game's own options for it, as buttons: Eat, Drink, Study, Split, Open... */
        if (options != null) {
            for (int i = 0; i < options.size(); i++) {
                final int k = i;
                act(options.get(i), true, () -> client.choosePeeked(k), true);
            }
        } else if (!holding && optionsFor == it.id) {
            act("\u2026", false, () -> {
            });
        }
        /* a stack (bones, lard: a count on it) opens into its own little inventory too */
        if ((opens(name, client.world.resName(it.resId)) || it.num > 1) && (options == null || !hasOpen(options)))
            act("Open", !holding, () -> client.open(it));
        if (anyOther)
            act(it.eq != null ? "Take off" : inContainer ? "Take" : "Move across", !holding && !opens(name, null), () -> client.transfer(it));
        if (anyOther && it.eq == null)
            act(inContainer ? "Take all like this" : "Move all like this", false, () -> client.transferAllLike(it));
        if (!holding)
            act("Pick up", false, () -> client.take(it));
        if (it.eq == null) {
            act("Drop", false, () -> client.drop(it));
            act("Drop all like this", false, () -> client.dropAllLike(it));
        }
    }

    /** What the desktop's tooltip shows of clothing: its slots and what's in them, gilding, and the bonuses. */
    static void details(Context ctx, Client c, Panels.Item it) {
        StringBuilder t = new StringBuilder();
        if (it.slots >= 0) {
            t.append("Slots: ").append(it.slotted.size()).append(" of ").append(it.slots).append(" filled\n");
            if (it.gildMin >= 0)
                t.append("Gilding difficulty: ").append(range(it.gildMin, it.gildMax)).append('\n');
            if (!it.gildKinds.isEmpty())
                t.append("Suits: ").append(proficiencies(it.gildKinds)).append('\n');
            for (Panels.Slotted sl : it.slotted) {
                t.append("\n\u25c6 ").append(Icons.name(c.world.resName(sl.resId))).append('\n');
                bonusLines(t, sl.bonuses, "    ");
            }
            if (it.slotted.size() < it.slots)
                t.append("\n").append(it.slots - it.slotted.size()).append(it.slots - it.slotted.size() == 1 ? " empty slot" : " empty slots").append('\n');
        }
        if (it.slotMin >= 0)
            t.append("Can be slotted into clothing \u00b7 difficulty ").append(range(it.slotMin, it.slotMax)).append('\n');
        if (!it.bonuses.isEmpty()) {
            t.append(it.slots >= 0 ? "\nIts own bonuses:\n" : "Bonuses:\n");
            bonusLines(t, it.bonuses, "    ");
        }
        java.util.Map<String, Integer> total = totalBonuses(java.util.Collections.singletonList(it));
        if (it.slots >= 0 && !total.isEmpty() && !it.slotted.isEmpty()) {
            t.append("\nAltogether:\n");
            bonusLines(t, total, "    ");
        }
        new android.app.AlertDialog.Builder(ctx).setTitle(Icons.name(c, it)).setMessage(t.toString().trim()).setPositiveButton("OK", null).show();
    }

    private static String range(double a, double b) {
        int x = (int) Math.round(a * 100), y = (int) Math.round(b * 100);
        return x == y ? String.valueOf(x) : x + " to " + y;
    }

    private static String proficiencies(List<String> codes) {
        StringBuilder b = new StringBuilder();
        for (String k : codes)
            b.append(b.length() > 0 ? ", " : "").append(Client.proficiencyName(k));
        return b.toString();
    }

    private static void bonusLines(StringBuilder t, java.util.Map<String, Integer> m, String indent) {
        for (java.util.Map.Entry<String, Integer> e : m.entrySet())
            t.append(indent).append(e.getKey()).append(": ").append(e.getValue() >= 0 ? "+" : "").append(e.getValue()).append('\n');
    }

    /** Bonuses of items and what's slotted into them, added up. */
    static java.util.Map<String, Integer> totalBonuses(java.util.Collection<Panels.Item> items) {
        java.util.Map<String, Integer> m = new java.util.TreeMap<String, Integer>();
        for (Panels.Item it : items) {
            for (java.util.Map.Entry<String, Integer> e : it.bonuses.entrySet())
                m.merge(e.getKey(), e.getValue(), Integer::sum);
            for (Panels.Slotted sl : it.slotted)
                for (java.util.Map.Entry<String, Integer> e : sl.bonuses.entrySet())
                    m.merge(e.getKey(), e.getValue(), Integer::sum);
        }
        return m;
    }

    private static boolean hasOpen(List<String> o) {
        for (String s : o)
            if (s.toLowerCase(Locale.ROOT).contains("open"))
                return true;
        return false;
    }

    private void act(String label, boolean primary, final Runnable r) {
        act(label, primary, r, false);
    }

    /** A button of the action bar; `option` for one of the item's own options (which answers its open menu). */
    private void act(String label, boolean primary, final Runnable r, final boolean option) {
        Button b = Ui.button(getContext(), label, primary);
        b.setTextSize(13);
        b.setPadding(Ui.dp(getContext(), 14), 0, Ui.dp(getContext(), 14), 0);
        b.setOnClickListener(v -> {
            /* the item's menu, open in the game while it's selected, is closed first (or answered) */
            if (!option && optionsFor >= 0)
                client.closePeeked();
            r.run();
            selected = -1;
            optionsFor = -1;
            options = null;
            show(client, view);
        });
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(getContext(), 46));
        lp.setMargins(0, Ui.dp(getContext(), 2), Ui.dp(getContext(), 6), 0);
        actions.addView(b, lp);
    }

    /* ---------------------------------------------------------------- the squares */

    @Override
    public void tapped(Panels.Inv inv, Coord square, Panels.Item item) {
        if (client == null || view == null)
            return;
        if (view.hand != null) {
            /* sorted on screen: the square tapped isn't the game's; put it on the item there, or in a free square */
            Coord real = ItemGrid.sort == 0 ? square : item != null ? item.slot : inv.free();
            if (real != null)
                client.place(inv.id, real);
        } else if (item != null && client.cursor() != null) {
            /* an action waiting for its target (the gluttony fork, a tool's use): the item is it */
            client.take(item);
        } else if (item != null)
            select(item);
        else if (selected >= 0) {
            deselect();
            show(client, view);
        }
    }

    @Override
    public void held(Panels.Inv inv, Panels.Item item) {
        if (client == null || view == null)
            return;
        if (view.hand != null)
            client.useHeldOn(item);
        else
            client.take(item);
    }

    @Override
    public void doubled(Panels.Inv inv, Panels.Item item) {
        if (client == null || view == null)
            return;
        if (opens(Icons.name(client, item), client.world.resName(item.resId)) && view.hand == null)
            client.open(item);
        else
            client.transfer(item);
        selected = -1;
    }

    /** A small picture (an item's), or an empty square. */
    static final class Pic extends View {
        private final Bitmap b;
        private final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG), bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Pic(Context c, Bitmap b) {
            super(c);
            this.b = b;
            bg.setColor(0xff0f151c);
        }

        @Override
        protected void onDraw(Canvas c) {
            float d = getResources().getDisplayMetrics().density;
            r.set(0, 0, getWidth(), getHeight());
            c.drawRoundRect(r, 4 * d, 4 * d, bg);
            if (b != null) {
                r.set(2 * d, 2 * d, getWidth() - 2 * d, getHeight() - 2 * d);
                c.drawBitmap(b, null, r, p);
            }
        }
    }
}
