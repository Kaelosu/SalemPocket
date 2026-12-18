package com.salempocket;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import salempocket.core.Res;

/**
 * The login and character screens in Salem's own colours: the game's painted login picture behind (fetched from the
 * game's resource server when it has it; a dusk sky over dark woods until then), and a parchment card with a red
 * serif title, brown ink and wax-red buttons.
 */
final class SalemLook {
    private SalemLook() {
    }

    static final int PARCH = 0xfff1e4c3, PARCH_DARK = 0xffe2cfa0, INK = 0xff3b2614, INK2 = 0xff6f5434, RIM = 0xff6b4423, WAX = 0xff8e1b1b,
        GOLD = 0xffe9c97a, NIGHT = 0xff1b130b;

    static final Typeface SERIF = Typeface.create(Typeface.SERIF, Typeface.NORMAL), SERIF_BOLD = Typeface.create(Typeface.SERIF, Typeface.BOLD);

    /** The painted backdrop: the game's login picture, cropped to fill; a gradient until (or unless) it arrives. */
    static final class Backdrop extends View {
        private Bitmap art, small;
        private final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG), g = new Paint(), t = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Rect src = new Rect(), dst = new Rect();
        private final Handler h = new Handler(Looper.getMainLooper());
        private int tries;

        Backdrop(Context c) {
            super(c);
            fetch();
        }

        private void fetch() {
            try {
                Res r = App.get().looks.get("gfx/loginscr");
                Bitmap b = r == null ? null : CanvasGfx.bitmap(r.image());
                if (b != null) {
                    art = b;
                    invalidate();
                    return;
                }
                if (App.get().looks.failure("gfx/loginscr") != null)
                    return;
            } catch (RuntimeException e) {
                return;
            }
            if (++tries < 40)
                h.postDelayed(this::fetch, 500);
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), hh = getHeight();
            if (art == null) {
                /* until the game's painting comes: a dusk sky over dark hills, and the name as the painting has it */
                g.setShader(new LinearGradient(0, 0, 0, hh, new int[] {0xff6f8fb5, 0xffb9b3a3, 0xff4f6a33, 0xff22300f}, new float[] {0, 0.32f, 0.55f, 1},
                                               Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, hh, g);
                g.setShader(null);
                float d = getResources().getDisplayMetrics().density;
                t.setTypeface(SERIF_BOLD);
                t.setTextAlign(Paint.Align.CENTER);
                t.setTextSize(64 * d);
                t.setStyle(Paint.Style.STROKE);
                t.setStrokeWidth(5 * d);
                t.setColor(0xfff2d27a);
                c.drawText("SALEM", w / 2f, hh * 0.16f, t);
                t.setStyle(Paint.Style.FILL);
                t.setColor(0xffb3141c);
                c.drawText("SALEM", w / 2f, hh * 0.16f, t);
                return;
            }
            /* behind: the painting's woods, blurred (drawn small and stretched) and dimmed, filling the screen */
            if (small == null)
                small = Bitmap.createScaledBitmap(art, Math.max(1, art.getWidth() / 16), Math.max(1, art.getHeight() / 16), true);
            float s = Math.max(w / (float) small.getWidth(), hh / (float) small.getHeight());
            int sw = (int) (w / s), sh = Math.min(small.getHeight(), (int) (hh / s));
            int sx = (small.getWidth() - sw) / 2;
            src.set(sx, small.getHeight() - sh, sx + sw, small.getHeight());
            dst.set(0, 0, w, hh);
            c.drawBitmap(small, src, dst, p);
            g.setShader(null);
            g.setColor(0x66000000);
            c.drawRect(0, 0, w, hh, g);
            /* in front, at the top: the whole painting across the screen's width, title and all, as on the desktop */
            int fh = w * art.getHeight() / Math.max(1, art.getWidth());
            src.set(0, 0, art.getWidth(), art.getHeight());
            dst.set(0, 0, w, fh);
            c.drawBitmap(art, src, dst, p);
            float d = getResources().getDisplayMetrics().density;
            g.setShader(new LinearGradient(0, fh - 36 * d, 0, fh, 0x00000000, 0x66000000, Shader.TileMode.CLAMP));
            c.drawRect(0, fh - 36 * d, w, fh, g);
            g.setShader(null);
        }
    }

    /** The desktop's login box: a tan board with a dark rim and a thin gold line inside it. */
    static android.graphics.drawable.Drawable card(Context c) {
        GradientDrawable rim = new GradientDrawable();
        rim.setColor(0xff1e140b);
        rim.setCornerRadius(Ui.dp(c, 10));
        GradientDrawable gold = new GradientDrawable();
        gold.setColor(0xff9b6f35);
        gold.setCornerRadius(Ui.dp(c, 8));
        GradientDrawable board = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xffc2a982, 0xffb79e76, 0xffab9169});
        board.setCornerRadius(Ui.dp(c, 6));
        android.graphics.drawable.LayerDrawable l = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[] {rim, gold, board});
        int a = Ui.dp(c, 3), b = Ui.dp(c, 5);
        l.setLayerInset(1, a, a, a, a);
        l.setLayerInset(2, b, b, b, b);
        return l;
    }

    static TextView title(Context c, String s, float sp) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTypeface(SERIF_BOLD);
        t.setTextColor(WAX);
        t.setShadowLayer(Ui.dp(c, 2), Ui.dp(c, 1), Ui.dp(c, 1), 0x66000000);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        return t;
    }

    static TextView text(Context c, String s, float sp, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTypeface(bold ? SERIF_BOLD : SERIF);
        t.setTextColor(bold ? INK : INK2);
        return t;
    }

    static void field(EditText e) {
        e.setTextColor(INK);
        e.setHintTextColor(0x996f5434);
        e.setTypeface(SERIF);
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xffd9c8a6, 0xffe9dcc0});
        d.setCornerRadius(Ui.dp(e.getContext(), 3));
        d.setStroke(Ui.dp(e.getContext(), 1), 0xff5a3f22);
        e.setBackground(d);
    }

    /** A wax-red button with gold letters (main), or a quieter brown-ink one. */
    static Button button(Context c, String s, boolean main) {
        Button b = Ui.button(c, s, main);
        b.setTypeface(SERIF_BOLD);
        /* the desktop's "Log in": a dark wooden plate with white letters */
        b.setTextColor(main ? 0xfff4eedf : INK);
        GradientDrawable d = main ? new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xff4a3826, 0xff2b1f13, 0xff1a120a})
                                  : new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xffd9c8a6, 0xffc6b08a});
        d.setCornerRadius(Ui.dp(c, 3));
        d.setStroke(Ui.dp(c, 1), main ? 0xff0d0905 : 0xff5a3f22);
        b.setBackground(d);
        b.setShadowLayer(main ? Ui.dp(c, 1) : 0, 0, Ui.dp(c, 1), 0xff000000);
        return b;
    }

    static void statusBar(Activity a) {
        a.getWindow().setStatusBarColor(NIGHT);
    }
}
