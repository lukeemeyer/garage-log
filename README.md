# Garage Log

Your own fuel and service tracker for Android. Everything stays on the phone. The app has
no internet permission, so it can't send anything anywhere.

## What it does

- **Multiple vehicles** with year, make, model, plate, VIN and notes
- **Fuel log** with gallons, price and total (enter any two and it works out the third),
  partial fills, and MPG calculated between full tanks
- **Service records** with several line items per visit (oil change $45, filter $12…),
  the shop, notes, and attached receipts
- **Documents** per vehicle (registration, insurance card, title, manuals) from a file or the camera
- **Reminders** by date and/or mileage that repeat (every 6 months or 5,000 mi, whichever
  comes first), with a phone notification when overdue
- **Stats**: average and last MPG, an MPG chart, fuel and service spending, cost per mile
- **Backups**: one `.zip` with all records (readable JSON) plus every document
  - *Save a backup to…*: pick any location the system file picker offers
  - *Share a backup*: send it to Proton Drive or anything else through the share menu
  - *Automatic backups*: daily or weekly into a folder you choose, keeping the newest 10
  - *Restore*: rebuild everything from a backup on a new phone or after a reinstall

## Build and install (Linux Mint)

1. **Install Android Studio.** The easiest way is Software Manager: search for
   "Android Studio" (the Flathub version). Alternatively, download the Linux `.tar.gz` from
   developer.android.com/studio, extract it, and run `bin/studio.sh`.
   On first launch, choose the **Standard** setup and let it download the Android SDK.
2. **Open the project.** Unzip `GarageLog.zip`, then in Android Studio choose
   **File → Open** and select the `GarageLog` folder. Click **Trust Project**.
   The first Gradle sync downloads the libraries and takes a few minutes.
   If it offers to upgrade the Android Gradle Plugin, you can accept or skip it.
3. **Connect the phone.** Turn on USB debugging (Settings → System → Developer options), plug it in and
   tap **Allow** on the phone. If Android Studio doesn't see the phone, run
   `sudo apt install android-sdk-platform-tools-common`, then unplug the phone and plug it back in.
4. **Run it.** Pick your phone in the device dropdown at the top and press the green ▶ Run button.
   The app installs and opens.
   *Without a cable:* use **Build → Build App Bundle(s) / APK(s) → Build APK(s)**, then copy
   `app/build/outputs/apk/debug/app-debug.apk` to the phone and open it.

If the build stops with an error, copy the first red error line from the **Build** panel and
paste it to Claude.

## Keep your signing key

Android only installs an update over the existing app if both were signed with the same key.
Android Studio created that key at `~/.android/debug.keystore`. Back the key up somewhere safe.
If it's lost, you'll have to uninstall the app before installing a new build, which erases the
app's data, and then restore your data from a backup.

## Backup file format

`garagelog-backup-YYYY-MM-DD.zip` contains:

- `data.json`: vehicles, fuel, services (with line items), reminders and document records,
  with dates written as `YYYY-MM-DD`
- `docs/…`: the attached files

Because it's plain JSON, you can read it, script against it, or import it into something else later.

## Project layout

```
app/src/main/java/app/garagelog/
  GarageApp.kt         app start-up, settings, notification channel
  MainActivity.kt
  data/                database, models, MPG and reminder math, backups, document storage
  ui/                  screens (vehicles, fuel, service, reminders, docs, stats, settings)
  work/                background reminder check and automatic backups
```
