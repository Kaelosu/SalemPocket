package com.salempocket;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Keeps the app up to date from GitHub: asks the repository's Releases page for the newest build, and if it's newer
 * than this one, offers to download and install it (Android asks you to confirm the install).
 */
final class Updater {
    static final String LATEST = "https://api.github.com/repos/Kaelosu/SalemPocket/releases/latest";

    private Updater() {
    }

    /** This app's build number (GitHub builds are 100 + their run number). */
    static long installed(Context c) {
        try {
            android.content.pm.PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    /** Looks for a newer build; `quiet`: say nothing if there's none or the check fails. */
    static void check(final Activity a, final boolean quiet) {
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(LATEST).openConnection();
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                JSONObject r = new JSONObject(new String(read(c.getInputStream()), "UTF-8"));
                String tag = r.getString("tag_name");
                long run = Long.parseLong(tag.replaceAll("[^0-9]", ""));
                String url = null;
                long size = 0;
                JSONArray as = r.getJSONArray("assets");
                for (int i = 0; i < as.length(); i++) {
                    JSONObject o = as.getJSONObject(i);
                    if (o.getString("name").endsWith(".apk")) {
                        url = o.getString("browser_download_url");
                        size = o.getLong("size");
                    }
                }
                long mine = installed(a);
                Client_trace("update: newest is " + tag + ", this is " + mine);
                final String fu = url;
                final long fs = size;
                if (url != null && 100 + run > mine) {
                    a.runOnUiThread(() -> offer(a, run, fu, fs));
                } else if (!quiet) {
                    a.runOnUiThread(() -> new AlertDialog.Builder(a).setMessage("You have the newest build.").setPositiveButton("OK", null).show());
                }
            } catch (Exception e) {
                Client_trace("update: couldn't check: " + e);
                if (!quiet)
                    a.runOnUiThread(() -> new AlertDialog.Builder(a).setMessage("Couldn't check for a new build: " + e.getMessage())
                        .setPositiveButton("OK", null).show());
            }
        }, "salempocket-update").start();
    }

    static void Client_trace(String s) {
        salempocket.core.Client.trace(s);
    }

    private static void offer(final Activity a, long run, final String url, long size) {
        if (a.isFinishing())
            return;
        new AlertDialog.Builder(a).setTitle("New build " + run)
            .setMessage("A newer Salem Pocket is on GitHub (" + (size / 1024) + " KB). Download and install it now?")
            .setPositiveButton("Install", (d, w) -> download(a, url)).setNegativeButton("Not now", null).show();
    }

    /** Downloads the APK and hands it to Android's installer (which asks you to confirm). */
    private static void download(final Activity a, final String url) {
        /* Android asks once whether this app may install apps */
        if (Build.VERSION.SDK_INT >= 26 && !a.getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(a).setTitle("Allow updates")
                .setMessage("To install new builds itself, Salem Pocket needs your permission to install apps. Turn on \"Allow from this source\", then come back and tap Install again.")
                .setPositiveButton("Open settings", (d, w) -> a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                                                                         Uri.parse("package:" + a.getPackageName()))))
                .setNegativeButton("Cancel", null).show();
            return;
        }
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(a, 20), Ui.dp(a, 12), Ui.dp(a, 20), Ui.dp(a, 4));
        final TextView t = Ui.label(a, "Downloading\u2026", 14, Ui.TEXT, false);
        final ProgressBar bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        box.addView(t);
        box.addView(bar);
        final AlertDialog dlg = new AlertDialog.Builder(a).setTitle("Updating").setView(box).setCancelable(false).create();
        dlg.show();
        new Thread(() -> {
            try {
                PackageInstaller pi = a.getPackageManager().getPackageInstaller();
                PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                int sid = pi.createSession(sp);
                PackageInstaller.Session s = pi.openSession(sid);
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setInstanceFollowRedirects(true);
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                long total = c.getContentLengthLong();
                try (InputStream in = c.getInputStream(); OutputStream out = s.openWrite("salempocket.apk", 0, total > 0 ? total : -1)) {
                    byte[] buf = new byte[65536];
                    long got = 0;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        got += n;
                        if (total > 0) {
                            final int pct = (int) (got * 100 / total);
                            a.runOnUiThread(() -> bar.setProgress(pct));
                        }
                    }
                    s.fsync(out);
                }
                Intent done = new Intent(a, UpdateReceiver.class);
                int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                PendingIntent pend = PendingIntent.getBroadcast(a, sid, done, fl);
                s.commit(pend.getIntentSender());
                s.close();
                Client_trace("update: downloaded, handed to the installer");
                a.runOnUiThread(dlg::dismiss);
            } catch (Exception e) {
                Client_trace("update: failed: " + e);
                a.runOnUiThread(() -> {
                    dlg.dismiss();
                    new AlertDialog.Builder(a).setMessage("The update didn't work: " + e.getMessage()).setPositiveButton("OK", null).show();
                });
            }
        }, "salempocket-download").start();
    }

    static byte[] read(InputStream in) throws java.io.IOException {
        try (InputStream i = in) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            int n;
            while ((n = i.read(b)) > 0)
                o.write(b, 0, n);
            return o.toByteArray();
        }
    }
}
