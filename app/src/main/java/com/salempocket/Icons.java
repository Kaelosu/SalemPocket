package com.salempocket;

import android.graphics.Bitmap;

import salempocket.core.Client;
import salempocket.core.MapPainter;
import salempocket.core.Panels;
import salempocket.core.Res;

/** Items' pictures and names, from the game's resources (fetched as needed; null until they arrive). */
final class Icons {
    private Icons() {
    }

    static Res res(Client c, int resId) {
        if (c == null || resId < 0)
            return null;
        String n = c.world.resName(resId);
        return n == null ? null : App.get().looks.get(n, c.world.resVersion(resId));
    }

    static Bitmap of(Client c, int resId) {
        Res r = res(c, resId);
        return r == null ? null : CanvasGfx.bitmap(r.image());
    }

    static Bitmap of(String resName) {
        if (resName == null)
            return null;
        Res r = App.get().looks.get(resName);
        return r == null ? null : CanvasGfx.bitmap(r.image());
    }

    /** An item's name: from its description, else its resource's own name, else the resource's file name. */
    static String name(Client c, Panels.Item it) {
        if (it.name != null)
            return it.name;
        Res r = res(c, it.resId);
        if (r != null && r.tooltip != null)
            return r.tooltip;
        return pretty(c == null ? null : c.world.resName(it.resId));
    }

    static String name(String resName) {
        Res r = resName == null ? null : App.get().looks.get(resName);
        if (r != null && r.tooltip != null)
            return r.tooltip;
        return pretty(resName);
    }

    static String pretty(String res) {
        String s = MapPainter.shortName(res);
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
