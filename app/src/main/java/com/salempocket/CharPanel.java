package com.salempocket;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import salempocket.core.Client;
import salempocket.core.Res;

/**
 * Your character, as the desktop's character sheet: inspiration, each proficiency's level and learning points (raise
 * it when there are enough), the skills you know, and the skills you can learn with what they cost.
 */
final class CharPanel extends LinearLayout {
    interface Listener {
        void closeChar();
    }

    private final Listener listener;
    private final LinearLayout body;
    private final TextView head;
    private Client client;
    /** Which list shows: proficiencies, or skills. */
    private boolean skills;
    private final Button profTab, skillTab;

    CharPanel(Context ctx, Listener l) {
        super(ctx);
        listener = l;
        setOrientation(VERTICAL);
        setBackground(Ui.box(ctx, Ui.alpha(Ui.PANEL, 248), Ui.LINE, 16));
        setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 8), Ui.dp(ctx, 10), Ui.dp(ctx, 8));

        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        profTab = Ui.button(ctx, "Proficiencies", true);
        skillTab = Ui.button(ctx, "Skills", false);
        profTab.setOnClickListener(v -> {
            skills = false;
            show(client);
        });
        skillTab.setOnClickListener(v -> {
            skills = true;
            show(client);
        });
        LayoutParams tp = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(ctx, 40));
        tp.setMargins(0, 0, Ui.dp(ctx, 6), 0);
        top.addView(profTab, tp);
        top.addView(skillTab, new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(ctx, 40)));
        top.addView(new View(ctx), new LayoutParams(0, 1, 1));
        Button close = Ui.button(ctx, "\u2715", false);
        close.setTextSize(16);
        close.setPadding(0, 0, 0, 0);
        close.setOnClickListener(v -> listener.closeChar());
        top.addView(close, new LayoutParams(Ui.dp(ctx, 44), Ui.dp(ctx, 44)));
        addView(top);

        head = Ui.label(ctx, "", 13, Ui.TEXT2, false);
        head.setPadding(Ui.dp(ctx, 2), Ui.dp(ctx, 6), 0, Ui.dp(ctx, 4));
        addView(head);
        ScrollView sc = new ScrollView(ctx);
        body = new LinearLayout(ctx);
        body.setOrientation(VERTICAL);
        sc.addView(body);
        addView(sc, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
    }

    void show(Client c) {
        client = c;
        body.removeAllViews();
        if (c == null)
            return;
        Context ctx = getContext();
        restyle(profTab, !skills);
        restyle(skillTab, skills);
        Client.Sheet sh = c.sheet();
        head.setText(sh.inspiration >= 0 ? String.format(java.util.Locale.ROOT, "Inspiration: %,d", sh.inspiration)
                                         : "The game hasn't sent your character yet.");
        if (!skills) {
            for (String[] p : Client.PROFICIENCIES) {
                final String code = p[0];
                int[] e = sh.exp.get(code);
                int lvl = c.proficiency(code);
                LinearLayout r = new LinearLayout(ctx);
                r.setOrientation(HORIZONTAL);
                r.setGravity(Gravity.CENTER_VERTICAL);
                r.setPadding(0, Ui.dp(ctx, 4), 0, Ui.dp(ctx, 4));
                LinearLayout txt = new LinearLayout(ctx);
                txt.setOrientation(VERTICAL);
                txt.addView(Ui.label(ctx, p[1] + (lvl >= 0 ? "  " + lvl : ""), 14, Ui.TEXT, true));
                if (e != null) {
                    final int cap = e[0], exp = e[1];
                    txt.addView(Ui.label(ctx, String.format(java.util.Locale.ROOT, "%,d / %,d learning points", exp, cap), 12, Ui.TEXT2, false));
                    View bar = new View(ctx) {
                        final Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);
                        final RectF rr = new RectF();

                        @Override
                        protected void onDraw(Canvas cv) {
                            float d = getResources().getDisplayMetrics().density;
                            pt.setColor(0xff0f151c);
                            rr.set(0, 0, getWidth(), getHeight());
                            cv.drawRoundRect(rr, 3 * d, 3 * d, pt);
                            pt.setColor(exp >= cap && cap > 0 ? 0xff4ea320 : 0xff06a8ff);
                            rr.set(0, 0, cap > 0 ? getWidth() * Math.min(1f, exp / (float) cap) : 0, getHeight());
                            cv.drawRoundRect(rr, 3 * d, 3 * d, pt);
                        }
                    };
                    LayoutParams bp = new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(ctx, 6));
                    bp.setMargins(0, Ui.dp(ctx, 3), 0, 0);
                    txt.addView(bar, bp);
                }
                r.addView(txt, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
                if (e != null && e[2] != 0) {
                    /* enough points: raise a level */
                    Button b = Ui.button(ctx, "Raise", true);
                    b.setTextSize(13);
                    b.setOnClickListener(v -> {
                        client.raise(code);
                        show(client);
                    });
                    LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(ctx, 40));
                    lp.setMargins(Ui.dp(ctx, 8), 0, 0, 0);
                    r.addView(b, lp);
                }
                body.addView(r);
            }
        } else {
            body.addView(Ui.label(ctx, "To learn", 13, Ui.ACCENT, true));
            if (sh.learnable.isEmpty())
                body.addView(Ui.label(ctx, "Nothing to learn yet.", 13, Ui.TEXT2, false));
            for (final Client.Skill sk : sh.learnable) {
                LinearLayout r = new LinearLayout(ctx);
                r.setOrientation(HORIZONTAL);
                r.setGravity(Gravity.CENTER_VERTICAL);
                r.setPadding(0, Ui.dp(ctx, 4), 0, Ui.dp(ctx, 4));
                r.addView(new ThingsPanel.Pic(ctx, Icons.of(c, sk.resId)), new LayoutParams(Ui.dp(ctx, 36), Ui.dp(ctx, 36)));
                StringBuilder cost = new StringBuilder();
                boolean can = true;
                for (int i = 0; i < sk.costAttr.length; i++) {
                    int[] e = sh.exp.get(sk.costAttr[i]);
                    if (e == null || e[1] < sk.costPts[i])
                        can = false;
                    cost.append(i > 0 ? ", " : "").append(Client.proficiencyName(sk.costAttr[i])).append(' ').append(String.format(java.util.Locale.ROOT, "%,d", sk.costPts[i]));
                }
                TextView t = Ui.label(ctx, skillName(c, sk) + "\n" + cost, 13, Ui.TEXT, false);
                t.setPadding(Ui.dp(ctx, 8), 0, Ui.dp(ctx, 4), 0);
                r.addView(t, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
                Button b = Ui.button(ctx, "Learn", can);
                b.setTextSize(13);
                b.setEnabled(can);
                b.setAlpha(can ? 1 : 0.45f);
                b.setOnClickListener(v -> {
                    client.learn(sk);
                    show(client);
                });
                r.addView(b, new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(ctx, 40)));
                body.addView(r);
            }
            TextView kh = Ui.label(ctx, "Known (" + sh.known.size() + ")", 13, Ui.ACCENT, true);
            kh.setPadding(0, Ui.dp(ctx, 12), 0, Ui.dp(ctx, 2));
            body.addView(kh);
            StringBuilder known = new StringBuilder();
            for (Client.Skill sk : sh.known)
                known.append(known.length() > 0 ? ", " : "").append(skillName(c, sk));
            body.addView(Ui.label(ctx, known.length() == 0 ? "None yet." : known.toString(), 13, Ui.TEXT, false));
        }
    }

    private static String skillName(Client c, Client.Skill sk) {
        Res r = Icons.res(c, sk.resId);
        return r != null && r.tooltip != null ? r.tooltip : Icons.pretty(sk.name);
    }

    private void restyle(Button b, boolean on) {
        b.setTextColor(on ? Ui.ON_ACCENT : Ui.TEXT);
        b.setBackground(Ui.box(getContext(), on ? Ui.ACCENT : Ui.FIELD, on ? 0 : Ui.LINE, 8));
    }
}
