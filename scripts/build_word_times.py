"""Builds app/src/main/assets/recitation/words/<reciter>.bin: when each word of the Quran begins in a reciter's recording of its verse.

The sheikh of recitation (domain/recite/Sheikh.kt) recites from the middle of a verse, so he needs these. They come from the
public API of quran.com, whose verse files are the same recordings as the app's own; for the reciters missing here there
are none, and whole verses are played instead.

One unsigned 16-bit number (little endian) for each word in the order of the Quran, number markers left out: hundredths of a
second from the start of the verse's file, or NONE for a word whose time is not known or does not fit those around it. A
reciter may say some words twice. Then the time is that of the last time, so that what is played from a word on goes on to
the next.

Usage:
    python -X utf8 -I scripts/build_word_times.py <quran.db> <folder to keep the answers in>
"""
import json
import sqlite3
import struct
import sys
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "app/src/main/assets/recitation/words"
RECITERS = {"husary": 6, "husary_muallim": 12, "minshawi": 9, "shatri": 4}
API = "https://api.quran.com/api/v4/recitations/{}/by_chapter/{}?fields=segments&per_page=300"
NONE = 0xFFFF


def fetch(cache, reciter, surah):
    file = cache / f"{reciter}_{surah}.json"
    if not file.exists():
        request = urllib.request.Request(API.format(reciter, surah), headers={"User-Agent": "Mozilla/5.0"})
        for attempt in range(4):
            try:
                with urllib.request.urlopen(request, timeout=60) as answer:
                    data = answer.read()
                break
            except OSError:
                if attempt == 3:
                    raise
        json.loads(data)
        file.write_bytes(data)
    return json.loads(file.read_text(encoding="utf-8"))["audio_files"]


def starts(segments, count):
    """When each of the [count] words begins, NONE for those left out or out of order."""
    begin = {}
    for segment in segments:
        if len(segment) == 4 and 1 <= int(segment[1]) <= count:
            begin[int(segment[1])] = int(segment[2])
    # The longest row of words whose times go up.
    rows = []
    for word in sorted(begin):
        best = max((r for r in rows if begin[r[-1]] + 10 <= begin[word]), key=len, default=[])
        rows.append(best + [word])
    kept = max(rows, key=len, default=[])
    return [round(begin[w] / 10) if w in kept and begin[w] < NONE * 10 else NONE for w in range(1, count + 1)]


def main():
    if len(sys.argv) < 3:
        sys.exit(__doc__)
    cache = Path(sys.argv[2])
    cache.mkdir(parents=True, exist_ok=True)
    OUT.mkdir(parents=True, exist_ok=True)
    db = sqlite3.connect(Path(sys.argv[1]).resolve().as_uri() + "?mode=ro", uri=True)
    verses = db.execute("SELECT surah, ayah, count(*) FROM words WHERE is_end = 0 GROUP BY surah, ayah ORDER BY surah, ayah").fetchall()
    with ThreadPoolExecutor(4) as pool:
        for name, reciter in RECITERS.items():
            files = {f["verse_key"]: f["segments"] for part in pool.map(lambda s: fetch(cache, reciter, s), range(1, 115)) for f in part}
            times = [starts(files.get(f"{surah}:{ayah}", []), count) for surah, ayah, count in verses]
            flat = [t for verse in times for t in verse]
            (OUT / f"{name}.bin").write_bytes(struct.pack(f"<{len(flat)}H", *flat))
            print(
                f"{name}: {len(flat)} words, {flat.count(NONE)} without a time in {sum(NONE in v for v in times)} verses,",
                f"{sum(v[0] == NONE for v in times)} verses whose first has none"
            )


if __name__ == "__main__":
    main()
