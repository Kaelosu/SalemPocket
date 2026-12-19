package com.salempocket;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

import salempocket.core.Client;
import salempocket.core.World;

/**
 * People: your village's window, your party (its members in their colours, and a Leave button) and your kin list (online first). Tap someone
 * in your kin for what you can do: talk privately, invite them to your party, rename them, put them in a colour
 * group, or forget them.
 */
final class KinPanel extends LinearLayout {
    interface Listener {
        void closeKin();

        void openChatSoon();

        /** Shows the village window, opened at its tab. */
        void openVillage();
    }

    private final Listener listener;
    private final LinearLayout list;
    private Client client;
    /** Whose actions are showing (-1 none). */
    private int open = -1;
    private int shownKin = -1, shownParty = -1;

    KinPanel(Context ctx, Listener l) {
        super(ctx);
        listener = l;
        setOrientation(VERTICAL);
        setBackground(Ui.box(ctx, Ui.alpha(Ui.PANEL, 248), Ui.LINE, 16));
        setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 8), Ui.dp(ctx, 12), Ui.dp(ctx, 10));
        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(Ui.label(ctx, "People", 18, Ui.TEXT, true), new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        Button close = Ui.button(ctx, "\u2715", false);
        close.setTextSize(16);
        close.setPadding(0, 0, 0, 0);
        close.setOnClickListener(v -> listener.closeKin());
        top.addView(close, new LayoutParams(Ui.dp(ctx, 44), Ui.dp(ctx, 44)));
        addView(top);
        ScrollView sc = new ScrollView(ctx);
        list = new LinearLayout(ctx);
        list.setOrientation(VERTICAL);
        sc.addView(list);
        addView(sc, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
    }

    /** Fills it in again if something changed (or always, with `force`). */
    void show(Client c, boolean force) {
        client = c;
        if (c == null)
            return;
        if (!force && shownKin == c.kinVersion && shownParty == c.world.partyVersion)
            return;
        shownKin = c.kinVersion;
        shownParty = c.world.partyVersion;
        Context ctx = getContext();
        list.removeAllViews();

        if (c.hasVillage()) {
            Button vb = Ui.button(ctx, "\uD83C\uDFE0  Your village", true);
            vb.setOnClickListener(v -> listener.openVillage());
            LayoutParams vp = new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(ctx, 46));
            vp.setMargins(0, Ui.dp(ctx, 4), 0, Ui.dp(ctx, 4));
            list.addView(vb, vp);
        }

        List<World.Member> party = c.world.party();
        if (party.size() > 1) {
            list.addView(head("Party"));
            long leader = c.world.leader();
            for (World.Member m : party) {
                String n = c.memberName(m.id);
                TextView t = Ui.label(ctx, "\u25cf  " + (n != null ? n : "Someone out of sight") + (m.id == leader ? "  (leader)" : ""), 15,
                                      Ui.TEXT, false);
                t.setText(colourDot(m.color, t.getText().toString()));
                t.setPadding(0, Ui.dp(ctx, 6), 0, Ui.dp(ctx, 6));
                list.addView(t);
            }
            Button leave = Ui.button(ctx, "Leave party", false);
            leave.setOnClickListener(v -> c.leaveParty());
            LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(ctx, 44));
            lp.setMargins(0, Ui.dp(ctx, 4), 0, Ui.dp(ctx, 10));
            list.addView(leave, lp);
        }

        List<Client.Kin> kin = c.kin();
        int on = 0;
        for (Client.Kin k : kin)
            if (k.online)
                on++;
        list.addView(head(kin.isEmpty() ? "Kin (none yet: meet someone and tap \u201cMemorize\u201d)" : "Kin \u00b7 " + on + " of " + kin.size() + " online"));
        for (Client.Kin k : kin)
            list.addView(row(k));
    }

    private static CharSequence colourDot(int colour, String s) {
        android.text.SpannableString sp = new android.text.SpannableString(s);
        sp.setSpan(new android.text.style.ForegroundColorSpan(colour | 0xff000000), 0, 1, 0);
        return sp;
    }

    private TextView head(String s) {
        TextView t = Ui.label(getContext(), s, 13, Ui.TEXT2, true);
        t.setPadding(0, Ui.dp(getContext(), 10), 0, Ui.dp(getContext(), 4));
        return t;
    }

    private View row(final Client.Kin k) {
        Context ctx = getContext();
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(VERTICAL);
        int col = Client.KIN_COLOURS[Math.max(0, Math.min(7, k.group))];
        String name = k.name == null ? "?" : k.name;
        TextView t = Ui.label(ctx, "\u25cf  " + name + (k.online ? "" : "  \u00b7 offline"), 16, k.online ? Ui.TEXT : Ui.TEXT2, k.online);
        t.setText(colourDot(k.online ? col : 0xff555555, t.getText().toString()));
        t.setPadding(0, Ui.dp(ctx, 9), 0, Ui.dp(ctx, 9));
        t.setOnClickListener(v -> {
            open = open == k.id ? -1 : k.id;
            show(client, true);
        });
        box.addView(t);
        if (open == k.id) {
            LinearLayout acts = new LinearLayout(ctx);
            acts.setOrientation(HORIZONTAL);
            acts.addView(act("Chat", () -> {
                client.kinDo(k.id, "chat");
                listener.openChatSoon();
            }));
            acts.addView(act("Invite", () -> client.kinDo(k.id, "inv")));
            acts.addView(act("Rename", () -> rename(k)));
            acts.addView(act("Colour", () -> group(k)));
            acts.addView(act("Forget", () -> new AlertDialog.Builder(ctx).setMessage("Forget " + name + "? They'll leave your kin list.")
                .setPositiveButton("Forget", (d, w) -> client.kinDo(k.id, "rm")).setNegativeButton("Cancel", null).show()));
            android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(ctx);
            hs.setHorizontalScrollBarEnabled(false);
            hs.addView(acts);
            box.addView(hs);
        }
        View line = new View(ctx);
        line.setBackgroundColor(Ui.LINE);
        box.addView(line, new LayoutParams(LayoutParams.MATCH_PARENT, 1));
        return box;
    }

    private Button act(String s, Runnable r) {
        Button b = Ui.button(getContext(), s, false);
        b.setTextSize(13);
        b.setOnClickListener(v -> r.run());
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(getContext(), 42));
        lp.setMargins(0, 0, Ui.dp(getContext(), 6), Ui.dp(getContext(), 8));
        b.setLayoutParams(lp);
        return b;
    }

    private void rename(Client.Kin k) {
        final EditText e = new EditText(getContext());
        e.setInputType(InputType.TYPE_CLASS_TEXT);
        e.setText(k.name);
        new AlertDialog.Builder(getContext()).setTitle("Your name for them").setView(e)
            .setPositiveButton("Rename", (d, w) -> client.kinNick(k.id, e.getText().toString().trim())).setNegativeButton("Cancel", null).show();
    }

    private void group(Client.Kin k) {
        String[] names = {"White", "Green", "Red", "Blue", "Cyan", "Yellow", "Purple", "Orange"};
        new AlertDialog.Builder(getContext()).setTitle("Colour group").setItems(names, (d, w) -> client.kinGroup(k.id, w)).show();
    }
}
