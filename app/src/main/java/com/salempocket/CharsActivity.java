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
        col.setBackgroundColor(Ui.BG);
        col.setPadding(Ui.dp(this, 24), Ui.dp(this, 40), Ui.dp(this, 24), Ui.dp(this, 24));
        col.addView(Ui.label(this, "Characters", 26, Ui.TEXT, true));
        status = Ui.label(this, "Waiting for the list\u2026", 14, Ui.TEXT2, false);
        status.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 18));
        col.addView(status);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        col.addView(list);
        android.widget.Button log = Ui.button(this, "Log", false);
        log.setOnClickListener(v -> Ui.showLog(this));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(this, 44));
        llp.topMargin = Ui.dp(this, 20);
        col.addView(log, llp);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Ui.BG);
        sv.addView(col);
        setContentView(sv);
        getWindow().setStatusBarColor(Ui.BG);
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
        for (final String n : names) {
            TextView row = Ui.label(this, n, 18, Ui.TEXT, true);
            row.setBackground(Ui.box(this, Ui.PANEL, Ui.LINE, 10));
            row.setPadding(Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 18), Ui.dp(this, 16));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = Ui.dp(this, 10);
            row.setOnClickListener(v -> play(n));
            list.addView(row, lp);
        }
        status.setText(names.isEmpty() ? "Waiting for the list\u2026" : "Tap a character to play.");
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
