# SPDX-License-Identifier: GPL-3.0-or-later
"""The commentary packs: one downloadable archive per commentary per corpus (see README.md).

    python3 -I tools/learning-texts/commentary.py          # build the packs into build/commentary-packs/
    python3 -I tools/learning-texts/commentary.py lock     # re-pin to the commentaries' current files, then build
    python3 -I tools/learning-texts/commentary.py lock ID… # re-pin just those packs, then build

Each pack is a zip of, per base book, <name>.txt (one comment per line, <b>…</b> kept) and <name>.idx (tab-separated
"address first count": the base segment's address, as the reader numbers it, and its comments' lines), plus pack.txt
naming the pack. The manifest (committed, app/src/main/assets/commentary-packs.tsv) lists every pack with its
size and SHA-256; the packs themselves are published as release assets, never committed.
"""

import hashlib
import io
import json
import os
import re
import sys
import urllib.parse
import zipfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import build  # noqa: E402
import sources  # noqa: E402

HERE = os.path.dirname(os.path.abspath(__file__))
LOCK = os.path.join(HERE, "commentary.lock.tsv")
OUT = os.path.join(build.ROOT, "build", "commentary-packs")
MANIFEST = os.path.join(build.ROOT, "app", "src", "main", "assets", "commentary-packs.tsv")
ALIGNMENT = os.path.join(HERE, "commentary-alignment.md")
RELEASE_TAG = "texts-1"
BASE_URL = f"https://github.com/noamtu123/JewishDay/releases/download/{RELEASE_TAG}/"

CC_BY = ("CC BY 4.0", "https://creativecommons.org/licenses/by/4.0/")
CC_BY_SA = ("CC BY-SA 4.0", "https://creativecommons.org/licenses/by-sa/4.0/")
CC_BY_NC = ("CC BY-NC 4.0", "https://creativecommons.org/licenses/by-nc/4.0/")
TORAT_EMET = ("CC BY-NC-SA 2.5", "https://creativecommons.org/licenses/by-nc-sa/2.5/")
PUBLIC_DOMAIN = ("Public domain", "")

# id, corpus, English name, Hebrew name, export prefix, work-folder pattern (its book in group 1), versions in order of
# preference, the licence fields accepted, the licence shown, the credit shown (English, Hebrew), non-commercial.
PACKS = [
    ("bavli-rashi", "bavli", "Rashi", "רש״י", "json/Talmud/Bavli/Rishonim on Talmud/Rashi/", r"Rashi on (.+)",
     ["Vilna Edition", "WikiSource Rashi"], {"Public Domain", "CC-BY-SA"}, PUBLIC_DOMAIN,
     "Vilna edition (Romm, 1880-86); Rosh Hashanah from Wikisource. Via Sefaria.", "דפוס וילנא (ראם, תר״מ–תרמ״ו); ראש השנה מוויקיטקסט. דרך ספריא.", False),
    ("bavli-tosafot", "bavli", "Tosafot", "תוספות", "json/Talmud/Bavli/Rishonim on Talmud/Tosafot/", r"Tosafot on (.+)",
     ["Vilna Edition"], {"Public Domain", "CC-BY-SA"}, PUBLIC_DOMAIN, "Vilna edition (Romm, 1880-86). Via Sefaria.", "דפוס וילנא (ראם, תר״מ–תרמ״ו). דרך ספריא.", False),
    ("bavli-mefaresh-tamid", "bavli", "Mefaresh on Tamid", "המפרש על תמיד", "json/Talmud/Bavli/Rishonim on Talmud/Mefaresh on Tamid/",
     r"Mefaresh on (Tamid)", ["Vilna Edition"], {"Public Domain"}, PUBLIC_DOMAIN,
     "The commentary the Vilna edition prints on Tamid in place of Rashi, without a name; ascribed to R. Baruch b. Yitzchak "
     "(Sefer HaTerumah). Vilna edition (Romm, 1880-86). Via Sefaria.",
     "הפירוש שנדפס בדפוס וילנא במסכת תמיד במקום רש״י, בלי שם מחברו; מיוחס לר׳ ברוך בר יצחק (בעל ספר התרומה). "
     "דפוס וילנא (ראם, תר״מ–תרמ״ו). דרך ספריא.", False),
    ("bavli-steinsaltz", "bavli", "Steinsaltz", "שטיינזלץ", "json/Talmud/Bavli/Modern Commentary on Talmud/Steinsaltz/",
     r"Steinsaltz on (.+)", ["William Davidson Edition - Hebrew"], {"CC-BY-NC"}, CC_BY_NC,
     "Rabbi Adin Even-Israel Steinsaltz, William Davidson Edition (Koren). Via Sefaria.", "הרב עדין אבן־ישראל שטיינזלץ, מהדורת וויליאם דוידסון (קורן). דרך ספריא.", True),
    ("yerushalmi-penei-moshe", "yerushalmi", "Penei Moshe", "פני משה", "json/Talmud/Yerushalmi/Commentary/Penei Moshe on Jerusalem Talmud/",
     r"Penei Moshe on Jerusalem Talmud (.+)", ["Piotrków, 1898-1900"], {"Public Domain"}, PUBLIC_DOMAIN,
     "R. Moshe Margolies; Piotrków edition (1898-1900). Via Sefaria.", "ר׳ משה מרגליות; דפוס פיוטרקוב (תרנ״ח–תר״ס). דרך ספריא.", False),
    ("yerushalmi-korban-haedah", "yerushalmi", "Korban HaEdah", "קרבן העדה", "json/Talmud/Yerushalmi/Commentary/Korban HaEdah on Jerusalem Talmud/",
     r"Korban HaEdah on Jerusalem Talmud (.+)", ["Piotrków, 1898-1900"], {"Public Domain"}, PUBLIC_DOMAIN,
     "R. David Fraenkel; Piotrków edition (1898-1900). Via Sefaria.", "ר׳ דוד פרנקל; דפוס פיוטרקוב (תרנ״ח–תר״ס). דרך ספריא.", False),
    ("yerushalmi-sheyarei-korban", "yerushalmi", "Sheyarei Korban", "שירי קרבן", "json/Talmud/Yerushalmi/Commentary/Sheyarei Korban on Jerusalem Talmud/",
     r"Sheyarei Korban on Jerusalem Talmud (.+)", ["Piotrków, 1898-1900"], {"Public Domain"}, PUBLIC_DOMAIN,
     "R. David Fraenkel; Piotrków edition (1898-1900). Via Sefaria.", "ר׳ דוד פרנקל; דפוס פיוטרקוב (תרנ״ח–תר״ס). דרך ספריא.", False),
    ("yerushalmi-mareh-hapanim", "yerushalmi", "Mareh HaPanim", "מראה הפנים", "json/Talmud/Yerushalmi/Commentary/Mareh HaPanim on Jerusalem Talmud/",
     r"Mareh HaPanim on Jerusalem Talmud (.+)", ["Piotrków, 1898-1900"], {"Public Domain"}, PUBLIC_DOMAIN,
     "R. Moshe Margolies; Piotrków edition (1898-1900). Via Sefaria.", "ר׳ משה מרגליות; דפוס פיוטרקוב (תרנ״ח–תר״ס). דרך ספריא.", False),
    ("yerushalmi-ohr-layesharim", "yerushalmi", "Ohr LaYesharim", "אור לישרים",
     "json/Talmud/Yerushalmi/Modern Commentary on Talmud/Ohr LaYesharim on Jerusalem Talmud/",
     r"Ohr LaYesharim on Jerusalem Talmud (.+)", [r"Machon HaYerushalmi, Rabbi Yehoshua Buch, \d{4}"], {"CC-BY-NC"}, CC_BY_NC,
     "Rabbi Yehoshua Buch, Machon HaYerushalmi. Via Sefaria.", "הרב יהושע בוך, מכון הירושלמי. דרך ספריא.", True),
    ("mishnah-bartenura", "mishnah", "Bartenura", "ברטנורא", "json/Mishnah/Rishonim on Mishnah/Bartenura/",
     r"Bartenura on (?:Mishnah )?(.+)", ["On Your Way"], {"Public Domain"}, PUBLIC_DOMAIN,
     "R. Ovadiah of Bartenura; the On Your Way edition. Via Sefaria.", "ר׳ עובדיה מברטנורא; מהדורת On Your Way. דרך ספריא.", False),
    ("mishnah-tosafot-yom-tov", "mishnah", "Tosafot Yom Tov", "תוספות יום טוב", "json/Mishnah/Acharonim on Mishnah/Tosafot Yom Tov/",
     r"Tosafot Yom Tov on (?:Mishnah )?(.+)", ["Mishnah, ed. Romm, Vilna 1913"], {"Public Domain"}, PUBLIC_DOMAIN,
     "R. Yom Tov Lipmann Heller; Romm edition (Vilna, 1913). Via Sefaria.", "ר׳ יום טוב ליפמן הלר; דפוס ראם (וילנא, תרע״ג). דרך ספריא.", False),
    ("mishnah-mishnat-eretz-yisrael", "mishnah", "Mishnat Eretz Yisrael", "משנת ארץ ישראל",
     "json/Mishnah/Modern Commentary on Mishnah/Mishnat Eretz Yisrael/", r"Mishnat Eretz Yisrael on (?:Mishnah )?(.+)",
     [r"Mishnat Eretz Yisrael, .+"], {"CC-BY"}, CC_BY,
     "Prof. Shmuel and Ze'ev Safrai, Chana Safrai and others (Lifshitz College). Via Sefaria.", "פרופ׳ שמואל ספראי, זאב ספראי, חנה ספראי ואחרים (מכללת ליפשיץ). דרך ספריא.", False),
    # The one volume Sefaria licenses non-commercially, so its own pack, labelled like the other NC packs.
    ("mishnah-mishnat-eretz-yisrael-avot", "mishnah", "Mishnat Eretz Yisrael on Avot", "משנת ארץ ישראל על אבות",
     "json/Mishnah/Modern Commentary on Mishnah/Mishnat Eretz Yisrael/", r"Mishnat Eretz Yisrael on (?:Mishnah )?(Pirkei Avot)",
     [r"Mishnat Eretz Yisrael, .+"], {"CC-BY-NC"}, CC_BY_NC,
     "Prof. Shmuel and Ze'ev Safrai, Chana Safrai and others (Lifshitz College), Seder Nezikin, Jerusalem 2013. Via Sefaria.",
     "פרופ׳ שמואל ספראי, זאב ספראי, חנה ספראי ואחרים (מכללת ליפשיץ), סדר נזיקין, ירושלים תשע״ג. דרך ספריא.", True),
    ("mishnah-shinan-avot", "mishnah", "A New Israeli Commentary on Avot", "פירוש ישראלי חדש למסכת אבות",
     "json/Mishnah/Modern Commentary on Mishnah/A New Israeli Commentary on Pirkei Avot/", r"A New Israeli Commentary on (Pirkei Avot)",
     [r"Pirke Avot, a New Israeli Commentary, .+"], {"CC-BY"}, CC_BY,
     "Prof. Avigdor Shinan, Jerusalem 2009. Via Sefaria.", "פרופ׳ אביגדור שנאן, ירושלים תשס״ט. דרך ספריא.", False),
    ("rambam-kessef-mishneh", "rambam", "Kessef Mishneh", "כסף משנה", "json/Halakhah/Mishneh Torah/Commentary/Kessef Mishneh/",
     r"Kessef Mishneh on Mishneh Torah, (.+)", [r"Torat Emet 363 ?"], {"Public Domain", "unknown"}, TORAT_EMET,
     "R. Yosef Karo; the Torat Emet edition. Via Sefaria.", "ר׳ יוסף קארו; מהדורת תורת אמת. דרך ספריא.", True),
    ("rambam-maggid-mishneh", "rambam", "Maggid Mishneh", "מגיד משנה", "json/Halakhah/Mishneh Torah/Commentary/Maggid Mishneh/",
     r"Maggid Mishneh on Mishneh Torah, (.+)", ["ToratEmet"], {"Public Domain", "unknown"}, TORAT_EMET,
     "R. Vidal of Tolosa; the Torat Emet edition. Via Sefaria.", "ר׳ וידאל די טולושא; מהדורת תורת אמת. דרך ספריא.", True),
    ("rambam-lechem-mishneh", "rambam", "Lechem Mishneh", "לחם משנה", "json/Halakhah/Mishneh Torah/Commentary/Lechem Mishneh/",
     r"Lechem Mishneh on Mishneh Torah, (.+)", ["ToratEmet"], {"Public Domain", "unknown"}, TORAT_EMET,
     "R. Avraham di Boton; the Torat Emet edition. Via Sefaria.", "ר׳ אברהם די בוטון; מהדורת תורת אמת. דרך ספריא.", True),
    ("rambam-raavad", "rambam", "Hasagot HaRaavad", "השגות הראב״ד", "json/Halakhah/Mishneh Torah/Commentary/Hasagot HaRa'avad/",
     r"Hasagot HaRa'avad on Mishneh Torah, (.+)", ["ToratEmet"], {"Public Domain", "unknown"}, TORAT_EMET,
     "R. Avraham ben David; the Torat Emet edition. Via Sefaria.", "ר׳ אברהם בן דוד; מהדורת תורת אמת. דרך ספריא.", True),
    ("rambam-migdal-oz", "rambam", "Migdal Oz", "מגדל עוז", "json/Halakhah/Mishneh Torah/Commentary/Migdal Oz/",
     r"Migdal Oz on Mishneh Torah, (.+)", ["Friedberg Edition"], {"Public Domain"}, PUBLIC_DOMAIN,
     "R. Shem Tov ibn Gaon; the Friedberg edition. Via Sefaria.", "ר׳ שם טוב אבן גאון; מהדורת פרידברג. דרך ספריא.", False),
    ("rambam-mishneh-lamelech", "rambam", "Mishneh LaMelech", "משנה למלך", "json/Halakhah/Mishneh Torah/Commentary/Mishneh LaMelech/",
     r"Mishneh LaMelech on Mishneh Torah, (.+)", ["Warsaw, 1881"], {"Public Domain"}, PUBLIC_DOMAIN,
     "R. Yehuda Rosanes; Warsaw edition (1881). Via Sefaria.", "ר׳ יהודה רוזאניס; דפוס ורשא (תרמ״א). דרך ספריא.", False),
    ("tanakh-rashi", "tanakh", "Rashi", "רש״י", "json/Tanakh/Rishonim on Tanakh/Rashi/", r"Rashi on (.+)",
     ["Vocalized Edition", "On Your Way"], {"Public Domain", "CC0"}, PUBLIC_DOMAIN,
     "Sefaria's vocalized edition, else the On Your Way edition. Via Sefaria.", "המהדורה המנוקדת של ספריא, ובהיעדרה מהדורת On Your Way. דרך ספריא.", False),
    ("tanakh-metzudat-david", "tanakh", "Metzudat David", "מצודת דוד", "json/Tanakh/Acharonim on Tanakh/Metzudat David/",
     r"Metzudat David on (.+)", ["On Your Way"], {"Public Domain"}, PUBLIC_DOMAIN,
     "R. David Altschuler; the On Your Way edition. Via Sefaria.", "ר׳ דוד אלטשולר; מהדורת On Your Way. דרך ספריא.", False),
    ("tanakh-metzudat-zion", "tanakh", "Metzudat Zion", "מצודת ציון", "json/Tanakh/Acharonim on Tanakh/Metzudat Zion/",
     r"Metzudat Zion on (.+)", ["On Your Way"], {"Public Domain"}, PUBLIC_DOMAIN,
     "R. Hillel Altschuler; the On Your Way edition. Via Sefaria.", "ר׳ הלל אלטשולר; מהדורת On Your Way. דרך ספריא.", False),
    ("tanakh-miqra-mevoar", "tanakh", "Miqra Mevoar", "מקרא מבואר", "json/Tanakh/", r"(.+)",
     [r"Miqra Mevoar, trans\. and edited by David Kokhav, Jerusalem 2020"], {"PD", "Public Domain"}, PUBLIC_DOMAIN,
     "David Kokhav, Jerusalem 2020. Via Sefaria.", "דוד כוכב, ירושלים תש״ף. דרך ספריא.", False),
    ("tanakh-gordon", "tanakh", "Gordon's Commentary", "ביאור גורדון", "json/Tanakh/", r"(.+)",
     [r"Tanakh im Beur Chadash, S\.L\. Gordon, 1933"], {"CC-BY-SA"}, CC_BY_SA,
     "S. L. Gordon, Tanakh im Beur Chadash (1933). Via Sefaria.", "ש״ל גורדון, תנ״ך עם ביאור חדש (תרצ״ג). דרך ספריא.", False),
]

# Books where another version is the one to take: Sefaria's "Vilna Edition" Rashi on Rosh Hashanah has comments
# on 3 of its 59 amudim (and no licence field); the full Rashi there is "WikiSource Rashi".
PREFERRED = {("bavli-rashi", "Rosh Hashanah"): "WikiSource Rashi"}

# Works Sefaria licenses volume by volume: a volume without the pack's licence is left out (and reported).
PARTLY_LICENSED = {"mishnah-mishnat-eretz-yisrael"}
# Volumes so left out that another pack takes, under their own licence.
TAKEN_ELSEWHERE = {("mishnah-mishnat-eretz-yisrael", "Pirkei Avot"): "mishnah-mishnat-eretz-yisrael-avot"}

# Sefaria's licence fields, as the app shows them.
LICENCE_LABELS = {"Public Domain": PUBLIC_DOMAIN, "PD": PUBLIC_DOMAIN, "CC0": ("CC0 1.0", "https://creativecommons.org/publicdomain/zero/1.0/"),
                  "CC-BY": CC_BY, "CC-BY-SA": CC_BY_SA, "CC-BY-NC": CC_BY_NC}


def pack_licence(default, by_book):
    """
    The licence a pack shows: its own (Torat Emet's terms, say) when every book carries the expected field, else the
    commonest one with the exceptions named ("Public domain; Sanhedrin: CC BY-SA 4.0").
    """
    if default == TORAT_EMET:
        # Sefaria labels Torat Emet's files "Public Domain" or "unknown"; Torat Emet's own terms are what bind.
        return default
    # Compare what is shown: "PD" and "Public Domain" are one licence.
    labels = {book: LICENCE_LABELS.get(field, default) for book, field in by_book.items()}
    counts = {}
    for label in labels.values():
        counts[label] = counts.get(label, 0) + 1
    if len(counts) <= 1:
        return default
    main = max(counts, key=counts.get)
    others = [f"{', '.join(sorted(b for b, l in labels.items() if l == other))}: {other[0]}"
              for other in sorted(counts) if other != main]
    # The stricter terms' link, since they bind the books they cover.
    strictest = [other[1] for other in sorted(counts) if other != main and other[1]]
    return f"{main[0]}; " + "; ".join(others), (strictest[0] if strictest else main[1])


# How deep each corpus's base text is, and how a position in it becomes the reader's address.
BASE_DEPTH = {"bavli": 2, "yerushalmi": 3, "mishnah": 2, "rambam": 2, "tanakh": 2}


def address(corpus, position):
    if corpus == "bavli":
        return f"{build.amud(position[0])}:{position[1] + 1}"
    return ":".join(str(p + 1) for p in position)


# ---- Locking ----

def entries(only=()):
    """(pack id, base book as Sefaria names it, export path) for every file of every pack (or of those in [only])."""
    found = []
    names_by_prefix = {}
    for pack in PACKS:
        if only and pack[0] not in only:
            continue
        pack_id, corpus, _, _, prefix, work_pattern, versions = pack[:7]
        if prefix not in names_by_prefix:
            names_by_prefix[prefix] = sources.sefaria_names(prefix)
        chosen = {}
        for path in names_by_prefix[prefix]:
            parts = path.split("/")
            if parts[-2] != "Hebrew" or parts[-1] == "merged.json":
                continue
            work = parts[-3]
            if pack_id in ("tanakh-miqra-mevoar", "tanakh-gordon") and len(parts) != 6:
                continue
            match = re.fullmatch(work_pattern, work)
            if not match:
                continue
            version = parts[-1][:-5]
            rank = next((i for i, pattern in enumerate(versions) if re.fullmatch(pattern, version)), None)
            if rank is None:
                continue
            book = match.group(1)
            if PREFERRED.get((pack_id, book)) == version:
                rank = -1
            if book not in chosen or rank < chosen[book][0]:
                chosen[book] = (rank, path)
        found += [(pack_id, book, path) for book, (_, path) in sorted(chosen.items())]
    return found


def lock(only=()):
    """Pins every pack's files to their current versions; with [only], just those packs', keeping the rest as pinned."""
    kept = [row for row in sources.read_lock(LOCK) if row[0] not in only] if only else []
    rows = [(pack_id, book, url, size, digest) for pack_id, book, url, size, digest in kept]
    for pack_id, book, path in entries(only):
        url = sources.SEFARIA_FILES + urllib.parse.quote(path)
        data = sources.fetch(url)
        rows.append((pack_id, book, url, len(data), sources.sha256(data)))
        print(pack_id, book, len(data))
    order = {pack[0]: i for i, pack in enumerate(PACKS)}
    rows.sort(key=lambda row: (order[row[0]], row[1]))
    with open(LOCK, "w", encoding="utf-8", newline="\n") as out:
        out.write("# pack\tbook\turl\tbytes\tsha256\n")
        for row in rows:
            out.write("\t".join(str(field) for field in row) + "\n")


# ---- Base books (the bundled texts), to name and check against ----

def base_books(corpus):
    """{normalized name: (asset name, set of segment addresses)} for the bundled books of a corpus."""
    directory = os.path.join(build.OUT, corpus)
    books = {}
    for file in sorted(os.listdir(directory)):
        if not file.endswith(".idx"):
            continue
        name = file[:-4]
        with open(os.path.join(directory, name + ".txt"), encoding="utf-8") as text:
            count = sum(1 for _ in text)
        sections, continues = {}, set()
        with open(os.path.join(directory, file), encoding="utf-8") as index:
            for entry in index:
                fields = entry.rstrip("\n").split("\t")
                if fields[0] == "S":
                    sections[int(fields[2])] = fields[1]
                elif fields[0] in ("C", "N"):
                    continues.add(int(fields[1]))
        addresses, key, number = set(), "", 0
        for line in range(count):
            if line in sections:
                key, number = sections[line], 0
            if line not in continues:
                number += 1
            addresses.add(f"{key}:{number}" if key else str(number))
        books[build.normalized(name.replace("_", " "))] = (name, addresses)
    return books


ALIASES = {"pirkeiavot": "avot", "taanit": "taanit"}


def base_book_for(corpus, books, sefaria_book):
    key = build.normalized(sefaria_book)
    key = ALIASES.get(key, key)
    if corpus == "mishnah" and key.startswith("mishnah"):
        key = key[len("mishnah"):]
    return books.get(key)


# ---- Building ----

def clean_comment(text):
    text = re.sub(r"<sup class=\"footnote-marker\">.*?</sup><i class=\"footnote\">.*?</i>", "", text)
    text = re.sub(r"<br\s*/?>", " ", text)
    text = re.sub(r"<img\b[^>]*>", "", text)
    return build.finish(build.bold_marks(text, ("b", "strong")))


# The Vilna Rashi, Tosafot and Mefaresh set the dibbur hamatchil off with a dash, not bold: "מאימתי קורין וכו' – …".
DASHED_HEADWORDS = {"bavli-rashi", "bavli-tosafot", "bavli-mefaresh-tamid"}
DASH = re.compile(r"^([^<]{2,120}?) ([–-]) ")


def bold_headword(comment):
    if "<b>" in comment:
        return comment
    match = DASH.match(comment)
    return f"<b>{match.group(1)}</b> {match.group(2)} {comment[match.end():]}" if match else comment


def comments_by_position(text, depth):
    """{position tuple: [comments]} from a commentary's jagged array, [depth] levels to its base segments."""
    out = {}

    def walk(node, position):
        if len(position) == depth:
            leaves = []

            def flatten(x):
                if isinstance(x, str):
                    leaves.append(x)
                elif isinstance(x, list):
                    for y in x:
                        flatten(y)
            flatten(node)
            comments = [clean_comment(c) for c in leaves]
            comments = [c for c in comments if c]
            if comments:
                out[tuple(position)] = comments
            return
        if isinstance(node, list):
            for i, child in enumerate(node):
                walk(child, position + [i])
    walk(text, [])
    return out


def deterministic_zip(files):
    """A zip of {name: bytes} whose bytes depend only on its contents."""
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for name in sorted(files):
            info = zipfile.ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o644 << 16
            archive.writestr(info, files[name], compress_type=zipfile.ZIP_DEFLATED, compresslevel=9)
    return buffer.getvalue()


def build_packs():
    rows = sources.read_lock(LOCK)
    data = sources.download(rows, build.CACHE)
    os.makedirs(OUT, exist_ok=True)
    manifest, report = [], []
    bases = {corpus: base_books(corpus) for corpus in BASE_DEPTH}
    for pack in PACKS:
        pack_id, corpus, name_en, name_he, _, _, _, licences, (licence, licence_url), credit, credit_he, non_commercial = pack
        files = {"pack.txt": f"{pack_id}\n".encode()}
        totals = {"comments": 0, "groups": 0, "matched": 0, "books": 0, "unmatched": [], "excluded": []}
        licence_by_book = {}
        for (row_pack, sefaria_book), raw in sorted(((key, value) for key, value in data.items() if key[0] == pack_id)):
            version = json.loads(raw)
            if version.get("license") not in licences:
                if pack_id in PARTLY_LICENSED:
                    # A volume of a work licensed volume by volume: only those whose own field allows it go in.
                    elsewhere = TAKEN_ELSEWHERE.get((pack_id, sefaria_book))
                    totals["excluded"].append(f"{sefaria_book} ({version.get('license')}"
                                              + (f"; in {elsewhere})" if elsewhere else ")"))
                    continue
                raise SystemExit(f"{pack_id}/{sefaria_book}: licence {version.get('license')!r} is not {licences}")
            base = base_book_for(corpus, bases[corpus], sefaria_book)
            if base is None:
                # A book the app does not read (Rashi on the Torah, say).
                continue
            name, addresses = base
            licence_by_book[name.replace("_", " ")] = version.get("license")
            text = version["text"]
            if isinstance(text, dict):
                text = text.get("", [])
            depth = BASE_DEPTH[corpus]
            if corpus == "rambam" and not any(":" in a for a in addresses):
                depth = 1  # the introductory books are one list
            groups = comments_by_position(text, depth)
            if pack_id in DASHED_HEADWORDS:
                groups = {position: [bold_headword(c) for c in comments] for position, comments in groups.items()}
            lines, index = [], []
            for position in sorted(groups):
                where = address(corpus, position) if depth > 1 else str(position[0] + 1)
                totals["groups"] += 1
                totals["comments"] += len(groups[position])
                if where in addresses:
                    totals["matched"] += 1
                elif len(totals["unmatched"]) < 12:
                    totals["unmatched"].append(f"{name} {where}")
                index.append(f"{where}\t{len(lines)}\t{len(groups[position])}")
                lines += groups[position]
            if not lines:
                continue
            totals["books"] += 1
            files[f"{name}.txt"] = ("\n".join(lines) + "\n").encode()
            files[f"{name}.idx"] = ("\n".join(index) + "\n").encode()
        licence, licence_url = pack_licence((licence, licence_url), licence_by_book)
        archive = deterministic_zip(files)
        file_name = f"{pack_id}.zip"
        with open(os.path.join(OUT, file_name), "wb") as out:
            out.write(archive)
        unpacked = sum(len(content) for content in files.values())
        manifest.append({
            "id": pack_id, "corpus": corpus, "nameEn": name_en, "nameHe": name_he, "credit": credit, "creditHe": credit_he,
            "licence": licence, "licenceUrl": licence_url, "nonCommercial": non_commercial,
            "file": file_name, "bytes": len(archive), "unpackedBytes": unpacked,
            "sha256": hashlib.sha256(archive).hexdigest(), "books": totals["books"],
        })
        share = totals["matched"] / totals["groups"] if totals["groups"] else 0
        report.append((pack_id, totals, share, len(archive)))
        print(f"{pack_id}: {totals['books']} books, {totals['comments']} comments, "
              f"{share:.2%} of their segments in the base text, {len(archive) / 1e6:.1f} MB")
    columns = ["id", "corpus", "nameEn", "nameHe", "licence", "licenceUrl", "nonCommercial", "file", "bytes",
               "unpackedBytes", "sha256", "books", "credit", "creditHe"]
    with open(MANIFEST, "w", encoding="utf-8", newline="\n") as out:
        out.write("# The commentary packs (tools/learning-texts/commentary.py writes this file; do not edit).\n")
        out.write(f"#base\t{BASE_URL}\n")
        out.write("# " + "\t".join(columns) + "\n")
        for pack in manifest:
            out.write("\t".join(str(pack[c]).lower() if isinstance(pack[c], bool) else str(pack[c]) for c in columns) + "\n")
    with open(ALIGNMENT, "w", encoding="utf-8", newline="\n") as out:
        out.write("# Commentary alignment\n\nHow many of each pack's comment groups (the comments on one base segment) land on a\n"
                  "segment the bundled base text has. Written by commentary.py; do not edit.\n\n")
        out.write("| Pack | Books | Comments | Segments commented | On a base segment | Size |\n|---|---|---|---|---|---|\n")
        for pack_id, totals, share, size in report:
            out.write(f"| {pack_id} | {totals['books']} | {totals['comments']} | {totals['groups']} | {share:.2%} | "
                      f"{size / 1e6:.1f} MB |\n")
        out.write("\nLeft out for their licence field:\n\n")
        for pack_id, totals, share, size in report:
            if totals["excluded"]:
                out.write(f"- {pack_id}: " + "; ".join(totals["excluded"]) + "\n")
        out.write("\nFirst misses per pack:\n\n")
        for pack_id, totals, share, size in report:
            if totals["unmatched"]:
                out.write(f"- {pack_id}: " + "; ".join(totals["unmatched"]) + "\n")


if __name__ == "__main__":
    if sys.argv[1:2] == ["lock"]:
        unknown = set(sys.argv[2:]) - {pack[0] for pack in PACKS}
        if unknown:
            raise SystemExit(f"No such pack: {', '.join(sorted(unknown))}")
        lock(set(sys.argv[2:]))
        build_packs()
    elif not sys.argv[1:]:
        build_packs()
    else:
        raise SystemExit(__doc__)
