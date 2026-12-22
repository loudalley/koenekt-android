package za.co.koenekt.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Till alerts (Link relay /api/alerts, docs/ALERTS-DESIGN.md in the Reporter repo): the inbox opened by the bell or a
 * notification, one alert's details, and this phone's own choice of what to hear about, shop by shop. Everything
 * starts off; the relay keeps the choices and the read marks per login and per phone.
 */
final class AlertsFlow implements MainActivity.Flow {
    private final MainActivity a;
    private final String device;
    /** Opened from More as settings alone: Back leaves instead of going to the inbox. */
    private final boolean settingsOnly;
    private boolean inSettings;
    /** The alert a notification asked for, opened once the list is in. */
    private String openId;

    private final List<JSONObject> rows = new ArrayList<>();
    private int unread;
    private boolean have, loading, more, switchedOn;
    private String error = "", shop = "";   // shop: the filter, "" for every shop
    private AlertDialog sheet;

    private JSONObject settings;
    private boolean settingsLoading, saving, dirty;
    private String settingsError = "";
    /** Store id to the Reporter version on its PC, to say which shops do not send till events yet. */
    private final Map<String, String> versions = new HashMap<>();

    AlertsFlow(MainActivity activity, boolean settingsFirst, String open) {
        a = activity; device = AlertJob.device(activity); settingsOnly = inSettings = settingsFirst; openId = open == null ? "" : open;
    }
    private int dp(float n) { return a.dp(n); }

    @Override public void show() {
        if (a.gone(this)) return;   // closed while an answer was on its way
        if (versions.isEmpty() && !askedStores) loadStores();
        if (inSettings) settingsScreen(); else listScreen();
    }
    private void leave() { if (sheet != null) sheet.dismiss(); a.leaveFlow(); }

    private boolean askedStores;
    private void loadStores() {
        askedStores = true;
        a.linkRequest("GET", "/api/stores", null, data -> {
            JSONArray list = data.optJSONArray("stores");
            if (list != null) for (int i = 0; i < list.length(); i++) {
                JSONObject s = list.optJSONObject(i);
                if (s != null) versions.put(s.optString("store"), AlertJob.text(s, "version"));
            }
            if (!a.gone(this) && sheet == null) a.redraw(this::show);
        }, message -> { });
    }
    /** A shop whose PC is known to be on a Reporter from before till events. */
    private boolean tooOld(String store) {
        String v = versions.get(store);
        return v != null && !v.isEmpty() && !AppPolicy.versionAtLeast(v, AppPolicy.EVENTS_FROM);
    }

    // ------------------------------------------------------------------ the inbox
    private void load() {
        loading = true; error = "";
        a.linkRequest("GET", "/api/alerts?device=" + device + "&limit=50", null, data -> { loading = false; take(data, false); show(); },
                message -> { loading = false; error = message; show(); });
    }
    private void reload() { have = false; error = ""; rows.clear(); show(); }
    /** The 30-second look while the inbox is open: draws again only when something changed. */
    void refresh() {
        if (inSettings || loading || !have || sheet != null) return;
        String first = rows.isEmpty() ? "" : rows.get(0).optString("id"); int before = unread, count = rows.size();
        a.linkRequest("GET", "/api/alerts?device=" + device + "&limit=" + Math.min(200, Math.max(50, count)), null, data -> {
            take(data, false);
            String now = rows.isEmpty() ? "" : rows.get(0).optString("id");
            if (!a.gone(this) && sheet == null && (!now.equals(first) || unread != before || rows.size() != count)) a.redraw(this::show);
        }, message -> { });
    }
    private void older() {
        if (loading || rows.isEmpty()) return;
        loading = true;
        a.linkRequest("GET", "/api/alerts?device=" + device + "&limit=50&before=" + rows.get(rows.size() - 1).optString("id"), null,
                data -> { loading = false; take(data, true); a.redraw(this::show); },
                message -> { loading = false; a.toast(message); a.redraw(this::show); });
    }
    private void take(JSONObject data, boolean append) {
        if (!append) rows.clear();
        JSONArray list = data.optJSONArray("alerts");
        if (list != null) for (int i = 0; i < list.length(); i++) if (list.optJSONObject(i) != null) rows.add(list.optJSONObject(i));
        unread = data.optInt("unread"); more = data.optBoolean("more"); switchedOn = data.optBoolean("switched_on"); have = true;
        a.alertsNow(unread, switchedOn);
    }

    private void listScreen() {
        a.setBar("Alerts", true, Ui.iconButton(a, R.drawable.ic_tune, "Alert settings", this::openSettings),
                Ui.iconButton(a, R.drawable.ic_refresh, "Refresh", this::reload));
        a.onBack(this::leave);
        if (AppPolicy.loadNow(have, loading, !error.isEmpty())) load();
        LinearLayout page = a.page(); page.setPadding(dp(16), dp(4), dp(16), dp(28));
        if (!have) {
            if (error.isEmpty()) { for (int i = 0; i < 3; i++) { page.addView(placeholder()); Ui.gap(page, 8); } return; }
            page.addView(Ui.notice(a, "Could not load alerts. Check your connection and try again.", true)); Ui.gap(page, 12);
            page.addView(Ui.secondary(a, "Try again", this::reload), Ui.fill(a, 52));
            return;
        }
        if (rows.isEmpty()) { empty(page); return; }

        Map<String, String> shops = new LinkedHashMap<>();
        for (JSONObject r : rows) shops.put(r.optString("store"), r.optString("store_name"));
        if (!shop.isEmpty() && !shops.containsKey(shop)) shop = "";
        boolean many = shops.size() > 1;
        if (many || unread > 0) {
            LinearLayout top = Ui.row(a);
            if (many) top.addView(Ui.chip(a, shop.isEmpty() ? "All shops" : shops.get(shop), () -> pickShop(shops)));
            top.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
            if (unread > 0) top.addView(Ui.quiet(a, "Mark all as read", this::readAll));
            page.addView(top, Ui.fill(a, -1)); Ui.gap(page, 8);
        }
        java.time.LocalDate today = PastData.today();
        String day = null; LinearLayout card = null;
        for (JSONObject r : rows) {
            if (!shop.isEmpty() && !shop.equals(r.optString("store"))) continue;
            String d = AppPolicy.alertDay(r.optString("at"), today);
            if (card == null || !d.equals(day)) {
                day = d; if (card != null) Ui.gap(page, 18);
                page.addView(Ui.label(a, d)); Ui.gap(page, 8);
                card = Ui.column(a); card.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, 1, 2, a)); card.setClipToOutline(true); page.addView(card);
            }
            if (card.getChildCount() > 0) card.addView(Ui.divider(a, 0));
            String where = many && shop.isEmpty() ? r.optString("store_name") : "", detail = AlertJob.text(r, "detail");
            card.addView(eventRow(a, r, !r.optBoolean("read"), where.isEmpty() ? detail : detail.isEmpty() ? where : where + " \u00b7 " + detail, () -> open(r)));
        }
        if (more) { Ui.gap(page, 16); page.addView(Ui.secondary(a, loading ? "Fetching\u2026" : "Show older alerts", this::older), Ui.fill(a, 52)); }
        if (!openId.isEmpty()) {   // from a notification: its alert, when it is on this page
            String want = openId; openId = "";
            for (JSONObject r : rows) if (want.equals(r.optString("id"))) { open(r); break; }
        }
    }
    private View placeholder() {
        View v = new View(a); v.setBackground(Ui.shape(Ui.SURFACE2, 2, a)); v.setContentDescription("Fetching alerts");
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(68))); return v;
    }
    private void empty(LinearLayout page) {
        Ui.gap(page, 40);
        TextView head = Ui.title(a, switchedOn ? "No alerts yet" : "No alerts switched on", 20); head.setGravity(Gravity.CENTER); page.addView(head, Ui.fill(a, -1));
        Ui.gap(page, 8);
        int old = 0; for (String id : versions.keySet()) if (tooOld(id)) old++;
        String text = !switchedOn ? "Choose the till events you want to hear about, shop by shop. Each phone keeps its own choices."
                : "When a till records one of the events you chose, it shows here within a minute or two."
                + (old == 0 ? "" : "\n\n" + (old == versions.size() ? "Your shops do" : old + " of your " + versions.size() + " shops do")
                + " not send till events yet: the shop's PC needs Koenekt Reporter " + AppPolicy.EVENTS_FROM + " or later. Koenekt updates it for you.");
        TextView t = Ui.text(a, text, 15, Ui.MUTED); t.setGravity(Gravity.CENTER); t.setPadding(dp(12), 0, dp(12), 0); page.addView(t, Ui.fill(a, -1));
        Ui.gap(page, 20);
        page.addView(switchedOn ? Ui.secondary(a, "Alert settings", this::openSettings) : Ui.primary(a, "Choose alerts", this::openSettings), Ui.fill(a, 54));
    }
    private void pickShop(Map<String, String> shops) {
        List<String> ids = new ArrayList<>(shops.keySet()), names = new ArrayList<>(shops.values());
        ids.add(0, ""); names.add(0, "All shops");
        Ui.choose(a, "Alerts of", names.toArray(new String[0]), Math.max(0, ids.indexOf(shop)), w -> { shop = ids.get(w); a.redraw(this::show); });
    }

    /**
     * One till event, for the inbox and for a store's Events list: what happened and its amount, then till, cashier and
     * time, then the detail. An unread one has a bold first line and the accent bar on its left (not colour alone).
     */
    static View eventRow(MainActivity a, JSONObject e, boolean unread, String third, Runnable tap) {
        LinearLayout box = Ui.row(a); box.setMinimumHeight(a.dp(56));
        View bar = new View(a); bar.setBackgroundColor(unread ? Ui.LIME : Color.TRANSPARENT);
        box.addView(bar, new LinearLayout.LayoutParams(a.dp(3), -1));
        LinearLayout words = Ui.column(a); words.setPadding(a.dp(13), a.dp(10), a.dp(14), a.dp(10));
        LinearLayout first = Ui.row(a);
        String label = AlertJob.label(e), amount = AlertJob.amount(e), line = AlertJob.line(e);
        TextView what = Ui.text(a, label, 16, Ui.INK); what.setTypeface(unread ? Ui.SANS_BOLD : Ui.SANS);
        first.addView(what, new LinearLayout.LayoutParams(0, -2, 1));
        if (!amount.isEmpty()) {
            TextView value = Ui.text(a, amount, 15, Ui.INK); value.setTypeface(unread ? Ui.MONO_BOLD : Ui.MONO); value.setPadding(a.dp(8), 0, 0, 0); first.addView(value);
        }
        words.addView(first);
        if (!line.isEmpty()) words.addView(Ui.text(a, line, 13.5f, Ui.MUTED));
        if (third != null && !third.isEmpty()) {
            TextView t = Ui.text(a, third, 13, Ui.MUTED); t.setMaxLines(2); t.setEllipsize(TextUtils.TruncateAt.END); words.addView(t);
        }
        box.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        box.setContentDescription((unread ? "Unread. " : "") + label + (amount.isEmpty() ? "" : ", " + amount) + ". " + line
                + (third == null || third.isEmpty() ? "" : ". " + third));
        if (tap != null) {
            box.setBackground(Ui.pressable(Ui.shape(Color.TRANSPARENT, 0, a), 0, a));
            box.setClickable(true); box.setFocusable(true); box.setOnClickListener(v -> tap.run());
        }
        return box;
    }

    // ------------------------------------------------------------------ one alert
    private void open(JSONObject r) {
        if (!r.optBoolean("read")) {
            try { r.put("read", true); unread = Math.max(0, unread - 1); a.alertsNow(unread, switchedOn); } catch (org.json.JSONException ignored) { }
            markRead(new JSONArray().put(r.optString("id")), false);
        }
        LinearLayout box = Ui.column(a); box.setPadding(dp(24), dp(20), dp(24), dp(4));
        box.addView(Ui.label(a, AlertJob.label(r)));
        String amount = AlertJob.amount(r);
        if (!amount.isEmpty()) { Ui.gap(box, 6); box.addView(Ui.title(a, amount, 30)); }
        Ui.gap(box, 14);
        String till = AlertJob.text(r, "till_name"), at = r.optString("at");
        pair(box, "Shop", AlertJob.text(r, "store_name"));
        pair(box, "Till", till.isEmpty() && !r.isNull("till") ? "Till " + r.optInt("till") : till);
        pair(box, "Cashier", AlertJob.text(r, "cashier"));
        pair(box, "Approved by", AlertJob.text(r, "manager"));
        pair(box, "When", at.length() < 16 ? "" : AppPolicy.alertDay(at, PastData.today()) + ", " + at.substring(11, 16));
        pair(box, "Detail", AlertJob.text(r, "detail"));
        AlertDialog.Builder b = Ui.dialog(a).setView(box).setNegativeButton("Close", null);
        String slip = AlertJob.text(r, "slip");
        if (!slip.isEmpty()) b.setPositiveButton("Open slip", (d, w) -> a.openSlip(r.optString("store"), slip, r));
        sheet = b.create();
        sheet.setOnDismissListener(d -> { sheet = null; if (!a.gone(this)) a.redraw(this::show); });   // the row is now read
        sheet.show();
    }
    private void pair(LinearLayout box, String label, String value) {
        if (value.isEmpty()) return;
        LinearLayout row = Ui.row(a); row.setGravity(Gravity.TOP); row.setPadding(0, dp(5), 0, dp(5));
        row.addView(Ui.text(a, label, 14, Ui.MUTED), new LinearLayout.LayoutParams(dp(104), -2));
        TextView v = Ui.text(a, value, 15, Ui.INK); v.setTextIsSelectable(true); row.addView(v, new LinearLayout.LayoutParams(0, -2, 1));
        box.addView(row);
    }
    private void readAll() {
        for (JSONObject r : rows) try { r.put("read", true); } catch (org.json.JSONException ignored) { }
        unread = 0; a.alertsNow(0, switchedOn); a.redraw(this::show);
        markRead(null, true);
    }
    /** The relay keeps the read marks; a mark that did not arrive shows as unread again on the next look. */
    private void markRead(JSONArray ids, boolean all) {
        try {
            JSONObject body = new JSONObject().put("device", device);
            if (all) body.put("all", true); else body.put("ids", ids);
            a.linkRequest("POST", "/api/alerts/read", body, data -> {
                unread = data.optInt("unread", unread); a.alertsNow(unread, switchedOn);
            }, message -> a.toast("Not marked as read. Check your connection."));
        } catch (org.json.JSONException ignored) { }
    }

    // ------------------------------------------------------------------ this phone's choices
    private void openSettings() { inSettings = true; show(); }
    private void closeSettings() {
        if (settingsOnly) { leave(); return; }
        inSettings = false; have = false; rows.clear(); show();   // the choices decide what the inbox lists
    }
    private void loadSettings() {
        settingsLoading = true; settingsError = "";
        a.linkRequest("GET", "/api/alerts/settings?device=" + device, null, data -> { settingsLoading = false; settings = data; show(); },
                message -> { settingsLoading = false; settingsError = message; show(); });
    }
    private boolean anyOn() {
        JSONArray stores = settings == null ? null : settings.optJSONArray("stores");
        if (stores != null) for (int i = 0; i < stores.length(); i++) {
            JSONArray on = stores.optJSONObject(i) == null ? null : stores.optJSONObject(i).optJSONArray("on");
            if (on != null && on.length() > 0) return true;
        }
        return false;
    }

    private void settingsScreen() {
        a.setBar("Alert settings", true);
        a.onBack(this::closeSettings);
        if (AppPolicy.loadNow(settings != null, settingsLoading, !settingsError.isEmpty())) loadSettings();
        LinearLayout page = a.page();
        page.addView(Ui.text(a, "Choose what this phone tells you about. Everything starts off.", 15, Ui.MUTED));
        Ui.gap(page, 16);
        if (settings == null) {
            if (settingsError.isEmpty()) { page.addView(Ui.loading(a)); return; }
            page.addView(Ui.notice(a, "Could not load your alert choices. Check your connection and try again.", true)); Ui.gap(page, 12);
            page.addView(Ui.secondary(a, "Try again", () -> { settingsError = ""; show(); }), Ui.fill(a, 52));
            return;
        }
        if (anyOn() && !AlertJob.notificationsOn(a)) {
            page.addView(Ui.notice(a, "Notifications are off for Koenekt in Android settings. Alerts still show in the app.", false)); Ui.gap(page, 8);
            page.addView(Ui.secondary(a, "Open settings", this::notificationSettings), Ui.fill(a, 48)); Ui.gap(page, 16);
        }
        JSONArray stores = settings.optJSONArray("stores"), types = settings.optJSONArray("types");
        if (stores == null || stores.length() == 0) {
            page.addView(Ui.notice(a, "owner".equals(a.linkRole()) ? "You have no shops on My stores yet."
                    : "Till alerts are not switched on for your login. The owner allows them in Team, in More.", false));
            return;
        }
        allShops(page, stores, types);
        for (int i = 0; i < stores.length(); i++) {
            JSONObject s = stores.optJSONObject(i); if (s == null) continue;
            JSONArray allowed = s.optJSONArray("allowed"), on = s.optJSONArray("on");
            if (allowed == null || allowed.length() == 0) continue;
            List<String> chosen = new ArrayList<>(); if (on != null) for (int k = 0; k < on.length(); k++) chosen.add(on.optString(k));
            if (i > 0) Ui.gap(page, 22);
            page.addView(Ui.title(a, s.optString("name"), 17));
            if (tooOld(s.optString("store"))) {
                Ui.gap(page, 4);
                page.addView(Ui.text(a, "Not sending till events yet: this shop's PC has Koenekt Reporter " + versions.get(s.optString("store"))
                        + " and needs " + AppPolicy.EVENTS_FROM + " or later. Koenekt updates it for you. What you choose now starts then.", 13, Ui.WARN));
            }
            Ui.gap(page, 8);
            LinearLayout card = Ui.column(a); card.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, 1, 2, a)); card.setClipToOutline(true); page.addView(card);
            boolean all = chosen.size() >= allowed.length();
            final JSONObject store = s;
            TextView both = Ui.quiet(a, all ? "Switch all off" : "Switch all on", () -> {
                JSONArray next = new JSONArray(); if (!all) for (int k = 0; k < allowed.length(); k++) next.put(allowed.optString(k));
                set(store, next);
            });
            both.setGravity(Gravity.CENTER_VERTICAL | Gravity.START); both.setPadding(dp(16), 0, dp(16), 0); card.addView(both, Ui.fill(a, 48));
            for (int k = 0; k < allowed.length(); k++) {
                String type = allowed.optString(k); boolean isOn = chosen.contains(type);
                card.addView(Ui.divider(a, 16));
                card.addView(switchRow(label(types, type), "", isOn, s.optString("name"), () -> {
                    JSONArray next = new JSONArray();
                    for (String t : chosen) if (!t.equals(type)) next.put(t);
                    if (!isOn) next.put(type);
                    set(store, next);
                }));
            }
        }
    }
    private static String label(JSONArray types, String type) {
        if (types != null) for (int t = 0; t < types.length(); t++) {
            JSONObject ty = types.optJSONObject(t); if (ty != null && type.equals(ty.optString("type"))) return ty.optString("label", type);
        }
        return type;
    }
    /**
     * With two or more shops: every kind once, for all the shops that may have it (William, 22 Dec 2026: seven switches
     * a shop is 56 rows with eight shops). The shops below it are for exceptions. Where shops differ the row says so in
     * words, and a tap then switches it on everywhere.
     */
    private void allShops(LinearLayout page, JSONArray stores, JSONArray types) {
        Map<String, int[]> count = new LinkedHashMap<>();   // kind -> {shops that may have it, shops where it is on}, in the relay's order
        if (types != null) for (int t = 0; t < types.length(); t++) if (types.optJSONObject(t) != null) count.put(types.optJSONObject(t).optString("type"), new int[2]);
        int shops = 0, can = 0, on = 0;
        for (int i = 0; i < stores.length(); i++) {
            JSONObject s = stores.optJSONObject(i);
            JSONArray allowed = s == null ? null : s.optJSONArray("allowed"), chosen = s == null ? null : s.optJSONArray("on");
            if (allowed == null || allowed.length() == 0) continue;
            shops++;
            for (int k = 0; k < allowed.length(); k++) {
                int[] c = count.get(allowed.optString(k)); if (c == null) count.put(allowed.optString(k), c = new int[2]);
                c[0]++; can++;
            }
            if (chosen != null) for (int k = 0; k < chosen.length(); k++) { int[] c = count.get(chosen.optString(k)); if (c != null) { c[1]++; on++; } }
        }
        if (shops < 2) return;
        page.addView(Ui.title(a, "All shops", 17)); Ui.gap(page, 4);
        page.addView(Ui.text(a, "Sets every shop at once. For a shop that differs, use its own switches below.", 13, Ui.MUTED)); Ui.gap(page, 8);
        LinearLayout card = Ui.column(a); card.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, 1, 2, a)); card.setClipToOutline(true); page.addView(card);
        boolean all = on >= can;
        TextView both = Ui.quiet(a, all ? "Switch all off" : "Switch all on", () -> setEverywhere(null, !all));
        both.setGravity(Gravity.CENTER_VERTICAL | Gravity.START); both.setPadding(dp(16), 0, dp(16), 0); both.setContentDescription((all ? "Switch all off" : "Switch all on") + ", all shops");
        card.addView(both, Ui.fill(a, 48));
        for (Map.Entry<String, int[]> e : count.entrySet()) {
            int may = e.getValue()[0], are = e.getValue()[1]; if (may == 0) continue;
            card.addView(Ui.divider(a, 16));
            card.addView(switchRow(label(types, e.getKey()), are == 0 || are == may ? "" : "On in " + are + " of " + may + " shops", are == may, "All shops",
                    () -> setEverywhere(e.getKey(), are != may)));
        }
        Ui.gap(page, 22);
    }
    /** One kind (or with null every kind) on or off in every shop that may have it. */
    private void setEverywhere(String type, boolean on) {
        boolean first = !anyOn() && on;
        JSONArray stores = settings.optJSONArray("stores");
        try {
            for (int i = 0; i < stores.length(); i++) {
                JSONObject s = stores.optJSONObject(i);
                JSONArray allowed = s == null ? null : s.optJSONArray("allowed"), chosen = s == null ? null : s.optJSONArray("on");
                if (allowed == null || allowed.length() == 0) continue;
                JSONArray next = new JSONArray();
                for (int k = 0; k < allowed.length(); k++) {   // in the allowed order; only what this login may have
                    String t = allowed.optString(k);
                    boolean was = chosen != null && chosen.toString().contains(JSONObject.quote(t));
                    if (type == null || type.equals(t) ? on : was) next.put(t);
                }
                s.put("on", next);
            }
        } catch (org.json.JSONException e) { return; }
        changed(first);
    }
    /** note: what differs, in words ("On in 3 of 8 shops"); scope: the shop, or "All shops", for the screen reader. */
    private View switchRow(String label, String note, boolean on, String scope, Runnable tap) {
        LinearLayout row = Ui.row(a); row.setMinimumHeight(dp(52)); row.setPadding(dp(16), 0, dp(12), 0);
        LinearLayout words = Ui.column(a); words.addView(Ui.text(a, label, 16, Ui.INK));
        if (!note.isEmpty()) { words.setPadding(0, dp(6), 0, dp(6)); words.addView(Ui.text(a, note, 13, Ui.MUTED)); }
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        Switch toggle = new Switch(a); toggle.setChecked(on); toggle.setClickable(false); toggle.setFocusable(false);
        toggle.setThumbTintList(ColorStateList.valueOf(on ? Ui.LIME : Ui.BORDER_STRONG));
        toggle.setTrackTintList(ColorStateList.valueOf(on ? Ui.TINT_LINE : Ui.LINE));
        toggle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(toggle);
        // the whole row is the switch: one 52dp target that says its own state
        row.setContentDescription(label + ", " + (on ? "on" : "off") + (note.isEmpty() ? "" : ", " + note) + ". " + scope);
        row.setBackground(Ui.pressable(Ui.shape(Color.TRANSPARENT, 0, a), 0, a)); row.setClickable(true); row.setFocusable(true);
        row.setOnClickListener(v -> tap.run());
        return row;
    }
    /** The switch moves at once and the whole set is saved; a save that fails puts back what the relay has. */
    private void set(JSONObject store, JSONArray on) {
        boolean first = !anyOn() && on.length() > 0;
        try { store.put("on", on); } catch (org.json.JSONException e) { return; }
        changed(first);
    }
    private void changed(boolean first) {
        a.redraw(this::show);
        if (first) a.askNotifications();
        if (saving) { dirty = true; return; }   // one save at a time: the newest set goes when this one is back
        save();
    }
    private void save() {
        saving = true; dirty = false;
        try {
            a.linkRequest("POST", "/api/alerts/settings", wanted(settings, device, !AlertJob.hasKey(a)), data -> {
                saving = false;
                AlertJob.keep(a, data.optString("key")); data.remove("key");
                if (dirty) { save(); return; }
                settings = data; AlertJob.schedule(a, anyOn()); a.alertsNow(-1, anyOn());
                if (!a.gone(this) && inSettings) a.redraw(this::show);
            }, message -> {
                saving = false; dirty = false; settings = null;   // asks the relay what it has: the switches go back
                a.toast("Not saved. Check your connection.");
                if (!a.gone(this) && inSettings) a.redraw(this::show);
            });
        } catch (org.json.JSONException e) { saving = false; }
    }
    /** What POST /api/alerts/settings takes: this phone's choices as they stand; withKey also asks for a new alerts key. */
    static JSONObject wanted(JSONObject settings, String device, boolean withKey) throws org.json.JSONException {
        JSONObject on = new JSONObject(); JSONArray stores = settings.optJSONArray("stores");
        if (stores != null) for (int i = 0; i < stores.length(); i++) {
            JSONObject s = stores.optJSONObject(i);
            if (s != null) on.put(s.optString("store"), s.optJSONArray("on") == null ? new JSONArray() : s.optJSONArray("on"));
        }
        JSONObject body = new JSONObject().put("device", device).put("label", android.os.Build.MODEL).put("stores", on);
        return withKey ? body.put("key", true) : body;
    }
    private void notificationSettings() {
        try { a.startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, a.getPackageName())); }
        catch (Exception e) { a.toast("Open Android settings, Apps, Koenekt, Notifications."); }
    }
}
