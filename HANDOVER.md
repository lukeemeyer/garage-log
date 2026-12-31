# Glovebox — handover

Everything needed to keep Glovebox going without the old Claude account, its project notes or
the old email address. This file replaces those notes: if something isn't written here or in
the code, it wasn't recorded anywhere else.

- **Written:** 2026-12-21
- **Current release:** build 31 (version 2.0.31), commit `caafe23`, released 2026-12-30
- **Branches at hand-over:** `main` and `dev` are identical; `apk` holds the latest release's APK
- **Users:** the owner (Pixel phone) and one friend, both on sideloaded builds from this repo

---

## 1. Read this first: the five things that break the app

| # | If you… | …this happens | So |
|---|---------|---------------|----|
| 1 | Lose the signing key (`garagelog-signing.jks` + its password) | No new build will ever install over the app on either phone again. The only way forward is uninstall (wipes the app's data) → install → restore a backup. | Keep two copies of the key and password outside any email or account you might lose. See [§4](#4-signing-key). |
| 2 | Move, rename or recreate the GitHub repo, or the GitHub account | Installed apps keep checking `api.github.com/repos/lukeemeyer/garage-log/releases` (hard-coded in `update/Updater.kt`) and stop seeing updates. | Change the account's email instead of making a new account. If the repo must move, follow [§11](#11-recipes). |
| 3 | Reset the GitHub Actions run number (new repo, fork, renamed `build.yml`) | `versionCode` comes from the run number. A new build numbered 1 is "older" than build 29, so Android refuses to install it. | Keep `.github/workflows/build.yml` where it is, or add an offset ([§11](#11-recipes)). |
| 4 | Change the app id `app.garagelog` | Android sees a brand-new app; the old one and its data stay behind. | Never change it. The display name (Glovebox) can change freely. |
| 5 | Commit a secret or personal detail | The repo is **public** (made public 2026-12-15 so the in-app update check needs no token). | Never commit keys, passwords, tokens, emails, addresses or real vehicle data. `.gitignore` already blocks `*.jks`, `*.keystore` and `keystore*.txt`. |

---

## 2. Before you lose access: checklist

Do these while the old email and Claude account still work.

- [ ] **GitHub account.** If the `lukeemeyer` GitHub account signs in with, or sends 2FA and
      recovery mail to, the address you're losing, add the new address in GitHub → Settings →
      Emails, make it primary, and remove the old one. Save the 2FA recovery codes somewhere
      that isn't that email. Keeping the same account and username means nothing in the app
      or the build has to change.
- [ ] **Signing key.** Confirm you have `garagelog-signing.jks` and its password somewhere you
      will still reach (password manager plus an offline copy), not only as an attachment in
      the old mailbox or a file in a cloud drive tied to it. Check it's the right file:
      `keytool -list -v -keystore garagelog-signing.jks -alias garagelog`; the SHA256 line must
      match the fingerprint in [§4](#4-signing-key).
- [ ] **Backups of your records.** Phone records live only on the phone (Android's own backup
      is off: `android:allowBackup="false"`). Make a fresh Glovebox backup (Settings → Save a
      backup to… or Share a backup) and make sure the place it goes (e.g. Proton Drive) isn't
      tied to the address you're losing.
- [ ] **Old Claude connection to GitHub.** Once you've stopped using the old Claude account,
      remove its access from GitHub's side: GitHub → Settings → Applications (Installed and
      Authorized GitHub Apps). A new Claude account connects fresh.
- [ ] **Leftover branch.** Delete the `nettest` branch (GitHub → Branches). It held temporary
      network tests from November and isn't used. The old Claude session couldn't delete
      branches, so this was left for you.
- [ ] **Open test.** Build 29 was deliberately not sent to you in chat, so you could test
      Settings → Updates → Check for updates end to end (build 27 → 29). The result was never
      reported. If it worked, nothing to do; if not, see [§7](#7-in-app-updates).
- [ ] **Your friend** needs nothing. Their phone checks this public repo directly.

---

## 3. Where everything lives

| What | Where |
|------|-------|
| Code | This repo, `lukeemeyer/garage-log` (public). Kotlin + Jetpack Compose, one module `app/`. |
| Builds and releases | GitHub Actions, `.github/workflows/build.yml` |
| Installable APKs | GitHub Releases (`build-N` tags) and the `apk` branch (`garage-log.apk` + `BUILD.txt`) |
| Signing key | Repo secrets `GARAGELOG_KEYSTORE_B64`, `GARAGELOG_KEYSTORE_PASSWORD`, plus the owner's own copy |
| User data | On each phone only, in the app's private storage (`garage.db` + `files/docs/`). Copies exist only as Glovebox backup zips. |
| Design decisions and history | This file (§8–§10) |
| Notes for AI assistants | `CLAUDE.md` (short working rules; points here) |
| APK signature check | `tools/verify-apk.py` |

There is no server, account system, analytics or crash reporting.

---

## 4. Signing key

- Keystore file: `garagelog-signing.jks`, alias `garagelog`. The key password is the same as
  the store password (`app/build.gradle.kts` uses one value for both).
- Certificate SHA-256 (public, safe to share; it's inside every APK):

  ```
  EA:71:43:A9:68:BD:73:F8:52:2C:99:C4:BC:3C:33:6C:1D:A0:7F:24:AF:0F:CB:4C:8F:93:30:82:BB:C2:73:53
  ```

- The certificate (CN "Garage Log", created 2026-11-18) is valid until 2126, so it never
  needs renewing.
- Check an APK before installing or handing it out (needs only Python 3):

  ```
  python3 tools/verify-apk.py garage-log.apk
  ```

  It prints the fingerprint and `OK` or `WRONG KEY`. (With the Android SDK,
  `apksigner verify --print-certs garage-log.apk` shows the same thing.)
- GitHub never shows a secret again after it's saved. If the secrets are ever lost or the
  repo moves, put them back from your copy:
  - `GARAGELOG_KEYSTORE_B64` = output of `base64 -w0 garagelog-signing.jks`
  - `GARAGELOG_KEYSTORE_PASSWORD` = the password
  - (Repo → Settings → Secrets and variables → Actions → New repository secret)
- Safety net already in the workflow: if the secrets are missing, the build only checks that
  the code compiles and publishes nothing, so a wrongly signed APK can't reach a phone.
- Without the secrets, `assembleRelease` falls back to the debug key. Android refuses such an
  APK over the real app; never uninstall the real app to make one fit.

---

## 5. How building and releasing works

### Branches and runs

- Work on **`dev`**. Every push to any branch runs the workflow: it compiles a release build.
  Pushes to branches other than `main` publish nothing.
- To release, fast-forward `main` to `dev` and push:

  ```
  git checkout main && git merge --ff-only dev && git push origin main
  # or, from dev:  git push origin dev:main
  ```

- A push to `main` (with the secrets present) then:
  1. builds the signed APK,
  2. creates GitHub Release `build-N` with `garage-log-build-N.apk`, marked latest,
  3. force-pushes the same APK to the `apk` branch as `garage-log.apk`.
- One push to `dev` and one to `main` each use a run number, which is why releases skip
  numbers (25, 27, 29…). That's expected.
- A push that includes a commit with `[skip ci]` in its message runs nothing. That's how
  doc-only changes (like this file) reach `main` without shipping a pointless update. Push
  such a commit on its own: bundled with real changes, it would stop their release too.

### Versions

- `versionCode` = `GITHUB_RUN_NUMBER`; `versionName` = `2.0.<run number>`; tag = `build-<run number>`.
- The in-app updater reads the number from the tag (`build-N`) and offers any release whose
  number is higher than the installed `versionCode`. Keep all three in step.
- Builds made anywhere else (Android Studio, a local `gradlew`) get versionCode 1.

### Release notes = "What's new" in the app

The workflow writes the **first line of every commit in the push** as `- ` lines, then
`Signed APK built from <sha>.` The app shows the `- ` lines under "What's new". So:

- Commit subjects that will reach `main` should read as user-facing changes
  ("Reminders: choose how often an overdue one alerts you").
- Squash or reword internal commits ("fix typo", "wip") before pushing to `main`.

### Getting the APK onto a phone

- First install: open `github.com/lukeemeyer/garage-log/releases/latest` on the phone, tap the
  `.apk` under Assets, allow installs from the browser.
- After that: Settings → Updates → Check for updates.
- From a computer: `git fetch --depth=1 origin +apk:refs/remotes/origin/apk` then
  `git show origin/apk:garage-log.apk > glovebox.apk`. The `+` matters: the branch is
  force-pushed, so without it a second fetch keeps the old build.

### Building on a computer

- Android Studio: open the folder and Run. Debug builds install as `app.garagelog.debug`
  next to the real app, so they never touch real data.
- Signed release locally: set `GARAGELOG_KEYSTORE_PATH` and `GARAGELOG_KEYSTORE_PASSWORD`,
  then `./gradlew assembleRelease`. Note its versionCode will be 1 unless you also set
  `GITHUB_RUN_NUMBER` to a number above the newest release.
- Toolchain: JDK 17, Gradle 8.11.1 (wrapper), Android Gradle Plugin 8.7.3, Kotlin 2.0.21,
  compileSdk/targetSdk 35, minSdk 26 (Android 8.0). Compose BOM 2024.12.01, WorkManager 2.10.0,
  osmdroid 6.1.20. No other libraries.

### Working with an AI coding assistant (how the old Claude sessions did it)

- The Claude sandbox had **no Android SDK** and **no access to OpenStreetMap or Google's
  Android servers**. GitHub Actions was the real compiler: push to `dev`, watch the run,
  read the log, fix, repeat. Pure-Kotlin logic (`data/Models.kt`, `Stats.kt`, `Periods.kt`,
  the SQL in `GarageDb.kt`) was tested locally with a standalone `kotlinc` and SQLite, but
  those tests were never committed (see [§12](#12-known-gaps-and-risks)).
- `gh api` REST calls worked for watching runs; `gh release download` didn't (it uses
  GraphQL), hence the `apk` branch method above.
- Repo settings (visibility, secrets, deleting branches) were refused from the sandbox.
  Those are the owner's to do in the GitHub website.
- If `git push` seems stuck from a shallow clone, `git -c push.negotiate=true push …` helped.
- Network-dependent features (map search, VIN lookup) can't be tested from such a sandbox.
  The owner tests them on the phone. Earlier, endpoints were probed with throwaway
  workflows on a temporary branch (that's what `nettest` was).

---

## 6. Code map

```
app/src/main/java/app/garagelog/
  GarageApp.kt        start-up: notification channels, background work, launcher shortcuts,
                      osmdroid cache; Graph (singletons) and Settings (SharedPreferences "settings")
  MainActivity.kt     single activity; optional app lock (biometric / screen lock), re-locks
                      after 60 s away; hides the recents preview while locked (Android 13+)
  data/
    GarageDb.kt       SQLiteOpenHelper "garage.db", schema v1–v6 as plain SQL (Schema object)
    Models.kt         data classes, default service/expense types, Round (decimal rules),
                      spec fields, "Did it myself" names
    Repository.kt     all reads/writes, snapshot for backups, saved stations/shops
    Stats.kt          MPG, totals, cost per mile, odometer timeline, price stats,
                      reminder due/soon/overdue math, shouldAlert()
    Periods.kt        date filter ranges (All time, Last 30 days, This/Last month/year, custom)
    Backup.kt         backup zip write/restore (format 3; reads 1.0 "garagelog" backups)
    DrivvoImport.kt   Drivvo "Export to CSV" reader
    CsvExport.kt      spreadsheet export (zip of CSVs)
    DocumentStore.kt  copying picked files/photos into private storage
  net/Online.kt       the only internet code besides the updater: HTTP helper, VIN decode
                      (NHTSA vPIC), station/shop search (Nominatim, Overpass fallback), GPS fix
  update/Updater.kt   Check for updates: GitHub releases → PackageInstaller; install result
                      and MY_PACKAGE_REPLACED receivers
  work/Workers.kt     ReminderWorker and BackupWorker (each ~every 12 h, WorkManager);
                      AutoBackup (write + keep newest 10)
  ui/
    App.kt            Screen list, tab order, tiny back-stack Navigator
    HomeScreen.kt     vehicle list
    VehicleScreen.kt  a vehicle's tabs: Fuel, Service, Expenses, Docs (+ reminders chip)
    OverviewTab.kt    Overview tab (headline tiles, VIN & plate card, MPG chart)
    StatDetails.kt    pages behind the Overview tiles (odometer, fuel/MPG/prices,
                      cost per mile, spending by month)
    Editors.kt        vehicle and fill-up editors, attachments, shared editor scaffold
    ServiceEditors.kt service and expense editors
    ReminderEditor.kt / Reminders.kt   reminder editor and list
    SpecsAndTypes.kt  specs editor; service types & expense categories
    StationPicker.kt  station/shop picker and the osmdroid map
    SearchScreen.kt   search across records
    DateFilterUi.kt   date filter dialog
    SettingsScreen.kt settings, backups, restore, Drivvo import, CSV export
    UpdatesSection.kt the Updates part of Settings
    LockScreen.kt, Charts.kt, Components.kt, Format.kt, Theme.kt
tools/verify-apk.py   checks an APK's signing certificate
```

Conventions: dates are stored as epoch days (days since 1970-01-01); distances in miles,
volume in US gallons, money in US dollars. Every save, import and restore goes through
`Round` in `Models.kt`.

---

## 7. In-app updates

- Settings → Updates → Check for updates calls
  `https://api.github.com/repos/lukeemeyer/garage-log/releases?per_page=30` without a token
  (60 requests per hour per network; the error message says so if hit).
- It lists non-draft releases tagged `build-N` with N above the installed versionCode, shows
  their `- ` note lines, downloads the `.apk` asset (API asset URL with
  `Accept: application/octet-stream`, redirect followed by hand) straight into a
  PackageInstaller session.
- On Android 12+ it asks for no confirmation (`USER_ACTION_NOT_REQUIRED`, permissions
  `REQUEST_INSTALL_PACKAGES` + `UPDATE_PACKAGES_WITHOUT_USER_ACTION`). The very first time,
  Android asks to let Glovebox install apps, and may still ask to confirm.
- After the install, `MY_PACKAGE_REPLACED` posts a "Glovebox updated" notification, only if
  the update was started from Settings.
- Manual only; there is no background update checking.
- History: build 25 had a token field (repo was private); build 27 removed it and clears any
  saved `github_token` preference; the repo was made public the same day.
- If an update fails with "couldn't install it over the app…", the APK is signed with a
  different key. Check it with `tools/verify-apk.py`.

---

## 8. Data

### Database (`garage.db`, SQLiteOpenHelper, version 6)

| Version | Change |
|---|---|
| v1 (build 3) | Garage Log 1.0: vehicles, fuel, services, service_items, reminders, documents |
| v2 (build 6) | item types (service + expense), expenses, specs, stations, odometer readings, interval reminders |
| v3 (build 9) | reminders are service-only; expense categories lose intervals |
| v4 (build 15) | numbers rounded (price 2 decimals, gallons 3, odometer 1, money 2); Drivvo's "Gas Station" placeholder cleared; "Vehicle purchase" expense category |
| v5 (build 19) | `stations.kind` FUEL/SHOP; `services.shop_id`; shop names already on services become saved shops ("Did it myself" excluded) |
| v6 (build 29) | `reminders.alert` (AlertFrequency name, default `DAILY`) |

Rules for a schema change:

1. Bump `GarageDb.VERSION`, add a `Schema.V7` list and an `if (oldVersion < 7)` step.
2. Never edit an earlier step. A fresh install runs v1 and then every upgrade, so new and
   upgraded databases always end up identical.
3. Update `Backup.kt` (write and read the new field; older backups must still restore) and,
   if relevant, `CsvExport.kt`.
4. Test the upgrade from v6 with real-looking data before releasing; there is no undo on
   the phone except restoring a backup.

### Backups

- A backup is a zip: `data.json` (all records, readable JSON, dates as `YYYY-MM-DD`) plus
  `docs/<file>` for every attachment.
- File names: manual `glovebox-backup-YYYY-MM-DD.zip`; automatic `glovebox-auto-YYYYMMDD-HHMM.zip`
  (older ones `garagelog-auto-…`).
- Ways out: Save a backup to… (system file picker), Share a backup (share sheet, e.g. Proton
  Drive), Automatic backups (daily or weekly into a chosen folder, keeps the newest 10).
- `format` is `"glovebox"` (`"garagelog"` accepted), `formatVersion` 3. Format 3 (DB v5) added
  station `kind` and service `shopId`; restoring an older backup links shops by name.
  Reminders carry an optional `alert` field (build 29) without a format bump: older backups
  read as every day, and older apps ignore it. A backup newer than the app's format is refused.
- Restore replaces everything, and only if the whole file reads cleanly.
- Because Android backup is off, **a new phone gets its data only from a Glovebox backup.**

### Drivvo import

Reads Drivvo's per-vehicle "Export to CSV" (sections `##Refuelling`, `##Expense`, `##Service`,
`##Reading`; columns by position because headers are localized). Skips records already in the
app; links imported services to saved shops by name. It was checked against the owner's real
Drivvo export in November 2026, and the owner then ran the import on his phone.

---

## 9. Product rules and decisions

These were the owner's calls. Keep them unless the owner changes them.

**Ground rules**
- Nothing may *require* the internet. Online parts are optional extras the user triggers:
  station/shop map search, VIN decode, Check for updates.
- No account, no tracking, no ads. Data stays on the phone; backups go where the user sends them.
- Units: miles, US gallons, US dollars.

**Online services used**
- VIN decode: NHTSA vPIC (`vpic.nhtsa.dot.gov`). There is no free source for oil capacity or
  part numbers; a "search the web" button for specs was removed at the owner's request.
- Station search: OpenStreetMap Nominatim first (fast; max 50 results a search; 1 request a
  second), then Overpass (`overpass-api.de`, `maps.mail.ru`) as a fallback. Overpass servers
  were timing out or "at capacity" in November 2026 tests; `lz4`/`z.overpass-api.de` were dropped.
- Shop search (build 21): Nominatim special phrases "car repair" (shop=car_repair) and
  "car shop" (shop=car). There's no English phrase for shop=tyres, so tire shops come from
  name searches "tire"/"tires", kept only if tagged shop=car_repair/car/tyres. (Build 19 used
  "car dealer"/"tyres", which matched nothing, so Discount Tire never showed.) The map also
  has a search-by-name box (Nominatim `q=`, bounded to the screen, no tag filter) for both pickers.
- Map tiles: OpenStreetMap standard tiles via osmdroid, cached in the app's cache folder.
  Requests identify themselves as `Glovebox/<version> (personal Android app)`. The About
  section credits OpenStreetMap contributors and NHTSA.

**Layout and look**
- Tabs in order: Fuel, Service, Expenses, Docs, Overview.
- Dark navy theme (always dark by default, optional follow-the-phone) with one accent per tab:
  fuel amber, service blue, expenses mint, docs lavender, overview coral. Icon: amber glovebox on navy.
- Vehicle top bar: Search, date filter, reminders bell (red count when overdue). Editing a
  vehicle lives in Settings → Vehicles.
- Overview tiles open detail pages (odometer history; Fuel page with MPG per tank and by
  station plus price per gallon over time and by station; cost per mile by category/month;
  spending by month with a year picker). Fuel prices are deliberately not on the Overview
  itself; the Fuel tab links to them.
- Overview "VIN & plate" card under the headline tiles: tap to copy; Edit/Add opens the vehicle editor.
- Launcher shortcuts (long-press the icon): Log fill-up, Log service, Log expense.

**Fill-ups**
- Price per gallon takes 3 decimals (2.899) and is saved and calculated with all three. Lists,
  averages and hints show 2, cut off rather than rounded ($2.89). The edit field keeps all
  three, so saving again doesn't lose the last digit.
- Gallons / price / total (build 23): on leaving one of the three (or pressing Done), if
  exactly one is empty it's calculated from the other two. A calculated number keeps following
  the other two until it's typed by hand ("Calculated from…" under it). Typed or saved numbers
  are never overwritten, so editing an existing fill-up changes nothing by itself; clearing a
  field and leaving it recalculates it. Save settles the field still being typed in.
- MPG is calculated between full tanks; partial fills and "missed previous" are supported.
- Optional GPS station recognition when starting a fill-up (Settings switch, on by default;
  location read only while the app is open).
- The station picker and map are drawn in the main window, in place of the fill-up form, not
  in a Compose Dialog: the Dialog was offset by the status bar on the owner's Pixel and cut
  off the bottom card.

**Services and shops**
- Service shop picker (build 19) reuses the station picker with `PlaceKind.SHOP`: saved shops,
  a pinned "Did it myself", and the map. Shops typed by hand are saved without a location.
- No auto-recognising the shop from location: services are often logged later at home. The
  owner mostly uses dealers and chains, not small shops (OpenStreetMap covers small shops poorly).

**Reminders**
- Service only, every X miles and/or Y days/weeks/months/years, whichever comes first. They
  reset automatically when a service item of the matching type is logged.
- "Soon" means within 14 days or 500 miles (`SOON_DAYS`, `SOON_MILES` in `Stats.kt`).
- Bell in the vehicle top bar and a chip on the Service tab open them.
- Phone alerts (build 29), per reminder while overdue: every day (default), week, month, just
  once, or never (in the app only). Added because daily brake-fluid alerts were too much.
  `ReminderWorker` (about every 12 h) keeps the last alert day and due point per reminder in
  SharedPreferences `reminder_alerts` (`"r<id>"` → `"day|dueDate/dueOdo"`), and drops the
  entry and cancels the notification once a reminder is no longer overdue.

**Money figures**
- Cost per mile and "spent" totals leave out the vehicle purchase (category "Vehicle purchase"
  or "Purchase"); it still shows as its own line.
- Date filter (All time, Last 30 days, This/Last month, This/Last year, pick dates) applies to
  every tab and shows totals for the range.

**Other**
- App lock: optional, off by default, uses fingerprint, face or the phone's screen lock;
  re-locks after a minute away.
- Documents per vehicle and receipts on services/expenses, from a file or the camera.
- CSV export: fuel, services, expenses, odometer and specs as a zip of CSVs.

---

## 10. Backlog

### Later list (owner wants these some day)
- Home screen widget: next service due, plus a quick add-fuel button.
- PDF sale report for a buyer (vehicle, VIN, mileage, service history, specs; optional costs
  and receipt photos). Set aside for now.

### Not wanted (owner declined; don't suggest again)
Saved/named trips · part numbers on service items · warranty tracking · recall checks ·
vehicle photo on the home card · range per tank · MPG by season · fuel grade per fill-up ·
registration (non-service) reminders · web search for specs.

### Ideas suggested by Claude, never decided
Offered in November 2026 after build 17; the owner didn't pick any, and work moved on:
phone alerts *before* a service is due (the app already shows "soon" in-app), undo after
delete, a navy start-up screen, richer home cards, month headers in the record lists,
tappable charts.

---

## 11. Recipes

**Release a change**
1. Commit on `dev` with a user-facing subject line; push; wait for the green run.
2. `git push origin dev:main`; wait for the run; check the new `build-N` release exists.
3. On the phone: Settings → Updates → Check for updates.

**Doc-only change (no release)**
With `dev` and `main` level, commit with `[skip ci]` in the message, then push that one
commit to both: `git push origin HEAD:dev HEAD:main`. Don't let it ride along with code
changes (see [§5](#5-how-building-and-releasing-works)).

**Move the repo to another GitHub account (avoid if you can)**
Changing the email on the existing account is far simpler. If the repo really must move:
1. Before moving, release one last build from the old repo with the new address in
   `RELEASES` in `update/Updater.kt`, and make sure both phones install it.
2. In the new repo, add both signing secrets again ([§4](#4-signing-key)).
3. If the run number restarts, every new build number must still be higher than the last
   release, in both the app and the tag. GitHub won't let a workflow overwrite
   `GITHUB_RUN_NUMBER`, so add your own number:
   - in `build.yml`, a first step:
     `run: echo "BUILD_NUMBER=$((GITHUB_RUN_NUMBER + 100))" >> "$GITHUB_ENV"`
     (100 = comfortably above the last old release), and use `${BUILD_NUMBER}` in place of
     `${GITHUB_RUN_NUMBER}` for the APK name, the release tag and the title;
   - in `app/build.gradle.kts`, read `BUILD_NUMBER` first:
     `(System.getenv("BUILD_NUMBER") ?: System.getenv("GITHUB_RUN_NUMBER"))?.toIntOrNull() ?: 1`.
4. Update the links in `README.md` and this file.

**Lost the signing key (last resort)**
1. Make a Glovebox backup on every phone first (Settings → Save a backup to…).
2. Create a new keystore (alias `garagelog`), put it in the secrets, update `EXPECTED` in
   `tools/verify-apk.py` and the fingerprint in §4, release.
3. On each phone: uninstall Glovebox, install the new build from Releases, restore the backup.

**Add a database column**
See the rules in [§8](#8-data).

---

## 12. Known gaps and risks

- **No automated tests in the repo.** Logic and migration tests were run by hand in Claude's
  sandbox and not kept. CI only proves the code compiles. A good next step is JVM unit tests
  for `data/` (MPG, reminders, rounding, date ranges, backup round-trip, v1→v6 migration).
- **Network features can't be tested in CI or the sandbox;** they're tested on the phone.
- **Overpass** fallback servers are unreliable; Nominatim does the real work. If Nominatim
  changes its rules (usage policy: identifying User-Agent, max 1 request a second), station
  search is what breaks. Nothing else depends on it.
- **GitHub API limit** for unauthenticated update checks: 60 an hour per network. Fine for two users.
- **Dependencies are from late 2024** (AGP 8.7.3, Kotlin 2.0.21, Compose BOM 2024.12.01,
  targetSdk 35). They build fine; upgrade only with a reason, and test the update path after.
- **Sideloaded app:** no Play Store, so no automatic updates beyond the manual check, and Play
  Protect may occasionally warn on install.
- `minifyEnabled` is off (no R8 rules to maintain; APK is about 7.7 MB).

---

## 13. Build history

| Build | Date | What shipped |
|---|---|---|
| 3 | 2026-11-18 | Garage Log 1.0: first signed release (vehicles, fuel/MPG, services with line items, reminders, documents, backups) |
| 6 | 2026-11-18 | Glovebox 2.0: service types and expense categories, expenses, specs, map station picker, VIN lookup (DB v2); mileage reminders count from the first known odometer |
| 9 | 2026-11-18 | Color theme, calmer Overview, service-only reminders (DB v3), map searches the visible area |
| 15 | 2026-11-18 | Overview detail pages, date filter, search, app lock, Nominatim station search, fewer decimals (DB v4); odometer list fix |
| 17 | 2026-11-19 | Station picker drawn in the main window so it fits the screen; fuel price chart |
| 19 | 2026-11-28 | Service shop picker with saved shops, "Did it myself", map (DB v5, backup format 3) |
| 21 | 2026-11-28 | Shop search fix (tire shops), search-by-name box on the map |
| 23 | 2026-12-15 | Fill-up gallons/price/total auto-calculation |
| 25 | 2026-12-15 | Check for updates in Settings (with a GitHub token) |
| 27 | 2026-12-15 | Check for updates without a token (repo made public) |
| 29 | 2026-12-15 | Reminder phone-alert frequency (DB v6); VIN & plate card on Overview |
| 31 | 2026-12-30 | Fill-up price per gallon takes 3 decimals and is shown with 2 |

Release notes on GitHub before build 25 only say which commit they were built from; from
build 25 on they list the changes.
