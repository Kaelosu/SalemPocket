package com.salempocket;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.Button;
import android.widget.TextView;

/** The app's look, shared by its screens: dark slate with a teal accent, like the desktop Toolkit. */
final class Ui {
    static final int BG = 0xff0d1117, PANEL = 0xff131a22, FIELD = 0xff1a222c, LINE = 0xff34404e, TEXT = 0xffe6edf3, TEXT2 = 0xff9aa7b4,
        ACCENT = 0xff2dd4bf, ON_ACCENT = 0xff042f2a, ERR = 0xfff87171;

    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    static GradientDrawable box(Context c, int fill, int stroke, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(c, radiusDp));
        if (stroke != 0)
            d.setStroke(dp(c, 1), stroke);
        return d;
    }

    static TextView label(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold)
            t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static Button button(Context c, String s, boolean primary) {
        Button b = new Button(c);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(primary ? ON_ACCENT : TEXT);
        b.setBackground(box(c, primary ? ACCENT : FIELD, primary ? 0 : LINE, 8));
        b.setPadding(dp(c, 16), dp(c, 10), dp(c, 16), dp(c, 10));
        b.setGravity(Gravity.CENTER);
        b.setStateListAnimator(null);
        /* no minimum size from the platform's button style: sizes come from the text and padding */
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        return b;
    }

    static int alpha(int color, int a) {
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color));
    }

    /** The app's log (what happened, and any problems), with a button to copy it to send. */
    private static void copy(android.app.Activity a, String text) {
        android.content.ClipboardManager cm = (android.content.ClipboardManager) a.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
        if (cm != null)
            cm.setPrimaryClip(android.content.ClipData.newPlainText("Salem Pocket log", text));
        android.widget.Toast.makeText(a, "Log copied", android.widget.Toast.LENGTH_SHORT).show();
    }

    static void showLog(android.app.Activity a) {
        java.util.List<String> lines = new java.util.ArrayList<String>(salempocket.core.Client.traceLog());
        salempocket.core.ResLoader l = App.get().looks;
        lines.add("game resources this run: " + l.fromDisk + " from the phone, " + l.fetched + " downloaded, " + l.failures + " missing");
        final String all = lines.isEmpty() ? "(nothing logged yet)" : String.join("\n", lines);
        TextView t = label(a, all, 11, TEXT, false);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextIsSelectable(true);
        t.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 10));
        android.widget.ScrollView sv = new android.widget.ScrollView(a);
        sv.addView(t);
        sv.post(() -> sv.fullScroll(android.view.View.FOCUS_DOWN));
        /* long pastes get cut off: "Copy recent" takes just the last 60 lines (what just happened) */
        int from = Math.max(0, lines.size() - 60);
        final String recent = String.join("\n", lines.subList(from, lines.size()));
        new android.app.AlertDialog.Builder(a).setTitle("Log").setView(sv).setPositiveButton("Copy recent", (d, w) -> copy(a, recent))
            .setNeutralButton("Copy all", (d, w) -> copy(a, all)).setNegativeButton("Close", null).show();
    }
}
