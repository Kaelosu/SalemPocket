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
public class GameActivity extends Activity implements Client.Events, MapScreen.Listener, ThingsPanel.Listener, ActionsPanel.Listener {
    private MapScreen map;
    private World3D world3d;
    /** The 3D view (the default, like the desktop) or the flat map. */
    private boolean flat;
    /** The stick walks by clicking ahead of you (the old way) instead of walking straight. */
    private boolean clickWalk;
    private TextView status, messages;
    private final ArrayDeque<String> lines = new ArrayDeque<String>();
    private ThingsPanel things;
    private LinearLayout handBar;
    private FrameLayout handPic;
    private TextView handText;
    private AlertDialog menuDialog;
    private Panels.Menu shownMenu;
    private final Handler tick = new Handler(Looper.getMainLooper());
    private int lastGen = -1, lastPag = -1;
    private boolean plain;
    /* moving with the stick, and the nearest thing to use */
    private Joystick stick;
    private volatile float stickX, stickY;
    private volatile boolean stickOn;
    private long lastWalk;
    private boolean walked;
    private double lastDirX, lastDirY;
    private Button use;
    private TextView useLabel;
    private World.Gob useTarget;
    private int useIndex;
    private final List<View> controls = new java.util.ArrayList<View>();
    private HumoursView humours;
    private StatusIcons statusIcons;
    private FeastView feastCard;
    private String lastCursor;
    private int lastBuffs = -1;

    /** The icons beside the humours and the feast card, from the game's latest. */
    private void refreshIcons() {
        Client c = App.get().client;
        if (c == null)
            return;
        Client.Feast fe = c.feast();
        statusIcons.set(c, fe, c.world.buffs());
        if (fe.feasting) {
            feastCard.set(c, fe);
            feastCard.setVisibility(View.VISIBLE);
        } else {
            feastCard.setVisibility(View.GONE);
        }
    }
    private LinearLayout speedBar, craftCard, combatBar, combatButtons;
    private TextView armed, craftText, combatText;
    private LinearLayout craftIn, craftOut;
    private ActionsPanel actionsPanel;
    private android.widget.ProgressBar craftProg, progBar;
    private LinearLayout progBox;
    private TextView progText;
    /** How far the "use" button reaches (game units: five tiles). */
    static final double USE_RANGE = 55;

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
        clickWalk = getSharedPreferences("view", MODE_PRIVATE).getBoolean("clickWalk", false);
        Client c0 = App.get().client;
        if (c0 != null) {
            world3d = new World3D(this, c0.world);
            world3d.listener = this;
            world3d.renderer.fps = getSharedPreferences("view", MODE_PRIVATE).getInt("fps", 30);
            root.addView(world3d);
        }
        showView();

        /*
         * The screen's own things, laid out so none sits over another: a column over the map that lets taps through
         * where it has nothing. Top: the status line, what you hold, the game's hint. Then, side by side, the left
         * column (buffs, humours, messages) and the right one (map, buttons). Then the tray of what's going on now
         * (an action to aim, progress, building, fighting, feasting), stacked; favourites; and at the bottom the
         * stick and speeds on the left, the action, bag and use buttons on the right.
         */
        LinearLayout hud = new LinearLayout(this);
        hud.setOrientation(LinearLayout.VERTICAL);
        hud.setPadding(Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 12));
        root.addView(hud, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        LinearLayout topStack = new LinearLayout(this);
        topStack.setOrientation(LinearLayout.VERTICAL);
        hud.addView(topStack, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout middle = new LinearLayout(this);
        middle.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams mdp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1);
        mdp.setMargins(0, Ui.dp(this, 8), 0, Ui.dp(this, 6));
        hud.addView(middle, mdp);
        LinearLayout tray = new LinearLayout(this);
        tray.setOrientation(LinearLayout.VERTICAL);
        hud.addView(tray, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout bottomRow = new LinearLayout(this);
        bottomRow.setOrientation(LinearLayout.HORIZONTAL);
        bottomRow.setGravity(Gravity.BOTTOM);
        LinearLayout leftCtl = new LinearLayout(this);
        leftCtl.setOrientation(LinearLayout.VERTICAL);
        rightCol = new LinearLayout(this);
        rightCol.setOrientation(LinearLayout.HORIZONTAL);
        rightCol.setGravity(Gravity.TOP);

        /* the top: what you tapped, or where you're going */
        status = Ui.label(this, "Move with the stick, use things with the round button. Tap the ground to walk there; drag to turn, pinch to zoom.", 13, Ui.TEXT, false);
        status.setBackground(Ui.box(this, Ui.alpha(Ui.PANEL, 225), Ui.LINE, 10));
        status.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8));
        status.setMaxLines(2);
        topStack.addView(status, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        /* the game's messages, above the buttons */
        messages = Ui.label(this, "", 12, Ui.TEXT2, false);
        messages.setBackground(Ui.box(this, Ui.alpha(Ui.BG, 190), 0, 8));
        messages.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6));
        messages.setVisibility(View.GONE);
        messages.setMaxLines(4);
        /* top left, one under the other: buffs, humours, the game's messages */
        leftCol = new LinearLayout(this);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        middle.addView(leftCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        middle.addView(rightCol, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mp.setMargins(0, Ui.dp(this, 4), 0, 0);
        leftCol.addView(messages, mp);
        partyRow = Ui.label(this, "", 13, Ui.TEXT, false);
        partyRow.setBackground(Ui.box(this, Ui.alpha(Ui.PANEL, 200), Ui.LINE, 10));
        partyRow.setPadding(Ui.dp(this, 8), Ui.dp(this, 5), Ui.dp(this, 8), Ui.dp(this, 5));
        partyRow.setSingleLine(true);
        partyRow.setEllipsize(android.text.TextUtils.TruncateAt.END);
        partyRow.setVisibility(View.GONE);
        partyRow.setOnClickListener(v -> openKin());
        LinearLayout.LayoutParams prw = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        prw.setMargins(0, Ui.dp(this, 6), 0, 0);
        leftCol.addView(partyRow, prw);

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
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hp.setMargins(0, Ui.dp(this, 6), 0, 0);
        topStack.addView(handBar, hp);

        /* your things, over the lower part of the map */
        things = new ThingsPanel(this, this);
        things.setVisibility(View.GONE);
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                                                                   (int) (getResources().getDisplayMetrics().heightPixels * 0.58), Gravity.BOTTOM);
        tp.setMargins(Ui.dp(this, 6), 0, Ui.dp(this, 6), Ui.dp(this, 8));
        things.setElevation(Ui.dp(this, 8));
        root.addView(things, tp);

        /* the chat, over the top half (the keyboard comes up under it) */
        chat = new ChatPanel(this, this::closeChat);
        chat.setVisibility(View.GONE);
        FrameLayout.LayoutParams chp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                                                                    (int) (getResources().getDisplayMetrics().heightPixels * 0.5), Gravity.TOP);
        chp.setMargins(Ui.dp(this, 6), Ui.dp(this, 70), Ui.dp(this, 6), 0);
        chat.setElevation(Ui.dp(this, 9));
        root.addView(chat, chp);

        /* the character sheet: proficiencies and skills */
        charPanel = new CharPanel(this, this::closeChar);
        charPanel.setVisibility(View.GONE);
        FrameLayout.LayoutParams cpp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                                                                    (int) (getResources().getDisplayMetrics().heightPixels * 0.62), Gravity.BOTTOM);
        cpp.setMargins(Ui.dp(this, 6), 0, Ui.dp(this, 6), Ui.dp(this, 8));
        charPanel.setElevation(Ui.dp(this, 9));
        root.addView(charPanel, cpp);

        /* people: party and kin */
        kinPanel = new KinPanel(this, new KinPanel.Listener() {
            @Override
            public void closeKin() {
                GameActivity.this.closeKin();
            }

            @Override
            public void openVillage() {
                GameActivity.this.closeKin();
                Client c = App.get().client;
                if (c == null)
                    return;
                int vid = c.showVillage();
                if (vid >= 0)
                    things.tab = "win:" + vid;
                openPanel();
            }

            @Override
            public void openChatSoon() {
                GameActivity.this.closeKin();
                tick.postDelayed(GameActivity.this::openChat, 700);
            }
        });
        kinPanel.setVisibility(View.GONE);
        FrameLayout.LayoutParams kpp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                                                                    (int) (getResources().getDisplayMetrics().heightPixels * 0.55), Gravity.TOP);
        kpp.setMargins(Ui.dp(this, 6), Ui.dp(this, 70), Ui.dp(this, 6), 0);
        kinPanel.setElevation(Ui.dp(this, 9));
        root.addView(kinPanel, kpp);

        actionsPanel = new ActionsPanel(this, this);
        actionsPanel.setVisibility(View.GONE);
        actionsPanel.setElevation(Ui.dp(this, 8));
        FrameLayout.LayoutParams ap = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                                                                   (int) (getResources().getDisplayMetrics().heightPixels * 0.6), Gravity.BOTTOM);
        ap.setMargins(Ui.dp(this, 6), 0, Ui.dp(this, 6), Ui.dp(this, 8));
        root.addView(actionsPanel, ap);

        /* a recipe being made: what goes in, what comes out, Craft / Craft all */
        craftCard = new LinearLayout(this);
        craftCard.setOrientation(LinearLayout.VERTICAL);
        craftCard.setBackground(Ui.box(this, Ui.alpha(Ui.PANEL, 248), Ui.ACCENT, 16));
        craftCard.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 12));
        craftCard.setElevation(Ui.dp(this, 8));
        craftText = Ui.label(this, "", 17, Ui.TEXT, true);
        craftCard.addView(craftText);
        craftCard.addView(Ui.label(this, "Needs", 12, Ui.TEXT2, false));
        craftIn = new LinearLayout(this);
        craftIn.setOrientation(LinearLayout.HORIZONTAL);
        craftCard.addView(craftIn);
        craftCard.addView(Ui.label(this, "Makes", 12, Ui.TEXT2, false));
        craftOut = new LinearLayout(this);
        craftOut.setOrientation(LinearLayout.HORIZONTAL);
        craftCard.addView(craftOut);
        craftProg = new android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        craftProg.setMax(100);
        craftProg.setVisibility(View.GONE);
        craftCard.addView(craftProg, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 10)));
        LinearLayout cr = new LinearLayout(this);
        cr.setOrientation(LinearLayout.HORIZONTAL);
        cr.setPadding(0, Ui.dp(this, 10), 0, 0);
        Button c1 = Ui.button(this, "Craft", true), ca = Ui.button(this, "Craft all", false), cx = Ui.button(this, "Close", false);
        c1.setOnClickListener(v -> {
            Client c = App.get().client;
            if (c != null)
                c.craft(false);
        });
        ca.setOnClickListener(v -> {
            Client c = App.get().client;
            if (c != null)
                c.craft(true);
        });
        cx.setOnClickListener(v -> {
            Client c = App.get().client;
            if (c != null)
                c.closeMake();
        });
        for (Button bt : new Button[] {c1, ca, cx}) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 46), 1);
            lp.setMargins(0, 0, Ui.dp(this, 6), 0);
            cr.addView(bt, lp);
        }
        craftCard.addView(cr);
        craftCard.setVisibility(View.GONE);
        FrameLayout.LayoutParams ccp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                                                                    Gravity.BOTTOM);
        ccp.setMargins(Ui.dp(this, 6), 0, Ui.dp(this, 6), Ui.dp(this, 8));
        root.addView(craftCard, ccp);

        /* the humours, top left: tap for the numbers */
        humours = new HumoursView(this);
        humours.setOnClickListener(v -> {
            Client c = App.get().client;
            new AlertDialog.Builder(this).setTitle("Humours").setMessage(humours.details(c == null ? 0 : c.insanity()))
                .setPositiveButton("Close", null).show();
        });
        leftCol.addView(humours, 0, new LinearLayout.LayoutParams(Ui.dp(this, 150), Ui.dp(this, 62)));

        /* beside the humours: the feasting fork, what you crave, your buffs */
        statusIcons = new StatusIcons(this);
        statusIcons.listener = new StatusIcons.Listener() {
            @Override
            public void fork() {
                Client c = App.get().client;
                if (c != null) {
                    c.gobble();
                    /* the food is in your bag: open it to tap the food */
                    openPanel();
                    add("Tap the food to feast on.");
                }
            }

            @Override
            public void say(String s) {
                android.widget.Toast.makeText(GameActivity.this, s, android.widget.Toast.LENGTH_SHORT).show();
            }
        };
        statusIcons.setVisibility(View.GONE);
        LinearLayout.LayoutParams sip = new LinearLayout.LayoutParams(Ui.dp(this, 150), LinearLayout.LayoutParams.WRAP_CONTENT);
        sip.setMargins(0, 0, 0, Ui.dp(this, 4));
        leftCol.addView(statusIcons, 0, sip);

        /* feasting: the gluttony levels, gobble points and the food types' worth, while it lasts */
        feastCard = new FeastView(this);
        feastCard.setVisibility(View.GONE);
        LinearLayout.LayoutParams fcp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fcp.setMargins(0, 0, 0, Ui.dp(this, 6));
        tray.addView(feastCard, fcp);

        /* the game's hint (the tutorial's "Speak to the man or woman..."): tap to put it away */
        hintBanner = Ui.label(this, "", 12, 0xff3b2614, true);
        hintBanner.setBackground(Ui.box(this, 0xe8e9d9b2, 0xff6b4423, 8));
        hintBanner.setPadding(Ui.dp(this, 10), Ui.dp(this, 5), Ui.dp(this, 10), Ui.dp(this, 5));
        hintBanner.setMaxLines(2);
        hintBanner.setVisibility(View.GONE);
        hintBanner.setOnClickListener(v -> {
            /* tapped: put away until the game gives a new hint */
            hiddenHint = hintBanner.getText().toString();
            hintBanner.setVisibility(View.GONE);
        });
        LinearLayout.LayoutParams hbp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hbp.gravity = Gravity.CENTER_HORIZONTAL;
        hbp.setMargins(0, Ui.dp(this, 6), 0, 0);
        topStack.addView(hintBanner, hbp);

        /* an action waiting for its target */
        armed = Ui.label(this, "", 14, Ui.ON_ACCENT, true);
        armed.setBackground(Ui.box(this, Ui.ACCENT, 0, 22));
        armed.setPadding(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 16), Ui.dp(this, 10));
        armed.setGravity(Gravity.CENTER);
        armed.setVisibility(View.GONE);
        armed.setOnClickListener(v -> {
            Client c = App.get().client;
            if (c != null)
                c.cancelCursor();
        });
        tray.addView(armed, trayParams(Gravity.CENTER_HORIZONTAL));

        /* what you're doing takes a while (digging, picking, travelling): how far along, as the desktop's hourglass shows */
        progBox = new LinearLayout(this);
        progBox.setOrientation(LinearLayout.HORIZONTAL);
        progBox.setGravity(Gravity.CENTER_VERTICAL);
        progBox.setBackground(Ui.box(this, Ui.alpha(Ui.PANEL, 230), Ui.ACCENT, 14));
        progBox.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
        progBar = new android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progBar.setMax(100);
        progBox.addView(progBar, new LinearLayout.LayoutParams(Ui.dp(this, 140), Ui.dp(this, 10)));
        progText = Ui.label(this, "", 14, Ui.TEXT, true);
        progText.setPadding(Ui.dp(this, 10), 0, 0, 0);
        progBox.addView(progText);
        progBox.setVisibility(View.GONE);
        tray.addView(progBox, trayParams(Gravity.CENTER_HORIZONTAL));

        /* building: where the thing goes (tap the ground), its turn, and putting it down */
        placeCard = new LinearLayout(this);
        placeCard.setOrientation(LinearLayout.VERTICAL);
        placeCard.setBackground(Ui.box(this, Ui.alpha(Ui.PANEL, 240), Ui.ACCENT, 12));
        placeCard.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
        placeText = Ui.label(this, "", 13, Ui.TEXT, true);
        placeCard.addView(placeText);
        LinearLayout pr = new LinearLayout(this);
        pr.setOrientation(LinearLayout.HORIZONTAL);
        pr.setPadding(0, Ui.dp(this, 6), 0, 0);
        Button rl = Ui.button(this, "\u27f2", false), rr = Ui.button(this, "\u27f3", false);
        snapButton = Ui.button(this, "Grid", false);
        Button put = Ui.button(this, "Place", true), cancel = Ui.button(this, "Cancel", false);
        rl.setOnClickListener(v -> {
            Client c = App.get().client;
            if (c != null)
                c.turnPlacing(1);
        });
        rr.setOnClickListener(v -> {
            Client c = App.get().client;
            if (c != null)
                c.turnPlacing(-1);
        });
        snapButton.setOnClickListener(v -> {
            Client c = App.get().client;
            Client.Placing p = c == null ? null : c.placing();
            if (p != null)
                c.snapPlacing(!p.snap);
        });
        put.setOnClickListener(v -> {
            Client c = App.get().client;
            if (c != null)
                c.place(true);
        });
        cancel.setOnClickListener(v -> {
            Client c = App.get().client;
            if (c != null)
                c.place(false);
        });
        for (Button pb : new Button[] {rl, rr, snapButton, cancel, put}) {
            pb.setTextSize(14);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(pb == put ? 0 : LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(this, 44), pb == put ? 1 : 0);
            lp.setMargins(0, 0, Ui.dp(this, 6), 0);
            pr.addView(pb, lp);
        }
        placeCard.addView(pr);
        placeCard.setVisibility(View.GONE);
        tray.addView(placeCard, trayParams(-1));

        /* fighting: the attacks and moves, one tap each */
        combatBar = new LinearLayout(this);
        combatBar.setOrientation(LinearLayout.VERTICAL);
        combatBar.setBackground(Ui.box(this, Ui.alpha(Ui.PANEL, 225), 0xfff87171, 12));
        combatBar.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
        combatText = Ui.label(this, "", 12, Ui.TEXT, true);
        LinearLayout ch = new LinearLayout(this);
        ch.setOrientation(LinearLayout.HORIZONTAL);
        ch.setGravity(Gravity.CENTER_VERTICAL);
        ch.addView(combatText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        Button hideCombat = Ui.button(this, "Hide", false);
        hideCombat.setTextSize(12);
        hideCombat.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), 0);
        hideCombat.setOnClickListener(v -> {
            combatHidden = true;
            status();
        });
        ch.addView(hideCombat, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(this, 34)));
        combatBar.addView(ch);
        android.widget.HorizontalScrollView cs = new android.widget.HorizontalScrollView(this);
        cs.setHorizontalScrollBarEnabled(false);
        combatButtons = new LinearLayout(this);
        combatButtons.setOrientation(LinearLayout.HORIZONTAL);
        cs.addView(combatButtons);
        combatBar.addView(cs);
        combatBar.setVisibility(View.GONE);
        tray.addView(combatBar, trayParams(-1));
        /* the bar hidden: a small button brings it back */
        combatChip = Ui.button(this, "\u2694", true);
        combatChip.setOnClickListener(v -> {
            combatHidden = false;
            status();
        });
        combatChip.setVisibility(View.GONE);
        LinearLayout.LayoutParams ccp2 = new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46));
        ccp2.gravity = Gravity.RIGHT;
        ccp2.setMargins(0, 0, 0, Ui.dp(this, 6));
        tray.addView(combatChip, ccp2);

        /* favourite actions, always on screen, above the speeds */
        android.widget.HorizontalScrollView fs = new android.widget.HorizontalScrollView(this);
        fs.setHorizontalScrollBarEnabled(false);
        favBar = new LinearLayout(this);
        favBar.setOrientation(LinearLayout.HORIZONTAL);
        fs.addView(favBar);
        LinearLayout.LayoutParams fbp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 50));
        fbp.setMargins(0, 0, 0, Ui.dp(this, 6));
        hud.addView(fs, fbp);
        hud.addView(bottomRow, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        bottomRow.addView(leftCtl, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        bottomRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        controls.add(fs);

        /* how fast you go, above the stick */
        speedBar = new LinearLayout(this);
        speedBar.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams spp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(this, 36));
        spp.setMargins(0, 0, 0, Ui.dp(this, 8));
        leftCtl.addView(speedBar, spp);
        controls.add(speedBar);

        /* the small buttons, top right under the status line: zoom, back to the usual view, more */
        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        Button more = round("\u22ef");
        chatButton = round("\uD83D\uDCAC");
        chatButton.setOnClickListener(v -> {
            if (chat.getVisibility() == View.VISIBLE)
                closeChat();
            else
                openChat();
        });
        more.setOnClickListener(v -> more());
        Button charButton = round("\uD83D\uDCDC");
        charButton.setOnClickListener(v -> {
            if (charPanel.getVisibility() == View.VISIBLE)
                closeChar();
            else
                openChar();
        });
        Button kinButton = round("\uD83D\uDC65");
        kinButton.setOnClickListener(v -> {
            if (kinPanel.getVisibility() == View.VISIBLE)
                closeKin();
            else
                openKin();
        });
        for (Button bt : new Button[] {more, chatButton, charButton, kinButton}) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46));
            lp.setMargins(0, 0, 0, Ui.dp(this, 8));
            side.addView(bt, lp);
        }
        /* the minimap, left of those buttons (tap: bigger or smaller) */
        mini = new MiniMap(this);
        mini.onResize = this::sizeMini;
        mini.showHome = getSharedPreferences("view", MODE_PRIVATE).getBoolean("homeArrow", true);
        mini.setVisibility(getSharedPreferences("view", MODE_PRIVATE).getBoolean("minimap", true) ? View.VISIBLE : View.GONE);
        rightCol.addView(mini);
        sizeMini();
        rightCol.addView(side, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        controls.add(side);
        controls.add(mini);

        /* the stick, bottom left */
        stick = new Joystick(this);
        stick.listener = new Joystick.Listener() {
            @Override
            public void stick(float x, float y) {
                stickX = x;
                stickY = y;
                if (!stickOn) {
                    stickOn = true;
                    lastWalk = 0;
                    tick.post(walker);
                }
            }

            @Override
            public void released() {
                stickOn = false;
                Client c = App.get().client;
                if (c != null && !clickWalk)
                    c.dwalkStop();
                else if (c != null && walked && c.cursor() == null)
                    c.stop();
                walked = false;
            }
        };
        leftCtl.addView(stick, new LinearLayout.LayoutParams(Ui.dp(this, 150), Ui.dp(this, 150)));
        controls.add(stick);

        /* bottom right: the big "use" button, the bag above it, and what "use" would use */
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.CENTER_HORIZONTAL);
        Button bag = round("\ud83c\udf92");
        bag.setTextSize(20);
        bag.setOnClickListener(v -> {
            if (things.getVisibility() == View.VISIBLE)
                closePanel();
            else
                openPanel();
        });
        Button actBtn = round("\u2692");
        actBtn.setTextSize(22);
        actBtn.setOnClickListener(v -> openActions());
        LinearLayout pair = new LinearLayout(this);
        pair.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams abp = new LinearLayout.LayoutParams(Ui.dp(this, 56), Ui.dp(this, 56));
        abp.setMargins(0, 0, Ui.dp(this, 10), 0);
        pair.addView(actBtn, abp);
        pair.addView(bag, new LinearLayout.LayoutParams(Ui.dp(this, 56), Ui.dp(this, 56)));
        LinearLayout.LayoutParams prp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        prp.setMargins(0, 0, 0, Ui.dp(this, 8));
        right.addView(pair, prp);
        useLabel = Ui.label(this, "", 12, Ui.TEXT, true);
        useLabel.setBackground(Ui.box(this, Ui.alpha(Ui.BG, 200), 0, 8));
        useLabel.setPadding(Ui.dp(this, 8), Ui.dp(this, 3), Ui.dp(this, 8), Ui.dp(this, 3));
        useLabel.setSingleLine(true);
        useLabel.setMaxWidth(Ui.dp(this, 150));
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ulp.setMargins(0, 0, 0, Ui.dp(this, 6));
        right.addView(useLabel, ulp);
        use = new Button(this);
        use.setText("Use");
        use.setAllCaps(false);
        use.setTextSize(17);
        use.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        use.setTextColor(Ui.ON_ACCENT);
        android.graphics.drawable.GradientDrawable ub = new android.graphics.drawable.GradientDrawable();
        ub.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        ub.setColor(Ui.ACCENT);
        use.setBackground(ub);
        use.setStateListAnimator(null);
        use.setMinWidth(0);
        use.setMinimumWidth(0);
        use.setMinHeight(0);
        use.setMinimumHeight(0);
        use.setOnClickListener(v -> useNearest());
        use.setOnLongClickListener(v -> {
            useIndex++;
            pickTarget();
            return true;
        });
        right.addView(use, new LinearLayout.LayoutParams(Ui.dp(this, 84), Ui.dp(this, 84)));
        bottomRow.addView(right, new LinearLayout.LayoutParams(Ui.dp(this, 160), LinearLayout.LayoutParams.WRAP_CONTENT));
        controls.add(right);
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
        showClaims(getSharedPreferences("view", MODE_PRIVATE).getBoolean("claims", true));
        mini.client = c;
        mini.invalidate();
        App.get().sounds().pauseMusic(false);
        if (world3d != null) {
            world3d.renderer.effects = getSharedPreferences("view", MODE_PRIVATE).getBoolean("effects", true);
            world3d.setClient(c);
            world3d.onResume();
        }
        for (String s : c.recentMessages())
            add(s);
        map.invalidate();
        panels();
        menu(c.menu());
        status();
        favourites(true);
        chatBadge();
        tick.post(poll);
        tick.post(targeter);
    }

    @Override
    protected void onPause() {
        super.onPause();
        tick.removeCallbacks(poll);
        tick.removeCallbacks(targeter);
        stickOn = false;
        App.get().sounds().pauseMusic(true);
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
            Client c = App.get().client;
            int pv = c == null ? 0 : c.world.paginaeVersion;
            if (c != null && (c.world.buffVersion != lastBuffs || !c.world.buffs().isEmpty())) {
                lastBuffs = c.world.buffVersion;
                refreshIcons(); /* new buffs, and the countdowns running down */
            }
            if (g != lastGen || pv != lastPag) {
                favourites(false);
                lastGen = g;
                lastPag = pv;
                panels();
                /* icons and categories arriving: the action menu fills in */
                if (c != null && actionsPanel.getVisibility() == View.VISIBLE)
                    actionsPanel.show(c);
            }
            tick.postDelayed(this, 700);
        }
    };

    /** A round button for the side column. */
    private Button round(String s) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(18);
        b.setTextColor(Ui.TEXT);
        b.setPadding(0, 0, 0, 0);
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        d.setColor(Ui.alpha(Ui.PANEL, 220));
        d.setStroke(Ui.dp(this, 1), Ui.LINE);
        b.setBackground(d);
        b.setStateListAnimator(null);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        return b;
    }

    /* ---------------------------------------------------------------- the stick */

    /** While the stick is held: walks the way it points, a few tiles ahead, again as you go or turn it. */
    private final Runnable walker = new Runnable() {
        @Override
        public void run() {
            if (!stickOn)
                return;
            Client c = App.get().client;
            float x = stickX, y = stickY;
            double mag = Math.min(1, Math.hypot(x, y));
            boolean direct = !clickWalk;
            if (c != null && mag > 0.2 && !direct && c.cursor() != null) {
                if (System.currentTimeMillis() - lastWalk > 3000) {
                    lastWalk = System.currentTimeMillis();
                    add("Stop the action (the green bar) to walk with the stick.");
                }
            } else if (c != null && mag > 0.2) {
                double[] d;
                if (world3d != null && !flat)
                    d = world3d.scene.screenToGround(x, y);
                else
                    d = new double[] {x, y};
                double l = Math.hypot(d[0], d[1]);
                if (l > 1e-6) {
                    double dx = d[0] / l, dy = d[1] / l;
                    if (direct) {
                        /* walking straight, as the desktop's W A S D keys do: works with an attack aimed, too */
                        c.dwalk(dx, dy);
                        walked = true;
                    } else {
                        long now = System.currentTimeMillis();
                        double turn = dx * lastDirX + dy * lastDirY;
                        if (now - lastWalk > 450 || turn < 0.96) {
                            /* 3 to 8 tiles ahead, by how far the stick is pushed */
                            c.walkToward(dx, dy, 33 + 55 * mag);
                            walked = true;
                            lastWalk = now;
                            lastDirX = dx;
                            lastDirY = dy;
                        }
                    }
                }
            } else if (c != null && direct && walked) {
                /* the stick back in the middle, still held */
                c.dwalkStop();
            }
            tick.postDelayed(this, 100);
        }
    };

    /* ---------------------------------------------------------------- the use button */

    /** Works out what the use button would use: the nearest thing (or the next ones, after a long press). */
    private void pickTarget() {
        Client c = App.get().client;
        List<World.Gob> near = c == null ? java.util.Collections.<World.Gob>emptyList() : c.nearby(USE_RANGE);
        if (near.isEmpty()) {
            useTarget = null;
            useIndex = 0;
        } else {
            useTarget = near.get(useIndex % near.size());
        }
        long id = useTarget == null ? -1 : useTarget.id;
        map.selected = id;
        if (world3d != null)
            world3d.selected = id;
        if (useTarget == null) {
            useLabel.setText("Nothing near");
            use.setAlpha(0.5f);
        } else {
            String n = useTarget.buddy != null ? useTarget.buddy : Icons.pretty(c.world.resName(useTarget.resId));
            useLabel.setText((near.size() > 1 ? (useIndex % near.size() + 1) + "/" + near.size() + " " : "") + n);
            use.setAlpha(1f);
        }
    }

    private void useNearest() {
        Client c = App.get().client;
        if (c == null)
            return;
        pickTarget();
        World.Gob g = useTarget;
        if (g == null) {
            add("Nothing to use nearby.");
            return;
        }
        if (c.panels().hand != null) {
            c.useHeldOn(g);
            return;
        }
        /* the part nearest you (a house's door, a mine's entrance): some things only answer to the right part */
        salempocket.core.Coord me = c.where();
        salempocket.core.Scene3.Hit part = world3d != null && me != null ? world3d.scene.nearestPart(g.id, me.x, me.y) : null;
        if (part != null)
            c.interact(g, part.part, part.at);
        else
            c.interact(g);
    }

    private final Runnable targeter = new Runnable() {
        @Override
        public void run() {
            if (things.getVisibility() != View.VISIBLE)
                pickTarget();
            tick.postDelayed(this, 500);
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

    /** Only one big panel at a time, so none covers another: the top ones (chat, people) and the bottom ones. */
    private void closeTopPanels() {
        if (chat.getVisibility() == View.VISIBLE)
            closeChat();
        if (kinPanel.getVisibility() == View.VISIBLE)
            closeKin();
    }

    private void openPanel() {
        closeTopPanels();
        charPanel.setVisibility(View.GONE);
        actionsPanel.setVisibility(View.GONE);
        things.setVisibility(View.VISIBLE);
        messages.setVisibility(View.GONE);
        for (View v : controls)
            v.setVisibility(View.GONE);
        panels();
    }

    @Override
    public void closePanel() {
        things.setVisibility(View.GONE);
        things.deselect();
        for (View v : controls)
            v.setVisibility(v == mini && !miniOn() ? View.GONE : View.VISIBLE);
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
        final boolean soundOn = App.get().sounds().on;
        String soundItem = soundOn ? "Sound: on (tap to turn off)" : "Sound: off (tap to turn on)";
        String stickItem = clickWalk ? "Stick: clicks ahead of you (tap to walk straight)" : "Stick: walks straight (tap to click ahead instead)";
        final boolean musicOn = App.get().sounds().musicOn;
        String musicItem = musicOn ? "Music: on (tap to turn off)" : "Music: off (tap to turn on)";
        String miniItem = mini.getVisibility() == View.VISIBLE ? "Minimap: on (tap to hide)" : "Minimap: off (tap to show)";
        final boolean fxOn = getSharedPreferences("view", MODE_PRIVATE).getBoolean("effects", true);
        String fxItem = fxOn ? "Effects (fire, smoke, firelight): on (tap to turn off)" : "Effects (fire, smoke, firelight): off (tap to turn on)";
        final boolean claimsOn = getSharedPreferences("view", MODE_PRIVATE).getBoolean("claims", true);
        String claimItem = claimsOn ? "Land claims on the ground: shown (tap to hide)" : "Land claims on the ground: hidden (tap to show)";
        String homeItem = mini.showHome ? "Homestead arrow on the minimap: on (tap to hide)" : "Homestead arrow on the minimap: off (tap to show)";
        new AlertDialog.Builder(this).setItems(new String[] {view, look, "Show log", fpsItem, stickItem, soundItem, musicItem, miniItem, homeItem, fxItem, claimItem, "Log out"}, (d, w) -> {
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
            } else if (w == 4) {
                clickWalk = !clickWalk;
                getSharedPreferences("view", MODE_PRIVATE).edit().putBoolean("clickWalk", clickWalk).apply();
            } else if (w == 5) {
                App.get().sounds().on = !soundOn;
                getSharedPreferences("view", MODE_PRIVATE).edit().putBoolean("sound", !soundOn).apply();
            } else if (w == 6) {
                Sounds snd = App.get().sounds();
                snd.musicOn = !musicOn;
                getSharedPreferences("view", MODE_PRIVATE).edit().putBoolean("music", !musicOn).apply();
                if (!snd.musicOn)
                    snd.stopMusic();
            } else if (w == 7) {
                boolean show = mini.getVisibility() != View.VISIBLE;
                mini.setVisibility(show ? View.VISIBLE : View.GONE);
                getSharedPreferences("view", MODE_PRIVATE).edit().putBoolean("minimap", show).apply();
            } else if (w == 8) {
                mini.showHome = !mini.showHome;
                getSharedPreferences("view", MODE_PRIVATE).edit().putBoolean("homeArrow", mini.showHome).apply();
                mini.invalidate();
            } else if (w == 9) {
                getSharedPreferences("view", MODE_PRIVATE).edit().putBoolean("effects", !fxOn).apply();
                if (world3d != null)
                    world3d.renderer.effects = !fxOn;
            } else if (w == 10) {
                getSharedPreferences("view", MODE_PRIVATE).edit().putBoolean("claims", !claimsOn).apply();
                showClaims(!claimsOn);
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
        if (chat.getVisibility() == View.VISIBLE)
            closeChat();
        else if (kinPanel.getVisibility() == View.VISIBLE)
            closeKin();
        else if (charPanel.getVisibility() == View.VISIBLE)
            closeChar();
        else if (things.getVisibility() == View.VISIBLE)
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
        /* the land a claim window is staking out, shown on the ground */
        int[] prop = c.claimProposal();
        if (!java.util.Arrays.equals(prop, map.painter.proposal)) {
            map.painter.proposal = prop;
            if (world3d != null)
                world3d.painter.proposal = prop;
            map.invalidate();
        }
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
        /* a container, backpack or stack that has just opened: show it */
        boolean fresh = false;
        java.util.Set<Integer> now = new java.util.HashSet<Integer>();
        for (Panels.Win w : v.windows) {
            now.add(w.id);
            if (ThingsPanel.question(w))
                continue;
            if (!seenWindows.contains(w.id) && (!w.invs.isEmpty() || !w.bins.isEmpty() || !w.shops.isEmpty() || w.npc || !w.lines.isEmpty()
                                                || !w.unknown.isEmpty()))
                fresh = true;
        }
        question(c, v);
        seenWindows.retainAll(now);
        seenWindows.addAll(now);
        if (!panelsSeen) {
            panelsSeen = true; /* what was open before this screen came up doesn't pop up */
            fresh = false;
        }
        if (fresh && things.getVisibility() != View.VISIBLE) {
            openPanel();
            return;
        }
        if (things.getVisibility() == View.VISIBLE)
            things.show(c, v);
    }

    /** The game asking something (a window of text and buttons: travelling to the colony capitol...): a dialog. */
    private AlertDialog asking;
    private int askingId = Integer.MIN_VALUE;
    private String askingKey;

    private void question(Client c, Panels.View v) {
        Panels.Win q = null;
        for (Panels.Win w : v.windows)
            if (ThingsPanel.question(w))
                q = w;
        if (q == null) {
            if (asking != null) {
                asking.dismiss();
                asking = null;
            }
            askingId = Integer.MIN_VALUE;
            return;
        }
        StringBuilder text = new StringBuilder();
        for (Panels.Label l : q.labels)
            if (l.text != null && !l.text.isEmpty())
                text.append(text.length() > 0 ? "\n" : "").append(l.text);
        StringBuilder key = new StringBuilder(text);
        for (Panels.Button b : q.buttons)
            key.append('|').append(b.id).append(b.text);
        for (Panels.Input in : q.inputs)
            key.append("|in").append(in.id);
        for (int[] sp : q.specs)
            key.append("|sp").append(sp[0]).append(',').append(sp[1]);
        if (asking != null && askingId == q.id && key.toString().equals(askingKey))
            return;
        if (asking != null)
            asking.dismiss();
        askingId = q.id;
        askingKey = key.toString();
        final Panels.Win w = q;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 8), Ui.dp(this, 20), Ui.dp(this, 4));
        if (text.length() > 0)
            box.addView(Ui.label(this, text.toString(), 15, Ui.TEXT, false));
        if (!q.specs.isEmpty())
            box.addView(ThingsPanel.specRow(this, c, q.specs));
        /* long ones (a trade order, a list of names) scroll */
        android.widget.ScrollView qs = new android.widget.ScrollView(this);
        qs.addView(box);
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(ThingsPanel.caption(w)).setView(qs).setCancelable(true);
        if (w.buttons.isEmpty() && w.inputs.isEmpty())
            b.setPositiveButton("Close", (d, x) -> c.close(w));
        asking = b.create();
        /* boxes to type in (a name for your colonist): each with its own OK, as Enter on the desktop */
        for (final Panels.Input in : w.inputs) {
            final android.widget.EditText e = new android.widget.EditText(this);
            e.setText(in.text);
            e.setSingleLine(true);
            e.setTextColor(Ui.TEXT);
            e.setBackground(Ui.box(this, Ui.FIELD, Ui.LINE, 8));
            e.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
            LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            ep.setMargins(0, Ui.dp(this, 10), 0, 0);
            box.addView(e, ep);
            android.widget.Button ok = Ui.button(this, "OK", true);
            ok.setOnClickListener(x -> {
                c.submit(in, e.getText().toString());
                if (asking != null)
                    asking.dismiss();
            });
            LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 48));
            op.setMargins(0, Ui.dp(this, 8), 0, 0);
            box.addView(ok, op);
        }
        for (final Panels.Button btn : w.buttons) {
            android.widget.Button bb = Ui.button(this, btn.text, true);
            bb.setOnClickListener(x -> {
                if (asking != null)
                    asking.dismiss();
                ThingsPanel.pressConfirmed(this, c, btn);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 48));
            lp.setMargins(0, Ui.dp(this, 8), 0, 0);
            box.addView(bb, lp);
        }
        asking.setOnCancelListener(x -> c.close(w));
        asking.show();
    }

    private final java.util.Set<Integer> seenWindows = new java.util.HashSet<Integer>();
    private boolean panelsSeen;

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

    /* ---------------------------------------------------------------- actions */

    private void openActions() {
        Client c = App.get().client;
        if (c == null)
            return;
        if (things.getVisibility() == View.VISIBLE)
            closePanel();
        closeTopPanels();
        charPanel.setVisibility(View.GONE);
        actionsPanel.setVisibility(View.VISIBLE);
        for (View v : controls)
            v.setVisibility(View.GONE);
        actionsPanel.show(c);
    }

    @Override
    public void closeActions() {
        actionsPanel.setVisibility(View.GONE);
        for (View v : controls)
            v.setVisibility(v == mini && !miniOn() ? View.GONE : View.VISIBLE);
    }

    private CharPanel charPanel;
    private KinPanel kinPanel;
    private MiniMap mini;
    private TextView partyRow;

    private void showClaims(boolean on) {
        map.painter.claims = on;
        if (world3d != null)
            world3d.painter.claims = on;
        map.invalidate();
    }

    private boolean miniOn() {
        return getSharedPreferences("view", MODE_PRIVATE).getBoolean("minimap", true);
    }

    private void sizeMini() {
        int sz = Ui.dp(this, mini.big ? 170 : 112);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
        lp.setMargins(0, 0, Ui.dp(this, 8), 0);
        mini.setLayoutParams(lp);
    }

    private void openKin() {
        closeChat();
        if (things.getVisibility() == View.VISIBLE)
            closePanel();
        closeActions();
        closeChar();
        kinPanel.setVisibility(View.VISIBLE);
        kinPanel.show(App.get().client, true);
    }

    private void closeKin() {
        kinPanel.setVisibility(View.GONE);
    }

    /** Your party, under the messages: its members in their colours (tap for People). */
    private void partyRow(Client c) {
        java.util.List<salempocket.core.World.Member> ms = c.world.party();
        if (ms.size() < 2) {
            partyRow.setVisibility(View.GONE);
            return;
        }
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder("Party  ");
        for (salempocket.core.World.Member m : ms) {
            if (m.id == c.player())
                continue;
            String n = c.memberName(m.id);
            int st = sb.length();
            sb.append("\u25cf ");
            sb.setSpan(new android.text.style.ForegroundColorSpan(m.color | 0xff000000), st, st + 1, 0);
            sb.append(n != null ? n : "?").append("   ");
        }
        partyRow.setText(sb);
        partyRow.setVisibility(View.VISIBLE);
    }

    private void openChar() {
        closePanel();
        closeActions();
        closeTopPanels();
        charPanel.setVisibility(View.VISIBLE);
        charPanel.show(App.get().client);
    }

    private void closeChar() {
        charPanel.setVisibility(View.GONE);
    }

    private LinearLayout placeCard;
    private TextView placeText;
    private Button snapButton;

    private LinearLayout leftCol, rightCol;

    /** A place in the tray (what's going on now, stacked over the stick): full width (-1) or centred/right. */
    private LinearLayout.LayoutParams trayParams(int gravity) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(gravity < 0 ? LinearLayout.LayoutParams.MATCH_PARENT : LinearLayout.LayoutParams.WRAP_CONTENT,
                                                                     LinearLayout.LayoutParams.WRAP_CONTENT);
        if (gravity >= 0)
            lp.gravity = gravity;
        lp.setMargins(0, 0, 0, Ui.dp(this, 6));
        return lp;
    }
    private TextView hintBanner;
    private String hiddenHint;
    private ChatPanel chat;
    private Button chatButton;

    private void openChat() {
        Client c = App.get().client;
        closeKin();
        if (things.getVisibility() == View.VISIBLE)
            closePanel();
        closeActions();
        closeChar();
        chat.setVisibility(View.VISIBLE);
        chat.show(c);
        chatBadge();
    }

    private void closeChat() {
        chat.setVisibility(View.GONE);
        android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (im != null)
            im.hideSoftInputFromWindow(chat.getWindowToken(), 0);
        chatBadge();
    }

    /** The chat button shows how many lines wait to be read. */
    private void chatBadge() {
        Client c = App.get().client;
        int n = c == null ? 0 : c.unreadChat();
        chatButton.setText(n > 0 ? "\uD83D\uDCAC" + (n > 99 ? "99+" : String.valueOf(n)) : "\uD83D\uDCAC");
        chatButton.setTextSize(n > 0 ? 12 : 16);
        chatButton.setBackground(Ui.box(this, n > 0 ? Ui.ACCENT : Ui.alpha(Ui.PANEL, 230), Ui.LINE, 23));
    }

    @Override
    public void chat(int channel, String from, String text, boolean notice) {
        Client c = App.get().client;
        if (c == null)
            return;
        if (chat.getVisibility() == View.VISIBLE) {
            chat.show(c);
        } else if (text != null && notice) {
            /* said to you, or in a channel that wants noticing: shown with the game's messages */
            add("\uD83D\uDCAC " + (from != null && !from.isEmpty() ? from + ": " : "") + text);
        }
        chatBadge();
    }

    private LinearLayout favBar;
    private String favKey = "";

    /** The favourite actions' buttons: made again when the list changes or their pictures arrive. */
    private void favourites(boolean force) {
        Client c = App.get().client;
        List<String> favs = ActionsPanel.favourites(this);
        StringBuilder key = new StringBuilder();
        for (String f : favs) {
            salempocket.core.Res r = App.get().looks.get(f);
            key.append(f).append(r == null ? "-" : "+").append('|');
        }
        if (!force && key.toString().equals(favKey))
            return;
        favKey = key.toString();
        favBar.removeAllViews();
        for (final String f : favs) {
            salempocket.core.Res r = App.get().looks.get(f);
            final String label = r != null && r.action != null ? r.action.name : Icons.pretty(f);
            FrameLayout cell = new FrameLayout(this);
            cell.setBackground(Ui.box(this, Ui.alpha(Ui.PANEL, 225), Ui.ACCENT, 10));
            android.graphics.Bitmap icon = r == null ? null : CanvasGfx.bitmap(r.image());
            if (icon != null) {
                FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 36), Gravity.CENTER);
                cell.addView(new ThingsPanel.Pic(this, icon), ip);
            } else {
                TextView tx = Ui.label(this, label.replace("...", "").trim(), 10, Ui.TEXT, true);
                tx.setGravity(Gravity.CENTER);
                tx.setMaxLines(2);
                cell.addView(tx, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER));
            }
            cell.setOnClickListener(v -> {
                Client cc = App.get().client;
                salempocket.core.Res rr = App.get().looks.get(f);
                if (cc != null && rr != null && rr.action != null && rr.action.ad.length > 0) {
                    cc.act(rr.action.ad);
                    status.setText(label);
                }
            });
            cell.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this).setTitle(label).setPositiveButton("Remove from favourites", (d, w) -> {
                    ActionsPanel.favourite(this, f, false);
                    favourites(true);
                }).setNegativeButton("Close", null).show();
                return true;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46));
            lp.setMargins(0, Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2));
            favBar.addView(cell, lp);
        }
    }

    @Override
    public void favouritesChanged() {
        favourites(true);
    }

    @Override
    public void used(String name) {
        closeActions();
        status.setText(name);
    }

    /* ---------------------------------------------------------------- speed, humours, aiming, crafting, fighting */

    private static final String[] SPEEDS = {"Crawl", "Walk", "Run", "Sprint"};
    private int shownSpeed = -2, shownMax = -2;

    @Override
    public void status() {
        Client c = App.get().client;
        if (c == null)
            return;
        humours.values = c.humours();
        refreshIcons();
        String curNow = c.cursor();
        if (!java.util.Objects.equals(curNow, lastCursor)) {
            lastCursor = curNow;
            if (things.getVisibility() == View.VISIBLE)
                things.show(c, c.panels()); /* what tapping an item does changed */
        }
        Client.Placing pl = c.placing();
        if (pl != null) {
            salempocket.core.Res pres = Icons.res(c, pl.resId);
            String pn = pres != null && pres.tooltip != null ? pres.tooltip : Icons.pretty(c.world.resName(pl.resId));
            placeText.setText("Building " + pn + ": tap the ground where it goes, turn it, then Place. Walk with the stick.");
            snapButton.setText(pl.snap ? "Grid \u2713" : "Grid");
            if (placeCard.getVisibility() != View.VISIBLE) {
                closePanel();
                closeActions();
            }
            placeCard.setVisibility(View.VISIBLE);
        } else {
            placeCard.setVisibility(View.GONE);
        }
        if (charPanel.getVisibility() == View.VISIBLE)
            charPanel.show(c);
        if (kinPanel.getVisibility() == View.VISIBLE)
            kinPanel.show(c, false);
        partyRow(c);
        String hint = c.hint();
        String ht = hint == null || hint.isEmpty() ? null : hint + "   \u2715";
        hintBanner.setText(ht == null ? "" : ht);
        hintBanner.setVisibility(ht == null || ht.equals(hiddenHint) ? View.GONE : View.VISIBLE);
        int pg = c.progress();
        progBox.setVisibility(pg >= 0 && c.make() == null ? View.VISIBLE : View.GONE);
        if (pg >= 0) {
            progBar.setProgress(Math.min(100, pg));
            progText.setText(pg + "%");
        }
        humours.setVisibility(humours.values == null ? View.GONE : View.VISIBLE);
        humours.invalidate();
        /* speed */
        int sp = c.speed(), mx = c.speedMax();
        if (sp != shownSpeed || mx != shownMax) {
            shownSpeed = sp;
            shownMax = mx;
            speedBar.removeAllViews();
            if (sp >= 0)
                for (int i = 0; i < SPEEDS.length; i++) {
                    final int k = i;
                    Button b = Ui.button(this, SPEEDS[i], i == sp);
                    b.setTextSize(12);
                    b.setPadding(Ui.dp(this, 9), 0, Ui.dp(this, 9), 0);
                    b.setEnabled(i <= mx);
                    b.setAlpha(i <= mx ? 1f : 0.35f);
                    b.setOnClickListener(v -> c.setSpeed(k));
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(this, 34));
                    lp.setMargins(0, 0, Ui.dp(this, 4), 0);
                    speedBar.addView(b, lp);
                }
        }
        /* an action waiting for a target */
        String cur = c.cursor();
        if (cur != null) {
            armed.setText("Tap what to " + cursorName(cur) + " (a thing, or an item in your bag)  \u00b7  tap here to stop");
            armed.setVisibility(View.VISIBLE);
        } else {
            armed.setVisibility(View.GONE);
        }
        /* a recipe */
        Client.Make mk = c.make();
        if (mk != null) {
            craftText.setText(mk.name);
            fillSpecs(c, craftIn, mk.inputs);
            fillSpecs(c, craftOut, mk.outputs);
            int pr = c.progress();
            craftProg.setVisibility(pr >= 0 ? View.VISIBLE : View.GONE);
            if (pr >= 0)
                craftProg.setProgress(pr);
            if (craftCard.getVisibility() != View.VISIBLE) {
                closePanel();
                closeActions();
                craftCard.setVisibility(View.VISIBLE);
                for (View v : controls)
                    v.setVisibility(View.GONE);
            }
        } else if (craftCard.getVisibility() == View.VISIBLE) {
            craftCard.setVisibility(View.GONE);
            for (View v : controls)
                v.setVisibility(View.VISIBLE);
        }
        /* fighting */
        List<Long> foes = c.foes();
        /* only foes that are still about (the game keeps a fight going a while after they've gone) */
        World.Gob me = c.world.gob(c.player());
        List<World.Gob> near = new java.util.ArrayList<World.Gob>();
        for (long id : foes) {
            World.Gob g = c.world.gob(id);
            if (g != null && (me == null || Math.hypot(g.rc.x - me.rc.x, g.rc.y - me.rc.y) < 40 * World.TILE))
                near.add(g);
        }
        String key = foes.toString();
        if (!key.equals(foesKey)) {
            foesKey = key;
            combatHidden = false; /* a new foe: show the bar again */
        }
        if (!near.isEmpty() && !combatHidden) {
            World.Gob f = c.foe() >= 0 && c.world.gob(c.foe()) != null ? c.world.gob(c.foe()) : near.get(0);
            String fn = f.buddy != null ? f.buddy : Icons.pretty(c.world.resName(f.resId));
            combatText.setText("Fighting " + fn + (near.size() > 1 ? " and " + (near.size() - 1) + " more" : "")
                               + "  \u00b7  tap a move, then tap where to use it");
            if (combatBar.getVisibility() != View.VISIBLE || combatButtons.getChildCount() == 0)
                combatMoves(c);
            combatBar.setVisibility(View.VISIBLE);
            combatChip.setVisibility(View.GONE);
        } else {
            combatBar.setVisibility(View.GONE);
            combatChip.setVisibility(!near.isEmpty() ? View.VISIBLE : View.GONE);
        }
    }

    private boolean combatHidden;
    private String foesKey = "";
    private Button combatChip;

    /** "gfx/hud/curs/dig" as "dig". */
    static String cursorName(String res) {
        String n = res.substring(res.lastIndexOf('/') + 1);
        return n.isEmpty() ? "use it" : n;
    }

    private void fillSpecs(Client c, LinearLayout into, List<int[]> specs) {
        into.removeAllViews();
        for (int[] sp : specs) {
            FrameLayout cell = new FrameLayout(this);
            cell.addView(new ThingsPanel.Pic(this, Icons.of(c, sp[0])));
            if (sp[1] >= 0) {
                TextView n = Ui.label(this, String.valueOf(sp[1]), 11, Ui.TEXT, true);
                n.setShadowLayer(3, 0, 0, 0xff000000);
                FrameLayout.LayoutParams np = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                                                                           Gravity.BOTTOM | Gravity.RIGHT);
                np.setMargins(0, 0, Ui.dp(this, 3), 0);
                cell.addView(n, np);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46));
            lp.setMargins(0, Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 6));
            into.addView(cell, lp);
        }
    }

    /** The attack and move actions you have, as buttons for the fight. */
    private void combatMoves(Client c) {
        combatButtons.removeAllViews();
        for (World.Pagina p : c.world.paginae()) {
            if (!p.res.startsWith("paginae/atk/"))
                continue;
            salempocket.core.Res r = App.get().looks.get(p.res, p.ver);
            if (r == null || r.action == null || r.action.ad.length == 0)
                continue;
            final String[] ad = r.action.ad;
            Button b = Ui.button(this, r.action.name, ad.length > 0 && "atk".equals(ad[0]));
            b.setTextSize(12);
            b.setEnabled(p.enabled);
            b.setAlpha(p.enabled ? 1f : 0.4f);
            b.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), 0);
            b.setOnClickListener(v -> c.act(ad));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(this, 40));
            lp.setMargins(0, Ui.dp(this, 4), Ui.dp(this, 6), 0);
            combatButtons.addView(b, lp);
        }
    }

    @Override
    public void itemOptions(int item, List<String> options) {
        things.itemOptions(item, options);
    }
}
