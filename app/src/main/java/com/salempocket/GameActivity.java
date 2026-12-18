package com.salempocket;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayDeque;
import java.util.List;

import salempocket.core.Client;
import salempocket.core.Coord;
import salempocket.core.Panels;
import salempocket.core.World;

/** In the game: the map fills the screen, with a status line, the game's messages and a few buttons over it. */
public class GameActivity extends Activity implements Client.Events, MapScreen.Listener, ThingsPanel.Listener {
    private MapScreen map;
    private World3D world3d;
    /** The 3D view (the default, like the desktop) or the flat map. */
    private boolean flat;
    private TextView status, messages;
    private final ArrayDeque<String> lines = new ArrayDeque<String>();
    private ThingsPanel things;
    private LinearLayout handBar;
    private FrameLayout handPic;
    private TextView handText;
    private AlertDialog menuDialog;
    private Panels.Menu shownMenu;
    private final Handler tick = new Handler(Looper.getMainLooper());
    private int lastGen = -1;
    private boolean plain;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(Ui.BG);
        FrameLayout root = new FrameLayout(this);
        map = new MapScreen(this);
        map.listener = this;
        root.addView(map);
        flat = getSharedPreferences("view", MODE_PRIVATE).getBoolean("flat", false);
        Client c0 = App.get().client;
        if (c0 != null) {
            world3d = new World3D(this, c0.world);
            world3d.listener = this;
            world3d.renderer.fps = getSharedPreferences("view", MODE_PRIVATE).getInt("fps", 30);
            root.addView(world3d);
        }
        showView();

        /* the top: what you tapped, or where you're going */
        status = Ui.label(this, "Tap the ground to walk, tap something to see what it is, long-press it to use it. Drag to turn, pinch to zoom.", 13, Ui.TEXT, false);
        status.setBackground(Ui.box(this, Ui.alpha(Ui.PANEL, 225), Ui.LINE, 10));
        status.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8));
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                                                                   Gravity.TOP);
        sp.setMargins(Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10), 0);
        root.addView(status, sp);

        /* the game's messages, above the buttons */
        messages = Ui.label(this, "", 12, Ui.TEXT2, false);
        messages.setBackground(Ui.box(this, Ui.alpha(Ui.BG, 190), 0, 8));
        messages.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6));
        messages.setVisibility(View.GONE);
        FrameLayout.LayoutParams mp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                                                                   Gravity.BOTTOM);
        mp.setMargins(Ui.dp(this, 10), 0, Ui.dp(this, 10), Ui.dp(this, 74));
        root.addView(messages, mp);

        /* what's on your cursor, under the status line */
        handBar = new LinearLayout(this);
        handBar.setOrientation(LinearLayout.HORIZONTAL);
        handBar.setGravity(Gravity.CENTER_VERTICAL);
        handBar.setBackground(Ui.box(this, Ui.alpha(Ui.PANEL, 235), Ui.ACCENT, 10));
        handBar.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 4));
        handPic = new FrameLayout(this);
        handBar.addView(handPic, new LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 36)));
        handText = Ui.label(this, "", 13, Ui.TEXT, true);
        handText.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 4), 0);
        handBar.addView(handText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        handBar.addView(smallButton("Put away", v -> {
            Client c = App.get().client;
            if (c != null && !c.putAway())
                add("Your inventory is full.");
        }));
        handBar.addView(smallButton("Drop", v -> {
            Client c = App.get().client;
            if (c != null)
                c.dropHeld();
        }));
        handBar.setVisibility(View.GONE);
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                                                                   Gravity.TOP);
        hp.setMargins(Ui.dp(this, 10), Ui.dp(this, 72), Ui.dp(this, 10), 0);
        root.addView(handBar, hp);

        /* your things, over the lower part of the map */
        things = new ThingsPanel(this, this);
        things.setVisibility(View.GONE);
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                                                                   (int) (getResources().getDisplayMetrics().heightPixels * 0.58), Gravity.BOTTOM);
        tp.setMargins(Ui.dp(this, 6), 0, Ui.dp(this, 6), Ui.dp(this, 70));
        root.addView(things, tp);

        /* the buttons */
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER);
        Button centre = Ui.button(this, "Me", false), in = Ui.button(this, "+", false), out = Ui.button(this, "\u2212", false),
            bag = Ui.button(this, "Things", true), more = Ui.button(this, "\u22ef", false);
        centre.setOnClickListener(v -> {
            map.follow = true;
            map.invalidate();
            if (world3d != null)
                world3d.resetCamera();
        });
        in.setOnClickListener(v -> {
            map.zoom(1.4);
            if (world3d != null)
                world3d.zoom(1.4f);
        });
        out.setOnClickListener(v -> {
            map.zoom(1 / 1.4);
            if (world3d != null)
                world3d.zoom(1 / 1.4f);
        });
        bag.setOnClickListener(v -> {
            if (things.getVisibility() == View.VISIBLE)
                closePanel();
            else
                openPanel();
        });
        more.setOnClickListener(v -> more());
        for (Button bt : new Button[] {centre, in, out, bag, more}) {
            bt.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(this, 48));
            lp.setMargins(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
            bar.addView(bt, lp);
        }
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                                                                   Gravity.BOTTOM);
        bp.setMargins(0, 0, 0, Ui.dp(this, 14));
        root.addView(bar, bp);
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        App.get().showTo(this);
        Client c = App.get().client;
        if (c == null) {
            finish();
            return;
        }
        map.client = c;
        if (world3d != null) {
            world3d.setClient(c);
            world3d.onResume();
        }
        for (String s : c.recentMessages())
            add(s);
        map.invalidate();
        panels();
        menu(c.menu());
        tick.post(poll);
    }

    @Override
    protected void onPause() {
        super.onPause();
        tick.removeCallbacks(poll);
        if (world3d != null)
            world3d.onPause();
    }

    /** Shows the 3D view or the flat map. */
    private void showView() {
        boolean three = !flat && world3d != null;
        map.setVisibility(three ? View.GONE : View.VISIBLE);
        if (world3d != null)
            world3d.setVisibility(three ? View.VISIBLE : View.GONE);
    }

    /** While pictures are still arriving from the resource server, the item pictures are drawn again. */
    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            int g = App.get().looks.generation;
            if (g != lastGen) {
                lastGen = g;
                panels();
            }
            tick.postDelayed(this, 700);
        }
    };

    private Button smallButton(String s, View.OnClickListener l) {
        Button b = Ui.button(this, s, false);
        b.setTextSize(13);
        b.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), 0);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(this, 36));
        lp.setMargins(Ui.dp(this, 4), 0, 0, 0);
        b.setLayoutParams(lp);
        return b;
    }

    private void openPanel() {
        things.setVisibility(View.VISIBLE);
        messages.setVisibility(View.GONE);
        panels();
    }

    @Override
    public void closePanel() {
        things.setVisibility(View.GONE);
        if (!lines.isEmpty())
            messages.setVisibility(View.VISIBLE);
    }

    @Override
    public void hint(String s) {
        status.setText(s);
    }

    private void more() {
        String view = flat ? "Show the 3D view" : "Show the flat map";
        String look = plain ? "Flat map: the game's textures" : "Flat map: plain colours (faster)";
        final int[] rates = {30, 60, 20};
        int cur = getSharedPreferences("view", MODE_PRIVATE).getInt("fps", 30);
        int next = rates[0];
        for (int i = 0; i < rates.length; i++)
            if (rates[i] == cur)
                next = rates[(i + 1) % rates.length];
        final int nextRate = next;
        String fpsItem = "3D: " + cur + " frames a second (tap for " + next + (next < cur ? ", cooler)" : ", smoother)");
        new AlertDialog.Builder(this).setItems(new String[] {view, look, "Show log", fpsItem, "Log out"}, (d, w) -> {
            if (w == 0) {
                flat = !flat;
                getSharedPreferences("view", MODE_PRIVATE).edit().putBoolean("flat", flat).apply();
                showView();
            } else if (w == 1) {
                plain = !plain;
                map.plain(plain);
            } else if (w == 2) {
                Ui.showLog(this);
            } else if (w == 3) {
                getSharedPreferences("view", MODE_PRIVATE).edit().putInt("fps", nextRate).apply();
                if (world3d != null)
                    world3d.renderer.fps = nextRate;
            } else {
                confirmLogout();
            }
        }).show();
    }

    private void confirmLogout() {
        new AlertDialog.Builder(this).setMessage("Log out of the game?").setPositiveButton("Log out", (d, w) -> {
            Client c = App.get().client;
            if (c != null)
                c.logout();
            finish();
        }).setNegativeButton("Stay", null).show();
    }

    @Override
    public void onBackPressed() {
        if (things.getVisibility() == View.VISIBLE)
            closePanel();
        else
            confirmLogout();
    }

    private void add(String s) {
        if (lines.contains(s) && s.equals(lines.peekLast()))
            return;
        lines.addLast(s);
        while (lines.size() > 4)
            lines.removeFirst();
        messages.setText(String.join("\n", lines));
        if (things.getVisibility() != View.VISIBLE)
            messages.setVisibility(View.VISIBLE);
    }

    /* ---------------------------------------------------------------- the map's news */

    @Override
    public void picked(World.Gob g, String name) {
        Client c = App.get().client;
        String dist = "";
        if (c != null && c.where() != null)
            dist = String.format(java.util.Locale.ROOT, " \u00b7 %.0f tiles away", c.where().dist(g.rc) / World.TILE);
        status.setText(name + dist + (g.speech != null ? " \u00b7 \u201c" + g.speech + "\u201d" : "") + "  (long-press to use)");
    }

    @Override
    public void walking(Coord to) {
        Client c = App.get().client;
        String tile = c == null ? null : c.world.tileAt(to.x, to.y);
        status.setText("Walking" + (tile != null ? " to " + tile.substring(tile.lastIndexOf('/') + 1) : "") + "\u2026");
    }

    /* ---------------------------------------------------------------- the game's news */

    @Override
    public void characters(List<String> names) {
    }

    @Override
    public void inGame() {
    }

    @Override
    public void message(String text) {
        add(text);
    }

    @Override
    public void ended(String why) {
        status.setText("Disconnected: " + why);
        status.setTextColor(Ui.ERR);
        map.client = null;
        if (world3d != null)
            world3d.setClient(null);
    }

    @Override
    public void panels() {
        Client c = App.get().client;
        if (c == null)
            return;
        Panels.View v = c.panels();
        map.holding = v.hand != null;
        if (world3d != null)
            world3d.holding = v.hand != null;
        if (v.hand != null) {
            handPic.removeAllViews();
            handPic.addView(new ThingsPanel.Pic(this, Icons.of(c, v.hand.resId)));
            handText.setText("Holding " + Icons.name(c, v.hand) + (v.hand.num >= 0 ? " \u00d7 " + v.hand.num : ""));
            handBar.setVisibility(View.VISIBLE);
        } else {
            handBar.setVisibility(View.GONE);
        }
        if (things.getVisibility() == View.VISIBLE)
            things.show(c, v);
    }

    /** The game's right-click menu, as a list to tap. */
    @Override
    public void menu(final Panels.Menu m) {
        if (m == shownMenu)
            return;
        if (menuDialog != null) {
            menuDialog.setOnCancelListener(null);
            menuDialog.dismiss();
            menuDialog = null;
        }
        shownMenu = m;
        if (m == null || isFinishing())
            return;
        final Client c = App.get().client;
        if (c == null)
            return;
        menuDialog = new AlertDialog.Builder(this).setItems(m.options.toArray(new String[0]), (d, w) -> {
            c.choose(m, w);
            shownMenu = null;
            menuDialog = null;
        }).create();
        menuDialog.setOnCancelListener(d -> {
            c.cancelMenu(m);
            shownMenu = null;
            menuDialog = null;
        });
        menuDialog.show();
    }
}
