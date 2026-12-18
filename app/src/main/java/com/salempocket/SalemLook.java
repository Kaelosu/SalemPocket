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
        private Bitmap art;
        private final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG), g = new Paint();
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
                g.setShader(new LinearGradient(0, 0, 0, hh, new int[] {0xff5b6f8c, 0xff9a8a78, 0xff3d4a2a, NIGHT}, new float[] {0, 0.35f, 0.62f, 1},
                                               Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, hh, g);
                return;
            }
            /* centre-crop, keeping the top (the title and the sky) in view */
            float s = Math.max(w / (float) art.getWidth(), hh / (float) art.getHeight());
            int sw = (int) (w / s), sh = (int) (hh / s);
            int sx = (art.getWidth() - sw) / 2;
            src.set(sx, 0, sx + sw, Math.min(art.getHeight(), sh));
            dst.set(0, 0, w, hh);
            c.drawBitmap(art, src, dst, p);
            /* darker toward the bottom, so the card reads */
            g.setShader(new LinearGradient(0, hh * 0.45f, 0, hh, 0x00000000, 0xb0000000, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, hh, g);
        }
    }

    /** A parchment card. */
    static GradientDrawable card(Context c) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {PARCH, PARCH_DARK});
        d.setCornerRadius(Ui.dp(c, 6));
        d.setStroke(Ui.dp(c, 2), RIM);
        return d;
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
        GradientDrawable d = new GradientDrawable();
        d.setColor(0xfffaf3df);
        d.setCornerRadius(Ui.dp(e.getContext(), 4));
        d.setStroke(Ui.dp(e.getContext(), 1), 0xff9c7a4c);
        e.setBackground(d);
    }

    /** A wax-red button with gold letters (main), or a quieter brown-ink one. */
    static Button button(Context c, String s, boolean main) {
        Button b = Ui.button(c, s, main);
        b.setTypeface(SERIF_BOLD);
        b.setTextColor(main ? GOLD : INK);
        GradientDrawable d = new GradientDrawable();
        d.setColor(main ? WAX : 0xffe8d8b0);
        d.setCornerRadius(Ui.dp(c, 5));
        d.setStroke(Ui.dp(c, main ? 2 : 1), main ? 0xff4a0d0d : RIM);
        b.setBackground(d);
        return b;
    }

    static void statusBar(Activity a) {
        a.getWindow().setStatusBarColor(NIGHT);
    }
}
