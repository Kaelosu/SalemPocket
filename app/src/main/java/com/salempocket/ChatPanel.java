package com.salempocket;

import android.content.Context;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

import salempocket.core.Client;

/**
 * The game's chat: a tab per channel (area, village, party, each private talk, logs), each showing how many new lines
 * it has; the open channel's lines; and a box to write in.
 */
final class ChatPanel extends LinearLayout {
    interface Listener {
        void closeChat();
    }

    private final Listener listener;
    private final LinearLayout tabs;
    private final TextView text;
    private final ScrollView scroll;
    private final EditText input;
    private final Button send;
    private Client client;
    /** The open channel's id, or -1 for the first. */
    int open = -1;

    ChatPanel(Context ctx, Listener l) {
        super(ctx);
        listener = l;
        setOrientation(VERTICAL);
        setBackground(Ui.box(ctx, Ui.alpha(Ui.PANEL, 248), Ui.LINE, 16));
        setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 8), Ui.dp(ctx, 10), Ui.dp(ctx, 8));

        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        HorizontalScrollView ts = new HorizontalScrollView(ctx);
        ts.setHorizontalScrollBarEnabled(false);
        tabs = new LinearLayout(ctx);
        tabs.setOrientation(HORIZONTAL);
        ts.addView(tabs);
        top.addView(ts, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        Button close = Ui.button(ctx, "\u2715", false);
        close.setTextSize(16);
        close.setPadding(0, 0, 0, 0);
        close.setOnClickListener(v -> listener.closeChat());
        LayoutParams cp = new LayoutParams(Ui.dp(ctx, 44), Ui.dp(ctx, 44));
        cp.setMargins(Ui.dp(ctx, 6), 0, 0, 0);
        top.addView(close, cp);
        addView(top);

        scroll = new ScrollView(ctx);
        text = Ui.label(ctx, "", 14, Ui.TEXT, false);
        text.setTextIsSelectable(true);
        text.setPadding(Ui.dp(ctx, 2), Ui.dp(ctx, 6), Ui.dp(ctx, 2), Ui.dp(ctx, 6));
        scroll.addView(text);
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        input = new EditText(ctx);
        input.setHint("Say something");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setSingleLine(true);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setTextColor(Ui.TEXT);
        input.setHintTextColor(Ui.alpha(Ui.TEXT2, 150));
        input.setBackground(Ui.box(ctx, Ui.FIELD, Ui.LINE, 8));
        input.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 10), Ui.dp(ctx, 12), Ui.dp(ctx, 10));
        input.setOnEditorActionListener((v, id, ev) -> {
            if (id == EditorInfo.IME_ACTION_SEND || (ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                sendLine();
                return true;
            }
            return false;
        });
        row.addView(input, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        send = Ui.button(ctx, "Send", true);
        send.setOnClickListener(v -> sendLine());
        LayoutParams sp = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(ctx, 44));
        sp.setMargins(Ui.dp(ctx, 6), 0, 0, 0);
        row.addView(send, sp);
        addView(row);
    }

    private void sendLine() {
        if (client == null || open < 0)
            return;
        String s = input.getText().toString();
        if (s.trim().isEmpty())
            return;
        client.say(open, s);
        input.setText("");
    }

    /** Shows the channels and the open one's lines (marking them seen). */
    void show(Client c) {
        client = c;
        tabs.removeAllViews();
        if (c == null)
            return;
        List<Client.Chat> chats = c.chats();
        Client.Chat cur = null;
        for (Client.Chat ch : chats)
            if (ch.id == open)
                cur = ch;
        if (cur == null && !chats.isEmpty())
            cur = chats.get(0);
        open = cur == null ? -1 : cur.id;
        if (cur != null && cur.unread > 0)
            c.chatSeen(cur.id);
        for (final Client.Chat ch : chats) {
            boolean on = ch.id == open;
            String label = ch.name + (ch.unread > 0 && !on ? "  \u25cf " + ch.unread : "");
            Button b = Ui.button(getContext(), label, on);
            b.setTextSize(13);
            b.setAllCaps(false);
            b.setPadding(Ui.dp(getContext(), 12), 0, Ui.dp(getContext(), 12), 0);
            b.setOnClickListener(v -> {
                open = ch.id;
                show(client);
            });
            LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(getContext(), 40));
            lp.setMargins(0, 0, Ui.dp(getContext(), 6), 0);
            tabs.addView(b, lp);
        }
        if (cur == null) {
            text.setText("No chat channels yet.");
            input.setEnabled(false);
            send.setEnabled(false);
            return;
        }
        StringBuilder t = new StringBuilder();
        java.text.DateFormat df = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT);
        for (String[] ln : cur.lines) {
            if (t.length() > 0)
                t.append('\n');
            t.append(df.format(new java.util.Date(Long.parseLong(ln[2])))).append("  ");
            if (ln[0] != null && !ln[0].isEmpty())
                t.append(ln[0]).append(": ");
            t.append(ln[1]);
        }
        text.setText(t.length() == 0 ? "Nothing said here yet." : t.toString());
        input.setEnabled(cur.canSend);
        send.setEnabled(cur.canSend);
        input.setHint(cur.canSend ? "Say something in " + cur.name : "You can't write here");
        scroll.post(() -> scroll.fullScroll(FOCUS_DOWN));
    }
}
