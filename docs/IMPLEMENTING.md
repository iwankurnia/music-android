# Building Music

Personal Android music player, fourth app in the family with Weather, Gallery and Files.
Package `com.iwankurnia.music`, minSdk 31, target 37, Kotlin + Compose (Material 3 Expressive).

**The design canvas is the source of truth:** https://claude.ai/artifact/1RGxHupx15pK8a9PH9YWhg
(Design canvas "Music app", Dark and Light pages). A local copy of every board's HTML source is in
`docs/design/` (one `.dc.html` per screen; `Light*` and `Scheme*` files only wrap the dark source).
Read the boards for your screens before building them; copy their layout, words and behaviour.
Where the canvas and this file disagree, the canvas wins on look, this file wins on code structure.

## Product rules (Iwan's decisions)

- Sources: phone (internal, SD, USB), his own NAS shares (SMB/SFTP/WebDAV, logins read from the
  Files app, see below) and internet radio. No accounts, no cloud, no Google services.
- Internet only for keyless services: radio-browser.info (stations), LRCLIB (lyrics), MusicBrainz +
  Cover Art Archive (album art). Each is a setting, on by default, and sends only what it needs.
  User-Agent for all of them: `Music/1.0 (Android; personal player)`; never personal details.
  MusicBrainz: at most one request per second.
- v1 has everything on the canvas: lyrics (embedded, `.lrc`, LRCLIB), equaliser and sound
  (presets, bass boost, gapless, crossfade, ReplayGain, speed), tag and art editor, smart
  playlists and stats, sleep timer, widgets, Android Auto, NAS downloads, DLNA/UPnP casting.
- UI copy in British English, sentence case, no exclamation marks.

## Look (same family as Files and Gallery; copy their behaviour exactly)

- Colours from the system (Material You + dark/light); `MusicTheme` in `core/ui/Theme.kt`. Always
  pair a container colour with its own "on" colour and give icon buttons an explicit content
  colour (Iwan's phone uses a monochrome-like scheme; screens must read in it).
- Phone's own font (`SystemFonts`), already in the typography.
- **Page titles**: `ScreenTitle(title, subtitle)` from `core/ui/Components.kt` gives the One UI
  tall header: content starts at 35 % of the window height (`TitleSpace`), 52/56 sp ExtraBold title
  low and left-aligned, subtitle 8 dp under it. Top-level tab pages (Library, Playlists, Radio) put
  a lone round button (Settings, +) level with the title; sub-pages put Back and actions in a top
  row ABOVE the title, and that row moves with the title.
- **Parallax** (`core/ui/Parallax.kt`): `Modifier.parallaxTitle(listState, key)` or
  `parallaxTitle(scrollState)` on the header block (top row + title together): drifts at 70 % of the
  scroll speed, fully faded after 60 % of its height.
- Every button is a full pill or a circle. Grouped rows use `Group { item { ListRow(...) } }`
  (22 dp outer corners, 6 dp between, 2 dp gaps). Small caps captions: `SectionCap`.
- **Centred pills**: a pill grouping tabs or actions sits in the TRUE screen centre (a full-width
  Box with the pill at `Alignment.Center`); a lone round button hangs on an edge with
  `Alignment.CenterEnd/CenterStart`, never in a Row with the pill.
- Album art: `CoverArt(artPath, seed)` in `core/ui/Art.kt` (gradient fallback per album).
- Tab pages and most sub-pages end with `MusicDock(nav, current)` (`core/ui/Dock.kt`): the mini
  player and the Library / Playlists / Radio pill with the Search button. Lists leave
  `DockPadding` at the bottom.
- Bottom sheets (Song menu, Add to playlist, Sleep timer, Play on): navigation `dialog<Route>`
  destinations showing a real `ModalBottomSheet` over the page underneath, like Files' audio sheet.

## Code structure

| Where | What | Owner |
|---|---|---|
| `core/model/Models.kt` | Song, Album, Artist, Station, Playlist, `NasUri` | shared |
| `core/data/MusicDb.kt` | the SQLite schema (one database, plain SQL, no Room) | shared |
| `core/data/Library.kt` | song/album/artist queries, favourites, plays, `live {}` flows | shared |
| `core/data/Settings.kt` | `AppSettings` + `SettingsStore` (DataStore) | shared |
| `core/player/MusicPlayer.kt` | `MusicPlayer` interface, `Playback.player`, `MediaSources.factory` | shared |
| `core/ui/*` | theme, components, parallax, art, dock | shared |
| `nav/Routes.kt` | every route | shared |
| `feature/library/` | scanner, Welcome, Library, Albums, Album, Artists, Artist, Songs (+select), Folders, Search | library track |
| `feature/player/` | PlaybackService, controller, Now Playing (song + radio), Queue, Lyrics, Sleep, Sound, Song menu | player track |
| `feature/extras/` | widgets, Android Auto browse tree, DLNA/UPnP casting ("Play on") | extras track |
| `feature/sources/` | Files shares client, NAS data sources + scan, Network shares, Downloads, Radio | sources track |
| `feature/collections/` | Playlists, Playlist, smart playlists + editor, Stats, Tag editor + art lookup, Settings, Add to playlist | collections track |

Each track registers its screens in its own `<Track>Graph.kt` and does start-up wiring in its
`<Track>Module.install(app)` (called from `MusicApp`). Stay inside your package. Shared files:
additive changes only (new functions, new settings fields, a new column via a schema version
bump with an upgrade step) and list every such change in your final report.

- Songs reach the player as `Song.uri`: `content://` (MediaStore), `file://` or `nas://<locationId>/<path>`.
  The player builds its MediaSource with `MediaSources.factory(context)`; the sources track
  installs a factory that serves `nas://` (and downloaded copies) and delegates the rest.
- Writers call `Library.changed()` after writes; screens collect `Library.live { ... }` flows.
- The player logs plays with `Library.recordPlay` (stats and smart playlists read them).
- Cross-track hooks: `core/data/ScanRegistry.kt` (library owns `fullScan`; sources registers its NAS
  scanner as an `ExtraScanner`), `core/data/Hooks.kt` (sources sets downloads and `nas://` read/write
  for everyone else), `core/player/Outputs.kt` (extras implements `RemoteOutput` for network
  speakers; the player delegates to `Outputs.remote` while it is set).

## Network shares from Files

Files 1.0.10+ shares its saved locations through a signature-protected provider: full contract
in files-android `docs/SHARES_PROVIDER.md` (a copy is in `docs/SHARES_PROVIDER.md` here).
Authority `com.iwankurnia.files.shares`, permission `com.iwankurnia.files.permission.SHARES`
(already in the manifest with the `<queries>`). `call(uri, "info")` → ok, version, enabled, count,
files_version_code; it throws when Files is missing or too old. `query(locations)` columns: id,
name, protocol (SMB/SFTP/WEBDAV), host, port, share, path, root_path, user, auth
(none/password/key), password, private_key, key_name, passphrase, https, pinned_cert_sha256,
host_key_fingerprint; it throws IllegalStateException (show its message) when the user switched
it off in Files. notifyChange on `locations`. Intent `com.iwankurnia.files.action.ADD_LOCATION`
(setPackage com.iwankurnia.files, optional extra `location_id`) opens Files' Add a location.
Enforce the pinned WebDAV certificate and SFTP host key; keep secrets in memory only.
Files' own clients (`feature/network` in files-android, at `../files-android`) are the reference
for smbj, sshj and WebDAV.

## Build and test

Git Bash on Windows (`source tools/common.sh` finds the JDK and SDK):

    ./gradlew :app:assembleDebug --console=plain -q
    ./gradlew :app:testDebugUnitTest --console=plain -q

Unit-test pure logic (parsers, rules, query builders) under `app/src/test`. Gradle runs in the
foreground only. The emulator is used by the main session at the end, not by the tracks.
Commits are allowed on this project (Iwan's go-ahead for the Music build); conventional commit
messages, one or more per track.
