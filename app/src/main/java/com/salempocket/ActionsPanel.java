package com.salempocket;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.view.Gravity;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import salempocket.core.Client;
import salempocket.core.Res;
import salempocket.core.World;

/**
 * The game's action menu (the desktop's grid of buttons: Adventure, Build, Craft, Combat...), as big tiles with the
 * game's icons. Categories open into their actions; tapping an action uses it, and closes the panel so you can aim
 * it if it needs aiming. Long-press for its description. The actions you used last are kept at the top.
 */
final class ActionsPanel extends LinearLayout {
    interface Listener {
        void closeActions();

        void used(String name);

        /** The favourites changed: the bar on screen is made again. */
        void favouritesChanged();
    }

    private final Listener listener;
    private final LinearLayout body, recentRow;
    private final TextView path;
    private final Button back;
    private Client client;
    /** The open category (its resource name), or null for the top. */
    private String at;
    private final List<String> trail = new ArrayList<String>();

    ActionsPanel(Context ctx, Listener l) {
        super(ctx);
        listener = l;
        setOrientation(VERTICAL);
        setBackground(Ui.box(ctx, Ui.alpha(Ui.PANEL, 248), Ui.LINE, 16));
        setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 8), Ui.dp(ctx, 10), Ui.dp(ctx, 8));
        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        back = Ui.button(ctx, "\u2039", false);
        back.setTextSize(20);
        back.setPadding(0, 0, 0, 0);
        back.setOnClickListener(v -> up());
        top.addView(back, new LayoutParams(Ui.dp(ctx, 44), Ui.dp(ctx, 44)));
        path = Ui.label(ctx, "Actions", 17, Ui.TEXT, true);
        path.setPadding(Ui.dp(ctx, 10), 0, 0, 0);
        path.setSingleLine(true);
        top.addView(path, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        Button close = Ui.button(ctx, "\u2715", false);
        close.setTextSize(16);
        close.setPadding(0, 0, 0, 0);
        close.setOnClickListener(v -> listener.closeActions());
        top.addView(close, new LayoutParams(Ui.dp(ctx, 44), Ui.dp(ctx, 44)));
        addView(top);
        HorizontalScrollView rs = new HorizontalScrollView(ctx);
        rs.setHorizontalScrollBarEnabled(false);
        recentRow = new LinearLayout(ctx);
        recentRow.setOrientation(HORIZONTAL);
        rs.addView(recentRow);
        LayoutParams rp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        rp.setMargins(0, Ui.dp(ctx, 6), 0, Ui.dp(ctx, 2));
        addView(rs, rp);
        ScrollView sc = new ScrollView(ctx);
        body = new LinearLayout(ctx);
        body.setOrientation(VERTICAL);
        sc.addView(body);
        addView(sc, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
    }

    /** An action or category as the panel shows it: its resource name and version, the resource (null while loading). */
    static final class Act {
        final String name;
        final int ver;
        final boolean enabled;
        final Res res;

        Act(String name, int ver, boolean enabled, Res res) {
            this.name = name;
            this.ver = ver;
            this.enabled = enabled;
            this.res = res;
        }

        String label() {
            return res != null && res.action != null ? res.action.name : Icons.pretty(name);
        }

        String parent() {
            return res != null && res.action != null ? res.action.parent : null;
        }

        boolean leaf() {
            return res != null && res.action != null && res.action.ad.length > 0;
        }
    }

    private Map<String, Act> nodes = new LinkedHashMap<String, Act>();

    /**
     * The menu as the game builds it: every action you have, and the categories above it (following each action's
     * parent, and its parent's, up to the top, as the desktop's menu does: categories needn't be sent to be shown).
     */
    private void build() {
        Map<String, Act> n = new LinkedHashMap<String, Act>();
        java.util.ArrayDeque<String[]> open = new java.util.ArrayDeque<String[]>();
        for (World.Pagina p : client.world.paginae()) {
            Res r = App.get().looks.get(p.res, p.ver);
            n.put(p.res, new Act(p.res, p.ver, p.enabled, r));
            if (r != null && r.action != null && r.action.parent != null)
                open.add(new String[] {r.action.parent, String.valueOf(r.action.parentVer)});
        }
        while (!open.isEmpty()) {
            String[] e = open.poll();
            if (n.containsKey(e[0]))
                continue;
            Res r = App.get().looks.get(e[0], Integer.parseInt(e[1]));
            n.put(e[0], new Act(e[0], Integer.parseInt(e[1]), true, r));
            if (r != null && r.action != null && r.action.parent != null)
                open.add(new String[] {r.action.parent, String.valueOf(r.action.parentVer)});
        }
        nodes = n;
    }

    void show(Client c) {
        client = c;
        build();
        /* what's in the open category, sorted as the game sorts it: categories first, then by name */
        List<Act> here = new ArrayList<Act>();
        for (Act a : nodes.values()) {
            String par = a.parent();
            if (a.res == null && at != null)
                continue; /* still loading: shown at the top until we know where it goes */
            if (at == null ? par == null : at.equals(par))
                here.add(a);
        }
        java.util.Collections.sort(here, (x, y) -> {
            boolean xc = !x.leaf(), yc = !y.leaf();
            if (xc != yc)
                return xc ? -1 : 1;
            return x.label().compareTo(y.label());
        });
        StringBuilder t = new StringBuilder("Actions");
        for (String s : trail) {
            Act a = nodes.get(s);
            t.append(" \u203a ").append(a == null ? Icons.pretty(s) : a.label());
        }
        path.setText(t.toString());
        back.setAlpha(at == null ? 0.35f : 1f);
        recent(nodes);
        body.removeAllViews();
        if (nodes.isEmpty()) {
            body.addView(Ui.label(getContext(), "The game hasn't sent your actions yet.", 13, Ui.TEXT2, false));
            return;
        }
        int cols = 3;
        LinearLayout row = null;
        for (int i = 0; i < here.size(); i++) {
            if (i % cols == 0) {
                row = new LinearLayout(getContext());
                row.setOrientation(HORIZONTAL);
                body.addView(row);
            }
            row.addView(tile(here.get(i), nodes), new LayoutParams(0, Ui.dp(getContext(), 92), 1));
        }
        for (int i = here.size() % cols; i != 0 && i < cols; i++)
            row.addView(new android.view.View(getContext()), new LayoutParams(0, Ui.dp(getContext(), 92), 1));
    }

    private android.view.View tile(final Act a, final Map<String, Act> byRes) {
        Context ctx = getContext();
        LinearLayout t = new LinearLayout(ctx);
        t.setOrientation(VERTICAL);
        t.setGravity(Gravity.CENTER);
        boolean cat = !a.leaf() && a.res != null;
        t.setBackground(Ui.box(ctx, cat ? Ui.alpha(Ui.ACCENT, 40) : Ui.FIELD, a.enabled ? Ui.LINE : 0, 10));
        t.setAlpha(a.enabled ? 1f : 0.45f);
        Bitmap icon = a.res == null ? null : CanvasGfx.bitmap(a.res.image());
        t.addView(new ThingsPanel.Pic(ctx, icon), new LayoutParams(Ui.dp(ctx, 42), Ui.dp(ctx, 42)));
        TextView n = Ui.label(ctx, a.label() + (cat ? " \u203a" : ""), 12, Ui.TEXT, cat);
        n.setGravity(Gravity.CENTER);
        n.setMaxLines(2);
        n.setPadding(Ui.dp(ctx, 4), Ui.dp(ctx, 4), Ui.dp(ctx, 4), 0);
        t.addView(n);
        t.setOnClickListener(v -> {
            if (a.res == null)
                return;
            if (a.leaf())
                use(a);
            else {
                trail.add(a.name);
                at = a.name;
                show(client);
            }
        });
        if (a.leaf() && favourites(ctx).contains(a.name))
            n.setText("\u2605 " + a.label());
        t.setOnLongClickListener(v -> {
            String d = a.res != null && a.res.pagina != null ? a.res.pagina : "No description.";
            AlertDialog.Builder b = new AlertDialog.Builder(getContext()).setTitle(a.label()).setMessage(strip(d)).setNegativeButton("Close", null);
            if (a.leaf()) {
                final boolean fav = favourites(getContext()).contains(a.name);
                b.setPositiveButton(fav ? "Remove from favourites" : "\u2605 Add to favourites", (dl, w) -> {
                    favourite(getContext(), a.name, !fav);
                    show(client);
                    listener.favouritesChanged();
                });
            }
            b.show();
            return true;
        });
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setPadding(Ui.dp(ctx, 3), Ui.dp(ctx, 3), Ui.dp(ctx, 3), Ui.dp(ctx, 3));
        wrap.addView(t, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        return wrap;
    }

    /** Descriptions use the game's rich-text marks ($b{...}, $col[..]{...}): just the words. */
    static String strip(String s) {
        return s.replaceAll("\\$[a-z]+(\\[[^\\]]*\\])?\\{", "").replace("}", "");
    }

    private void use(Act a) {
        client.act(a.res.action.ad);
        remember(a.name);
        listener.used(a.label());
    }

    private void up() {
        if (trail.isEmpty())
            return;
        trail.remove(trail.size() - 1);
        at = trail.isEmpty() ? null : trail.get(trail.size() - 1);
        show(client);
    }

    /* ---------------------------------------------------------------- recently used */

    /** The actions kept on screen (their resource names, in the order added). */
    static List<String> favourites(Context c) {
        List<String> l = new ArrayList<String>();
        for (String s : c.getSharedPreferences("actions", Context.MODE_PRIVATE).getString("favs", "").split("\n"))
            if (!s.isEmpty())
                l.add(s);
        return l;
    }

    static void favourite(Context c, String res, boolean on) {
        List<String> l = favourites(c);
        l.remove(res);
        if (on)
            l.add(res);
        c.getSharedPreferences("actions", Context.MODE_PRIVATE).edit().putString("favs", String.join("\n", l)).apply();
    }

    private SharedPreferences prefs() {
        return getContext().getSharedPreferences("actions", Context.MODE_PRIVATE);
    }

    private void remember(String res) {
        List<String> l = new ArrayList<String>();
        l.add(res);
        for (String s : prefs().getString("recent", "").split("\n"))
            if (!s.isEmpty() && !s.equals(res) && l.size() < 10)
                l.add(s);
        prefs().edit().putString("recent", String.join("\n", l)).apply();
    }

    private void recent(Map<String, Act> byRes) {
        recentRow.removeAllViews();
        for (String s : prefs().getString("recent", "").split("\n")) {
            final Act a = byRes.get(s);
            if (a == null || !a.leaf())
                continue;
            Button b = Ui.button(getContext(), a.label(), true);
            b.setTextSize(13);
            b.setPadding(Ui.dp(getContext(), 12), 0, Ui.dp(getContext(), 12), 0);
            b.setOnClickListener(v -> use(a));
            LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(getContext(), 40));
            lp.setMargins(0, 0, Ui.dp(getContext(), 6), 0);
            recentRow.addView(b, lp);
        }
    }
}
