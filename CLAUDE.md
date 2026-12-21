# Working on Glovebox

Read `HANDOVER.md` before changing anything. It holds the project's history, decisions and
the release process; there are no other notes.

Rules that matter most:

- The repo is **public**. Never commit keys, passwords, tokens, email addresses, home or work
  addresses, or real vehicle records.
- Never change the app id `app.garagelog`, the signing setup, the `build-N` tag scheme or the
  location of `.github/workflows/build.yml` without reading HANDOVER.md §1 and §11 first.
- Work on `dev`. A push to `main` ships a signed release to real phones; only push to `main`
  when the owner asks for a release.
- Commit subjects that reach `main` become the app's "What's new" lines: write them as
  user-facing changes.
- Doc-only commits go out on their own with `[skip ci]` in the message.
- Nothing may require the internet. Online features stay optional and user-triggered.
- Database changes: add a new `Schema.V<n>` step and bump `GarageDb.VERSION`; never edit an
  earlier step. Keep old backups restorable (`data/Backup.kt`).
- Don't re-suggest anything on the "Not wanted" list in HANDOVER.md §10.
- After a release, check the APK with `python3 tools/verify-apk.py <apk>` and update
  HANDOVER.md (current release, build history, any new decision).
