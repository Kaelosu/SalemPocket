package com.salempocket;

import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import salempocket.core.Res;

/**
 * The game's sounds: each sound resource's Ogg Vorbis clips written to the app's cache once, loaded into a SoundPool,
 * and played (one of a resource's clips at random, as the desktop does). A sound whose resource isn't here yet is
 * tried again for a little while; one that comes too late isn't played.
 */
final class Sounds {
    private final SoundPool pool;
    private final File dir;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Random rnd = new Random();
    /** Clips loaded: resource name -> pool ids and volumes. */
    private final Map<String, int[]> loaded = new HashMap<String, int[]>();
    private final Map<String, float[]> vols = new HashMap<String, float[]>();
    /** Each clip's file, and whether it is long (SoundPool cuts sounds off at about five seconds: those play whole
     *  through a MediaPlayer of their own). */
    private final Map<String, File[]> files = new HashMap<String, File[]>();
    private final Map<String, boolean[]> longs = new HashMap<String, boolean[]>();
    private static final int LONG_BYTES = 40 * 1024;
    /** Pool ids that finished loading, and plays waiting for theirs. */
    private final java.util.Set<Integer> ready = new java.util.HashSet<Integer>();
    private final Map<Integer, float[]> waiting = new HashMap<Integer, float[]>();
    boolean on = true;
    float volume = 0.8f;

    Sounds(File cacheDir) {
        dir = new File(cacheDir, "sfx");
        dir.mkdirs();
        pool = new SoundPool.Builder().setMaxStreams(8)
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .build();
        pool.setOnLoadCompleteListener((p, id, status) -> {
            if (status != 0) {
                salempocket.core.Client.trace("sfx: a clip couldn't be decoded (" + status + ")");
                return;
            }
            ready.add(id);
            float[] w = waiting.remove(id);
            if (w != null)
                p.play(id, w[0], w[0], 1, 0, w[1]);
        });
    }

    /** Plays a sound resource (on the main thread). */
    void play(String res, double vol, double speed) {
        if (!on || res == null)
            return;
        quiet = vol < 0;
        play(res, (float) (vol < 0 ? 1 : vol), (float) speed, System.currentTimeMillis() + 3000);
    }

    /** Not logging (an overlay's resource, which mostly has no sounds). */
    private boolean quiet;

    private void log(String s) {
        if (!quiet)
            salempocket.core.Client.trace("sfx: " + s);
    }

    private void play(final String res, final float vol, final float speed, final long until) {
        int[] ids = loaded.get(res);
        if (ids == null) {
            Res r = App.get().looks.get(res);
            if (r == null) {
                /* on its way: a moment more, then give up (a late sound is worse than none) */
                if (System.currentTimeMillis() < until && App.get().looks.failure(res) == null)
                    main.postDelayed(() -> play(res, vol, speed, until), 150);
                else
                    log(res + " not here in time (" + App.get().looks.failure(res) + ")");
                return;
            }
            List<Object[]> clips = r.sounds();
            ids = new int[clips.size()];
            float[] vs = new float[clips.size()];
            File[] fs = new File[clips.size()];
            boolean[] ls = new boolean[clips.size()];
            for (int i = 0; i < clips.size(); i++) {
                try {
                    File f = new File(dir, res.replace('/', '_') + "-" + i + ".ogg");
                    if (!f.isFile()) {
                        FileOutputStream o = new FileOutputStream(f);
                        o.write((byte[]) clips.get(i)[0]);
                        o.close();
                    }
                    fs[i] = f;
                    ls[i] = ((byte[]) clips.get(i)[0]).length > LONG_BYTES;
                    ids[i] = ls[i] ? -1 : pool.load(f.getPath(), 1);
                    vs[i] = (float) (double) (Double) clips.get(i)[1];
                } catch (Exception e) {
                    ids[i] = 0;
                    log(res + " couldn't be loaded: " + e);
                }
            }
            loaded.put(res, ids);
            vols.put(res, vs);
            files.put(res, fs);
            longs.put(res, ls);
        }
        if (ids.length == 0)
            return;
        salempocket.core.Client.trace("sfx: play " + res + " (" + ids.length + " clips)");
        int k = rnd.nextInt(ids.length);
        int id = ids[k];
        if (id == 0)
            return;
        float v = Math.max(0, Math.min(1, vol * vols.get(res)[k] * volume));
        float rate = Math.max(0.5f, Math.min(2f, speed <= 0 ? 1 : speed));
        if (longs.get(res)[k]) {
            /* a long one (an NPC speaking): played whole */
            try {
                final android.media.MediaPlayer mp = new android.media.MediaPlayer();
                mp.setDataSource(files.get(res)[k].getPath());
                mp.setVolume(v, v);
                mp.setOnCompletionListener(m -> m.release());
                mp.setOnErrorListener((m, a, b) -> {
                    m.release();
                    return true;
                });
                mp.prepare();
                mp.start();
            } catch (Exception e) {
                log(res + " couldn't be played: " + e);
            }
            return;
        }
        if (ready.contains(id))
            pool.play(id, v, v, 1, 0, rate);
        else
            waiting.put(id, new float[] {v, rate});
    }

    /* ---------------------------------------------------------------- music */

    private android.media.MediaPlayer music;
    private String musicRes;
    float musicVolume = 0.45f;
    boolean musicOn = true;

    /** Plays the game's music (a resource with Ogg clips), looping if asked; "" or null stops it. */
    void music(final String res, final boolean loop) {
        musicRes = res == null || res.isEmpty() ? null : res;
        stopMusic();
        if (musicRes != null && musicOn)
            startMusic(musicRes, loop, System.currentTimeMillis() + 60000);
    }

    private void startMusic(final String res, final boolean loop, final long until) {
        if (!res.equals(musicRes) || !musicOn)
            return;
        Res r = App.get().looks.get(res);
        if (r == null) {
            if (System.currentTimeMillis() < until && App.get().looks.failure(res) == null)
                main.postDelayed(() -> startMusic(res, loop, until), 500);
            else
                salempocket.core.Client.trace("music: " + res + " not here (" + App.get().looks.failure(res) + ")");
            return;
        }
        List<Object[]> clips = r.sounds();
        if (clips.isEmpty()) {
            salempocket.core.Client.trace("music: " + res + " has no clips");
            return;
        }
        try {
            File f = new File(dir, "music-" + res.replace('/', '_') + ".ogg");
            if (!f.isFile()) {
                FileOutputStream o = new FileOutputStream(f);
                o.write((byte[]) clips.get(0)[0]);
                o.close();
            }
            android.media.MediaPlayer mp = new android.media.MediaPlayer();
            mp.setDataSource(f.getPath());
            mp.setLooping(loop);
            mp.setVolume(musicVolume, musicVolume);
            mp.prepare();
            mp.start();
            music = mp;
            salempocket.core.Client.trace("music: " + res + (loop ? " (looping)" : ""));
        } catch (Exception e) {
            salempocket.core.Client.trace("music: " + res + " couldn't be played: " + e);
        }
    }

    void stopMusic() {
        if (music != null) {
            try {
                music.stop();
            } catch (Exception e) {
            }
            music.release();
            music = null;
        }
    }

    /** Pauses the music while the app is away, and picks it up again. */
    void pauseMusic(boolean pause) {
        if (music == null)
            return;
        try {
            if (pause)
                music.pause();
            else if (musicOn)
                music.start();
        } catch (Exception e) {
        }
    }
}
