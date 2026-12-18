package com.salempocket;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

/**
 * An on-screen stick: put your thumb down anywhere on it and push. Tells its listener the push as a direction on the
 * screen (x right, y down, each -1 to 1) while held, and when let go.
 */
final class Joystick extends View {
    interface Listener {
        void stick(float x, float y);

        void released();
    }

    Listener listener;
    private final Paint base = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG), knob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private boolean down;
    private float kx, ky;

    Joystick(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        base.setColor(0x400d1117);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(2 * dp);
        ring.setColor(0x80e6edf3);
        knob.setColor(Ui.alpha(Ui.ACCENT, 200));
    }

    private float radius() {
        return Math.min(getWidth(), getHeight()) / 2f - 6 * dp;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f, r = radius();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE: {
                float dx = e.getX() - cx, dy = e.getY() - cy;
                float l = (float) Math.hypot(dx, dy);
                if (l > r) {
                    dx = dx / l * r;
                    dy = dy / l * r;
                }
                down = true;
                kx = dx / r;
                ky = dy / r;
                if (listener != null)
                    listener.stick(kx, ky);
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                down = false;
                kx = ky = 0;
                if (listener != null)
                    listener.released();
                invalidate();
                return true;
            default:
                return true;
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f, r = radius();
        c.drawCircle(cx, cy, r, base);
        c.drawCircle(cx, cy, r, ring);
        knob.setAlpha(down ? 230 : 150);
        c.drawCircle(cx + kx * r, cy + ky * r, r * 0.38f, knob);
    }
}
