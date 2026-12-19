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
        prefs = getSharedPreferences("login", MODE_PRIVATE);
        /* as the desktop's login: the game's painting, and over it the tan box with the fields and "Log in" */
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackground(SalemLook.card(this));
        col.setPadding(Ui.dp(this, 22), Ui.dp(this, 18), Ui.dp(this, 22), Ui.dp(this, 16));

        col.addView(SalemLook.text(this, "User name", 15, true));
        user = field("", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        col.addView(user);
        passLabel = SalemLook.text(this, "Password", 15, true);
        col.addView(passLabel);
        pass = field("", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        /* hidden as dots (single-line mode had undone that), with an eye to show it while you check it */
        pass.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());
        pass.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 52), Ui.dp(this, 12));
        android.widget.FrameLayout pw = new android.widget.FrameLayout(this);
        pw.setLayoutParams(pass.getLayoutParams());
        pass.setLayoutParams(new android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                                                                         android.widget.FrameLayout.LayoutParams.WRAP_CONTENT));
        pw.addView(pass);
        final android.widget.TextView eye = new android.widget.TextView(this);
        eye.setText("\uD83D\uDC41");
        eye.setTextSize(20);
        eye.setAlpha(0.45f);
        eye.setGravity(android.view.Gravity.CENTER);
        eye.setContentDescription("Show password");
        eye.setOnClickListener(v -> {
            boolean hidden = pass.getTransformationMethod() instanceof android.text.method.PasswordTransformationMethod;
            int at = pass.getSelectionEnd();
            pass.setTransformationMethod(hidden ? null : android.text.method.PasswordTransformationMethod.getInstance());
            pass.setSelection(Math.max(0, Math.min(at, pass.getText().length())));
            eye.setAlpha(hidden ? 1f : 0.45f);
            eye.setContentDescription(hidden ? "Hide password" : "Show password");
        });
        pw.addView(eye, new android.widget.FrameLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48),
                                                                    android.view.Gravity.END | android.view.Gravity.CENTER_VERTICAL));
        col.addView(pw);
        passBox = pw;
        /* with a saved login: no password needed, and a way to type one anyway (another account, a new token) */
        remembered = SalemLook.text(this, "", 14, false);
        remembered.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 10));
        remembered.setOnClickListener(v -> showPassword(true));
        col.addView(remembered);

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(android.view.Gravity.CENTER_VERTICAL);
        keep = new CheckBox(this);
        keep.setText("Remember me");
        keep.setTextColor(SalemLook.INK);
        keep.setTypeface(SalemLook.SERIF_BOLD);
        keep.setButtonTintList(android.content.res.ColorStateList.valueOf(0xff3b2614));
        bottom.addView(keep, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        go = SalemLook.button(this, "Log in", true);
        go.setTextSize(17);
        bottom.addView(go, new LinearLayout.LayoutParams(Ui.dp(this, 120), Ui.dp(this, 44)));
        col.addView(bottom);

        status = SalemLook.text(this, "", 14, true);
        status.setPadding(0, Ui.dp(this, 8), 0, 0);
        col.addView(status);

        /* the server, out of the way (it's almost never changed) */
        host = field("Server", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        host.setText(prefs.getString("host", Client.DEFAULT_HOST));
        host.setVisibility(android.view.View.GONE);
        TextView srv = SalemLook.text(this, "Server\u2026", 12, false);
        srv.setPadding(0, Ui.dp(this, 6), 0, 0);
        srv.setOnClickListener(v -> {
            host.setVisibility(host.getVisibility() == android.view.View.VISIBLE ? android.view.View.GONE : android.view.View.VISIBLE);
        });
        col.addView(srv);
        col.addView(host);

        String saved = prefs.getString("account", "");
        user.setText(saved);
        boolean hasToken = !prefs.getString("token", "").isEmpty() && !saved.isEmpty();
        keep.setChecked(hasToken || prefs.getBoolean("keep", true));
        showPassword(!hasToken);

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
        outer.setGravity(android.view.Gravity.TOP);
        /* under the painting (drawn across the width, 4:3) */
        int top = a.getResources().getDisplayMetrics().widthPixels * 3 / 4 + Ui.dp(a, 10);
        outer.setPadding(Ui.dp(a, 26), top, Ui.dp(a, 26), Ui.dp(a, 40));
        outer.addView(card, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        sv.addView(outer);
        root.addView(sv, new android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                                                                      android.widget.FrameLayout.LayoutParams.MATCH_PARENT, 0));
        return root;
    }

    private android.view.View passBox;
    private android.widget.TextView passLabel, remembered;

    /** The password box, or (with a saved login) a line saying it isn't needed, which brings the box back if tapped. */
    private void showPassword(boolean show) {
        passBox.setVisibility(show ? android.view.View.VISIBLE : android.view.View.GONE);
        passLabel.setVisibility(show ? android.view.View.VISIBLE : android.view.View.GONE);
        remembered.setVisibility(show ? android.view.View.GONE : android.view.View.VISIBLE);
        remembered.setText("\u2714 Remembered on this phone: no password needed.\nTap here to use a password instead.");
        if (show)
            pass.requestFocus();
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
        lp.topMargin = Ui.dp(this, 3);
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
            showPassword(true);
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
                SharedPreferences.Editor e = prefs.edit().putString("host", h).putString("account", u).putBoolean("keep", k);
                if (k && l.token != null)
                    e.putString("token", Base64.encodeToString(l.token, Base64.NO_WRAP));
                else if (!k)
                    e.remove("token");
                e.apply();
                final boolean saved = k && (l.token != null || useToken);
                runOnUiThread(() -> {
                    say("Connecting to the game\u2026", false);
                    showPassword(!saved);
                });
                App.get().client = Client.connect(h, l, App.get());
                runOnUiThread(() -> {
                    busy = false;
                    go.setEnabled(true);
                    say("", false);
                    startActivity(new Intent(this, CharsActivity.class));
                });
            } catch (Auth.Refused r) {
                if (useToken) {
                    prefs.edit().remove("token").apply();
                    runOnUiThread(() -> showPassword(true));
                }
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
