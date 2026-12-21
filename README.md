# Glovebox

Your own fuel and service tracker for Android (formerly Garage Log). Everything stays on the
phone and every feature works offline. The internet is only used when you ask for it: the
station/shop map, VIN lookup, and Settings → Check for updates. No account, no tracking.

**Maintaining it?** Start with [HANDOVER.md](HANDOVER.md): release process, signing key,
data formats, decisions and backlog.

## What it does

- **Multiple vehicles** with year, make, model, plate, VIN and notes
- **Fuel log** with gallons, price and total (enter any two and it works out the third),
  partial fills, and MPG calculated between full tanks
- **Service records** with several line items per visit (oil change $45, filter $12…),
  the shop (picked from your saved shops or found on the map, like gas stations), notes,
  and attached receipts
- **Documents** per vehicle (registration, insurance card, title, manuals) from a file or the camera
- **Reminders** by date and/or mileage that repeat (every 6 months or 5,000 mi, whichever
  comes first), with a phone notification when overdue
- **Stats**: average and last MPG, an MPG chart, fuel and service spending, cost per mile
- **Backups**: one `.zip` with all records (readable JSON) plus every document
  - *Save a backup to…*: pick any location the system file picker offers
  - *Share a backup*: send it to Proton Drive or anything else through the share menu
  - *Automatic backups*: daily or weekly into a folder you choose, keeping the newest 10
  - *Restore*: rebuild everything from a backup on a new phone or after a reinstall

## Getting the app (GitHub builds it)

Every push to `main` makes GitHub build a signed APK and publish it as a release, with the
changes listed in the release notes.

**First install**, on your phone:

1. Open **github.com/lukeemeyer/garage-log/releases/latest**.
2. Tap the `.apk` file under **Assets**.
3. Open it and allow installing from your browser when Android asks.

**Updates**: in the app, Settings → Updates → **Check for updates**, then **Download and
install**. The first time, Android asks you to let Glovebox install apps. The app closes for a
moment while the new version goes in, and a notification says when it's done.

The newest APK is also kept on the `apk` branch as `garage-log.apk`.

Updates install right over the previous version and keep your data, as long as they're signed
with the same key.

## Signing key

The key lives in two repository secrets, `GARAGELOG_KEYSTORE_B64` and
`GARAGELOG_KEYSTORE_PASSWORD` (Settings → Secrets and variables → Actions). Keep your own copy
of `garagelog-signing.jks` and its password somewhere safe: GitHub won't let anyone read a
secret back out. If the key is lost, the next build can't update the installed app. You'd have
to uninstall it, which erases its data, and restore from a backup.

If the secrets are missing, the build still checks that everything compiles but publishes no
APK, so a wrongly signed build can never reach your phone.

## Building on your own computer (optional)

Open the folder in Android Studio and press Run. Local debug builds install as a separate app
(`app.garagelog.debug`), so they never touch your real data. To build the real, signed app
locally, set `GARAGELOG_KEYSTORE_PATH` (the path to `garagelog-signing.jks`) and
`GARAGELOG_KEYSTORE_PASSWORD`, then run `./gradlew assembleRelease`.

## Backup file format

`glovebox-backup-YYYY-MM-DD.zip` (automatic ones: `glovebox-auto-YYYYMMDD-HHMM.zip`) contains:

- `data.json`: vehicles, fuel, services (with line items), reminders and document records,
  with dates written as `YYYY-MM-DD`
- `docs/…`: the attached files

Because it's plain JSON, you can read it, script against it, or import it into something else later.

## Project layout

```
.github/workflows/build.yml   the GitHub build
app/src/main/java/app/garagelog/
  GarageApp.kt         app start-up, settings, notification channel
  MainActivity.kt
  data/                database, models, MPG and reminder math, backups, document storage
  net/                 the optional online parts: VIN lookup, station/shop search, location
  ui/                  screens (vehicles, fuel, service, reminders, docs, stats, settings)
  update/              Check for updates: GitHub releases, download, install over itself
  work/                background reminder check and automatic backups
tools/verify-apk.py    checks that an APK is signed with the Glovebox key
```
