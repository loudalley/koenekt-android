package za.co.koenekt.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Till alerts on this phone (docs/ALERTS-DESIGN.md in the Reporter repo): the phone's own id for the relay, the
 * notifications, and the 15-minute check while the app is not on screen. Phase 2 (real push) wakes the same check.
 */
public final class AlertJob extends JobService {
    private static final int JOB = 4107, SUMMARY = 1;
    private static final String PREFS = "alerts", CHANNEL = "till_alerts";
    /**
     * For a relay that gives no alerts key yet: the My stores session while the app is in the background, in memory
     * only (as MainActivity's kept sessions). When Android stops the app this check then has nothing to ask with,
     * because the saved session opens only after the phone is unlocked.
     */
    static volatile String token = "";
    /** The app is on screen and looks for itself (the bell): no notification about what is in front of you. */
    static volatile boolean onScreen;

    // ------------------------------------------------------------------ the alerts-only key
    // William, 22 Dec 2026: the relay gives each phone a key that can read this phone's alerts and mark them read,
    // and nothing else (Authorization: AlertsKey ak_...; it ends with the session that asked for it). It must open
    // while the phone is locked, so its Keystore key asks for no unlock; the My stores session itself stays behind one.
    private static final String KEY_ALIAS = "koenekt.alerts-key.v1";
    static boolean hasKey(Context c) { return c.getSharedPreferences(PREFS, MODE_PRIVATE).contains("key"); }
    static void forget(Context c) { c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove("key").apply(); }
    private static SecretKey keystoreKey() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore"); store.load(null);
        if (!store.containsAlias(KEY_ALIAS)) {
            KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            g.init(new KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            g.generateKey();
        }
        return (SecretKey) store.getKey(KEY_ALIAS, null);
    }
    /** Keeps the key the relay just gave; anything that is not one is ignored (a relay from before the key sends none). */
    static void keep(Context c, String key) {
        if (!AppPolicy.alertsKeyOk(key)) return;
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE, keystoreKey());
            String stored = Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP) + ":" + Base64.encodeToString(cipher.doFinal(key.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
            c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("key", stored).apply();
        } catch (Exception ignored) { /* no key kept: the check falls back to the session held in memory */ }
    }
    /** The kept key, or "" (none, or it can no longer be read: then it is dropped and asked for again). */
    static String key(Context c) {
        String[] stored = c.getSharedPreferences(PREFS, MODE_PRIVATE).getString("key", "").split(":");
        if (stored.length != 2) return "";
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, keystoreKey(), new GCMParameterSpec(128, Base64.decode(stored[0], Base64.NO_WRAP)));
            String key = new String(cipher.doFinal(Base64.decode(stored[1], Base64.NO_WRAP)), StandardCharsets.UTF_8);
            if (AppPolicy.alertsKeyOk(key)) return key;
        } catch (Exception ignored) { }
        forget(c); return "";
    }

    /** This install's id: made once, not a secret (every call still needs the session). */
    static String device(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, MODE_PRIVATE);
        String id = p.getString("device", "");
        if (!AppPolicy.deviceOk(id)) { id = UUID.randomUUID().toString().replace("-", ""); p.edit().putString("device", id).apply(); }
        return id;
    }
    static boolean notificationsOn(Context c) { return c.getSystemService(NotificationManager.class).areNotificationsEnabled(); }

    /** The check runs only while this phone has an alert switched on. */
    static void schedule(Context c, boolean on) {
        JobScheduler s = c.getSystemService(JobScheduler.class);
        if (!on) { s.cancel(JOB); return; }
        if (s.getPendingJob(JOB) != null) return;
        // 15 minutes is Android's shortest period; in Doze a phone lying still stretches it. No network condition:
        // that needs the ACCESS_NETWORK_STATE permission on Android 14+, and a check without a connection just fails quietly.
        s.schedule(new JobInfo.Builder(JOB, new ComponentName(c, AlertJob.class)).setPeriodic(15 * 60 * 1000L).build());
    }

    @Override public boolean onStartJob(JobParameters params) {
        if (onScreen) return false;
        String key = key(this), session = token;
        if (key.isEmpty() && session.isEmpty()) return false;   // nothing to ask with until the app is opened again
        new Thread(() -> {
            try {
                JSONObject data = MainActivity.linkCall(AppPolicy.link() + "/api/alerts?device=" + device(this) + "&limit=20", "GET", null,
                        key.isEmpty() ? "Bearer " + session : "AlertsKey " + key);
                if (data.optBoolean("switched_on")) show(this, data); else schedule(this, false);
            } catch (MainActivity.SessionRejected e) {
                // the key ended (signed out elsewhere, password changed, 60 days): the app gets a new one when it is next opened
                if (key.isEmpty()) token = ""; else { forget(this); ended(this); }
            }
            catch (Exception ignored) { /* no connection: the next round asks again */ }
            jobFinished(params, false);
        }).start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters params) { return false; }

    /** "R 435.00", or "" for an event without an amount (drawer opened, manager approval). */
    static String amount(JSONObject a) { return a.isNull("amount") ? "" : StoreMath.money(a.optDouble("amount")); }
    static String text(JSONObject a, String key) { return a.isNull(key) ? "" : a.optString(key).trim(); }
    static String label(JSONObject a) {
        String label = text(a, "label");
        if (!label.isEmpty()) return label;
        for (String[] t : AppPolicy.ALERT_TYPES) if (t[0].equals(a.optString("type"))) return t[1];
        return "Till event";
    }
    /** "TILL 02 · EMELDA · 14:05" */
    static String line(JSONObject a) {
        String till = text(a, "till_name");
        return AppPolicy.alertLine(till.isEmpty() && !a.isNull("till") ? "Till " + a.optInt("till") : till, text(a, "cashier"), a.optString("at"));
    }

    /**
     * One notification for this phone's unread alerts, shown again when there is a new one: the alert itself when it
     * is the only one, else how many and the newest five. One, because Android bundles several from one app and a
     * tap on its bundle opens the app, not the alert.
     */
    static void show(Context c, JSONObject data) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        JSONArray alerts = data.optJSONArray("alerts");
        if (alerts == null || !nm.areNotificationsEnabled()) return;
        SharedPreferences p = c.getSharedPreferences(PREFS, MODE_PRIVATE);
        List<JSONObject> unread = new ArrayList<>(); List<String> ids = new ArrayList<>();
        for (int i = 0; i < alerts.length(); i++) {
            JSONObject a = alerts.optJSONObject(i);
            if (a == null || a.optBoolean("read") || a.optString("id").isEmpty()) continue;
            unread.add(a); ids.add(a.optString("id"));
        }
        if (unread.isEmpty()) { nm.cancel(SUMMARY); return; }   // read in the app or on the website since
        String shown = p.getString("shown", "");
        List<String> fresh = AppPolicy.notShown(ids, shown);
        if (fresh.isEmpty()) return;
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Till alerts", NotificationManager.IMPORTANCE_DEFAULT));
        JSONObject newest = unread.get(0);
        if (unread.size() == 1) nm.notify(SUMMARY, builder(c, title(newest), where(newest), ids.get(0)).build());
        else {
            Notification.InboxStyle lines = new Notification.InboxStyle();
            for (int i = 0; i < Math.min(5, unread.size()); i++) lines.addLine(title(unread.get(i)) + " \u00b7 " + where(unread.get(i)));
            nm.notify(SUMMARY, builder(c, Math.max(unread.size(), data.optInt("unread")) + " unread till alerts", title(newest) + " \u00b7 " + where(newest), "")
                    .setStyle(lines).build());
        }
        p.edit().putString("shown", AppPolicy.remember(shown, fresh, 200)).apply();
    }
    /** The app is open: its own notice that the alerts stopped has done its work, and with nothing unread the alerts one goes too. */
    static void seen(Context c, boolean nothingUnread) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.cancel("ended", SUMMARY); if (nothingUnread) nm.cancel(SUMMARY);
    }
    /** "AKANANI DEMO · TILL 02 · EMELDA · 14:05" */
    private static String where(JSONObject a) {
        String shop = text(a, "store_name"), line = line(a);
        return shop.isEmpty() ? line : line.isEmpty() ? shop : shop + " \u00b7 " + line;
    }
    /** "Item voided · R 435.00" */
    private static String title(JSONObject a) { String amount = amount(a); return label(a) + (amount.isEmpty() ? "" : " \u00b7 " + amount); }
    /** Said once when the key ends, or the alerts would just go quiet. Opening the app renews it, after a sign-in if one is needed. */
    private static void ended(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (!nm.areNotificationsEnabled()) return;
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Till alerts", NotificationManager.IMPORTANCE_DEFAULT));
        nm.notify("ended", SUMMARY, builder(c, "Open Koenekt to keep getting till alerts", "This phone's alerts have stopped until you open the app.", "").build());
    }
    private static Notification.Builder builder(Context c, String title, String text, String id) {
        Intent open = new Intent(Intent.ACTION_VIEW, Uri.parse("koenekt://alerts/" + id), c, MainActivity.class);
        return new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_bell).setColor(0xFF5FA300)
                .setContentTitle(title).setContentText(text).setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(c, id.hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
    }
}
