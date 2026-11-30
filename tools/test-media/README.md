# Test media

1. `python tools/test-media/make_songs.py` — makes test-media/out (phone) and test-media/out-nas (share).
2. `tools/test-media/seed-emulator.sh -s emulator-5554` — pushes test-media/out to /sdcard and rescans.
3. `python -u tools/test-media/webdav_server.py` — serves test-media/out-nas on 127.0.0.1:8085
   (emulator: 10.0.2.2:8085, user `music`, password `test1234`, test-only values). Add it in Files:
   Settings → Network and PC → Add a location → WebDAV, HTTPS off, path `/`.

The phone set has 7 MP3 albums (one without cover art, one with a synced `.lrc`), a 24-bit FLAC
album with an audible tone, a WAV in Download and a 20-second voice note that "Skip short files"
leaves out. The share has 3 more albums incl. a FLAC.
