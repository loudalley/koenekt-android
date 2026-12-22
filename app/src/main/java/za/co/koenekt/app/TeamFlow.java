package za.co.koenekt.app;

import android.content.Intent;
import android.text.InputType;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

import android.content.res.ColorStateList;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * A store owner's team on My stores (Link relay /api/team and /api/invites): who has a login,
 * invite staff with a QR code and a code to type (shown once, shareable), give a staff member
 * a reset code for a new password, remove a staff login, revoke an open invite. Owners invite
 * staff only; a second owner comes from Koenekt.
 */
final class TeamFlow implements MainActivity.Flow {
    private final MainActivity a;
    private JSONArray team, invites;
    private String you = "", error = "";
    private boolean loading;
    /** The code just made (invite or reset), shown once until Done. */
    private JSONObject shown;
    private String shownTitle = "", shownFor = "";

    TeamFlow(MainActivity activity) { a = activity; }
    private int dp(float n) { return a.dp(n); }

    @Override public void show() {
        if (a.gone(this)) return;   // closed while an answer was on its way
        if (shown != null) { codeScreen(); return; }
        if (AppPolicy.loadNow(team != null, loading, !error.isEmpty())) load();
        listScreen();
    }
    /** Asks for the team again: after a change, or when the owner taps Refresh or Try again. */
    private void reload() { team = null; error = ""; show(); }

    private void load() {
        loading = true; error = "";
        a.linkRequest("GET", "/api/team", null, data -> {
            team = data.optJSONArray("team"); you = data.optString("you");
            if (team == null) team = new JSONArray();   // an answer without a list is an empty team, not "ask again"
            a.linkRequest("GET", "/api/invites", null, more -> {
                invites = more.optJSONArray("invites"); loading = false; show();
            }, this::failed);
        }, this::failed);
    }
    private void failed(String message) { loading = false; error = message; show(); }

    private void listScreen() {
        a.setBar("Team", true, Ui.iconButton(a, R.drawable.ic_refresh, "Refresh", this::reload));
        a.onBack(() -> a.leaveFlow(MainActivity.TAB_ACCOUNT));
        LinearLayout page = a.page();
        page.addView(Ui.text(a, "People with a My stores login for your stores. Staff see sales, not gross profit. A slips-only login sees the till slips of the stores you choose and nothing else.", 15, Ui.MUTED));
        Ui.gap(page, 16);
        page.addView(Ui.primary(a, "Invite someone", this::invite), Ui.fill(a, 54));
        Ui.gap(page, 24);
        if (!error.isEmpty()) { page.addView(Ui.notice(a, error, true)); Ui.gap(page, 16); }
        if (loading || team == null) {
            // William, 20 Dec 2026 ("the team button…"): a failure used to ask again at once, for as long as it lasted
            if (error.isEmpty()) page.addView(Ui.loading(a)); else page.addView(Ui.secondary(a, "Try again", this::reload), Ui.fill(a, 52));
            return;
        }

        page.addView(Ui.label(a, "Logins")); Ui.gap(page, 8);
        LinearLayout card = list();
        for (int i = 0; i < team.length(); i++) {
            JSONObject t = team.optJSONObject(i); if (t == null) continue;
            String name = t.optString("username");
            String role = t.optString("role");
            boolean staff = "staff".equals(role) || "slips".equals(role), me = name.equals(you);
            JSONArray sessions = t.optJSONArray("sessions");
            int open = sessions == null ? 0 : sessions.length();
            String sub = ("slips".equals(role) ? "Slips only" : "staff".equals(role) ? "Staff" : "Owner") + (me ? " · you" : "")
                    + ("staff".equals(role) && t.optJSONObject("alerts") != null ? " · till alerts" : "") + " · "
                    + (t.isNull("last_login") ? "never signed in" : "signed in " + ago(t.optDouble("last_login")))
                    + (sessions == null ? "" : open == 0 ? " · signed out" : " · " + open + (open == 1 ? " session" : " sessions"));
            if (card.getChildCount() > 0) card.addView(Ui.divider(a, 16));
            card.addView(Ui.listRow(a, Ui.avatar(a, name.replace('.', ' '), 40), name, sub, null,
                    staff && !me ? () -> staffMenu(name, t) : null));
        }
        page.addView(card);

        int open = 0;
        LinearLayout codes = list();
        if (invites != null) for (int i = 0; i < invites.length(); i++) {
            JSONObject inv = invites.optJSONObject(i);
            if (inv == null || !"open".equals(inv.optString("status"))) continue;
            open++;
            String label = inv.optString("label").isEmpty() ? ("slips".equals(inv.optString("role")) ? "Slips-only invite" : "Staff invite") : inv.optString("label");
            String sub = "Works until " + when(inv.optDouble("expires")) + " · "
                    + (inv.optInt("uses") - inv.optInt("uses_left")) + " of " + inv.optInt("uses") + " used";
            String id = inv.optString("id");
            if (codes.getChildCount() > 0) codes.addView(Ui.divider(a, 16));
            codes.addView(Ui.listRow(a, null, label, sub, null, () -> revoke(id, label)));
        }
        if (open > 0) {
            Ui.gap(page, 24); page.addView(Ui.label(a, "Open invites")); Ui.gap(page, 8); page.addView(codes);
            Ui.gap(page, 8); page.addView(Ui.text(a, "Tap an invite to revoke it. The code itself is only shown when it is made.", 13, Ui.MUTED));
        }
    }

    private LinearLayout list() {
        LinearLayout l = Ui.column(a); l.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, 1, 20, a)); l.setClipToOutline(true); return l;
    }

    private void invite() {
        LinearLayout box = Ui.column(a); box.setPadding(dp(24), dp(8), dp(24), 0);
        box.addView(Ui.text(a, "Makes a QR code and a code to type. The person chooses their own username and password.", 14, Ui.MUTED));
        Ui.gap(box, 14);
        box.addView(Ui.label(a, "What they may see")); Ui.gap(box, 4);
        RadioGroup what = new RadioGroup(a);
        String[] kinds = {"Staff: live sales and slips", "Slips only: till slips of the stores you choose"}; int[] kindIds = new int[kinds.length];
        for (int i = 0; i < kinds.length; i++) {
            RadioButton r = new RadioButton(a); r.setText(kinds[i]); r.setTextColor(Ui.INK); kindIds[i] = android.view.View.generateViewId(); r.setId(kindIds[i]);
            r.setButtonTintList(ColorStateList.valueOf(Ui.LIME)); r.setMinHeight(dp(48));
            what.addView(r);
        }
        what.check(kindIds[0]);
        box.addView(what); Ui.gap(box, 10);
        EditText note = Ui.field(box, "Note for yourself", "e.g. Thandi, tills", Ui.textInput());
        box.addView(Ui.label(a, "Code works for")); Ui.gap(box, 4);
        RadioGroup group = new RadioGroup(a); group.setOrientation(RadioGroup.HORIZONTAL);
        String[] names = {"1 day", "2 days"}; int[] ids = new int[names.length];
        for (int i = 0; i < names.length; i++) {
            RadioButton r = new RadioButton(a); r.setText(names[i]); r.setTextColor(Ui.INK); ids[i] = android.view.View.generateViewId(); r.setId(ids[i]);
            r.setButtonTintList(ColorStateList.valueOf(Ui.LIME)); r.setMinHeight(dp(48)); r.setPadding(0, 0, dp(16), 0);
            group.addView(r);
        }
        group.check(ids[1]);
        box.addView(group);
        Ui.dialog(a).setTitle("Invite someone").setView(box).setNegativeButton("Cancel", null)
                .setPositiveButton("Next", (d, w) -> {
                    String label = note.getText().toString().trim();
                    int hours = group.getCheckedRadioButtonId() == ids[0] ? 24 : 48;
                    if (what.getCheckedRadioButtonId() == kindIds[1]) pickStores(label, hours);
                    else makeInvite("staff", null, label, hours);
                }).show();
    }
    /** A slips-only login must be given its stores. */
    private void pickStores(String label, int hours) {
        a.linkRequest("GET", "/api/stores", null, data -> {
            JSONArray rows = data.optJSONArray("stores");
            java.util.List<String> ids = new java.util.ArrayList<>(), names = new java.util.ArrayList<>();
            if (rows != null) for (int i = 0; i < rows.length(); i++) {
                JSONObject s = rows.optJSONObject(i);
                if (s != null && "owner".equals(s.optString("role"))) { ids.add(s.optString("store")); names.add(s.optString("name")); }
            }
            if (ids.isEmpty()) { a.toast("You have no stores to give access to yet."); return; }
            boolean[] on = new boolean[ids.size()];
            Ui.dialog(a).setTitle("Slips of which stores?").setMultiChoiceItems(names.toArray(new String[0]), on, (d, w, checked) -> on[w] = checked)
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Make code", (d, w) -> {
                        JSONArray chosen = new JSONArray();
                        for (int i = 0; i < on.length; i++) if (on[i]) chosen.put(ids.get(i));
                        if (chosen.length() == 0) { a.toast("Choose at least one store."); return; }
                        makeInvite("slips", chosen, label, hours);
                    }).show();
        }, message -> a.toast(message));
    }
    private void makeInvite(String role, JSONArray stores, String label, int hours) {
        try {
            JSONObject body = new JSONObject().put("label", label).put("hours", hours).put("role", role);
            if (stores != null) body.put("stores", stores);
            a.linkRequest("POST", "/api/invites", body, data -> {
                shown = data; shownTitle = "slips".equals(role) ? "Slips-only invite" : "Invite staff";
                shownFor = label;
                reload();
            }, message -> a.toast(message));
        } catch (Exception e) { a.toast("Could not make the invite."); }
    }

    private void staffMenu(String name, JSONObject row) {
        JSONArray sessions = row.optJSONArray("sessions");
        java.util.List<String> items = new java.util.ArrayList<>();
        boolean staff = "staff".equals(row.optString("role"));   // a slips-only login cannot get till alerts
        if (staff) items.add("Till alerts: " + (row.optJSONObject("alerts") != null ? "allowed" : "not allowed"));
        items.add("Give a reset code (new password)"); items.add("Remove from My stores");
        if (sessions != null && sessions.length() > 0) items.add("Sign out everywhere (" + sessions.length() + ")");
        Ui.choose(a, name, items.toArray(new String[0]), -1, picked -> {
            int which = staff ? picked - 1 : picked;
            if (which < 0) alerts(name, row); else if (which == 0) resetCode(name); else if (which == 1) remove(name); else signOut(name);
        });
    }

    /** May this staff login get till alerts, for which shops and which kinds? They then choose their own within that. */
    private void alerts(String name, JSONObject row) {
        a.linkRequest("GET", "/api/stores", null, data -> {
            JSONArray list = data.optJSONArray("stores");
            java.util.List<String> ids = new java.util.ArrayList<>(), names = new java.util.ArrayList<>();
            if (list != null) for (int i = 0; i < list.length(); i++) {
                JSONObject s = list.optJSONObject(i);
                if (s != null && "owner".equals(s.optString("role"))) { ids.add(s.optString("store")); names.add(s.optString("name")); }
            }
            JSONObject now = row.optJSONObject("alerts");
            JSONArray hadShops = now == null ? null : now.optJSONArray("stores"), hadTypes = now == null ? null : now.optJSONArray("types");
            boolean[] shops = new boolean[ids.size()], types = new boolean[AppPolicy.ALERT_TYPES.length];
            for (int i = 0; i < shops.length; i++) shops[i] = hadShops == null || hadShops.toString().contains(JSONObject.quote(names.get(i)));
            for (int i = 0; i < types.length; i++) types[i] = hadTypes == null || hadTypes.toString().contains(JSONObject.quote(AppPolicy.ALERT_TYPES[i][0]));
            String[] typeNames = new String[types.length]; for (int i = 0; i < types.length; i++) typeNames[i] = AppPolicy.ALERT_TYPES[i][1];

            LinearLayout box = Ui.column(a); box.setPadding(dp(24), dp(12), dp(24), 0);
            LinearLayout top = Ui.row(a); top.setMinimumHeight(dp(52));
            top.addView(Ui.text(a, "Can receive till alerts", 16, Ui.INK), new LinearLayout.LayoutParams(0, -2, 1));
            android.widget.Switch allow = new android.widget.Switch(a); allow.setChecked(now != null);
            allow.setThumbTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{Ui.LIME, Ui.BORDER_STRONG}));
            allow.setTrackTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{Ui.TINT_LINE, Ui.LINE}));
            allow.setContentDescription("Can receive till alerts"); allow.setMinimumHeight(dp(48));
            top.addView(allow); top.setOnClickListener(v -> allow.toggle()); box.addView(top);
            box.addView(Ui.text(a, "Off: this person sees no voids, discounts or drawer openings. On: they choose their own alerts, within the shops and types you allow.", 14, Ui.MUTED));
            Ui.gap(box, 12);
            LinearLayout limits = Ui.column(a); box.addView(limits);
            Runnable[] draw = new Runnable[1];
            draw[0] = () -> {
                limits.removeAllViews(); limits.setVisibility(allow.isChecked() ? android.view.View.VISIBLE : android.view.View.GONE);
                if (ids.size() > 1) { limits.addView(Ui.chip(a, "Shops: " + chosen(shops, "All"), () -> pick("Alerts of which shops?", names.toArray(new String[0]), shops, draw[0]))); Ui.gap(limits, 8); }
                limits.addView(Ui.chip(a, "Types: " + chosen(types, "All"), () -> pick("Which till events?", typeNames, types, draw[0])));
            };
            allow.setOnCheckedChangeListener((v, on) -> draw[0].run()); draw[0].run();
            Ui.dialog(a).setTitle("Till alerts for " + name).setView(box).setNegativeButton("Cancel", null)
                    .setPositiveButton("Save", (d, w) -> {
                        try {
                            JSONObject body = new JSONObject().put("username", name).put("allow", allow.isChecked());
                            JSONArray s = new JSONArray(), t = new JSONArray();
                            for (int i = 0; i < shops.length; i++) if (shops[i]) s.put(ids.get(i));
                            for (int i = 0; i < types.length; i++) if (types[i]) t.put(AppPolicy.ALERT_TYPES[i][0]);
                            if (allow.isChecked() && (s.length() == 0 || t.length() == 0)) { a.toast("Choose at least one shop and one type."); return; }
                            body.put("stores", s.length() == shops.length ? JSONObject.NULL : s).put("types", t.length() == types.length ? JSONObject.NULL : t);
                            a.linkRequest("POST", "/api/team/alerts", body, done -> {
                                a.toast(allow.isChecked() ? name + " can now choose till alerts." : name + " gets no till alerts."); reload();
                            }, message -> a.toast(message));
                        } catch (Exception e) { a.toast("Could not save that."); }
                    }).show();
        }, message -> a.toast(message));
    }
    /** "All", "3 of 7" */
    private static String chosen(boolean[] on, String all) {
        int n = 0; for (boolean b : on) if (b) n++;
        return n == on.length ? all : n + " of " + on.length;
    }
    private void pick(String title, String[] names, boolean[] on, Runnable after) {
        boolean[] next = on.clone();
        Ui.dialog(a).setTitle(title).setMultiChoiceItems(names, next, (d, w, checked) -> next[w] = checked)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("OK", (d, w) -> { System.arraycopy(next, 0, on, 0, on.length); after.run(); }).show();
    }

    private void signOut(String name) {
        Ui.dialog(a).setTitle("Sign " + name + " out everywhere?")
                .setMessage("Every phone and browser using this login is signed out now. The login and its password stay; they can sign in again.")
                .setPositiveButton("Sign out", (d, w) -> {
                    try {
                        a.linkRequest("POST", "/api/team/signout", new JSONObject().put("username", name), data -> {
                            a.toast(name + " is signed out everywhere."); reload();
                        }, message -> a.toast(message));
                    } catch (Exception e) { a.toast("Could not sign them out."); }
                }).setNegativeButton("Cancel", null).show();
    }

    private void resetCode(String name) {
        Ui.dialog(a).setTitle("Reset code for " + name + "?")
                .setMessage("They type it in the app (Join with a code) and choose a new password. Their phones are then signed out. Their current password works until then.")
                .setPositiveButton("Make code", (d, w) -> {
                    try {
                        a.linkRequest("POST", "/api/team/reset", new JSONObject().put("username", name), data -> {
                            shown = data; shownTitle = "Reset code"; shownFor = "New password for " + name; show();
                        }, message -> a.toast(message));
                    } catch (Exception e) { a.toast("Could not make the code."); }
                }).setNegativeButton("Cancel", null).show();
    }

    private void remove(String name) {
        Ui.dialog(a).setTitle("Remove " + name + "?")
                .setMessage("Their My stores login is deleted and their phones are signed out. You can invite them again later.")
                .setPositiveButton("Remove", (d, w) -> {
                    try {
                        a.linkRequest("POST", "/api/team/remove", new JSONObject().put("username", name), data -> {
                            a.toast(name + " is removed."); reload();
                        }, message -> a.toast(message));
                    } catch (Exception e) { a.toast("Could not remove the login."); }
                }).setNegativeButton("Cancel", null).show();
    }

    private void revoke(String id, String label) {
        Ui.dialog(a).setTitle("Revoke this invite?").setMessage(label + "\n\nNobody can use its code after this.")
                .setPositiveButton("Revoke", (d, w) -> {
                    try {
                        a.linkRequest("POST", "/api/invites/revoke", new JSONObject().put("id", id), data -> {
                            reload();
                        }, message -> a.toast(message));
                    } catch (Exception e) { a.toast("Could not revoke the invite."); }
                }).setNegativeButton("Cancel", null).show();
    }

    /** The code just made: QR (always black on white), the code to type, Share and Done. */
    private void codeScreen() {
        a.setBar(shownTitle, true);
        Runnable done = () -> { shown = null; reload(); };
        a.onBack(done);
        LinearLayout page = a.page();
        boolean reset = shownTitle.startsWith("Reset");
        page.addView(Ui.title(a, reset ? "Give them this code" : "Show this to the person you are inviting", 24)); Ui.gap(page, 6);
        if (!shownFor.isEmpty()) { page.addView(Ui.text(a, shownFor, 15, Ui.INK)); Ui.gap(page, 4); }
        page.addView(Ui.text(a, reset
                ? "They open Koenekt, tap Join with a code, type it and choose a new password."
                : "They scan the QR code with their phone's camera, or open Koenekt, tap Join with a code and type it. Then they choose their own username and password.", 15, Ui.MUTED));
        Ui.gap(page, 18);
        QrView qr = new QrView(a, shown.optJSONArray("qr"));
        if (!qr.empty()) {
            FrameLayout holder = new FrameLayout(a);
            holder.addView(qr, new FrameLayout.LayoutParams(dp(260), dp(260), Gravity.CENTER));
            page.addView(holder, Ui.fill(a, 260)); Ui.gap(page, 16);
        }
        TextView code = Ui.text(a, shown.optString("code"), 34, Ui.INK); Ui.mono(code, true); code.setLetterSpacing(0.14f);
        code.setGravity(Gravity.CENTER); code.setTextIsSelectable(true); page.addView(code, Ui.fill(a, -1));
        Ui.gap(page, 6);
        TextView until = Ui.text(a, "Works once, until " + when(shown.optDouble("expires")) + ".", 14, Ui.MUTED);
        until.setGravity(Gravity.CENTER); page.addView(until, Ui.fill(a, -1));
        Ui.gap(page, 22);
        String text = (reset ? "Your Koenekt reset code: " + shown.optString("code")
                + "\nOpen Koenekt, tap Join with a code, type it and choose a new password."
                : "Join My stores in the Koenekt app: " + shown.optString("url")
                + "\nOr open Koenekt, tap Join with a code and type " + shown.optString("code") + ".");
        page.addView(Ui.primary(a, "Share", () -> a.shareText(shownTitle, text)), Ui.fill(a, 54));
        Ui.gap(page, 8);
        page.addView(Ui.secondary(a, "Done", done), Ui.fill(a, 52));
        Ui.gap(page, 12);
        page.addView(Ui.text(a, "The code is shown only now. Anyone with it can use it once, so share it only with this person.", 13, Ui.MUTED));
    }

    private static String when(double epochSeconds) {
        if (Double.isNaN(epochSeconds) || epochSeconds <= 0) return "?";
        return new SimpleDateFormat("EEE d MMM, HH:mm", Locale.getDefault()).format(new Date((long) (epochSeconds * 1000)));
    }
    private static String ago(double epochSeconds) {
        long s = Math.max(0, System.currentTimeMillis() / 1000 - (long) epochSeconds);
        if (s < 120) return "just now";
        if (s < 7200) return (s / 60) + " min ago";
        if (s < 172800) return (s / 3600) + " h ago";
        return (s / 86400) + " days ago";
    }
}
