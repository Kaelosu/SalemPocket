package com.salempocket;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import salempocket.core.Client;
import salempocket.core.Coord;
import salempocket.core.Panels;

/**
 * Your things, in a panel over the map: your inventory, each open container (with its stockpiles), and your
 * equipment. Tap an item to pick it up onto your cursor; with something held, tap a square or a slot to put it
 * there; long-press an item for everything else (its own menu, moving it across, using the held item on it).
 */
final class ThingsPanel extends LinearLayout implements ItemGrid.Listener {
    interface Listener {
        void closePanel();

        void hint(String s);
    }

    private final Listener listener;
    private final LinearLayout body;
    private final TextView hint;
    private Client client;
    private Panels.View view;

    ThingsPanel(Context ctx, Listener l) {
        super(ctx);
        listener = l;
        setOrientation(VERTICAL);
        setBackground(Ui.box(ctx, Ui.alpha(Ui.PANEL, 245), Ui.LINE, 14));
        setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 8), Ui.dp(ctx, 12), Ui.dp(ctx, 10));
        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = Ui.label(ctx, "Your things", 17, Ui.TEXT, true);
        top.addView(title, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        top.addView(small("Close", v -> listener.closePanel()));
        addView(top);
        hint = Ui.label(ctx, "", 12, Ui.TEXT2, false);
        hint.setPadding(0, Ui.dp(ctx, 4), 0, Ui.dp(ctx, 6));
        addView(hint);
        ScrollView sc = new ScrollView(ctx);
        body = new LinearLayout(ctx);
        body.setOrientation(VERTICAL);
        sc.addView(body);
        addView(sc, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
    }

    void show(Client c, Panels.View v) {
        client = c;
        view = v;
        Context ctx = getContext();
        boolean holding = v.hand != null;
        hint.setText(holding ? "Holding " + Icons.name(c, v.hand) + ": tap a square or a slot to put it there; long-press an item to use it on that."
                             : "Tap an item to pick it up; long-press it for its menu and more.");
        body.removeAllViews();
        if (v.inventory != null) {
            section("Inventory", null);
            grid(v.inventory, holding);
        } else {
            body.addView(Ui.label(ctx, "Your inventory hasn't arrived yet.", 13, Ui.TEXT2, false));
        }
        for (final Panels.Win w : v.windows) {
            section(w.caption == null ? "Container" : w.caption, w.id >= 0 ? w : null);
            for (Panels.Inv inv : w.invs)
                grid(inv, holding);
            for (Panels.Bin b : w.bins)
                bin(b, holding);
        }
        if (v.hasEquipment)
            equipment(v, holding);
    }

    private void section(String name, final Panels.Win closeable) {
        Context ctx = getContext();
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(ctx, 10), 0, Ui.dp(ctx, 4));
        TextView t = Ui.label(ctx, name, 14, Ui.ACCENT, true);
        row.addView(t, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        if (closeable != null)
            row.addView(small("Close", x -> client.close(closeable)));
        body.addView(row);
    }

    private void grid(Panels.Inv inv, boolean holding) {
        ItemGrid g = new ItemGrid(getContext(), this);
        g.set(client, inv, holding);
        body.addView(g, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    private void bin(final Panels.Bin b, boolean holding) {
        Context ctx = getContext();
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(ctx, 4), 0, Ui.dp(ctx, 4));
        row.addView(new Pic(ctx, Icons.of(b.res)), new LayoutParams(Ui.dp(ctx, 36), Ui.dp(ctx, 36)));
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
        b.setPadding(Ui.dp(getContext(), 10), 0, Ui.dp(getContext(), 10), 0);
        b.setOnClickListener(l);
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(getContext(), 36));
        lp.setMargins(Ui.dp(getContext(), 4), 0, 0, 0);
        b.setLayoutParams(lp);
        return b;
    }

    private void equipment(Panels.View v, boolean holding) {
        Context ctx = getContext();
        section("Equipment", null);
        List<Integer> slots = new ArrayList<Integer>();
        for (int i = 0; i < 16; i++)
            if (Panels.SLOTS[i] != null)
                slots.add(i);
        for (int i = 0; i < slots.size(); i += 2) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(HORIZONTAL);
            for (int k = i; k < Math.min(i + 2, slots.size()); k++)
                row.addView(slot(slots.get(k), v.equipment.get(slots.get(k)), holding), new LayoutParams(0, Ui.dp(ctx, 48), 1));
            body.addView(row);
        }
        if (holding) {
            Button any = Ui.button(ctx, "Equip what you're holding", true);
            any.setOnClickListener(x -> client.equip(-1));
            LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(ctx, 44));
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
        cell.setBackground(Ui.box(ctx, Ui.FIELD, holding ? Ui.alpha(Ui.ACCENT, 90) : Ui.LINE, 6));
        cell.addView(new Pic(ctx, it == null ? null : Icons.of(client, it.resId)), new LayoutParams(Ui.dp(ctx, 36), Ui.dp(ctx, 36)));
        TextView t = Ui.label(ctx, Panels.slotName(n) + "\n" + (it == null ? "\u2014" : Icons.name(client, it)), 11, it == null ? Ui.TEXT2 : Ui.TEXT, false);
        t.setPadding(Ui.dp(ctx, 6), 0, 0, 0);
        t.setSingleLine(false);
        t.setMaxLines(2);
        cell.addView(t, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        cell.setOnClickListener(x -> {
            if (view != null && view.hand != null)
                client.equip(n);
            else if (it != null)
                client.take(it);
        });
        if (it != null)
            cell.setOnLongClickListener(x -> {
                actions(it);
                return true;
            });
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setPadding(Ui.dp(ctx, 2), Ui.dp(ctx, 2), Ui.dp(ctx, 2), Ui.dp(ctx, 2));
        wrap.addView(cell, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        return wrap;
    }

    /* ---------------------------------------------------------------- the squares */

    @Override
    public void tapped(Panels.Inv inv, Coord square, Panels.Item item) {
        if (client == null || view == null)
            return;
        if (view.hand != null)
            client.place(inv.id, square);
        else if (item != null)
            client.take(item);
    }

    @Override
    public void held(Panels.Inv inv, Panels.Item item) {
        actions(item);
    }

    /** Everything you can do with an item, in a list. */
    private void actions(final Panels.Item it) {
        if (client == null)
            return;
        final List<String> labels = new ArrayList<String>();
        final List<Runnable> acts = new ArrayList<Runnable>();
        labels.add("Its menu (eat, open, split\u2026)");
        acts.add(() -> client.itemMenu(it));
        if (view != null && view.hand != null) {
            labels.add("Use " + Icons.name(client, view.hand) + " on it");
            acts.add(() -> client.useHeldOn(it));
        } else {
            labels.add("Pick it up");
            acts.add(() -> client.take(it));
        }
        if (view != null && !view.windows.isEmpty() || it.eq != null) {
            labels.add(it.eq != null ? "Take it off, into your inventory" : "Move it across (inventory \u21c4 container)");
            acts.add(() -> client.transfer(it));
        }
        StringBuilder title = new StringBuilder(Icons.name(client, it));
        if (it.num >= 0)
            title.append(" \u00d7 ").append(it.num);
        String info = it.info.isEmpty() ? null : String.join("\n", it.info);
        AlertDialog.Builder b = new AlertDialog.Builder(getContext()).setTitle(title.toString());
        if (info != null)
            listener.hint(info.replace('\n', ' '));
        b.setItems(labels.toArray(new String[0]), (d, w) -> acts.get(w).run());
        b.setNegativeButton("Cancel", null);
        b.show();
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
