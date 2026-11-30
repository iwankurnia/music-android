# Hand-off (2026-11-30, from the Windows laptop)

Where Music stands, for picking it up on the MacBook.

## State

- `main` is pushed, and every commit up to the one that adds this file is on GitHub. 197 unit tests pass and CI is green.
- The app is built and tested on the emulator but **not released**. `version.properties` is still 1.0 (1), and the release notes are ready in `docs/release-notes/next.md`.
- No uncommitted work on the Windows laptop.

## Next: release from the Mac

1. Pull: `git pull` in `~/Project/Personal/music-android`, or clone `github.com/iwankurnia/music-android` there first.
2. Give GitHub the signing key. It is the same key as Files (the Mac debug keystore), and the tag build refuses to run without it:

       base64 -i ~/.android/debug.keystore | gh secret set DEBUG_KEYSTORE_BASE64 -R iwankurnia/music-android

3. Check `docs/release-notes/next.md`. It is KiteOS style, and `{{version}}` is filled in by the script.
4. Run `tools/release.sh` on a clean `main`. It bumps the build number, tags `v1.0.x`, and pushes; GitHub Actions then builds, signs and publishes `music-1.0.x.apk`.
5. Watch the run: `gh run watch -R iwankurnia/music-android`. Then check the APK's badging and its signature against Files.

NAS sharing needs Files 1.0.10 or later, signed with the same key, on the phone.

## Verified on the emulator (Android 17, release build)

- **Welcome on a fresh install:**
  - music, notification and local network prompts;
  - Files' shares listed;
  - the first scan finds 45 songs, 11 albums and 2 albums with no cover.
- **Library:** albums, songs, select mode, Add to playlist, Playlists and Stats card, Settings and Scan again.
- **Covers:** phone and NAS covers show, refresh after a change, and appear in the notification.
- **NAS over WebDAV:**
  - streaming and seeking;
  - downloading an album, which then plays with the server off;
  - the tag editor writing back (a temporary upload, then a move).
- **Radio:** lists, playing, ICY titles and station logos everywhere.
- **Player:** Next with shuffle on follows Up next; the song menu; sheets close only themselves.
- **Looks:** light, dark and the MONOCHROMATIC colour scheme.

## Not verified yet

- **Widgets.** The emulator's home app is the personal launcher project, so no widget could be placed.
- **Android Auto, and DLNA casting to a real speaker.**
- **A real phone.** First thing to try after the release.
- **SMB and SFTP shares.** Only WebDAV was tested.
- **Known limit:** a `cover.jpg` beside songs on the phone needs the photos permission, which Music doesn't ask for. Embedded art, NAS folder covers and the online lookup all work.

## Test kit (`tools/test-media`)

- `python tools/test-media/make_songs.py` makes the test library. Covers carry a white disc so they can't be mistaken for the app's gradient fallback.
- `tools/test-media/seed-emulator.sh` pushes it to the emulator.
- `python tools/test-media/webdav_server.py --port 8085` serves the NAS set. The emulator reaches it as `10.0.2.2:8085`, with the test login in the script.
- In Files on the emulator, add a WebDAV location: host 10.0.2.2, port 8085, path /, no HTTPS.
- The emulator is shared with the Files and Gallery sessions. Hand it over before any long build.

## Family rules to keep

- British English.
- Content starts at 35 % of the screen height (One UI titles), with the title parallax.
- Pills and small round buttons are 52 dp, the tab pill 64 dp and Search 68 dp, the same as Files and Gallery.
- Centred group pills.
- Every APK gets a new version, and every release gets written notes.
