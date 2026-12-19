package com.salempocket;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import java.util.List;

import java.io.File;

import salempocket.core.Client;
import salempocket.core.Panels;
import salempocket.core.ResLoader;

/**
 * The app: holds the one game connection while you move between screens, and passes the game's news (characters,
 * entering the game, messages, the end) to whichever screen is showing, on the main thread.
 */
public class App extends Application implements Client.Events {
    static App instance;
    final Handler main = new Handler(Looper.getMainLooper());
    volatile Client client;
    volatile Client.Events screen;
    /** The game's pictures and textures, from its resource server, kept in the app's cache folder. */
    ResLoader looks;

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        /* kept in the app's own files (not its cache, which Android may empty), so each resource downloads once */
        looks = new ResLoader(ResLoader.DEFAULT_BASE, new File(getFilesDir(), "res"));
    }

    static App get() {
        return instance;
    }

    void showTo(Client.Events s) {
        screen = s;
    }

    @Override
    public void characters(final List<String> names) {
        main.post(() -> {
            Client.Events s = screen;
            if (s != null)
                s.characters(names);
        });
    }

    @Override
    public void inGame() {
        main.post(() -> {
            Client.Events s = screen;
            if (s != null)
                s.inGame();
        });
    }

    @Override
    public void message(final String text) {
        main.post(() -> {
            Client.Events s = screen;
            if (s != null)
                s.message(text);
        });
    }

    @Override
    public void ended(final String why) {
        main.post(() -> {
            client = null;
            Client.Events s = screen;
            if (s != null)
                s.ended(why);
        });
    }

    @Override
    public void panels() {
        main.post(() -> {
            Client.Events s = screen;
            if (s != null)
                s.panels();
        });
    }

    @Override
    public void menu(final Panels.Menu m) {
        main.post(() -> {
            Client.Events s = screen;
            if (s != null)
                s.menu(m);
        });
    }

    @Override
    public void status() {
        main.post(() -> {
            Client.Events s = screen;
            if (s != null)
                s.status();
        });
    }

    @Override
    public void itemOptions(final int item, final List<String> options) {
        main.post(() -> {
            Client.Events s = screen;
            if (s != null)
                s.itemOptions(item, options);
        });
    }

    @Override
    public void chat(final int channel, final String from, final String text, final boolean notice) {
        main.post(() -> {
            Client.Events s = screen;
            if (s != null)
                s.chat(channel, from, text, notice);
        });
    }

    private Sounds sounds;

    /** The game's sounds (made on first use). */
    Sounds sounds() {
        if (sounds == null) {
            sounds = new Sounds(getCacheDir());
            sounds.on = getSharedPreferences("view", MODE_PRIVATE).getBoolean("sound", true);
            sounds.musicOn = getSharedPreferences("view", MODE_PRIVATE).getBoolean("music", true);
        }
        return sounds;
    }

    @Override
    public void music(final String res, final boolean loop) {
        main.post(() -> sounds().music(res, loop));
    }

    @Override
    public void sound(final String res, final double vol, final double speed) {
        main.post(() -> sounds().play(res, vol, speed));
    }
}
