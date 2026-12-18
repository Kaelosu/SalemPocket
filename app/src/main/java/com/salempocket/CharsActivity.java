package com.salempocket;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

import salempocket.core.Client;

/** Your characters, as the game server lists them: tap one to play it. */
public class CharsActivity extends Activity implements Client.Events {
    private LinearLayout list;
    private TextView status;
    private boolean chosen;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackground(SalemLook.card(this));
        col.setPadding(Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 20), Ui.dp(this, 18));
        col.addView(SalemLook.title(this, "Your Colonists", 30));
        status = SalemLook.text(this, "Waiting for the list\u2026", 14, false);
        status.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        status.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 14));
        col.addView(status);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        col.addView(list);
        /* what the server puts up to make a new character */
        form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        col.addView(form);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        newChar = SalemLook.button(this, "New character", true);
        newChar.setOnClickListener(v -> {
            Client c = App.get().client;
            if (c != null) {
                c.newCharacter();
                status.setText("Making a new character\u2026");
            }
        });
        newChar.setVisibility(android.view.View.GONE);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(0, Ui.dp(this, 46), 1);
        np.rightMargin = Ui.dp(this, 8);
        row.addView(newChar, np);
        android.widget.Button log = SalemLook.button(this, "Log", false);
        log.setOnClickListener(v -> Ui.showLog(this));
        row.addView(log, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(this, 46)));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rp.topMargin = Ui.dp(this, 14);
        col.addView(row, rp);
        setContentView(LoginActivity.framed(this, col));
        SalemLook.statusBar(this);
    }

    private LinearLayout form;
    private android.widget.Button newChar;

    /** The server's character-making form: its text, boxes to fill in and buttons, as they are. */
    private void showForm(Client c) {
        form.removeAllViews();
        for (final Client.FormPart f : c.form()) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(this, 6);
            switch (f.type) {
                case "lbl":
                    form.addView(SalemLook.text(this, f.text, 15, true), lp);
                    break;
                case "text": {
                    final android.widget.EditText e = new android.widget.EditText(this);
                    e.setText(f.text);
                    e.setSingleLine(true);
                    SalemLook.field(e);
                    e.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
                    LinearLayout r = new LinearLayout(this);
                    r.setOrientation(LinearLayout.HORIZONTAL);
                    r.addView(e, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
                    android.widget.Button ok = SalemLook.button(this, "OK", true);
                    ok.setOnClickListener(v -> c.formAct(f, e.getText().toString(), false));
                    LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(this, 44));
                    op.leftMargin = Ui.dp(this, 6);
                    r.addView(ok, op);
                    form.addView(r, lp);
                    break;
                }
                case "chk": {
                    final android.widget.CheckBox k = new android.widget.CheckBox(this);
                    k.setText(f.text);
                    k.setTextColor(SalemLook.INK);
                    k.setOnClickListener(v -> c.formAct(f, null, k.isChecked()));
                    form.addView(k, lp);
                    break;
                }
                default: {
                    android.widget.Button b = SalemLook.button(this, f.text, true);
                    b.setOnClickListener(v -> c.formAct(f, null, false));
                    form.addView(b, lp);
                }
            }
        }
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
        if (c.inGame())
            inGame();
        else
            characters(c.characters());
    }

    @Override
    public void characters(List<String> names) {
        list.removeAllViews();
        Client cl = App.get().client;
        if (cl != null) {
            newChar.setVisibility(cl.canMakeCharacter() ? android.view.View.VISIBLE : android.view.View.GONE);
            showForm(cl);
        }
        for (final String n : names) {
            TextView row = SalemLook.text(this, n, 19, true);
            android.graphics.drawable.GradientDrawable rb = new android.graphics.drawable.GradientDrawable();
            rb.setColor(0xfffaf3df);
            rb.setCornerRadius(Ui.dp(this, 5));
            rb.setStroke(Ui.dp(this, 1), SalemLook.RIM);
            row.setBackground(rb);
            row.setPadding(Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 18), Ui.dp(this, 16));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = Ui.dp(this, 10);
            row.setOnClickListener(v -> play(n));
            list.addView(row, lp);
        }
        status.setText(names.isEmpty() ? (cl != null && cl.canMakeCharacter() ? "No colonists yet: make one." : "Waiting for the list\u2026")
                                       : "Tap a colonist to play.");
    }

    private void play(String name) {
        Client c = App.get().client;
        if (c == null || chosen)
            return;
        chosen = true;
        status.setText("Entering the game as " + name + "\u2026");
        c.play(name);
        /* if the game screen hasn't come in a while, say so, and let another try happen */
        list.postDelayed(() -> {
            Client cc = App.get().client;
            if (!isFinishing() && cc != null && !cc.inGame()) {
                chosen = false;
                status.setText("The game hasn't opened " + name + " yet. Tap it to try again, or tap Log and send me what it says.");
                status.setTextColor(Ui.ERR);
            }
        }, 20000);
    }

    @Override
    public void inGame() {
        startActivity(new Intent(this, GameActivity.class));
        finish();
    }

    @Override
    public void message(String text) {
        status.setText(text);
    }

    @Override
    public void ended(String why) {
        status.setText("Disconnected: " + why);
        status.setTextColor(Ui.ERR);
    }

    @Override
    public void onBackPressed() {
        Client c = App.get().client;
        if (c != null)
            c.logout();
        super.onBackPressed();
    }

    @Override
    public void panels() {
    }

    @Override
    public void menu(salempocket.core.Panels.Menu menu) {
    }

    @Override
    public void status() {
    }

    @Override
    public void itemOptions(int item, java.util.List<String> options) {
    }
}
