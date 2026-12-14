package io.github.samaliyan.timeatlas;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.res.ColorStateList;
import android.os.Build;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Self-update from GitHub Releases.
 * 1) reads the latest release (its notes end with "code=N", the build number of the APK);
 * 2) if N is newer, asks the user; 3) downloads the APK with a progress dialog and checks it;
 * 4) hands it to Android's installer, which always shows its own confirmation.
 * Only HTTPS addresses on github.com / githubusercontent.com are followed.
 */
final class Updater {
    static final String REPO = "samaliyan/TimeAtlas";
    static final String REPO_URL = "https://github.com/" + REPO;
    private static final String API = "https://api.github.com/repos/" + REPO + "/releases/latest";
    private static final String APK_URL = REPO_URL + "/releases/latest/download/TimeAtlas.apk";
    // Published with every release; not counted against GitHub's API limit (60 checks an hour per address).
    private static final String LATEST_URL = REPO_URL + "/releases/latest/download/latest.json";
    private static final String ACTION = "io.github.samaliyan.timeatlas.INSTALL_RESULT";
    private static final int MAX_APK = 30 * 1024 * 1024;
    private static final Pattern CODE = Pattern.compile("code=(\\d{1,9})");

    private final Activity act;
    private final Context app;
    private final Ui ui;
    // One download and one installation at a time for the whole app (the screens each have an Updater).
    private static volatile boolean checking, downloading, cancelled;
    private static BroadcastReceiver receiver;
    private static volatile int sessionId = -1;
    private static volatile String token;
    private static volatile Intent pendingConfirm;     // the installer's "Install?" screen not shown yet

    static boolean isDownloading() {
        return downloading;
    }

    /** Shows the installer's confirmation if it could not be opened while the app was in the background. */
    static void resumePending(Activity a) {
        Intent confirm = pendingConfirm;
        if (confirm == null) return;
        pendingConfirm = null;
        cancelReadyNotice(a);
        try {
            a.startActivity(confirm);
        } catch (RuntimeException e) {
            Toast.makeText(a, R.string.install_failed, Toast.LENGTH_LONG).show();
        }
    }

    private static void cancelReadyNotice(Context c) {
        android.app.NotificationManager nm = c.getSystemService(android.app.NotificationManager.class);
        if (nm != null) nm.cancel(77);
    }

    Updater(Activity a, Ui ui) {
        act = a;
        app = a.getApplicationContext();
        this.ui = ui;
    }

    /** Deletes a downloaded APK left from an earlier update (after it was installed or abandoned). */
    static void cleanup(Context c) {
        if (downloading || receiver != null) return;
        File dir = new File(c.getCacheDir(), "update");
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (!f.delete()) f.deleteOnExit();
        }
    }

    int versionCode() {
        try {
            PackageInfo pi = act.getPackageManager().getPackageInfo(act.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? (int) pi.getLongVersionCode() : versionCodeOld(pi);
        } catch (Exception e) {
            return 0;
        }
    }

    @SuppressWarnings("deprecation")
    private static int versionCodeOld(PackageInfo pi) {
        return pi.versionCode;
    }

    String versionName() {
        try {
            String n = act.getPackageManager().getPackageInfo(act.getPackageName(), 0).versionName;
            return n != null ? n : "?";
        } catch (Exception e) {
            return "?";
        }
    }

    // ------------------------------------------------------------------ check

    /** @param silent true when called automatically: no message unless an update exists. */
    void check(final boolean silent) {
        if (checking || downloading) return;
        checking = true;
        if (!silent) Toast.makeText(act, R.string.checking, Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                String version, notes;
                int code;
                JSONObject j;
                try {
                    j = new JSONObject(readText(LATEST_URL, 20000));     // {"version","code","notes"}
                    version = j.getString("version");
                    code = j.getInt("code");
                    notes = j.optString("notes", "");
                } catch (Exception first) {
                    j = new JSONObject(readText(API, 20000));            // older releases have no latest.json
                    String body = j.optString("body", "");
                    Matcher m = CODE.matcher(body);
                    code = m.find() ? Integer.parseInt(m.group(1)) : 0;
                    version = j.optString("tag_name", "").replaceFirst("^[vV]", "");
                    notes = CODE.matcher(body).replaceAll("").trim();
                }
                final String fVersion = version, fNotes = notes;
                final int fCode = code;
                new Store(act).setLastUpdateCheck(System.currentTimeMillis());
                ui(() -> {
                    if (fCode > versionCode()) offer(fVersion, fCode, fNotes);
                    else if (!silent) Toast.makeText(act, R.string.up_to_date, Toast.LENGTH_SHORT).show();
                });
            } catch (Exception e) {
                if (!silent) ui(() -> Toast.makeText(act, R.string.check_failed, Toast.LENGTH_LONG).show());
            } finally {
                checking = false;
            }
        }, "update-check").start();
    }

    private void offer(String version, int code, String notes) {
        StringBuilder msg = new StringBuilder(act.getString(R.string.update_message, version, code, versionName(), versionCode()));
        String n = shortNotes(notes, 260);
        if (!n.isEmpty()) msg.append("\n\n").append(n);
        new AlertDialog.Builder(act, ui.dialogTheme())
                .setTitle(R.string.update_title)
                .setMessage(msg)
                .setPositiveButton(R.string.update_now, (d, w) -> download())
                .setNegativeButton(R.string.later, null)
                .show();
    }

    /** Release notes for the dialog: markdown marks removed, cut at a whole line, at most {@code max} characters. */
    static String shortNotes(String notes, int max) {
        String n = notes.replaceAll("(?m)^#+\\s*", "").replaceAll("(?m)^\\s*[-*]\\s+", "\u2022 ").trim();
        if (n.length() <= max) return n;
        int cut = n.lastIndexOf('\n', max);
        return (cut > 0 ? n.substring(0, cut) : n.substring(0, max)).trim() + "\n\u2026";
    }

    // ------------------------------------------------------------------ download

    private void download() {
        if (downloading) return;
        downloading = true;
        cancelled = false;

        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(ui.dp(24), ui.dp(8), ui.dp(24), 0);
        final ProgressBar bar = new ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setIndeterminate(true);
        bar.setProgressTintList(ColorStateList.valueOf(ui.accent));
        bar.setIndeterminateTintList(ColorStateList.valueOf(ui.accent));
        final TextView pct = ui.text(14, ui.sub, Ui.REGULAR);
        pct.setText(R.string.downloading);
        box.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ui.dp(8);
        box.addView(pct, lp);
        final AlertDialog dlg = new AlertDialog.Builder(act, ui.dialogTheme())
                .setTitle(R.string.update_title)
                .setView(box)
                .setCancelable(false)
                .setNegativeButton(android.R.string.cancel, (d, w) -> cancelled = true)
                .show();

        new Thread(() -> {
            File dir = new File(act.getCacheDir(), "update");
            File tmp = new File(dir, "download.tmp"), apk = new File(dir, "TimeAtlas.apk");
            try {
                if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cache");
                HttpURLConnection c = open(APK_URL, 30000);
                long len = c.getContentLengthLong();
                int total = 0, last = -1;
                boolean zip = false;
                try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(tmp)) {
                    if (len > MAX_APK) throw new IOException("too big");
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        if (cancelled) throw new IOException("cancelled");
                        if (total == 0 && n >= 2) zip = buf[0] == 'P' && buf[1] == 'K';
                        total += n;
                        if (total > MAX_APK) throw new IOException("too big");
                        out.write(buf, 0, n);
                        if (len > 0) {
                            final int p = (int) (total * 100L / len);
                            if (p != last) {
                                last = p;
                                ui(() -> {
                                    bar.setIndeterminate(false);
                                    bar.setProgress(p);
                                    pct.setText(act.getString(R.string.downloading_pct, p));
                                });
                            }
                        }
                    }
                } finally {
                    c.disconnect();
                }
                if (!zip || total < 10_000) throw new IOException("not an apk");
                PackageInfo pi = app.getPackageManager().getPackageArchiveInfo(tmp.getAbsolutePath(), 0);
                if (pi == null || !app.getPackageName().equals(pi.packageName)) throw new IOException("wrong package");
                int code = Build.VERSION.SDK_INT >= 28 ? (int) pi.getLongVersionCode() : versionCodeOld(pi);
                if (code <= versionCode()) throw new IOException("not newer");
                if (apk.exists() && !apk.delete()) throw new IOException("cache");
                if (!tmp.renameTo(apk)) throw new IOException("rename");
                ui(() -> dismiss(dlg));
                install(apk);              // also when the screen was rotated or closed meanwhile
            } catch (Exception e) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                final boolean byUser = cancelled;
                ui(() -> {
                    dismiss(dlg);
                    if (!byUser) Toast.makeText(act, R.string.download_failed, Toast.LENGTH_LONG).show();
                });
            } finally {
                downloading = false;
            }
        }, "update-download").start();
    }

    // ------------------------------------------------------------------ install

    @SuppressLint("InlinedApi")
    private void install(final File apk) {
        new Thread(() -> {
            PackageInstaller pi = app.getPackageManager().getPackageInstaller();
            int id = -1;
            boolean committed = false, registeredHere = receiver == null;
            try {
                registerReceiver(app);
                PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                params.setAppPackageName(app.getPackageName());
                id = pi.createSession(params);
                sessionId = id;
                try (PackageInstaller.Session s = pi.openSession(id)) {
                    try (OutputStream o = s.openWrite("TimeAtlas.apk", 0, apk.length()); InputStream in = new FileInputStream(apk)) {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                        s.fsync(o);
                    } catch (IOException e) {
                        s.abandon();
                        throw e;
                    }
                    token = UUID.randomUUID().toString();
                    Intent it = new Intent(ACTION).setPackage(app.getPackageName()).putExtra("token", token);
                    // Mutable: the installer adds the result to this intent. (The flag is ignored before Android 12.)
                    int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE;
                    s.commit(PendingIntent.getBroadcast(app, id, it, flags).getIntentSender());
                    committed = true;
                }
            } catch (Exception e) {
                if (!committed && id >= 0) {
                    try {
                        pi.abandonSession(id);
                    } catch (RuntimeException ignored) {
                        // already gone
                    }
                }
                if (registeredHere) unregister(app);      // an earlier installation may still be waiting for it
                new android.os.Handler(android.os.Looper.getMainLooper()).post(() ->
                        Toast.makeText(app, R.string.install_failed, Toast.LENGTH_LONG).show());
            }
        }, "update-install").start();
    }

    /**
     * The installer answers through a broadcast. It is registered on the application context so the answer
     * still arrives if the screen that started the update is closed meanwhile; it unregisters itself at the end.
     */
    @SuppressLint("InlinedApi")
    private static synchronized void registerReceiver(final Context app) {
        if (receiver != null) return;
        receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context ctx, Intent it) {
                // Accept only the answer for our own session (older Android lets any app send broadcasts).
                if (it.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -2) != sessionId || token == null
                        || !token.equals(it.getStringExtra("token"))) return;
                int st = it.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
                if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    Intent confirm = confirmIntent(it);
                    if (confirm != null) {
                        confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        // Android 10+ does not open screens for an app in the background: then a notification
                        // carries the "Install" step until the user taps it.
                        if (inForeground()) {
                            try {
                                app.startActivity(confirm);
                                return;
                            } catch (Exception ignored) {
                                // fall back to the notification
                            }
                        }
                        // Kept as well: opening TimeAtlas again shows it (also when notifications are off).
                        pendingConfirm = confirm;
                        PendingIntent tap = PendingIntent.getActivity(app, 5, confirm,
                                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                        Notifier.post(app, Notifier.CH_ALERTS, 77, app.getString(R.string.update_ready),
                                app.getString(R.string.update_ready_text), tap);
                    }
                    return;
                }
                pendingConfirm = null;
                cancelReadyNotice(app);
                if (st == PackageInstaller.STATUS_FAILURE_CONFLICT || st == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE) {
                    Toast.makeText(app, R.string.install_conflict, Toast.LENGTH_LONG).show();
                } else if (st != PackageInstaller.STATUS_SUCCESS && st != PackageInstaller.STATUS_FAILURE_ABORTED) {
                    Toast.makeText(app, R.string.install_failed, Toast.LENGTH_LONG).show();
                }
                unregister(app);
            }
        };
        // Not exported on Android 13+; on older versions the random token above rejects foreign broadcasts.
        app.registerReceiver(receiver, new IntentFilter(ACTION), Context.RECEIVER_NOT_EXPORTED);
    }

    @SuppressWarnings("deprecation")
    private static Intent confirmIntent(Intent it) {
        return Build.VERSION.SDK_INT >= 33 ? it.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class)
                : (Intent) it.getParcelableExtra(Intent.EXTRA_INTENT);
    }

    private static boolean inForeground() {
        android.app.ActivityManager.RunningAppProcessInfo info = new android.app.ActivityManager.RunningAppProcessInfo();
        android.app.ActivityManager.getMyMemoryState(info);
        return info.importance <= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND;
    }

    private static synchronized void unregister(Context app) {
        try {
            if (receiver != null) app.unregisterReceiver(receiver);
        } catch (Exception ignored) {
            // already unregistered
        }
        receiver = null;
    }

    /**
     * Called when the screen goes away. Leaving the app stops a running download; a rotation or theme
     * change does not (the download goes on and installs when done). A started installation always finishes.
     */
    void destroy() {
        if (act.isFinishing() && !act.isChangingConfigurations()) cancelled = true;
    }

    // ------------------------------------------------------------------ network helpers

    private static boolean hostOk(String h) {
        if (h == null) return false;
        h = h.toLowerCase(Locale.ROOT);
        return h.equals("github.com") || h.equals("api.github.com") || h.endsWith(".githubusercontent.com");
    }

    private static HttpURLConnection open(String url, int timeoutMs) throws IOException {
        for (int hop = 0; hop < 6; hop++) {
            URL u = new URL(url);
            if (!"https".equals(u.getProtocol()) || !hostOk(u.getHost())) throw new IOException("host");
            HttpURLConnection c = (HttpURLConnection) u.openConnection();
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", "TimeAtlas-updater");
            c.setRequestProperty("Accept", "application/vnd.github+json, application/octet-stream, */*");
            int st;
            try {
                st = c.getResponseCode();
            } catch (IOException e) {
                c.disconnect();
                throw e;
            }
            if (st >= 300 && st < 400) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null) throw new IOException("redirect");
                url = new URL(u, loc).toString();
                continue;
            }
            if (st != 200) {
                c.disconnect();
                throw new IOException("http " + st);
            }
            return c;
        }
        throw new IOException("too many redirects");
    }

    private static String readText(String url, int timeoutMs) throws IOException {
        HttpURLConnection c = open(url, timeoutMs);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n, total = 0;
            while ((n = in.read(buf)) > 0 && total < 512 * 1024) {
                bo.write(buf, 0, n);
                total += n;
            }
            return bo.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    private void ui(Runnable r) {
        act.runOnUiThread(() -> {
            if (!act.isFinishing() && !act.isDestroyed()) r.run();
        });
    }

    private static void dismiss(AlertDialog d) {
        try {
            if (d.isShowing()) d.dismiss();
        } catch (Exception ignored) {
            // window already gone
        }
    }
}
