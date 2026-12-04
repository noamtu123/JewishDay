# SPDX-License-Identifier: GPL-3.0-or-later
"""The Gemara in the Vilna print's own wording, for the experimental page view (tzurat hadaf) only.

    python3 -I tools/learning-texts/vilna_wording.py   # writes build/page-texts/*.zip and the page view's manifest

The reader's Bavli is the William Davidson text, which spells out the abbreviations every printed Gemara keeps (א״ר, ר׳,
אח״כ, וכו׳) and is punctuated as a translation is: set as a page, it does not read as a Gemara. Hebrew Wikisource's
Talmud Bavli (CC BY-SA, by way of Sefaria's export, already pinned in sources.lock.tsv for its מתני׳/גמ׳ markers) is the
printed wording, abbreviations and all, segment for segment as the Davidson text (build.py checks the two line up).

What is changed: the markup (as build.py cleans the Bavli), the verse references Wikisource adds in brackets
("(דברים יא, טו)"), which the print gives in its Torah Or margin, not in the text, and the ASCII geresh and gershayim,
which become the Hebrew marks.

A tractate is a download of its own (`vilna-<tractate>.zip`, in the commentary packs' format: its text as brotli blocks
with an .idx of one segment per line), listed in `app/src/main/assets/tzurat-hadaf/vilna-wording.tsv` (the commentary
manifest's columns, all of them: the app refuses a row short of one). The page view fetches the tractate it shows; where it has none, it sets today's text. Publishing:
upload the zips to the release the manifest's #base names, with the commentary packs.
"""

import collections
import json
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import blocks  # noqa: E402
import build  # noqa: E402
import commentary  # noqa: E402
import sources  # noqa: E402

OUT = os.path.join(build.ROOT, "build", "page-texts")
MANIFEST = os.path.join(build.ROOT, "app", "src", "main", "assets", "tzurat-hadaf", "vilna-wording.tsv")
BASE = "https://github.com/noamtu123/JewishDay/releases/download/texts-3/"

LICENCE, LICENCE_URL = "CC BY-SA 4.0", "https://creativecommons.org/licenses/by-sa/4.0/"
# The licence as the Hebrew screens word it (the manifest's licenceHe): a CC licence is named the same in both.
LICENCE_HE = LICENCE
CREDIT = "Hebrew Wikisource, Talmud Bavli (Vilna wording), adapted: markup, bracketed verse references and quote marks. Via Sefaria."
CREDIT_HE = "ויקיטקסט העברית, תלמוד בבלי (נוסח וילנא), בעיבוד: סימון, ציוני פסוקים בסוגריים ומירכאות. דרך ספריא."

HEBREW = "\u05d0-\u05ea"
# A verse reference: a book of Tanakh (or "שם", ibid.), then chapter and verse ("(דברים יא, טו)", "(ש״א ב, ב)",
# "(בראשית א:כז)", "(שם, ה)"). A bracket of Vilna's own (a word it marks as a variant: "(לא)", "(אמר רב)") has no book
# name, so it stays. `survey` lists what is left in brackets; on the pinned files, every removed reference has a
# Hebrew numeral for its chapter and verse but one, "(ויקרא הכ, ו)", Wikisource's own slip.
BOOKS = ("בראשית", "שמות", "ויקרא", "במדבר", "דברים", "יהושע", "שופטים", "שמואל א", "שמואל ב", "מלכים א", "מלכים ב",
         "ישעיהו", "ישעיה", "ירמיהו", "ירמיה", "יחזקאל", "הושע", "יואל", "עמוס", "עובדיה", "יונה", "מיכה", "נחום", "חבקוק",
         "צפניה", "חגי", "זכריה", "מלאכי", "תהלים", "תהילים", "משלי", "איוב", "שיר השירים", "רות", "איכה", "קהלת", "אסתר",
         "דניאל", "עזרא", "נחמיה", "דברי הימים א", "דברי הימים ב", "ב דברי הימים", "בן סירא",
         "ש\"א", "ש\"ב", "ש״א", "ש״ב", "מ\"א", "מ\"ב", "מ״א", "מ״ב", "דה\"א", "דה\"ב", "דה״א", "דה״ב")
NUM = r"[א-ת'\"׳״]{1,6}(?:-[א-ת'\"׳״]{1,6})?"
BOOK = "|".join(sorted(map(re.escape, BOOKS), key=len, reverse=True))
VERSE = re.compile(rf"\s*\( ?(?:(?:{BOOK}|משנה [א-ת]+(?: [א-ת]+)?) (?:שם,? )?|שם,? ?)(?:{NUM}(?:, ?|:| |\\){NUM}|{NUM})? ?\)|\s*\(שם\)")


def pack_id(name):
    return "vilna-" + build.asset_name(name).lower().replace("_", "-")


def clean(segment):
    text = build.bold_markers(build.clean_talmud(segment))
    text = VERSE.sub("", text)
    text = re.sub(rf"(?<=[{HEBREW}])\"(?=[{HEBREW}])", "״", text)
    text = re.sub(rf"(?<=[{HEBREW}])'", "׳", text)
    return re.sub(r"\s+", " ", text).strip()


def tractate_files(name, data):
    """A tractate's pack: its segments, one per line, under their addresses ("2a:3")."""
    rows = []
    for position, segments in enumerate(json.loads(data)["text"]):
        for number, segment in enumerate(segments, start=1):
            text = clean(segment)
            if text:
                rows.append((f"{build.amud(position)}:{number}", text))
    files = {"pack.txt": (pack_id(name) + "\n").encode(),
             "NOTICE.txt": (f"Talmud Bavli, Vilna wording / תלמוד בבלי, נוסח וילנא: {name}\n{CREDIT}\n{CREDIT_HE}\n"
                            f"Licence: {LICENCE} ({LICENCE_URL})\n").encode()}
    commentary.write_book(files, build.asset_name(name), rows)
    return commentary.blocked_files(files), len(rows)


def survey(files):
    """What else the text puts in brackets, to check nothing but verse references is taken out."""
    kept = collections.Counter()
    for (collection, _), data in files.items():
        if collection != "bavli":
            continue
        for segments in json.loads(data)["text"]:
            for segment in segments:
                for match in re.findall(r"\([^()]*\)", VERSE.sub("", build.clean_talmud(segment))):
                    kept[match[:40]] += 1
    return kept


def main():
    blocks.check_encoder()
    rows = [row for row in sources.read_lock(build.LOCK) if row[0] == "bavli"]
    files = sources.download(rows, build.CACHE)
    if sys.argv[1:] == ["survey"]:
        for text, count in survey(files).most_common(80):
            print(count, text)
        return
    os.makedirs(OUT, exist_ok=True)
    manifest = ["# The page view's Gemara in the Vilna wording (tools/learning-texts/vilna_wording.py writes this file; do not edit).",
                f"#base\t{BASE}",
                "# id\tcorpus\tnameEn\tnameHe\tlicence\tlicenceHe\tlicenceUrl\tnonCommercial\ttier\tfile\tbytes\tsha256\tbooks\tcredit\tcreditHe\tkind"]
    total = 0
    for (_, name), data in sorted(files.items()):
        packed, segments = tractate_files(name, data)
        archive = commentary.deterministic_zip(packed)
        file = pack_id(name) + ".zip"
        with open(os.path.join(OUT, file), "wb") as out:
            out.write(archive)
        total += len(archive)
        manifest.append("\t".join([pack_id(name), "bavli", f"Vilna wording: {name}", "נוסח וילנא", LICENCE, LICENCE_HE, LICENCE_URL, "false",
                                   "extended", file, str(len(archive)), sources.sha256(archive), "1", CREDIT, CREDIT_HE, "commentary"]))
        print(f"{name}: {segments} segments, {len(archive)} bytes")
    with open(MANIFEST, "w", encoding="utf-8", newline="\n") as out:
        out.write("\n".join(manifest) + "\n")
    print(f"{len(manifest) - 3} tractates, {total} bytes in all")


if __name__ == "__main__":
    main()
