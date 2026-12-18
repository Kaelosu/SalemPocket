package com.salempocket;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.InputType;
import android.util.Base64;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

import salempocket.core.Auth;
import salempocket.core.Client;

/**
 * Logging in: account and password, or the login token saved last time ("Stay logged in" keeps a token from the
 * login server, never the password). Then connects to the game server and goes to the character list.
 */
public class LoginActivity extends Activity implements Client.Events {
    private EditText user, pass, host;
    private CheckBox keep;
    private TextView status;
    private Button go;
    private SharedPreferences prefs;
    private volatile boolean busy;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        /* a newer build on GitHub? offer it */
        Updater.check(this, true);
        prefs = getSharedPreferences("login", MODE_PRIVATE);
        /* the game's painted login picture behind a parchment card */
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackground(SalemLook.card(this));
        col.setPadding(Ui.dp(this, 22), Ui.dp(this, 18), Ui.dp(this, 22), Ui.dp(this, 20));

        col.addView(SalemLook.title(this, "Salem", 40));
        TextView sub = SalemLook.text(this, "Pocket \u00b7 a colonist's companion", 14, false);
        sub.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        sub.setPadding(0, 0, 0, Ui.dp(this, 18));
        col.addView(sub);

        user = field("Account", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        pass = field("Password", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        col.addView(user);
        col.addView(pass);
        keep = new CheckBox(this);
        keep.setText("Stay logged in (keeps a login token, never your password)");
        keep.setTextColor(SalemLook.INK2);
        keep.setTypeface(SalemLook.SERIF);
        keep.setButtonTintList(android.content.res.ColorStateList.valueOf(SalemLook.WAX));
        keep.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        col.addView(keep);
        host = field("Server", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        host.setText(prefs.getString("host", Client.DEFAULT_HOST));
        col.addView(host);

        go = SalemLook.button(this, "Enter the Colony", true);
        go.setTextSize(17);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 52));
        lp.topMargin = Ui.dp(this, 16);
        col.addView(go, lp);
        status = SalemLook.text(this, "", 14, false);
        status.setPadding(0, Ui.dp(this, 12), 0, 0);
        col.addView(status);

        String saved = prefs.getString("account", "");
        user.setText(saved);
        boolean hasToken = !prefs.getString("token", "").isEmpty() && !saved.isEmpty();
        keep.setChecked(hasToken);
        if (hasToken)
            pass.setHint("Password (not needed: logged in with your saved token)");

        go.setOnClickListener(v -> login());
        setContentView(framed(this, col));
        SalemLook.statusBar(this);
    }

    /** The backdrop, and over it the card, low on the screen so the picture's title shows above. */
    static android.view.View framed(Activity a, LinearLayout card) {
        android.widget.FrameLayout root = new android.widget.FrameLayout(a);
        root.setBackgroundColor(SalemLook.NIGHT);
        root.addView(new SalemLook.Backdrop(a), new android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                                                                                         android.widget.FrameLayout.LayoutParams.MATCH_PARENT, 0));
        ScrollView sv = new ScrollView(a);
        sv.setFillViewport(true);
        LinearLayout outer = new LinearLayout(a);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setGravity(android.view.Gravity.BOTTOM);
        outer.setPadding(Ui.dp(a, 18), Ui.dp(a, 150), Ui.dp(a, 18), Ui.dp(a, 28));
        outer.addView(card, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        sv.addView(outer);
        root.addView(sv, new android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                                                                      android.widget.FrameLayout.LayoutParams.MATCH_PARENT, 0));
        return root;
    }

    private EditText field(String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(type);
        e.setSingleLine(true);
        SalemLook.field(e);
        e.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(this, 10);
        e.setLayoutParams(lp);
        return e;
    }

    @Override
    protected void onResume() {
        super.onResume();
        App.get().showTo(this);
    }

    private void say(String s, boolean bad) {
        status.setText(s);
        status.setTextColor(bad ? SalemLook.WAX : SalemLook.INK2);
    }

    private void login() {
        if (busy)
            return;
        final String u = user.getText().toString().trim(), p = pass.getText().toString(), h = host.getText().toString().trim();
        final boolean k = keep.isChecked();
        final String savedAcct = prefs.getString("account", ""), savedTok = prefs.getString("token", "");
        if (u.isEmpty()) {
            say("Enter your account name.", true);
            return;
        }
        final boolean useToken = p.isEmpty() && !savedTok.isEmpty() && u.equals(savedAcct);
        if (p.isEmpty() && !useToken) {
            say("Enter your password.", true);
            return;
        }
        busy = true;
        go.setEnabled(false);
        say("Logging in\u2026", false);
        pass.setText("");
        new Thread(() -> {
            try {
                Client.Login l;
                if (useToken)
                    l = Client.loginToken(h, u, Base64.decode(savedTok, Base64.NO_WRAP));
                else
                    l = Client.loginPassword(h, u, p, k);
                SharedPreferences.Editor e = prefs.edit().putString("host", h).putString("account", u);
                if (k && l.token != null)
                    e.putString("token", Base64.encodeToString(l.token, Base64.NO_WRAP));
                else if (!k)
                    e.remove("token");
                e.apply();
                runOnUiThread(() -> say("Connecting to the game\u2026", false));
                App.get().client = Client.connect(h, l, App.get());
                runOnUiThread(() -> {
                    busy = false;
                    go.setEnabled(true);
                    say("", false);
                    startActivity(new Intent(this, CharsActivity.class));
                });
            } catch (Auth.Refused r) {
                if (useToken)
                    prefs.edit().remove("token").apply();
                fail("The login server said: " + r.getMessage() + (useToken ? " (the saved token is cleared; enter your password)" : ""));
            } catch (Exception ex) {
                fail("Couldn't log in: " + ex.getMessage());
            }
        }, "login").start();
    }

    private void fail(String s) {
        runOnUiThread(() -> {
            busy = false;
            go.setEnabled(true);
            say(s, true);
        });
    }

    /* the game's news while this screen shows (only the end matters here) */
    @Override
    public void characters(List<String> names) {
    }

    @Override
    public void inGame() {
    }

    @Override
    public void message(String text) {
    }

    @Override
    public void ended(String why) {
        say("Disconnected: " + why, true);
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
