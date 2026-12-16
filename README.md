# Koenekt for Android

One Android app for the existing People, licensing, customer and Reporter update services.
Version **1.9.0 (15)**; application ID **za.co.koenekt.app**; Android 8.0 or later;
compile/target API 36. Java 17, Android Gradle Plugin 8.13.2, Gradle 8.13.

Standalone public repository: [loudalley/koenekt-android](https://github.com/loudalley/koenekt-android).
For Cursor, Claude and Codex, start with `AGENTS.md` and `README-HANDOFF.md`.

## What is implemented

The everyday screens are native: sign-in, a Home with quick actions and tools, a
bottom bar (Home, People, Who's in, Account), a searchable People list with person
summaries, a three-step **Add employee** (name, workplace, suggested clock PIN),
**Edit details** (name, department, job title, start date, shift, ID or passport
number and birth date; the clock PIN is shown but permanent), **Mark as left** and a
**Who's in** live board (by department, i.e. shop, with status filters), plus a native **Reporter updates** screen for Koenekt
management. They call the same People endpoints as the website
(`/api/companies`, `/api/people/directory`, `/api/people/next-pin`,
`/api/frappe/departments`, `/api/employees`, `/api/shifts/assign`,
`/api/people/extras`, `/api/employees/deactivate`, `/api/dashboard/live`), so server
permissions apply unchanged: Edit details needs Edit people, Mark as left needs
Deactivate/transfer. Reporter updates uses the licence site's own Updates routes
(`/licences/api/updates/devices`, `preview`, `force`, `cancel` and
`devices/<id>/pause`), so the licence site still holds the update-service token,
checks the management session, logs every action in Licence activity and refuses
a multi-PC or fleet request without the confirmation the preview stands for. Release
uploads, promotion and tidy-up stay on the web page (menu: "Releases and full page").

1.6.0 adds account and leaver controls (People server update installed 29 October 2026)
(`/api/me/password`,
`/api/me/delete`, `/api/admin/users/password`, `/api/admin/users/delete`,
`/api/employees/delete`, `/api/employees/clock-password`):
- **Account → Change password** and **Delete my account** (password required). A
  deleted account keeps only its username, so the activity log stays accurate.
- After an administrator's **Reset password** (People → Users), the person must
  choose their own password before anything else opens; every earlier session ends.
- **Delete from People** for leavers (Deactivate/transfer permission): hidden from
  People for good, but reports keep their hours and the PIN is never reused.
- **Clock password** in Edit details: set or remove the digits a person can type on
  the clock; sent to the company's clocks straight away.
- The WebView now answers the website's `prompt()` dialogs natively (used by Users →
  Reset password).

**My stores** (built 3 November 2026, not released): live till sales for every
store a store login may see, through the Koenekt Link relay (`https://link.koenekt.co.za`,
`/api/login`, `/api/stores`, `/api/stores/<id>/live`; nothing else is allowed by
`AppPolicy.linkAllowed`). The one sign-in form also tries the relay; a store-only login
gets Home, Stores and Account, and People or management users can add one under
Account → Connect My stores. The token is saved in the same device-bound vault as the
other sessions. Screens (`StoresScreen`, `StoreScreen`, `CompareScreen`, `Chart`,
maths in `StoreMath`):
- **Dashboard:** totals across the chosen stores in tiles (choose which), one row per
  store (tills read, sales, basket, GP for owners, PC offline), grouped by **store type**
  with each type's total and share, sorted by any figure. Store types, hidden stores,
  tiles, grouping and sort are set on the phone (Customise) and kept per store login.
- **One store:** sales, receipts, basket, GP; Today (sales by hour, payments, refunds and
  paid outs, till events), Items (sort by sales, quantity or GP; departments) and Tills
  (each till's sales, last sale, the cashier on it now and since when, who worked it,
  voids, overrides and no-sale drawer opens).
- **Compare:** store vs store or type vs type on any figure: a ranking, a head-to-head
  table with each row's winner, and the hour-by-hour running total.
Refreshes every 60 seconds while open, never in the background; nothing from it is
stored on the phone except the dashboard layout. Owners see GP; staff answers arrive
without GP (the shop PC removes it). Today only: past periods need back-office history
from the shop PCs, which is not built yet.

The design kit is `Ui.java`; there are no third-party UI libraries.

Everything else (People records, reports, payroll, clocks, settings, users and the
licence tools) runs in a restricted Android WebView connected to the existing
HTTPS services, with the website's own header hidden inside the app. That preserves the complete current website workflows and makes
future server-side product improvements available without duplicating their rules.

| Access | Available workflows, when the service grants them |
| --- | --- |
| People | Directory, new hires, editing, leavers, company transfers, bulk changes, categories, shifts, pay fields, import preview/commit, export/template, resend/push staff to clocks and clock-user reconciliation |
| Reports | Attendance and hours, report types, date/company/department filters, PDF/Excel/CSV, shift templates/rules, holidays and attendance settings |
| Live | Current attendance, in/out status and live board |
| Payroll | Settings, calculate/adjust/finalise/discard runs, payslips and summary export |
| Clocks | Connection/delivery status; clock actions only with the existing clock-control permission |
| Administration | Company/shop settings and branding, user permissions/company access, activity for master or an all-company user administrator |
| Koenekt master | All authorised People sections, plus licences/machines, customers/workspaces, licensing activity and Reporter updates |
| Reporter updates | Native: each PC's shop, Windows name, IP and install date, status and why it is waiting; tick PCs and preview/update or cancel just those, one or every PC, with an optional release; pause and resume. Web page: releases and everything else on the Updates tab |

The server remains responsible for all company, tenant, role, licence and write
permission checks. Selecting a screen in the app grants no additional access.
Only a successful **licence-service authentication** enables operator sections.

## Sign in

1. Install the signed APK on a test phone, or distribute the AAB through a Play test track.
   It upgrades the directly installed 1.0.0 APK using the same signing key.
2. Enter your existing username and password. Master uses username `master`,
   the existing master password and current authenticator code.
3. Confirm your fingerprint/strong biometric or the phone's PIN, pattern or
   password to protect the remembered login. Android 8 uses the device credential.
4. Reopening/returning to the app requires device authentication; the app then
   checks the saved session and current permissions with the services.

There is **no workspace field** on the login screen. The app uses the existing
People site by default. For a separately hosted customer, open a one-time
`koenekt://workspace/example` organisation setup link; the app asks before
switching and forgets the previous saved account. The host is internally
restricted to the reviewed People domain; arbitrary server addresses are rejected.

For master, the app submits the one form to the two independent service login
endpoints. It does not issue tokens, weaken OTP replay checks or use an embedded
operator key. If only one service succeeds, only that service's sections open,
with an explanation. A later login attempt may need the next authenticator code.
Named People admins do not gain licence/operator rights. Server-expired or revoked
sessions require full sign-in again; fingerprint/PIN never bypasses server checks.

**Server amendment required for longer People sign-in:** apply the supplied
`server-amendment/apply_remembered_sessions.py` using `SERVER-AMENDMENT.md`.
It enables an explicit HTTPS `remember_device: true` login for up to 30 days;
ordinary website logins keep their 30-minute lifetime. The app sends this flag
only when the phone has a secure device lock. The licence service already has a
30-day session backstop and needs no change. Without the People amendment, saved
People sessions still expire at the current server limit. After installing the
amendment, sign out once and sign in again to obtain the longer session.

**Client configuration:** in People → Users, grant the customer's own companies
and the intended permissions. For adding/editing/removing staff and reporting,
use View people, Hire/import, Edit people, **Deactivate/transfer**, Reports and
optionally Live board/View clocks. Branch Manager does not include
Deactivate/transfer by default; tick it explicitly where required. New viewer
accounts do not automatically receive hiring or removal rights. Keep unrelated
companies and global permissions unassigned.

Removing a staff member follows the existing leaver/deactivation workflow. It
preserves attendance history and clock identity. PINs are not renumbered. The
server records the leave date as the day it is marked; it has no field for an
earlier date. Editing a leaver never sends them back to the clocks. A native edit
sends the person's clock privilege and card back unchanged and leaves pay, tax and
staff category alone (the website's full form resets privilege and card to the
form's blank defaults). The shift and extras calls are made only when the shift
changed or a birth date was cleared.
Biometric enrollment uses the functions available on the connected clocks;
the app does not capture fingerprint templates through the phone sensor.
An internet connection is required. No background Reporter installation runs on
the phone: Reporter update controls act through the existing Windows update service.

## Files and privacy

The Android system picker handles uploads, imports and branding images. Exports
are saved through Android's Save dialog to a chosen destination; no broad storage
permission is requested. Blob-based report downloads are supported, including
immediate URL revocation by the existing Reports page. Exports are limited to
20 MB; use a shorter range for larger reports. Temporary export files are private
and deleted after saving, cancelling, sign-out or the next fresh launch.

The app never saves passwords, authenticator codes or raw biometric information.
Session tokens are stored as AES-GCM ciphertext in the app's no-backup directory.
The non-exportable Android Keystore key requires recent strong biometric/device
credential authentication for encryption/decryption. A local unlock prompt is
required on each fresh launch or return from the background, regardless of that
key's short cryptographic validity window. The app hides its entire content,
pauses WebView timers and clears cookies in the background. File-picker results
wait for unlock and server session revalidation before being delivered to the page.
Fresh app processes clear the WebView cookie jar before showing any content;
only after successful device authentication are saved cookies restored and checked.
The routing address is remembered internally. Local sign-out deletes the saved
ciphertext/key, cookies and WebView storage. It deliberately
does not call the licence service's global logout endpoint, which would revoke
other operator sessions. Cloud backup and device transfer of app data
are excluded. Release builds prevent screenshots, screen recording and recent-app previews
of staff data (FLAG_SECURE) unless the phone's owner turns on Account → Allow screenshots
on this phone. That switch is off by default, kept in this phone's preferences only
(backups are off), and asks for the phone's lock (strong biometric or PIN) before turning
on; turning it off needs nothing. Debug builds allow screenshots of synthetic data for
development; build with `-PsecureScreens` to make a debug build block them like release
and show the switch.

HTTPS is required; untrusted main-frame links are offered in an external app;
certificate errors and mixed content are blocked. There is no native JavaScript
bridge, advertising SDK, analytics SDK or embedded service/signing credential.
The app requests Internet and Android's normal USE_BIOMETRIC permission. Phone
PIN/pattern/password entry is handled by Android; this app does not collect it.
If the phone has no secure screen lock, remembered sign-in is unavailable.

## Build and signing

Use JDK 17 or newer, Android SDK platform 36 and Build Tools 35.0.0. Set
`ANDROID_HOME` or a local `sdk.dir` in `local.properties` (not tracked).

```powershell
# Once, on the authorised release machine. Never replace an existing upload key.
.\tools\create-upload-key.ps1 -JavaHome $env:JAVA_HOME
.\gradlew.bat assembleRelease bundleRelease lintDebug
```

The private Android upload key and passwords live only in `.signing/`, ignored by
Git and restricted to the current Windows user. Back this directory up securely
before publishing. These are new **Android upload credentials**, separate from
the existing People/Reporter licence-signing keys. No licence keys were changed.
The public upload certificate can be exported for Play; private credentials must
never be included with source archives or app downloads. Use Play App Signing
when enrolling the bundle. Play installs use Play's app-signing certificate and
may not replace a directly installed APK signed by the upload key; uninstall the
test APK before switching to the Play build if Android reports a signature mismatch.

F-Droid: each release is also published to the self-hosted repository
`https://loudalley.github.io/koenekt-fdroid/repo`, with release notes from
`fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`. See `fdroid/README.md`.

Website (owner, 9 Nov 2026: "push all our new apps to website always"): every release also goes to
koenekt.co.za downloads. In `C:\Projects\koenekt-website` run `.\deploy\deploy.ps1`; it copies the newest
`dist/<version>/*.apk` here to `/downloads/files/Koenekt.apk`. Keep that page's Android text true for new features.

Build output:

- `app/build/outputs/apk/release/app-release.apk`
- `app/build/outputs/bundle/release/app-release.aab`

Checks:

```powershell
javac -encoding UTF-8 -d app/build/policy-checks app/src/main/java/za/co/koenekt/app/AppPolicy.java app/src/main/java/za/co/koenekt/app/StoreMath.java app/src/main/java/za/co/koenekt/app/HistoryMath.java tools/PolicyChecks.java tools/StoreChecks.java
java -cp app/build/policy-checks PolicyChecks
java -cp app/build/policy-checks StoreChecks
javac -encoding UTF-8 -d app/build/export-checks-classes app/src/main/java/za/co/koenekt/app/ReportFiles.java tools/ExportChecks.java
java -cp app/build/export-checks-classes za.co.koenekt.app.ExportChecks
node tools/export-checks.cjs
python tools/test_mobile_login.py -q
python tools/test_mobile_updates.py -q
python tools/test_server_amendment.py -q
```

**UI testing without production data:** a debug build can point at a People
console running locally with synthetic data, seen from the emulator as
`10.0.2.2`. Release builds ignore this, and plain HTTP stays blocked there.

```powershell
.\gradlew.bat assembleDebug -PdevOrigin=http://10.0.2.2:8765
```

My stores can likewise use a local Link relay (`-PdevLink=http://10.0.2.2:18198`), for
example the Reporter repo's `server/link_relay.py` with made-up stores; give People a
dead local port at the same time (`-PdevOrigin=http://10.0.2.2:18999`) so test logins
never reach a real People site.

Without `-PdevOrigin`, debug builds behave like release builds apart from allowing
screenshots. Debug builds include a network config that permits HTTP only to
`10.0.2.2`; it is not in the release manifest.

The Java, JavaScript and amendment tests are self-contained. The optional mobile
contract tests require a separate People backend checkout and its FastAPI/test
dependencies. They use `../koenekt-people` by default; override with
`KOENEKT_PEOPLE_REPO`. With no backend checkout they skip. Do not copy private
backend source/history into this public app repository. All test data is synthetic
and tests never contact production.

## Release state, 9 November 2026 — 1.9.0 (join My stores with a code)

Also in 1.9.0: a till opens like the store. Reporter 1.9.105+ sends `tills[].detail` (payments, refunds,
hours, departments, GP, items by number); on My stores → a store → Tills, a till with detail shows "Open this
till" and opens a page with its tiles, who is on it, and Today / Items for that till alone (item names and
departments come from the store's list; weighed quantities keep up to 3 decimals, `StoreMath.qty`). Back
returns to the store's Tills tab. Older Reporters send no detail and the cards stay as they were. Same as the
website's `#store/<id>/till/<no>`.

1.9.0 lets people make their own My stores login from an invite (plan: Reporter repo
`docs/proposals/KOENEKT-LINK-JOIN.md`, William chose its recommendations O1-O5). `JoinFlow`: type the code
(`XXXX-XXXX`, filtered to the code alphabet) or arrive from the QR link `https://link.koenekt.co.za/j#CODE`
(App Link, `autoVerify`; the relay serves `/.well-known/assetlinks.json` with the Play App Signing and upload
certificates) or `koenekt://join/CODE` (the `/j` web page's button); the relay's `/api/join/check` says what
it is for; the person chooses a username and password (`/api/join`) and is signed in to My stores. A reset
code asks only for a new password. Account (store login): Change store password; Delete my store login is under About & privacy → Delete account since 1.11.1
(`/api/me/password`, `/api/me/delete`; Play's in-app deletion), and for owners **Team** (`TeamFlow`: logins,
Invite staff with a QR code (`QrView` paints the relay's rows; no QR library, no camera permission) and Share,
reset code, remove, revoke open invites). `AppPolicy.inviteCode/joinCode/isJoinLink`, `linkAllowed` gained the
new relay paths only (PolicyChecks 109). Needs the relay from Reporter `0f38aa4` on srv1 first. Also carries
1.8.1's dark-mode fix (held in Play).

## Release state, 9 November 2026 — 1.8.1

1.8.1 makes the People and licence pages inside the app follow the app's Appearance. Those sites keep their
own System / Light / Dark choice in localStorage `koenekt-theme`, read before first paint; the app now sets it
to the app's resolved colours (`light` or `dark`) on every trusted page (`MainActivity.syncWebAppearance`, on
commit-visible and page-finished, and again when Appearance or the phone's dark mode changes) and hides the
page's own switch (`select[data-kp-theme]`, `#themeSwitch`). Only the DOM is touched, so the sites' CSP is not
an issue; there is still no JavaScript bridge. The real cause of the half-light pages was the app's own
`mobile.js`, which forced `body{background:#f6f8f5}`; it now uses the page's `var(--bg)`. The web bar's refresh and
menu icons are recoloured when the appearance changes.

## Release state, 6 November 2026 — 1.8.0

1.8.0 gives the app the koenekt.co.za / People look: the site's light and dark palettes, Big Shoulders
Display titles, IBM Plex Sans text and IBM Plex Mono labels and buttons (fonts bundled under the SIL OFL 1.1,
licences in `app/src/main/assets/licences/`), 2dp corners and square-ended line icons. Account → Appearance
offers System / Light / Dark (default System, saved per phone; the screen repaints without a restart, and
System follows the phone's dark mode live). All colours and fonts live in `Ui.java` (`Ui.apply`); dialogs go
through `Ui.dialog`. Mockups: https://claude.ai/artifact/3DKJfKREjHCcF4yYCyHaRb (private to the owner).

## Release state, 5 November 2026 — 1.7.0

1.7.0 adds **My stores** (live till sales per shop over the Koenekt Link relay; Stores tab only for
store logins) and **Account → Allow screenshots on this phone** (off by default). Built and signed
on the PC (`dist/1.7.0/`); Play listing text, privacy page and eight screenshots updated
(`dist/play-store/screenshots-1.7.0/`, made-up stores from a local relay). Not yet tried on a
physical phone or against a real shop PC.

## Release state, 29 October 2026 — 1.6.1

1.6.1 adds **Workspace · Change** to the sign-in screen: type another organisation's
workspace name (for example `demo`) or HTTPS People address, validated by
`AppPolicy.workspace` (only `people.koenekt.co.za` and `*.people.koenekt.co.za`). Until now
a workspace could only be changed with a `koenekt://workspace/<name>` setup link. Needed
for Google Play review (a separate demo workspace) and for further customers. Tried on the
emulator: change to `demo`, a non-Koenekt address refused.

### 1.6.0 — 29 October 2026

1.6.0 adds Change password, Delete my account, the forced new-password screen after
an administrator's reset, Delete from People for leavers and clock passwords. It needs
the People server update installed on 29 October 2026. First tried on the Android 15
emulator on 20 October (as an unreleased "1.4.0") against a synthetic local console:
admin reset in Users, forced change, Delete my account, clock password, Mark as left
then Delete from People. Rebuilt on top of 1.5.0 and retried on the emulator against a
synthetic console matching the installed server. Not yet tried on a phone.

### 1.5.0 — 29 October 2026

1.5.0 splits Who's in by department (the shop, for now): a department chooser
(remembered per company), one row per department with how many are at work and have
clocked today, the tiles counting only the chosen department, new Clocked out and Not
clocked today filters, and tappable At work / Not in tiles. No server change: the app
loads `/api/dashboard/live?presence=all` once and filters on the phone. Built, signed
and linted on the PC and tried on the emulator against a synthetic local console with
synthetic punches. Confirmed working on the user's phone.

### 1.4.0 — 29 October 2026

1.4.0 adds a native Reporter updates screen (Home, for a management sign-in) for the
licence site's Updates changes of 26 October: PC names, IP and install date, ticked
PCs and the waiting reasons. Built and signed on the PC, released, and confirmed
working on the user's phone.

### 1.3.0 — 20 October 2026

1.3.0 adds shift, ID or passport number and birth date to Edit details, and shows
birth date and today's shift on the person summary. Tried on the Android 15 emulator
against the synthetic local console: setting all three, clearing all three, an
invalid ID (the server's message is shown) and a saved form reopening with the new
values. The contract test now covers these calls for an edit-only user. Not yet
tried on a physical phone.

### 1.2.0

1.2.0 adds native **Edit details** and **Mark as left** to the person summary,
replacing the button that opened the full People records form. Tried on the Android
15 emulator against a local People console with synthetic data: edit with "Save and
update clocks" (one clock update queued with the new name), "Save without updating
clocks" (nothing queued), department and date pickers, the discard prompt, Mark as
left (status Left, today's date, clock removal queued), and editing a leaver (Save
only, nothing queued). A new contract test checks the app's exact payloads against
the People backend. Not tested on a physical phone or against production.

### 1.1.0

1.1.0 redesigns the app: native Home, People, Add employee and Who's in screens,
an Account tab, a bottom bar, your brand logo and an adaptive launcher icon, and
web screens without the duplicate header. It was tried on an Android 15 emulator
against a local People console with synthetic data: sign-in, Home, People list
and search, person summary, the full Add employee flow (created and queued to a
clock), Who's in, Account and Reports. Release build signed with the same key;
lint clean; 48 policy checks and the other suites passed. Not tested on a
physical phone or against production.

### 1.0.3

1.0.3 adds Privacy policy and Delete account buttons to About & privacy. They open
the published pages (`docs/`, GitHub Pages) in the phone's browser. Built, signed
with the same upload key, lint clean; 43 policy checks and the other portable
suites passed. Not device-tested.

### 1.0.2

1.0.2 keeps a phone with no screen lock signed in while it is in a file picker,
Save dialog or print screen opened by the app. After unlocking, the app returns to the
page that was open when its session is still valid instead of always going Home.
The server patcher now refuses servers whose login helpers are too old for it.

Signed APK and AAB built with the existing upload key (same certificate as
1.0.1); the Android lint report has no issues. 39 Java policy checks, the
export-script checks, six mobile/session contract tests and five
surgical-amendment tests passed. bundletool and the 37 focused People backend
tests were last run for 1.0.1 and were not rerun for 1.0.2.
The previous 1.0.0 release also passed 40 licence/update GUI tests; those services
are unchanged. No production login,
customer, licence, update instruction or clock mutation was used for verification.
Public HTTPS checks returned 200 for People branding, the admin page and updates.js.

**Not yet published to Play.** Later versions have been exercised on the emulator,
and the owner confirmed 1.4.0 and 1.5.0 on a physical phone (see the release entries).
1.6.1 has not been confirmed on a physical phone. The complete fingerprint/PIN
success/cancel, process restart, background locking, lock-setting changes,
imports/exports after unlock, expiry and logout checks remain outstanding.
The People server amendment was **applied to the production People console on
20 October 2026**. See `SERVER-AMENDMENT.md` for the commands and rollback.

For Play submission, Claude prepared the 1.6.1 bundle and six actual-app emulator
screenshots with synthetic data in `dist/play-store/`. The privacy and external
deletion pages are published from `docs/`; Account → Delete my account has been
implemented since 1.6.0 and its server update is installed. Reviewer access must
use the separate `demo` workspace. As of 30 October, the
uploads and declarations are saved and the owner can select **Submit 10 changes
for review**. Quick checks are still running; the app has not been submitted,
approved or published to Play. See `PLAY-STORE-DRAFT.md`.
