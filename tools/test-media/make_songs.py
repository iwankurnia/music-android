#!/usr/bin/env python3
"""Makes the Music test library: tagged songs with artwork and lyrics, no outside tools.

    python tools/test-media/make_songs.py

Writes test-media/out/Music/... (pushed to the emulator's /sdcard by seed-emulator.sh) and
test-media/out-nas/Music/... (served as a WebDAV share by webdav_server.py).

- MP3: valid MPEG-1 Layer III frames of silence (64 kbps mono) behind a full ID3v2.3 tag:
  title, artist, album, album artist, track, disc, year, genre, PNG cover, unsynced lyrics,
  ReplayGain TXXX frames.
- FLAC: 24-bit / 48 kHz stereo with an audible tone (verbatim subframes, so no encoder is
  needed), Vorbis comments and a PICTURE block, to exercise the "FLAC · 24-bit" badge.
- WAV: 16-bit tone, plain, for an audible check that playback really runs.
- .lrc beside one song; a 20-second voice note that "Skip short files" must leave out.
"""
import math
import os
import struct
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "test-media" / "out"
OUT_NAS = ROOT / "test-media" / "out-nas"

# ---------- PNG covers ----------

def png(w, h, c1, c2, c3):
    rows = []
    for y in range(h):
        row = bytearray([0])
        for x in range(w):
            t = (x + y) / (w + h - 2)
            if t < 0.5:
                a, b, f = c1, c2, t * 2
            else:
                a, b, f = c2, c3, (t - 0.5) * 2
            # A white disc in the middle: real covers must not look like the app's gradient fallback.
            if (x - w / 2) ** 2 + (y - h / 2) ** 2 < (w / 5) ** 2:
                row += bytes((255, 255, 255))
                continue
            row += bytes(int(a[i] + (b[i] - a[i]) * f) for i in range(3))
        rows.append(bytes(row))
    raw = zlib.compress(b"".join(rows), 9)

    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + chunk(b"IDAT", raw) + chunk(b"IEND", b"")


def hexc(s):
    return tuple(int(s[i:i + 2], 16) for i in (0, 2, 4))

# ---------- MP3 (ID3v2.3 + silent frames) ----------

def id3_frame(fid, data):
    return fid.encode() + struct.pack(">I", len(data)) + b"\x00\x00" + data


def id3_text(fid, text):
    # Encoding 1: UTF-16 with a byte-order mark.
    return id3_frame(fid, b"\x01" + ("\ufeff" + text).encode("utf-16-le") + b"\x00\x00")


def id3_txxx(desc, value):
    return id3_frame("TXXX", b"\x00" + desc.encode("latin-1") + b"\x00" + value.encode("latin-1"))


def syncsafe(n):
    return bytes([(n >> 21) & 0x7F, (n >> 14) & 0x7F, (n >> 7) & 0x7F, n & 0x7F])


def mp3(path, seconds, tags, cover=None, lyrics=None, rg=None):
    frames = b""
    frames += id3_text("TIT2", tags["title"]) + id3_text("TPE1", tags["artist"]) + id3_text("TALB", tags["album"])
    frames += id3_text("TPE2", tags.get("album_artist", tags["artist"])) + id3_text("TRCK", str(tags["track"]))
    frames += id3_text("TPOS", "1/1") + id3_text("TYER", str(tags["year"])) + id3_text("TCON", tags["genre"])
    if lyrics:
        frames += id3_frame("USLT", b"\x01eng" + "\ufeff".encode("utf-16-le") + b"\x00\x00" + ("\ufeff" + lyrics).encode("utf-16-le"))
    if rg:
        frames += id3_txxx("REPLAYGAIN_TRACK_GAIN", f"{rg[0]:+.2f} dB") + id3_txxx("REPLAYGAIN_ALBUM_GAIN", f"{rg[1]:+.2f} dB")
    if cover:
        frames += id3_frame("APIC", b"\x00image/png\x00\x03\x00" + cover)
    tag = b"ID3\x03\x00\x00" + syncsafe(len(frames)) + frames
    # MPEG-1 Layer III, 64 kbps, 44.1 kHz, mono: 208-byte frames of 1152 samples; zero side info = silence.
    frame = b"\xff\xfb\x50\xc4" + bytes(204)
    n = int(seconds * 44100 / 1152)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(tag + frame * n)

# ---------- FLAC (verbatim, 24-bit) ----------

def crc8(data):
    c = 0
    for b in data:
        c ^= b
        for _ in range(8):
            c = ((c << 1) ^ 0x07) & 0xFF if c & 0x80 else (c << 1) & 0xFF
    return c


def crc16(data):
    c = 0
    for b in data:
        c ^= b << 8
        for _ in range(8):
            c = ((c << 1) ^ 0x8005) & 0xFFFF if c & 0x8000 else (c << 1) & 0xFFFF
    return c


def utf8_num(n):
    if n < 0x80:
        return bytes([n])
    if n < 0x800:
        return bytes([0xC0 | (n >> 6), 0x80 | (n & 0x3F)])
    return bytes([0xE0 | (n >> 12), 0x80 | ((n >> 6) & 0x3F), 0x80 | (n & 0x3F)])


def flac(path, seconds, tags, cover=None, freq=440.0):
    rate, bps, ch, block = 48000, 24, 2, 4096
    total = int(seconds * rate)
    comments = [f"TITLE={tags['title']}", f"ARTIST={tags['artist']}", f"ALBUM={tags['album']}",
                f"ALBUMARTIST={tags.get('album_artist', tags['artist'])}", f"TRACKNUMBER={tags['track']}",
                f"DATE={tags['year']}", f"GENRE={tags['genre']}", "DISCNUMBER=1",
                "REPLAYGAIN_TRACK_GAIN=-6.40 dB", "REPLAYGAIN_ALBUM_GAIN=-6.90 dB"]
    vendor = b"Music test media"
    vc = struct.pack("<I", len(vendor)) + vendor + struct.pack("<I", len(comments))
    for c in comments:
        e = c.encode()
        vc += struct.pack("<I", len(e)) + e
    blocks = []
    si = struct.pack(">HH", block, block) + (0).to_bytes(3, "big") + (0).to_bytes(3, "big")
    si += ((rate << 44) | ((ch - 1) << 41) | ((bps - 1) << 36) | total).to_bytes(8, "big") + bytes(16)
    blocks.append((0, si))
    blocks.append((4, vc))
    if cover:
        mime = b"image/png"
        pic = struct.pack(">II", 3, len(mime)) + mime + struct.pack(">I", 0) + struct.pack(">IIIII", 300, 300, 24, 0, len(cover)) + cover
        blocks.append((6, pic))
    out = bytearray(b"fLaC")
    for i, (t, d) in enumerate(blocks):
        last = 0x80 if i == len(blocks) - 1 else 0
        out += bytes([last | t]) + len(d).to_bytes(3, "big") + d
    amp = int(0.25 * (2 ** 23))
    fn = 0
    for start in range(0, total, block):
        n = min(block, total - start)
        # Header: sync, fixed block size; block size code 7 (16-bit n-1 follows) unless full, rate 48k (1010), stereo (0001), 24 bit (110).
        bs_code = 0b1100 if n == block else 0b0111
        hdr = bytearray([0xFF, 0xF8, (bs_code << 4) | 0b1010, (0b0001 << 4) | (0b110 << 1)])
        hdr += utf8_num(fn)
        if bs_code == 0b0111:
            hdr += struct.pack(">H", n - 1)
        hdr += bytes([crc8(hdr)])
        body = bytearray()
        for c in range(ch):
            body += b"\x02"  # verbatim subframe, no wasted bits
            f = freq * (1.0 if c == 0 else 1.5)
            for k in range(n):
                v = int(amp * math.sin(2 * math.pi * f * (start + k) / rate))
                body += (v & 0xFFFFFF).to_bytes(3, "big")
        frame = bytes(hdr) + bytes(body)
        out += frame + struct.pack(">H", crc16(frame))
        fn += 1
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(bytes(out))

# ---------- WAV tone ----------

def wav(path, seconds, freq=523.25):
    import wave
    path.parent.mkdir(parents=True, exist_ok=True)
    with wave.open(str(path), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(22050)
        w.writeframes(b"".join(struct.pack("<h", int(8000 * math.sin(2 * math.pi * freq * i / 22050))) for i in range(int(seconds * 22050))))


LRC = """[ar:Kite Radio]
[ti:Low Tide FM]
[al:Monsoon Static]
[00:02.00]The kettle sings at half past two
[00:06.50]the city hums in borrowed blue
[00:11.00]I tune you in on the low tide FM
[00:15.80]static rolling in again
[00:20.40]your voice between the stations
[00:25.10]like rain on someone else's roof
[00:29.90]I hold the dial until it's morning
[00:34.50]and the morning holds the proof
[00:39.20]low tide, low tide
"""

ALBUMS = [
    # (folder, album, artist, year, genre, colours, songs, rg)
    ("Kite Radio/Monsoon Static", "Monsoon Static", "Kite Radio", 2024, "Indie pop", ("ff8a5c", "6b3b5a", "2a2240"),
     ["Rain on Tin Roofs", "Ojek at Midnight", "Static Bloom", "Low Tide FM", "Paper Lanterns", "Kemang Lights", "Last Train to Bogor", "Afterglow"], (-7.1, -7.4)),
    ("Sari Wening/Slow Fern", "Slow Fern", "Sari Wening", 2025, "Folk", ("c8ec9a", "5fa548", "24502a"),
     ["Bracken", "Morning Moss", "Green Hour", "Fernlight", "Slow River"], (-5.2, -5.0)),
    ("Laut Biru/Salt and Neon", "Salt and Neon", "Laut Biru", 2023, "Electronic", ("9ad7f2", "3f7fb0", "1d2f52"),
     ["Blue Hour Ferry", "Neon Tide", "Saltwater Radio", "Harbour Signals"], (-8.3, -8.0)),
    ("The Ferrymen/Golden Hour Tapes", "Golden Hour Tapes", "The Ferrymen", 2022, "Rock", ("f7c58a", "ee8a5f", "7a3b5c"),
     ["Coastline Cassette", "Ferry Lights", "Long Way Round", "Summer Static", "Tapes in the Glovebox", "Last Ferry Home"], (-9.0, -8.7)),
    ("Mira and the Moths/Rose Static", "Rose Static", "Mira and the Moths", 2021, "Dream pop", ("ffe0ec", "ffb3cf", "a2456e"),
     ["Burnt Sugar Waltz", "Moth Song", "Rose Static", "Velvet Hours"], (-6.6, -6.8)),
    ("Harbour Lights/Dune Letters", "Dune Letters", "Harbour Lights", 2020, "Ambient", ("f1ddb0", "d9a85f", "8a5a2b"),
     ["Anchor Song", "Dune Letters", "Sand Clock"], (-4.1, -4.3)),
    # No cover on purpose: the gradient fallback and "Find online" get tested.
    ("Oskar Vale/Grey Matinee", "Grey Matinee", "Oskar Vale", 2019, "Jazz", None,
     ["Matinee", "Grey Coat", "Late Show"], None),
]


def main():
    n = 0
    for folder, album, artist, year, genre, colours, songs, rg in ALBUMS:
        cover = png(300, 300, *[hexc(c) for c in colours]) if colours else None
        for i, title in enumerate(songs, 1):
            secs = 45 + (i * 37) % 160
            tags = dict(title=title, artist=artist, album=album, track=i, year=year, genre=genre)
            p = OUT / "Music" / folder / f"{i:02d} {title}.mp3"
            mp3(p, secs, tags, cover, lyrics="(no lyrics in the tag)" if title == "Matinee" else None, rg=rg)
            n += 1
        if album == "Monsoon Static":
            (OUT / "Music" / folder / "04 Low Tide FM.lrc").write_text(LRC, encoding="utf-8")
    # Audible: 24-bit FLAC album and a WAV.
    lilac = png(300, 300, hexc("d6c2ff"), hexc("7c5cc4"), hexc("3a2d52"))
    for i, (title, f) in enumerate([("Lilac Engine", 440.0), ("Becak at Dawn", 392.0)], 1):
        flac(OUT / "Music" / "Neon Becak" / "Lilac Engine" / f"{i:02d} {title}.flac", 40,
             dict(title=title, artist="Neon Becak", album="Lilac Engine", track=i, year=2024, genre="Synthpop"), lilac, f)
        n += 1
    wav(OUT / "Download" / "Bengawan sketch.wav", 50)
    n += 1
    # Shorter than 30 s: "Skip short files" leaves it out.
    mp3(OUT / "Music" / "Voice notes" / "Voice note 2026-11-12.mp3", 20,
        dict(title="Voice note 2026-11-12", artist="", album="", track=0, year=2026, genre=""))
    n += 1
    # The NAS share.
    night = png(300, 300, hexc("9fd0ff"), hexc("415f91"), hexc("1d2f52"))
    for i, title in enumerate(["Harbour Static", "Night Ferry", "Lantern Bay", "Ferry Horn", "Sleeping Port"], 1):
        mp3(OUT_NAS / "Music" / "Kite Radio" / "Night Ferry EP" / f"{i:02d} {title}.mp3", 60 + i * 20,
            dict(title=title, artist="Kite Radio", album="Night Ferry EP", track=i, year=2021, genre="Indie pop"), night, rg=(-7.5, -7.2))
        n += 1
    for i, title in enumerate(["Grey Coat (live)", "Late Show (live)", "Encore"], 1):
        mp3(OUT_NAS / "Music" / "Oskar Vale" / "Live at the Matinee" / f"{i:02d} {title}.mp3", 70 + i * 15,
            dict(title=title, artist="Oskar Vale", album="Live at the Matinee", track=i, year=2020, genre="Jazz"))
        n += 1
    flac(OUT_NAS / "Music" / "Neon Becak" / "Night Drive" / "01 Night Drive.flac", 30,
         dict(title="Night Drive", artist="Neon Becak", album="Night Drive", track=1, year=2025, genre="Synthpop"), lilac, 330.0)
    n += 1
    print(f"{n} files in {OUT} and {OUT_NAS}")


if __name__ == "__main__":
    main()
