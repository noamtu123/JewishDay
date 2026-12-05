# SPDX-License-Identifier: GPL-3.0-or-later
"""The commentary packs: one downloadable archive per commentary per corpus (see README.md).

    python3 -I tools/learning-texts/commentary.py          # build the packs into build/commentary-packs/
    python3 -I tools/learning-texts/commentary.py lock     # re-pin to the commentaries' current files, then build
    python3 -I tools/learning-texts/commentary.py lock ID… # re-pin just those packs, then build
    python3 -I tools/learning-texts/commentary.py lock works  # re-pin the works of commentary-works.tsv, then build

Each pack is a zip of, per base book, <name>.txt (one comment per line, <b>…</b> kept) and <name>.idx (tab-separated
"address first count": the base segment's address, as the reader numbers it, and its comments' lines), plus pack.txt
naming the pack (and, in a Wikisource pack, sources.txt naming its pages; see biur.py). The manifest (committed, app/src/main/assets/commentary-packs.tsv) lists every pack with its
size and SHA-256; the packs themselves are published as release assets, never committed.
"""

import collections
import shutil
import concurrent.futures
import difflib
import functools
import hashlib
import io
import json
import os
import re
import sys
import urllib.parse
import zipfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import biur  # noqa: E402
import blocks  # noqa: E402
import build  # noqa: E402
import placement  # noqa: E402
import sources  # noqa: E402
import works  # noqa: E402

HERE = os.path.dirname(os.path.abspath(__file__))
LOCK = os.path.join(HERE, "commentary.lock.tsv")
OUT = os.path.join(build.ROOT, "build", "commentary-packs")
MANIFEST = os.path.join(build.ROOT, "app", "src", "main", "assets", "commentary-packs.tsv")
ALIGNMENT = os.path.join(HERE, "commentary-alignment.md")
RELEASE_TAG = "texts-3"
# Where the commentaries built into the app go (one folder per work, unzipped), committed like the base texts.
BUILT_IN = os.path.join(build.ROOT, "app", "src", "main", "assets", "commentary")

# Each corpus's commentaries in four tiers. basic: built into the app and shown in the reader, what learning the day's
# portion quickly needs and nothing more (on the Bavli, Rashi, or whoever the Vilna Shas prints in his column: SPLITS,
# MOVES, NOTES). margin: built into the app for the Bavli's page (the works its margins print, core/dafpage
# MarginPacks), and in the reader only once switched on. simple: the next layer, downloaded in one step (or one by one).
# extended: every other one; its one step downloads it with the simple ones, so everything. A work not named is extended.
# The Mishnah's modern, easy explanation, built in beside Bartenura. Hebrew Wikisource's ביאור for now (all 63
# tractates, 97% of the mishnayot, plain modern Hebrew; CC BY-SA). If Kehati's or Steinsaltz's commentary may be used,
# its pack id goes here instead.
MISHNAH_EXPLANATION = "mishnah-wikisource-biur"

TIER_NAMES = ("basic", "margin", "simple", "extended")
BUILT_IN_TIERS = ("basic", "margin")
TIERS = {
    "bavli": {
        # Rashi, and where the Vilna Shas prints another in his column, that one, under its own name: Rashbam on Bava
        # Batra from 29a, Riban on Makkot from 19b, Rabbeinu Gershom on Makkot 24 (MOVES), the Mefaresh on Tamid.
        "basic": ["bavli-rashi", "bavli-tosafot", "bavli-steinsaltz", "bavli-rashbam", "bavli-riban",
                  "bavli-rabbeinu-gershom-makkot", "bavli-mefaresh-tamid"],
        # What the Vilna page prints in its margins, for the page view to draw whole without a download.
        "margin": ["bavli-rabbeinu-chananel", "bavli-rav-nissim-gaon", "bavli-rabbeinu-gershom", "bavli-tosafot-yeshanim",
                   "bavli-gilyon-hashas"],
        # The Vilna's back pages most learners turn to first: the Maharsha, the Maharam, the Rashash; and the Ran.
        "simple": ["bavli-chidushei-halachot", "bavli-chidushei-agadot", "bavli-maharam", "bavli-rashash", "bavli-ran"],
    },
    "yerushalmi": {
        "basic": ["yerushalmi-penei-moshe"],
        # The Vilna Yerushalmi's other commentary on the page, and its notes.
        "simple": ["yerushalmi-korban-haedah", "yerushalmi-sheyarei-korban"],
    },
    "mishnah": {
        "basic": ["mishnah-bartenura", MISHNAH_EXPLANATION],
        # Ikar Tosafot Yom Tov, printed in the standard Mishnayot beside Bartenura; the Rambam's commentary; and what
        # the Vilna Shas prints around Kinnim and Middot, as far as Sefaria has it (checked against its 1885 printing,
        # archive.org "talmud-bavli-shas-vilna_images", vol. 19): the Raavad on Kinnim, R' Shemaiah on Middot.
        "simple": ["mishnah-ikar-tosafot-yom-tov", "mishnah-rambam", "mishnah-raavad", "mishnah-r-shemaiah-on-mishnah-middot"],
    },
    "rambam": {
        # The commentaries printed on the page around the Rambam in the usual editions (he.wikipedia.org, "נושאי כליו
        # של הרמב"ם"): Kurkus and the Radbaz (Yekar Tiferet) where the Maggid Mishneh is missing; Hagahot Maimoniyot is
        # not on Sefaria. And Steinsaltz's introductions, the only Steinsaltz on the Mishneh Torah Sefaria has.
        "basic": ["rambam-raavad", "rambam-maggid-mishneh", "rambam-kessef-mishneh", "rambam-lechem-mishneh", "rambam-migdal-oz",
                  "rambam-mishneh-lamelech", "rambam-commentary-of-mahari-kurkus-and-radbaz", "rambam-yekar-tiferet",
                  "rambam-steinsaltz-introductions"],
        "simple": ["rambam-ohr-sameach", "rambam-kiryat-sefer"],
    },
    "tanakh": {
        "basic": ["tanakh-rashi", "tanakh-metzudat-david", "tanakh-metzudat-zion"],
        # The rest of the Mikraot Gedolot page.
        "simple": ["tanakh-targum-jonathan", "tanakh-ibn-ezra", "tanakh-radak", "tanakh-ramban", "tanakh-sforno", "tanakh-ralbag"],
    },
}
# Works split by licence that the reader shows as one commentary: the part -> the work it adds books to.
MERGES = {
    "mishnah-mishnat-eretz-yisrael-avot": "mishnah-mishnat-eretz-yisrael",
    "mishnah-mishnat-eretz-yisrael-more": "mishnah-mishnat-eretz-yisrael",
    **{work_id + "-more": work_id for work_id in (
        "bavli-chidushei-agadot", "bavli-meiri", "bavli-rabbeinu-chananel", "bavli-reshimot-shiurim", "bavli-ritva",
        "mishnah-petach-einayim", "mishnah-raavad", "rambam-ben-aryeh", "rambam-melekhet-shelomoh", "rambam-yad-eitan",
        "rambam-yekar-tiferet", "tanakh-alshich", "tanakh-immanuel-of-rome", "tanakh-malbim", "tanakh-malbim-beur-hamilot",
        "tanakh-radak", "tanakh-ramban")},
}

# Where the Vilna Shas prints another commentary in Rashi's column, marked by a note it prints in the text, the
# comments after that note are filed as that commentary, under its own name: (pack, book) -> [(the note's words, the
# pack its comments after the note go to)]. Makkot 19b: "לא פירש יותר. מכאן ואילך לשון תלמידו ר' יהודה בר' נתן"; Riban's
# runs to the end of 24a, where the next note hands over to Rabbeinu Gershom, a commentary of its own.
# Sources: the notes themselves, in Sefaria's Vilna text; he.wikipedia.org, "יהודה בן נתן".
SPLITS = {("bavli-rashi", "Makkot"): [("לשון תלמידו ר' יהודה בר' נתן", "bavli-riban")]}
SPLIT_PACKS = {
    "bavli-riban": {
        "nameEn": "Riban", "nameHe": "ריב״ן", "labels": {"Makkot": ("Public domain", "")}, "nonCommercial": False,
        "credit": "R. Yehuda ben Natan, Rashi's son-in-law and student, who went on with Rashi's commentary on Makkot "
                  "from 19b, as the Vilna edition prints it (Romm, 1880-86). Via Sefaria.",
        "creditHe": "ר׳ יהודה בן נתן, חתנו ותלמידו של רש״י, שהשלים את פירושו למכות מדף יט ע״ב, כפי שנדפס בדפוס וילנא "
                    "(ראם, תר״מ–תרמ״ו). דרך ספריא.",
    },
}

# A book of a work that the Vilna Shas prints in Rashi's column, moved into a work of its own to be built in and shown,
# while the rest stays where its tier puts it: (work, book) -> the work it goes to. Rabbeinu Gershom takes Makkot from
# 24a, after Riban's note (SPLITS); elsewhere he is printed in the margin.
MOVES = {("bavli-rabbeinu-gershom", "Makkot"): "bavli-rabbeinu-gershom-makkot"}
MOVED_PACKS = {
    "bavli-rabbeinu-gershom-makkot": {
        "nameEn": "Rabbeinu Gershom", "nameHe": "רבינו גרשום",
        "credit": "R. Gershom ben Yehuda, whose commentary the Vilna edition prints in Rashi's column at the end of Makkot "
                  "(24a-b), after Riban's. Vilna edition (Romm, 1880-86). Via Sefaria.",
        "creditHe": "רבנו גרשום בן יהודה, שפירושו נדפס בדפוס וילנא בעמודת רש״י בסוף מכות (כד ע״א–ע״ב), אחרי פירוש ריב״ן. "
                    "דפוס וילנא (ראם, תר״מ–תרמ״ו). דרך ספריא.",
    },
}


def move_books(manifest):
    """Moves each MOVES book into a work of its own, with its licence."""
    for (work_id, book), into in MOVES.items():
        source = next(work for work in manifest if work["id"] == work_id)
        files = WORK_FILES[work_id]
        WORK_FILES[into] = {"pack.txt": f"{into}\n".encode()}
        for suffix in (".txt", ".idx"):
            WORK_FILES[into][book + suffix] = files.pop(book + suffix)
        source["books"] -= 1
        labels = dict(source["labels"])
        label = labels.pop(book)
        source["labels"] = labels
        free = all(part[0] == PUBLIC_DOMAIN[0] for part in (label if isinstance(label[0], tuple) else (label,)))
        manifest.insert(manifest.index(source) + 1, dict(MOVED_PACKS[into], id=into, corpus=source["corpus"], books=1,
                                                         labels={book: label}, nonCommercial=source["nonCommercial"] and not free,
                                                         kind="commentary"))
        print(f"{into}: {work_id} {book}")


# One short neutral line, shown above a commentary's comments, where the name printed over it is not sure:
# (pack, book) -> (from address, or "" for the whole book; English; Hebrew). Sources: he.wikipedia.org, "פירוש רש"י
# לתלמוד" ("מוסכם על כולם שהפירושים למסכת נדרים ונזיר אינם לרש"י"; Taanit, Horayot and Me'ilah among the disputed
# ones; "ויש המפקפקים בייחוס הפירוש לרש"י" for Arvei Pesachim), and "מסכת מועד קטן".
NOT_RASHI = ("Printed as Rashi's; scholars agree it is not his.", "נדפס בשם רש״י, אך לדעת החוקרים אינו שלו.")
DISPUTED = ("Printed as Rashi's; whether it is his is disputed.", "נדפס בשם רש״י, וייחוסו אליו שנוי במחלוקת.")
NOTES = {
    ("bavli-rashi", "Nedarim"): ("",) + NOT_RASHI,
    ("bavli-rashi", "Nazir"): ("",) + NOT_RASHI,
    ("bavli-rashi", "Taanit"): ("",) + DISPUTED,
    ("bavli-rashi", "Moed_Katan"): ("",) + DISPUTED,
    ("bavli-rashi", "Horayot"): ("",) + DISPUTED,
    ("bavli-rashi", "Meilah"): ("",) + DISPUTED,
    ("bavli-rashi", "Pesachim"): ("99b", "In this chapter, whether it is Rashi's is disputed; Rashbam is printed beside it.",
                                   "בפרק זה ייחוסו לרש״י שנוי במחלוקת; לצדו נדפס פירוש רשב״ם."),
}


def book_entries(files, book):
    """A book's comments in a work's files, in order: (address, comment) for each."""
    lines = files[f"{book}.txt"].decode().rstrip("\n").split("\n")
    entries = []
    for row in files[f"{book}.idx"].decode().splitlines():
        address, first, count = row.split("\t")
        entries += [(address, lines[i]) for i in range(int(first), int(first) + int(count))]
    return entries


def write_book(files, book, rows):
    """Writes a book's comments, (address, comment) in order, as its .txt and .idx in a work's files."""
    text, order = [], []
    for address, comment in rows:
        if not order or order[-1][0] != address:
            order.append([address, len(text), 0])
        order[-1][2] += 1
        text.append(comment)
    files[f"{book}.txt"] = ("\n".join(text) + "\n").encode()
    files[f"{book}.idx"] = ("\n".join(f"{a}\t{f}\t{c}" for a, f, c in order) + "\n").encode()


def address_key(address):
    """Sorts addresses as the text runs: "intro" first, then each part by its number and amud ("2a:3" < "2b:1" < "10a")."""
    if address == "intro":
        return ()
    return tuple((int(digits), rest) for digits, rest in re.findall(r"(\d+)([a-z]*)", address))


def split_works(manifest):
    """Moves the comments after each SPLITS note into the pack that wrote them, as the edition prints it."""
    for (pack_id, book), cuts in SPLITS.items():
        files = WORK_FILES[pack_id]
        entries = book_entries(files, book)
        target, kept, moved = None, [], {}
        for address, comment in entries:
            (moved.setdefault(target, []) if target else kept).append((address, comment))
            for marker, into in cuts:
                if marker in comment:
                    target = into
        if not moved:
            raise SystemExit(f"SPLITS: no note in {pack_id}/{book}")

        def write(into, rows):
            write_book(into, book, rows)
        write(files, kept)
        for into, rows in moved.items():
            WORK_FILES[into] = {"pack.txt": f"{into}\n".encode()}
            write(WORK_FILES[into], rows)
            position = next(i for i, work in enumerate(manifest) if work["id"] == pack_id)
            manifest.insert(position + 1, dict(SPLIT_PACKS[into], id=into, corpus=manifest[position]["corpus"], books=1,
                                               kind="commentary"))
            print(f"{into}: {len(rows)} comments from {pack_id} {book}")


def notes_file(pack_id):
    """A pack's notes.tsv (book, from, English, Hebrew), or None."""
    rows = [(book, *note) for (pack, book), note in sorted(NOTES.items()) if pack == pack_id]
    return ("".join("\t".join(row) + "\n" for row in rows)).encode() if rows else None
# The corpora, in the order the app lists them.
CORPUS_NAMES = {"bavli": "Bavli", "yerushalmi": "Yerushalmi", "mishnah": "Mishnah", "rambam": "Mishneh Torah", "tanakh": "Tanakh"}
BASE_URL = f"https://github.com/noamtu123/JewishDay/releases/download/{RELEASE_TAG}/"

CC_BY = ("CC BY 4.0", "https://creativecommons.org/licenses/by/4.0/")
CC_BY_SA = ("CC BY-SA 4.0", "https://creativecommons.org/licenses/by-sa/4.0/")
CC_BY_NC = ("CC BY-NC 4.0", "https://creativecommons.org/licenses/by-nc/4.0/")
TORAT_EMET = ("CC BY-NC-SA 2.5", "https://creativecommons.org/licenses/by-nc-sa/2.5/")
PUBLIC_DOMAIN = ("Public domain", "")
# A licence field "unknown" or empty: Sefaria's guidance is to treat it as CC BY-NC unless clarified otherwise.
UNSTATED = ("Licence not stated by Sefaria; treated as CC BY-NC per Sefaria's guidance", CC_BY_NC[1])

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
    # The volumes whose licence field is "unknown": CC BY-NC by Sefaria's guidance, so their own pack.
    ("mishnah-mishnat-eretz-yisrael-more", "mishnah", "Mishnat Eretz Yisrael, more tractates", "משנת ארץ ישראל, מסכתות נוספות",
     "json/Mishnah/Modern Commentary on Mishnah/Mishnat Eretz Yisrael/", r"Mishnat Eretz Yisrael on (?:Mishnah )?(.+)",
     [r"Mishnat Eretz Yisrael, .+"], {"unknown", "", None}, UNSTATED,
     "Prof. Shmuel and Ze'ev Safrai, Chana Safrai and others (Lifshitz College): the tractates whose licence Sefaria does "
     "not state. Via Sefaria.",
     "פרופ׳ שמואל ספראי, זאב ספראי, חנה ספראי ואחרים (מכללת ליפשיץ): המסכתות שספריא אינה מציינת את רישיונן. דרך ספריא.", True),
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
    ("rambam-maaseh-rokeach", "rambam", "Maaseh Rokeach", "מעשה רקח", "json/Halakhah/Mishneh Torah/Commentary/Maaseh Rokeach/",
     r"Maaseh Rokeach on (.+)", ["Friedberg Edition"], {"Public Domain"}, PUBLIC_DOMAIN,
     "R. Masud Hai Rokeach; the Friedberg edition. Via Sefaria.", "ר׳ מסעוד חי רקח; מהדורת פרידברג. דרך ספריא.", False),
    ("rambam-kiryat-sefer", "rambam", "Kiryat Sefer", "קרית ספר", "json/Halakhah/Mishneh Torah/Commentary/Kiryat Sefer/",
     r"Kiryat Sefer on Mishneh Torah, (.+)", ["Friedberg Edition"], {"Public Domain"}, PUBLIC_DOMAIN,
     "R. Moshe of Trani (the Mabit), the mitzvot of each set of laws; the Friedberg edition. Via Sefaria.",
     "ר׳ משה מטראני (המבי״ט), המצוות שבכל הלכות; מהדורת פרידברג. דרך ספריא.", False),
    # An introduction to each set of laws, shown where it begins (INTRODUCTIONS), not on a halacha.
    ("rambam-steinsaltz-introductions", "rambam", "Steinsaltz introductions", "הקדמות שטיינזלץ",
     "json/Halakhah/Mishneh Torah/Commentary/Steinsaltz/", r"(Steinsaltz Introductions to Mishneh Torah)",
     [r"Mishneh Torah with Commentary by Rabbi Adin Even-Israel Steinsaltz, Koren Publishers"], {"CC-BY-NC"}, CC_BY_NC,
     "Rabbi Adin Even-Israel Steinsaltz, his introduction to each set of laws, from the Mishneh Torah with his "
     "commentary (Koren). Via Sefaria.",
     "הרב עדין אבן־ישראל שטיינזלץ, הקדמתו לכל הלכות, ממשנה תורה עם ביאורו (קורן). דרך ספריא.", True),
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
    # Hebrew Wikisource's own explanation, chapter by chapter (biur.py): no export prefix or versions, pages pinned instead.
    ("tanakh-wikisource-biur", "tanakh", "Wikisource explanation", "ביאור ויקיטקסט", None, None, [], {"CC-BY-SA"}, CC_BY_SA,
     "The ביאור project of Hebrew Wikisource, by its contributors (he.wikisource.org, each page's history lists them); "
     "glosses on the words of every chapter of Nach.",
     "מיזם הביאור של ויקיטקסט העברי, מאת תורמיו (he.wikisource.org; רשימתם בהיסטוריית כל דף): ביאור מילים לכל פרקי הנביאים "
     "והכתובים.", False),
    ("mishnah-wikisource-biur", "mishnah", "Wikisource explanation", "ביאור ויקיטקסט", None, None, [], {"CC-BY-SA"}, CC_BY_SA,
     "The ביאור project of Hebrew Wikisource, by its contributors (he.wikisource.org, each page's history lists them); "
     "glosses and notes on every chapter of the Mishnah.",
     "מיזם הביאור של ויקיטקסט העברי, מאת תורמיו (he.wikisource.org; רשימתם בהיסטוריית כל דף): ביאור מילים והערות לכל פרקי "
     "המשנה.", False),
    ("tanakh-gordon", "tanakh", "Gordon's Commentary", "ביאור גורדון", "json/Tanakh/", r"(.+)",
     [r"Tanakh im Beur Chadash, S\.L\. Gordon, 1933"], {"CC-BY-SA"}, CC_BY_SA,
     "S. L. Gordon, Tanakh im Beur Chadash (1933). Via Sefaria.", "ש״ל גורדון, תנ״ך עם ביאור חדש (תרצ״ג). דרך ספריא.", False),
]

# Packs of introductions: one text per book, filed under the address "intro", which the reader shows where the book
# begins. The manifest marks them (kind "introduction") so a line's sheet does not list them.
INTRODUCTIONS = {"rambam-steinsaltz-introductions"}
INTRODUCTION_ADDRESS = "intro"

# Books where another version is the one to take: Sefaria's "Vilna Edition" Rashi on Rosh Hashanah has comments
# on 3 of its 59 amudim (and no licence field); the full Rashi there is "WikiSource Rashi".
PREFERRED = {("bavli-rashi", "Rosh Hashanah"): "WikiSource Rashi"}

# Works Sefaria licenses volume by volume: a volume without the pack's licence is left out (and reported).
PARTLY_LICENSED = {"mishnah-mishnat-eretz-yisrael", "mishnah-mishnat-eretz-yisrael-more"}
# Volumes so left out that another pack takes, under their own licence.
TAKEN_ELSEWHERE = {("mishnah-mishnat-eretz-yisrael", "Pirkei Avot"): "mishnah-mishnat-eretz-yisrael-avot",
                  **{("mishnah-mishnat-eretz-yisrael", book): "mishnah-mishnat-eretz-yisrael-more"
                     for book in ("Eruvin", "Pesachim", "Shabbat", "Shekalim", "Sheviit")}}

# Sefaria's licence fields, as the app shows them.
LICENCE_LABELS = {"Public Domain": PUBLIC_DOMAIN, "PD": PUBLIC_DOMAIN, "CC0": ("CC0 1.0", "https://creativecommons.org/publicdomain/zero/1.0/"),
                  "CC-BY": CC_BY, "CC-BY-SA": CC_BY_SA, "CC-BY-NC": CC_BY_NC}


def book_labels(default, by_book):
    """Each book's licence (label, url), from its version's licence field: [default] for one it gives none we know."""
    if default == TORAT_EMET:
        # Sefaria labels Torat Emet's files "Public Domain" or "unknown"; Torat Emet's own terms are what bind.
        return {book: default for book in by_book}
    return {book: LICENCE_LABELS.get(field, default) for book, field in by_book.items()}


# Licences from the most to the least restrictive: a commentary under several links to the strictest's terms.
STRICTNESS = [TORAT_EMET, CC_BY_NC, UNSTATED, CC_BY_SA, CC_BY, ("CC0 1.0", "https://creativecommons.org/publicdomain/zero/1.0/"),
              PUBLIC_DOMAIN]
LABELS_HE = {PUBLIC_DOMAIN[0]: "נחלת הכלל", UNSTATED[0]: "לא צוין בספריא; CC BY-NC, כהנחיית ספריא"}
TORAH_HE = {"Genesis": "בראשית", "Exodus": "שמות", "Leviticus": "ויקרא", "Numbers": "במדבר", "Deuteronomy": "דברים"}


@functools.lru_cache(maxsize=None)
def hebrew_book_names():
    """{(corpus, book): its Hebrew name}, from the base texts' own Sefaria files ("משנה ערכין" is "ערכין")."""
    names = {("tanakh", book): name for book, name in TORAH_HE.items()}
    prefixes = ("משנה תורה, ", "תלמוד ירושלמי ", "משנה ")
    for row in sources.read_lock(build.LOCK):
        if row[0] in BASE_DEPTH:
            title = json.loads(works.read_checked(row))["heTitle"]
            for prefix in prefixes:
                title = title.removeprefix(prefix)
            names[(row[0], row[1])] = title
    return names


def hebrew_name(names, corpus, book):
    """[book]'s Hebrew name, as a work's files name it ("Bava_Batra"; "Avot" for the base text's "Pirkei Avot")."""
    book = book.replace("_", " ")
    return names.get((corpus, book)) or names[(corpus, BOOK_ALIASES.get(book, book))]


BOOK_ALIASES = {"Avot": "Pirkei Avot"}


def licence_lines(corpus, labels):
    """
    (English, Hebrew, link) of a commentary's licence from each book's ([labels]: book -> (label, url), or a tuple of
    them for a book whose comments come under more than one): the commonest, then each other with its books, a book
    under several named "in part" under each but the commonest; the link is the strictest's.
    """
    names = hebrew_book_names()
    counts = collections.Counter(label for value in labels.values() for label in (value if isinstance(value[0], tuple) else (value,)))
    main = max(sorted(counts), key=lambda label: (counts[label], -STRICTNESS.index(label)))
    english, hebrew = [main[0]], [LABELS_HE.get(main[0], main[0])]
    for label in sorted((label for label in counts if label != main), key=STRICTNESS.index):
        books = sorted(book for book, value in labels.items() if label in (value if isinstance(value[0], tuple) else (value,)))
        mixed = {book for book in books if isinstance(labels[book][0], tuple)}
        english.append(", ".join(book + (" (in part)" if book in mixed else "") for book in books) + f": {label[0]}")
        hebrew.append(", ".join(hebrew_name(names, corpus, book) + (" (בחלקו)" if book in mixed else "") for book in books)
                      + f": {LABELS_HE.get(label[0], label[0])}")
    link = next(label[1] for label in STRICTNESS if label in counts and label[1]) if any(l[1] for l in counts) else ""
    return "; ".join(english), "; ".join(hebrew), link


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
        if (only and pack[0] not in only) or pack[0] in biur.PAGES:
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
    """
    Pins every pack's files to their current versions; with [only], just those packs' (a pack of PACKS, a work of
    commentary-works.tsv, "sefaria-links" for the links and the Torah, or "works" for all of these but PACKS),
    keeping the rest as pinned.
    """
    only = set(only)
    if "works" in only:
        only = (set(only) - {"works"}) | set(works.ids()) | {works.LINKS_ROW, works.TORAH_ROW}
    if works.LINKS_ROW in only:
        only = set(only) | {works.TORAH_ROW}
    kept = [row for row in sources.read_lock(LOCK) if row[0] not in only] if only else []
    rows = [(pack_id, book, url, size, digest) for pack_id, book, url, size, digest in kept]
    pack_ids = {pack[0] for pack in PACKS}
    # entries() with nothing named is every pack; with only works named, it is none.
    targets = entries(only & pack_ids) if only & pack_ids else ([] if only else entries())
    for pack_id, book, path in targets:
        url = sources.SEFARIA_FILES + urllib.parse.quote(path)
        data = sources.fetch(url)
        rows.append((pack_id, book, url, len(data), sources.sha256(data)))
        print(pack_id, book, len(data))
    for pack_id in biur.PAGES:
        if not only or pack_id in only:
            print(pack_id)
            rows += biur.lock_rows(pack_id, build.CACHE)
    if not only or only - pack_ids:
        new, unknown = works.lock_rows(only - pack_ids if only else ())
        rows += new
        works.write_unknown(unknown, only - pack_ids if only else ())
    order = {pack[0]: i for i, pack in enumerate(PACKS)}

    def row_key(row):
        if works.is_row(row[0]):
            return (len(order), works.row_order(row))
        return (order[row[0]], biur.row_order(row[1]) if row[0] in biur.PAGES else (row[1], 0))
    rows.sort(key=row_key)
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
        count = len(blocks.read_text(os.path.join(directory, name)).removesuffix("\n").split("\n"))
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


ALIASES = {"pirkeiavot": "avot", "taanit": "taanit", "deot": "humandispositions"}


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


# A mark the edition's file leaves in the text, between two comments run together (">קש<" before "בכ"מ"), taken out.
STRAY_MARKS = {"rambam-maaseh-rokeach": ">קש<"}

# Packs whose books the app does not read are named as the build goes (none should be).
REPORT_SKIPPED = {"rambam-maaseh-rokeach", "rambam-kiryat-sefer", "rambam-steinsaltz-introductions"}


def introduction_versions(pack_id, files_of_pack):
    """An introductions file ({book: [paragraphs]}) as one version per book, so each builds like a book."""
    versions = []
    for (_, _), raw in files_of_pack:
        version = json.loads(raw)
        for book, paragraphs in version["text"].items():
            versions.append(((pack_id, book), {"license": version.get("license"), "text": paragraphs}))
    return versions


def biur_versions(pack_id, pages, files):
    """
    A Wikisource pack's chapter pages as one Sefaria-like version per book ({"license", "text": [chapter][segment]
    [comments]}), so they build like every other pack; and sources.txt in [files], naming every page and revision
    the pack was made from, for the licence's attribution.
    """
    corpus = biur.PAGES[pack_id][0]
    titles = biur.titles(pack_id)
    books, listing, letters = {}, [], {}
    for (_, name), raw in sorted(pages, key=lambda item: biur.row_order(item[0][1])):
        book, chapter = name.split("|")
        chapter = int(chapter)
        texts = {}
        comments = biur.page_comments(corpus, chapter, raw.decode("utf-8"), texts)
        if book not in letters:
            letters[book] = base_letters(corpus, book)
        if corpus == "tanakh":
            comments = renumbered(pack_id, book, chapter, comments, texts, letters[book])
        for key, group in comments.items():
            count_headwords(pack_id, corpus, group, letters[book].get(key if isinstance(key, tuple) else (chapter, key), ""))
        text = books.setdefault(book, [])
        for (in_chapter, number), group in sorted(
                ((key if isinstance(key, tuple) else (chapter, key)), group) for key, group in comments.items()):
            text += [[] for _ in range(in_chapter - len(text))]
            text[in_chapter - 1] += [[] for _ in range(number - len(text[in_chapter - 1]))]
            text[in_chapter - 1][number - 1] = text[in_chapter - 1][number - 1] + group
        listing.append(f"{titles[name]}\t{revision_urls[(pack_id, name)].replace('&action=raw', '')}")
    files["sources.txt"] = ("Hebrew Wikisource, CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0/). "
                            "Made from these pages, as of these revisions; each page's history names its authors.\n"
                            + "\n".join(listing) + "\n").encode()
    return [((pack_id, book.replace("_", " ")), {"license": "CC-BY-SA", "text": text}) for book, text in sorted(books.items())]


def base_letters(corpus, name):
    """{(chapter, segment): its letters} of a bundled book, to tell which segment a text is."""
    directory = os.path.join(build.OUT, corpus)
    lines = blocks.read_text(os.path.join(directory, name)).split("\n")
    sections, continues = {}, set()
    with open(os.path.join(directory, name + ".idx"), encoding="utf-8") as index:
        for entry in index:
            fields = entry.rstrip("\n").split("\t")
            if fields[0] == "S":
                sections[int(fields[2])] = int(fields[1])
            elif fields[0] in ("C", "N"):
                continues.add(int(fields[1]))
    found, chapter, number = {}, 0, 0
    for line, content in enumerate(lines):
        if line in sections:
            chapter, number = sections[line], 0
        if line not in continues:
            number += 1
        found[(chapter, number)] = found.get((chapter, number), "") + biur.letters_of(content)
    return found


# Per Wikisource pack: how many glosses have their words in the segment they are filed under, of how many.
HEADWORDS = {}


def count_headwords(pack_id, corpus, group, segment):
    """
    Counts [group]'s glosses ("<b>words</b> – …") whose words the segment has: all of them, in Nach; in the Mishnah,
    whose Kaufmann text spells many words without the vowel letters the page has, half of them, without ו, י, א, ה.
    A translation's glosses (after "תרגום:") are on the translation, and are not counted.
    """
    loose = lambda text: re.sub("[ויאה]", "", text)
    counts = HEADWORDS.setdefault(pack_id, [0, 0])
    for comment in group:
        if comment.startswith("תרגום:"):
            break
        match = re.match(r"<b>(.*?)</b> – ", comment)
        words = [biur.letters_of(word) for word in re.split(r"[\s־-]+", match.group(1))] if match else []
        words = [word for word in words if word]
        if not words:
            continue
        counts[1] += 1
        if corpus == "tanakh":
            counts[0] += "".join(words) in segment
        else:
            counts[0] += sum(loose(word) in loose(segment) for word in words) * 2 >= len(words)


# A Nach page numbers a few verses as other editions do (its I Samuel 23:29 is the bundled text's 24:1, so all of
# its chapter 24 is one verse behind). A verse whose text is plainly another verse's, in its chapter or the next
# or the one before, has its glosses filed there.
RENUMBERED = {}


def renumbered(pack_id, book, chapter, comments, texts, base):
    moved = {}
    for verse, group in comments.items():
        text = texts.get(verse, "")
        same = difflib.SequenceMatcher(None, text, base.get((chapter, verse), ""), autojunk=False).ratio()
        target = (chapter, verse)
        if text and same < 0.8:
            score, best = max((difflib.SequenceMatcher(None, text, letters, autojunk=False).ratio(), where)
                              for where, letters in base.items() if abs(where[0] - chapter) <= 1)
            if score >= 0.75 and score - same >= 0.15:
                target = best
                RENUMBERED.setdefault(pack_id, []).append(f"{book} {chapter}:{verse} → {best[0]}:{best[1]}")
        moved[target] = moved.get(target, []) + group
    return moved


def deterministic_zip(files):
    """A zip of {name: bytes} whose bytes depend only on its contents."""
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for name in sorted(files):
            info = zipfile.ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
            # A book's blocks are compressed already: stored as they are.
            method = zipfile.ZIP_STORED if name.endswith(".tb") else zipfile.ZIP_DEFLATED
            info.compress_type = method
            info.external_attr = 0o644 << 16
            archive.writestr(info, files[name], compress_type=method, compresslevel=9 if method == zipfile.ZIP_DEFLATED else None)
    return buffer.getvalue()


revision_urls = {}
# Each work's files ({name: bytes}), as built, before they are put in the app or in a corpus's download.
WORK_FILES = {}


def blocked_files(files):
    """A work's files with each book's <name>.txt as brotli blocks (<name>.tb, <name>.blk; see blocks.py)."""
    out = {}
    with concurrent.futures.ThreadPoolExecutor(os.cpu_count() or 4) as pool:
        for name, content in files.items():
            if name.endswith(".txt") and name[:-4] + ".idx" in files:
                packed, table = blocks.blocked(content, blocks.index_breaks(files[name[:-4] + ".idx"]), pool)
                out[name[:-4] + ".tb"] = packed
                out[name[:-4] + ".blk"] = table
            else:
                out[name] = content
    return out


def merge_works(manifest):
    """
    Folds each MERGES work into the one it adds books to: one commentary to the reader, whatever licences its books
    come under. Its NOTICE names both credits and licences; the commentary is non-commercial if any of its books is.
    """
    for part_id, into_id in MERGES.items():
        part = next((work for work in manifest if work["id"] == part_id), None)
        into = next((work for work in manifest if work["id"] == into_id), None)
        if part is None or into is None:
            continue
        shared = {name[:-4] for name in WORK_FILES[part_id] if name.endswith(".idx")} & {
            name[:-4] for name in WORK_FILES[into_id] if name.endswith(".idx")}
        mixed = set()
        for book in sorted(shared):
            # A book both versions have: the main version's comments, and the other's only where it has none (verses
            # or segments it leaves out), joined in the text's order.
            ours, theirs = book_entries(WORK_FILES[into_id], book), book_entries(WORK_FILES[part_id], book)
            covered = {address for address, _ in ours}
            added = [entry for entry in theirs if entry[0] not in covered]
            write_book(WORK_FILES[into_id], book, sorted(ours + added, key=lambda entry: address_key(entry[0])))
            if added:
                mixed.add(book.replace("_", " "))
            print(f"{part_id}: {book}: {len(ours)} comments of {into_id} kept, {len(added)} of its {len(theirs)} added "
                  f"where {into_id} has none")
        WORK_FILES[into_id].update({name: content for name, content in WORK_FILES[part_id].items()
                                    if name != "pack.txt" and name.rsplit(".", 1)[0] not in shared})
        into.setdefault("parts", []).append(part)
        into["books"] += part["books"] - len(shared)
        into["nonCommercial"] = into["nonCommercial"] or part["nonCommercial"]
        # Each book keeps its licence; a book both give comments to comes under both, where they differ.
        labels = dict(into["labels"])
        for book, label in part["labels"].items():
            if book not in labels or (book in mixed and labels[book] != label):
                labels[book] = (labels[book], label) if book in labels else label
        into["labels"] = labels
        manifest.remove(part)
        print(f"{part_id}: merged into {into_id}")


def notice(work):
    """A work's NOTICE.txt: who it is by, the edition, and the licence it is under (for each part merged into it)."""
    parts = [work] + work.get("parts", [])
    lines = [f"{work['nameEn']} / {work['nameHe']}"]
    for part in parts:
        english, hebrew, link = licence_lines(work["corpus"], part["labels"])
        lines += [part["credit"], part["creditHe"], f"Licence: {english}" + (f" ({link})" if link else ""),
                  f"רישיון: {hebrew}"]
    if work["nonCommercial"]:
        lines.append("For non-commercial use only.")
    return ("\n".join(lines) + "\n").encode()


def assemble(manifest):
    """
    Puts each work where the app gets it, by its tier (TIERS): a basic or margin one into the app's assets, a folder of
    its books as brotli blocks; every other one into a zip of its own (the same files), to download alone or with its
    corpus's simple or extended pack; and writes the manifest of them all.
    """
    split_works(manifest)
    merge_works(manifest)
    move_books(manifest)
    built = {work["id"] for work in manifest}
    for corpus, tiers in TIERS.items():
        for tier, chosen in tiers.items():
            missing = set(chosen) - built
            if missing:
                raise SystemExit(f"TIERS {corpus} {tier} names works that are not built: {', '.join(sorted(missing))}")
    tier_of = {work_id: tier for tiers in TIERS.values() for tier, chosen in tiers.items() for work_id in chosen}
    if os.path.isdir(BUILT_IN):
        shutil.rmtree(BUILT_IN)
    for stale in os.listdir(OUT):
        if stale.endswith(".zip"):
            os.remove(os.path.join(OUT, stale))
    for work in manifest:
        work["licence"], work["licenceHe"], work["licenceUrl"] = licence_lines(work["corpus"], work["labels"])
    for work in manifest:
        files = blocked_files(dict(WORK_FILES[work["id"]], **{"NOTICE.txt": notice(work)}))
        if notes_file(work["id"]):
            files["notes.tsv"] = notes_file(work["id"])
        work["tier"] = tier_of.get(work["id"], "extended")
        if work["tier"] in BUILT_IN_TIERS:
            os.makedirs(os.path.join(BUILT_IN, work["id"]), exist_ok=True)
            for name, content in files.items():
                with open(os.path.join(BUILT_IN, work["id"], name), "wb") as out:
                    out.write(content)
            work.update(file="", bytes=sum(len(content) for content in files.values()), sha256="")
        else:
            archive = deterministic_zip(files)
            work.update(file=f"{work['id']}.zip", bytes=len(archive), sha256=hashlib.sha256(archive).hexdigest())
            with open(os.path.join(OUT, work["file"]), "wb") as out:
                out.write(archive)
    for corpus in CORPUS_NAMES:
        for tier in TIER_NAMES:
            chosen = [work for work in manifest if work["corpus"] == corpus and work["tier"] == tier]
            print(f"{corpus} {tier}: {len(chosen)} commentaries, {sum(work['bytes'] for work in chosen) / 1e6:.1f} MB")
    columns = ["id", "corpus", "nameEn", "nameHe", "licence", "licenceHe", "licenceUrl", "nonCommercial", "tier", "file", "bytes",
               "sha256", "books", "credit", "creditHe", "kind"]
    cell = lambda value: str(value).lower() if isinstance(value, bool) else str(value)
    with open(MANIFEST, "w", encoding="utf-8", newline="\n") as out:
        out.write("# The commentaries (tools/learning-texts/commentary.py writes this file; do not edit).\n")
        out.write(f"#base\t{BASE_URL}\n")
        out.write("# " + "\t".join(columns) + "   (tier: basic and margin, built into the app; simple; extended)\n")
        for work in manifest:
            out.write("\t".join(cell(work[c]) for c in columns) + "\n")


def build_packs():
    every_row = sources.read_lock(LOCK)
    rows = [row for row in every_row if not works.is_row(row[0])]
    work_rows = [row for row in every_row if works.is_row(row[0])]
    revision_urls.update({(row[0], row[1]): row[2] for row in rows if row[0] in biur.PAGES})
    biur.prefetch(rows, build.CACHE)
    data = sources.download(rows, build.CACHE)
    os.makedirs(OUT, exist_ok=True)
    manifest, report = [], []
    bases = {corpus: base_books(corpus) for corpus in BASE_DEPTH}
    for pack in PACKS:
        pack_id, corpus, name_en, name_he, _, _, _, licences, (licence, licence_url), credit, credit_he, non_commercial = pack
        files = {"pack.txt": f"{pack_id}\n".encode()}
        totals = {"comments": 0, "groups": 0, "matched": 0, "books": 0, "unmatched": [], "excluded": []}
        licence_by_book = {}
        files_of_pack = sorted((key, value) for key, value in data.items() if key[0] == pack_id)
        if pack_id in biur.PAGES:
            files_of_pack = biur_versions(pack_id, files_of_pack, files)
        if pack_id in INTRODUCTIONS:
            files_of_pack = introduction_versions(pack_id, files_of_pack)
        for (row_pack, sefaria_book), raw in files_of_pack:
            version = raw if isinstance(raw, dict) else json.loads(raw)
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
                if pack_id in REPORT_SKIPPED:
                    print(f"  {pack_id}: no bundled book for {sefaria_book}")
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
            if pack_id in INTRODUCTIONS:
                # The whole text is the book's introduction, a paragraph a line; it belongs where a set of laws
                # begins, so only to a book of chapters and halachot.
                groups = {(): [clean_comment(c) for c in text if clean_comment(c)]}
            if pack_id in STRAY_MARKS:
                groups = {position: [re.sub(r"\s*" + re.escape(STRAY_MARKS[pack_id]) + r"\s*", " ", c).strip() for c in comments]
                          for position, comments in groups.items()}
            if pack_id in DASHED_HEADWORDS:
                groups = {position: [bold_headword(c) for c in comments] for position, comments in groups.items()}
            lines, index = [], []
            for position in sorted(groups):
                where = address(corpus, position) if depth > 1 else str(position[0] + 1)
                if pack_id in INTRODUCTIONS:
                    where = INTRODUCTION_ADDRESS
                totals["groups"] += 1
                totals["comments"] += len(groups[position])
                if where in addresses or (where == INTRODUCTION_ADDRESS and any(":" in a for a in addresses)):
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
        labels = book_labels((licence, licence_url), licence_by_book)
        archive = deterministic_zip(files)
        WORK_FILES[pack_id] = files
        manifest.append({
            "id": pack_id, "corpus": corpus, "nameEn": name_en, "nameHe": name_he, "credit": credit, "creditHe": credit_he,
            "labels": labels, "nonCommercial": non_commercial, "books": totals["books"],
            "kind": "introduction" if pack_id in INTRODUCTIONS else "commentary",
        })
        share = totals["matched"] / totals["groups"] if totals["groups"] else 0
        report.append((pack_id, totals, share, len(archive)))
        print(f"{pack_id}: {totals['books']} books, {totals['comments']} comments, "
              f"{share:.2%} of their segments in the base text, {len(archive) / 1e6:.1f} MB")
    work_report, left_out = build_works(work_rows, manifest)
    assemble(manifest)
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
        out.write("\nGlosses whose words are in the segment they are filed under (Wikisource packs; see count_headwords):\n\n")
        for pack_id, (found, total) in sorted(HEADWORDS.items()):
            out.write(f"- {pack_id}: {found / total:.2%} of {total}\n")
        out.write("\nVerses a Wikisource page numbers otherwise, filed under the bundled text's number (by their text):\n\n")
        for pack_id, moves in sorted(RENUMBERED.items()):
            out.write(f"- {pack_id} ({len(moves)}): " + "; ".join(moves) + "\n")
        write_works_report(out, work_rows, work_report, left_out)
        out.write("\nFirst misses per pack:\n\n")
        for pack_id, totals, share, size in report:
            if totals["unmatched"]:
                out.write(f"- {pack_id}: " + "; ".join(totals["unmatched"]) + "\n")


# Where the packs of works only on the Torah go: built, but not in the manifest until the reader shows the Torah.
TORAH_ONLY = "torah-only"

# A work's licence as the app shows it, by the field of the versions its books come in.
WORK_LICENCES = dict(LICENCE_LABELS, **{"Torat Emet": TORAT_EMET, works.UNSTATED: UNSTATED})


def build_works(work_rows, manifest):
    """
    Builds a pack of each work of commentary-works.tsv that places enough of its comments, adding it to [manifest];
    returns ([(pack id, report, zip size)], [(pack id, name, corpus, reason)] for those left out).
    """
    if not work_rows:
        return [], []
    # A stale zip of a pack no longer offered would look publishable.
    for stale in os.listdir(os.path.join(OUT, TORAH_ONLY)) if os.path.isdir(os.path.join(OUT, TORAH_ONLY)) else []:
        os.remove(os.path.join(OUT, TORAH_ONLY, stale))
    print("Placing the works' comments…")
    base = works.bases(work_rows)
    links = placement.read_links([works.cached_path(row) for row in work_rows if row[0] == works.LINKS_ROW],
                                 works.link_names(work_rows))
    report, left_out, torah_only = [], [], []
    gloss = works.glosses(WORK_FILES)
    for work in works.works():
        rows = [row for row in work_rows if row[0] == work["id"]]
        if not rows:
            reason = works.HELD.get(work["id"]) or (
                f"no book that {work['of']} lacks" if work["of"] else "no version with a licence field it may be taken under")
            left_out.append((work["id"], work["name_en"], work["corpus"], reason))
            continue
        files, totals = works.build_work(work, rows, base[work["corpus"]], links, clean_comment, gloss)
        if totals["excluded"]:
            left_out.append((work["id"], work["name_en"], work["corpus"], totals["excluded"]))
            print(f"  left out {work['id']}: {totals['excluded']}")
            continue
        labels = {book: WORK_LICENCES[field] for book, field in totals["licences"].items()}
        archive = deterministic_zip(files)
        file_name = f"{work['id']}.zip"
        if totals["torah_only"]:
            # Only on the Torah, which the reader does not show yet: built, kept apart, not offered.
            os.makedirs(os.path.join(OUT, TORAH_ONLY), exist_ok=True)
            with open(os.path.join(OUT, TORAH_ONLY, file_name), "wb") as out:
                out.write(archive)
            torah_only.append((work["id"], totals, len(archive)))
            continue
        WORK_FILES[work["id"]] = files
        manifest.append({
            "id": work["id"], "corpus": work["corpus"], "nameEn": work["name_en"], "nameHe": work["name_he"],
            "credit": totals["credit"], "creditHe": totals["credit_he"], "labels": labels,
            "nonCommercial": totals["non_commercial"], "books": totals["books"], "kind": "commentary",
        })
        report.append((work["id"], totals, len(archive)))
        print(f"{work['id']}: {totals['books']} books, {totals['comments']} comments, {totals['placed']:.2%} placed, "
              f"{len(archive) / 1e6:.2f} MB")
    return report + [(pack_id, dict(totals, torah_only_pack=True), size) for pack_id, totals, size in torah_only], left_out


def write_works_report(out, work_rows, report, left_out):
    if not report and not left_out:
        return
    out.write("\n## Works taken whole (commentary-works.tsv)\n\nEach comment is placed by its own address, by Sefaria's "
              "links, or by its headword (placement.py); a work goes in when at least "
              f"{works.MIN_PLACED:.0%} of its comments are placed. Torah books are placed on the Torah's text, which the "
              "reader does not have yet.\n\n")
    out.write("| Pack | Books | Torah books | Comments | Placed | By address | By link | By headword | On the amud | Headword check | Size |\n"
              "|---|---|---|---|---|---|---|---|---|---|---|\n")
    for pack_id, totals, size in report:
        how, n = totals["how"], totals["comments"] or 1
        if totals.get("torah_only_pack"):
            pack_id += " (Torah only: built into torah-only/, not offered yet)"
        right, tried = totals["dh"]
        check = f"{right / tried:.1%} of {tried}" if tried else "–"
        out.write(f"| {pack_id} | {totals['books']} | {totals['torah']} | {totals['comments']} | {totals['placed']:.2%} | "
                  f"{how['address'] / n:.1%} | {how['link'] / n:.1%} | {how['headword'] / n:.1%} | {how['amud'] / n:.1%} | {check} | "
                  f"{size / 1e6:.2f} MB |\n")
    out.write("\nWorks left out:\n\n")
    for pack_id, name, corpus, reason in left_out:
        out.write(f"- {pack_id} ({name}): {reason}\n")


if __name__ == "__main__":
    if sys.argv[1:2] == ["lock"]:
        unknown = set(sys.argv[2:]) - {pack[0] for pack in PACKS} - set(works.ids()) - {"works", works.LINKS_ROW}
        if unknown:
            raise SystemExit(f"No such pack: {', '.join(sorted(unknown))}")
        lock(set(sys.argv[2:]))
        build_packs()
    elif not sys.argv[1:]:
        build_packs()
    else:
        raise SystemExit(__doc__)
