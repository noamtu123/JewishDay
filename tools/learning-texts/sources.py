# SPDX-License-Identifier: GPL-3.0-or-later
"""Where the reader's texts come from, and how each one is pinned.

`python3 -I tools/learning-texts/build.py lock` lists the current editions and writes sources.lock.tsv:
one row per file with its exact URL, byte size and SHA-256. A normal run (`build.py`) downloads only what
the lock names, refuses any file whose checksum differs, and writes the assets. The lock is committed, so
the assets can be rebuilt byte for byte; the assets are committed too, so a Gradle build needs no network.
"""

import hashlib
import json
import os
import time
import urllib.parse
import urllib.request

USER_AGENT = "learning-texts-pipeline/1.0 (offline text bundler)"

SEFARIA_FILES = "https://storage.googleapis.com/sefaria-export/"
SEFARIA_LIST = "https://storage.googleapis.com/storage/v1/b/sefaria-export/o"
WIKISOURCE_API = "https://he.wikisource.org/w/api.php"
WIKISOURCE_RAW = "https://he.wikisource.org/w/index.php?oldid={rev}&action=raw"

BAVLI_VERSION = "Wikisource Talmud Bavli.json"
# The vocalized text the Bavli is read in; the Wikisource text still gives the מתני׳/גמ׳ markers it drops.
BAVLI_VOCALIZED = "William Davidson Edition - Vocalized Aramaic.json"
YERUSHALMI_VERSION = "The Jerusalem Talmud, edition by Heinrich W. Guggenheimer. Berlin, De Gruyter, 1999-2015.json"
MISHNAH_VERSION = "Mishnah based on the Kaufmann manuscript, edited by Dan Be'eri.json"
RAMBAM_VERSION = "Wikisource Mishneh Torah.json"
# Torat Emet's vocalized Mishneh Torah: "363" for most books, "370" for Sefer Ahavah, and Kings and Wars with
# the censor's omissions put back. The four introductory books have no Torat Emet version (Wikisource only).
RAMBAM_POINTED = ("Torat Emet 363.json", "Torat Emet 363 .json", "Torat Emet 370.json",
                  "Torat Emet 363 - censorship omissions reinserted  .json")
TANAKH_VERSION = "Miqra according to the Masorah.json"
# Torat Emet's texts, by way of Sefaria. The Kitzur's siman titles come from Sefaria's index of the book.
KITZUR_TEXT = "json/Halakhah/Kitzur Shulchan Arukh/Hebrew/Torat Emet 357.json"
KITZUR_INDEX = "schemas/Kitzur_Shulchan_Arukh.json"
SHEMIRAT_HALASHON_TEXT = "json/Musar/Acharonim/Shemirat HaLashon/Hebrew/Shemirat HaLashon -- Torat Emet 370.json"

# Chapters where the Wikisource Mishneh Torah export lost halachot (or the whole chapter), taken from the
# same Wikisource edition's own chapter pages (their printed "דפוס" text, without nikud): (book, chapter) -> page.
RAMBAM_FILLS = {
    ("Torah Study", 7): 'רמב"ם הלכות תלמוד תורה ז',
    ("Vows", 2): 'רמב"ם הלכות נדרים ב',
    ("Vows", 3): 'רמב"ם הלכות נדרים ג',
    ("Vows", 4): 'רמב"ם הלכות נדרים ד',
    ("Vows", 5): 'רמב"ם הלכות נדרים ה',
    ("Vows", 6): 'רמב"ם הלכות נדרים ו',
    ("Vows", 7): 'רמב"ם הלכות נדרים ז',
    ("Vows", 9): 'רמב"ם הלכות נדרים ט',
    ("Vows", 10): 'רמב"ם הלכות נדרים י',
    ("Vows", 11): 'רמב"ם הלכות נדרים יא',
    ("Vows", 12): 'רמב"ם הלכות נדרים יב',
    ("Vows", 13): 'רמב"ם הלכות נדרים יג',
    ("Divorce", 11): 'רמב"ם הלכות גירושין יא',
    ("Levirate Marriage and Release", 4): 'רמב"ם הלכות יבום וחליצה ד',
    ("Virgin Maiden", 3): 'רמב"ם הלכות נערה בתולה ג',
    ("Substitution", 4): 'רמב"ם הלכות תמורה ד',
    ("Other Sources of Defilement", 5): 'רמב"ם הלכות שאר אבות הטומאות ה',
    ("Damages to Property", 8): 'רמב"ם הלכות נזקי ממון ח',
    ("One Who Injures a Person or Property", 5): 'רמב"ם הלכות חובל ומזיק ה',
    ("Creditor and Debtor", 27): 'רמב"ם הלכות מלווה ולווה כז',
}


def fetch(url, attempts=4):
    for attempt in range(attempts):
        try:
            request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
            with urllib.request.urlopen(request, timeout=120) as response:
                return response.read()
        except OSError:
            if attempt == attempts - 1:
                raise
            time.sleep(2 * (attempt + 1))
    raise AssertionError("unreachable")


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def sefaria_names(prefix):
    names = []
    token = None
    while True:
        query = {"prefix": prefix, "fields": "nextPageToken,items(name)", "maxResults": "1000"}
        if token:
            query["pageToken"] = token
        page = json.loads(fetch(SEFARIA_LIST + "?" + urllib.parse.urlencode(query)))
        names += [item["name"] for item in page.get("items", [])]
        token = page.get("nextPageToken")
        if not token:
            return names


def sefaria_entries():
    """(collection, name, export path) for every base text taken from the Sefaria export."""
    entries = []
    for path in sefaria_names("json/Talmud/Bavli/Seder "):
        parts = path.split("/")
        if len(parts) == 7 and parts[5] == "Hebrew" and parts[6] == BAVLI_VERSION:
            entries.append(("bavli", parts[4], path))
        if len(parts) == 7 and parts[5] == "Hebrew" and parts[6] == BAVLI_VOCALIZED:
            entries.append(("bavli-vocalized", parts[4], path))
    for path in sefaria_names("json/Talmud/Yerushalmi/Seder "):
        parts = path.split("/")
        if len(parts) == 7 and parts[5] == "Hebrew" and parts[6] == YERUSHALMI_VERSION:
            entries.append(("yerushalmi", parts[4].removeprefix("Jerusalem Talmud "), path))
    for path in sefaria_names("json/Mishnah/Seder "):
        parts = path.split("/")
        if len(parts) == 6 and parts[4] == "Hebrew" and parts[5] == MISHNAH_VERSION:
            entries.append(("mishnah", parts[3].removeprefix("Mishnah "), path))
    for path in sefaria_names("json/Halakhah/Mishneh Torah/"):
        parts = path.split("/")
        if len(parts) == 7 and parts[5] == "Hebrew" and parts[6] == RAMBAM_VERSION:
            entries.append(("rambam", parts[4].removeprefix("Mishneh Torah, "), path))
        if len(parts) == 7 and parts[5] == "Hebrew" and parts[6] in RAMBAM_POINTED:
            entries.append(("rambam-pointed", f"{parts[4].removeprefix('Mishneh Torah, ')}|{parts[6][:-5].strip()}", path))
    for section in ("Prophets", "Writings"):
        for path in sefaria_names(f"json/Tanakh/{section}/"):
            parts = path.split("/")
            if len(parts) == 6 and parts[4] == "Hebrew" and parts[5] == TANAKH_VERSION:
                entries.append(("tanakh", parts[3], path))
    # Perek names: each tractate's index (its "Chapters" or "Vilna" table of contents).
    for collection, name, _ in list(entries):
        if collection == "bavli":
            entries.append(("bavli-index", name, f"schemas/{name.replace(' ', '_')}.json"))
        elif collection == "yerushalmi":
            entries.append(("yerushalmi-index", name, f"schemas/Jerusalem_Talmud_{name.replace(' ', '_')}.json"))
    entries.append(("kitzur", "text", KITZUR_TEXT))
    entries.append(("kitzur", "index", KITZUR_INDEX))
    entries.append(("shemirat-halashon", "text", SHEMIRAT_HALASHON_TEXT))
    return entries


def hebrew_number(n):
    letters = ""
    for value, letter in ((400, "ת"), (300, "ש"), (200, "ר"), (100, "ק"), (90, "צ"), (80, "פ"), (70, "ע"),
                          (60, "ס"), (50, "נ"), (40, "מ"), (30, "ל"), (20, "כ"), (10, "י")):
        while n >= value:
            letters += letter
            n -= value
    if letters.endswith("י") and n in (5, 6):
        return letters[:-1] + ("טו" if n == 5 else "טז")
    return letters + ("אבגדהוזחט"[n - 1] if n else "")


def wikisource_revisions(titles):
    """The current revision id of each page, following redirects."""
    revisions = {}
    for start in range(0, len(titles), 50):
        batch = titles[start:start + 50]
        query = {"action": "query", "titles": "|".join(batch), "redirects": "1", "prop": "revisions",
                 "rvprop": "ids", "format": "json"}
        answer = json.loads(fetch(WIKISOURCE_API + "?" + urllib.parse.urlencode(query)))["query"]
        redirects = {item["from"]: item["to"] for item in answer.get("redirects", [])}
        pages = {page["title"]: page for page in answer["pages"].values()}
        for title in batch:
            page = pages[redirects.get(title, title)]
            if "missing" in page:
                raise SystemExit(f"Wikisource page missing: {title}")
            revisions[title] = page["revisions"][0]["revid"]
        time.sleep(1)
    return revisions


def lock(path):
    rows = []
    for collection, name, export_path in sorted(sefaria_entries()):
        url = SEFARIA_FILES + urllib.parse.quote(export_path)
        data = fetch(url)
        rows.append((collection, name, url, len(data), sha256(data)))
        print(collection, name, len(data))
    rows += rambam_fill_rows()
    with open(path, "w", encoding="utf-8", newline="\n") as out:
        out.write("# collection\tname\turl\tbytes\tsha256\n")
        for row in rows:
            out.write("\t".join(str(field) for field in row) + "\n")


def rambam_fill_rows():
    revisions = wikisource_revisions(list(RAMBAM_FILLS.values()))
    rows = []
    for (book, chapter), title in RAMBAM_FILLS.items():
        url = WIKISOURCE_RAW.format(rev=revisions[title])
        data = fetch(url)
        rows.append(("rambam-fill", f"{book}|{chapter}", url, len(data), sha256(data)))
    return rows


def read_lock(path):
    rows = []
    with open(path, encoding="utf-8") as lock_file:
        for line in lock_file:
            if line.startswith("#") or not line.strip():
                continue
            collection, name, url, size, digest = line.rstrip("\n").split("\t")
            rows.append((collection, name, url, int(size), digest))
    return rows


def download(rows, cache):
    """Each locked file, from the cache or the network, checked against its size and SHA-256."""
    files = {}
    for collection, name, url, size, digest in rows:
        cached = os.path.join(cache, digest)
        if os.path.exists(cached):
            with open(cached, "rb") as cached_file:
                data = cached_file.read()
        else:
            data = fetch(url)
            if url.startswith(WIKISOURCE_RAW.split("?")[0]):
                time.sleep(0.3)
        if len(data) != size or sha256(data) != digest:
            raise SystemExit(f"Checksum mismatch for {collection}/{name}: {url}")
        if not os.path.exists(cached):
            os.makedirs(cache, exist_ok=True)
            with open(cached, "wb") as cached_file:
                cached_file.write(data)
        files[(collection, name)] = data
    return files
