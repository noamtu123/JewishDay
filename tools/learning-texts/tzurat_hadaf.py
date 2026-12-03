# SPDX-License-Identifier: GPL-3.0-or-later
"""The margins of the reader's experimental Vilna page view (tzurat hadaf), built from Sefaria's links.

    python3 -I tools/learning-texts/tzurat_hadaf.py        # rewrite app/src/main/assets/tzurat-hadaf/
    python3 -I tools/learning-texts/tzurat_hadaf.py lock   # re-pin Sefaria's table of contents, then rebuild

A printed Vilna page carries, around the Gemara and its two commentaries, an apparatus of references. Sefaria has three
of them as typed links from the Gemara's segments (its `links/` export, already pinned in commentary.lock.tsv):

- Ein Mishpat Ner Mitzvah: links of type "ein mishpat / ner mitsvah" or "ein mishpat" to the Mishneh Torah, the
  Sefer Mitzvot Gadol, the Tur and the Shulchan Arukh;
- Masoret HaShas: links of type "mesorat hashas" to the parallel passages (Bavli, Yerushalmi, Mishnah, Tosefta, the
  midrashim);
- Torah Or: the verses the segment quotes (links to a verse of Tanakh from the segment itself).

Each is written here in our own words, as a citation in the abbreviations a Vilna page uses ("מיי׳ פ״א מהל׳ קריאת שמע
הל׳ א"), one line per segment and kind. Nothing is taken from any printed page: only Sefaria's data. The Hebrew titles
come from Sefaria's table of contents (pinned in tzurat-hadaf.lock.tsv).

Per tractate, `<book>.tsv`: "address<TAB>kind<TAB>text", kind E (Ein Mishpat), M (Masoret HaShas) or T (Torah Or), in
the order of the amud's segments; an address without a segment ("10a") is a reference to the amud as a whole.
"""

import collections
import csv
import io
import json
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import build  # noqa: E402
import sources  # noqa: E402

HERE = os.path.dirname(os.path.abspath(__file__))
LOCK = os.path.join(HERE, "tzurat-hadaf.lock.tsv")
COMMENTARY_LOCK = os.path.join(HERE, "commentary.lock.tsv")
OUT = os.path.join(build.ROOT, "app", "src", "main", "assets", "tzurat-hadaf")
TOC_PATH = "table_of_contents.json"

# The Bavli's tractates (Sefaria's names) and the names their files go by (TextBook.assetName). Shekalim is the
# Yerushalmi's text on Sefaria, with links of its own, and Kinnim and Middot have no Gemara: none has a page here.
BAVLI = [
    "Berakhot", "Shabbat", "Eruvin", "Pesachim", "Yoma", "Sukkah", "Beitzah", "Rosh Hashanah", "Taanit", "Megillah",
    "Moed Katan", "Chagigah", "Yevamot", "Ketubot", "Nedarim", "Nazir", "Sotah", "Gittin", "Kiddushin", "Bava Kamma",
    "Bava Metzia", "Bava Batra", "Sanhedrin", "Makkot", "Shevuot", "Avodah Zarah", "Horayot", "Zevachim", "Menachot",
    "Chullin", "Bekhorot", "Arakhin", "Temurah", "Keritot", "Meilah", "Tamid", "Niddah",
]
BAVLI_HE = dict(zip(BAVLI, [
    "ברכות", "שבת", "עירובין", "פסחים", "יומא", "סוכה", "ביצה", "ראש השנה", "תענית", "מגילה", "מועד קטן", "חגיגה",
    "יבמות", "כתובות", "נדרים", "נזיר", "סוטה", "גיטין", "קידושין", "בבא קמא", "בבא מציעא", "בבא בתרא", "סנהדרין",
    "מכות", "שבועות", "עבודה זרה", "הוריות", "זבחים", "מנחות", "חולין", "בכורות", "ערכין", "תמורה", "כריתות", "מעילה",
    "תמיד", "נדה",
]))
# How a Vilna page shortens the Bavli's longer names.
BAVLI_SHORT = {"ראש השנה": "ר״ה", "מועד קטן": "מו״ק", "בבא קמא": "ב״ק", "בבא מציעא": "ב״מ", "בבא בתרא": "ב״ב",
               "עבודה זרה": "ע״ז"}

TANAKH = {
    "Genesis": "בראשית", "Exodus": "שמות", "Leviticus": "ויקרא", "Numbers": "במדבר", "Deuteronomy": "דברים",
    "Joshua": "יהושע", "Judges": "שופטים", "I Samuel": "שמואל א", "II Samuel": "שמואל ב", "I Kings": "מלכים א",
    "II Kings": "מלכים ב", "Isaiah": "ישעיהו", "Jeremiah": "ירמיהו", "Ezekiel": "יחזקאל", "Hosea": "הושע", "Joel": "יואל",
    "Amos": "עמוס", "Obadiah": "עובדיה", "Jonah": "יונה", "Micah": "מיכה", "Nahum": "נחום", "Habakkuk": "חבקוק",
    "Zephaniah": "צפניה", "Haggai": "חגי", "Zechariah": "זכריה", "Malachi": "מלאכי", "Psalms": "תהלים",
    "Proverbs": "משלי", "Job": "איוב", "Song of Songs": "שיר השירים", "Ruth": "רות", "Lamentations": "איכה",
    "Ecclesiastes": "קהלת", "Esther": "אסתר", "Daniel": "דניאל", "Ezra": "עזרא", "Nehemiah": "נחמיה",
    "I Chronicles": "דברי הימים א", "II Chronicles": "דברי הימים ב",
}

# The four parts of the Tur and the Shulchan Arukh, as Sefaria spells them, and their Vilna abbreviations.
PARTS = [("Orach Chayim", "או״ח"), ("Yoreh De", "יו״ד"), ("Even HaEzer", "אה״ע"), ("Choshen Mishpat", "חו״מ")]

EIN_MISHPAT = {"ein mishpat / ner mitsvah", "ein mishpat"}
MASORET = "mesorat hashas"
# Kinds of link from a segment to a verse it quotes (Sefaria's own typing is uneven: most quotations carry no type).
QUOTATION = {"", "quotation", "quotation_auto_tanakh", "quotation_auto"}

BAVLI_REF = re.compile(r"^(%s) (\d+)([ab])(?::(\d+))?(?:-[\d:ab]+)?$" % "|".join(re.escape(b) for b in BAVLI))
VERSE = re.compile(r"^(%s) (\d+):(\d+)(?:-[\d:]+)?$" % "|".join(re.escape(b) for b in TANAKH))
MISHNEH_TORAH = re.compile(r"^Mishneh Torah, (.+) (\d+):(\d+)(?:-[\d:]+)?$")
SMAG = re.compile(r"^Sefer Mitzvot Gadol, (Positive|Negative|Rabbinic) Commandments(?:,[^0-9]*)? (\d+)")
TUR = re.compile(r"^Tur, (.+?) (\d+)(?::\d+)?(?:-[\d:]+)?$")
SHULCHAN_ARUKH = re.compile(r"^Shulchan Arukh, (.+?) (\d+):(\d+)(?:-[\d:]+)?$")
NUMBERED = re.compile(r"^(.+?) (\d+)(?::(\d+))?(?::\d+)*(?:-[\d:]+)?$")


def he(n):
    return sources.hebrew_number(int(n))


def gershayim(word):
    """An abbreviation as Hebrew writes it: ״ before its last letter, or ׳ after a single one ("פ״א", "פי״ב")."""
    return word[:-1] + "״" + word[-1] if len(word) > 1 else word + "׳"


def amud_mark(daf, amud):
    """"נא." for 51a and "נא:" for 51b, as a Vilna page cites a daf."""
    return he(daf) + ("." if amud == "a" else ":")


def lock():
    url = sources.SEFARIA_FILES + TOC_PATH
    data = sources.fetch(url)
    with open(LOCK, "w", encoding="utf-8", newline="\n") as out:
        out.write("# collection\tname\turl\tbytes\tsha256\n")
        out.write("\t".join(["sefaria-toc", "toc", url, str(len(data)), sources.sha256(data)]) + "\n")


def hebrew_titles(toc):
    titles = {}

    def walk(node):
        if isinstance(node, list):
            for child in node:
                walk(child)
        elif isinstance(node, dict):
            if "title" in node and "heTitle" in node:
                titles[node["title"]] = node["heTitle"]
            walk(node.get("contents", []))

    walk(toc)
    return titles


def part(name):
    for english, hebrew in PARTS:
        if name.startswith(english):
            return hebrew
    return None


def ein_mishpat(targets, titles):
    """One segment's Ein Mishpat entry: the Rambam, the Smag, then the Tur and Shulchan Arukh, as a Vilna page lists them."""
    rambam = collections.OrderedDict()  # (hilchot, perek) -> [halachot]
    smag = []
    tur = collections.OrderedDict()  # (part, siman) -> True: the Tur's simanim
    shulchan_arukh = collections.OrderedDict()  # (part, siman) -> [se'ifim]
    for target in targets:
        if m := MISHNEH_TORAH.match(target):
            title = titles.get(f"Mishneh Torah, {m.group(1)}")
            if not title:
                continue
            hilchot = title.removeprefix("משנה תורה, ").removeprefix("הלכות ")
            halachot = rambam.setdefault((hilchot, int(m.group(2))), [])
            if int(m.group(3)) not in halachot:
                halachot.append(int(m.group(3)))
        elif m := SMAG.match(target):
            kind = {"Positive": "עשין", "Negative": "לאוין", "Rabbinic": "עשין דרבנן"}[m.group(1)]
            entry = f"{kind} {he(m.group(2))}"
            if entry not in smag:
                smag.append(entry)
        elif m := SHULCHAN_ARUKH.match(target):
            if section := part(m.group(1)):
                seifim = shulchan_arukh.setdefault((section, int(m.group(2))), [])
                if int(m.group(3)) not in seifim:
                    seifim.append(int(m.group(3)))
        elif m := TUR.match(target):
            if section := part(m.group(1)):
                tur[(section, int(m.group(2)))] = True
    parts = []
    for (hilchot, perek), halachot in rambam.items():
        numbers = " ".join(he(h) for h in sorted(halachot))
        parts.append(f"מיי׳ {gershayim('פ' + he(perek))} מהל׳ {hilchot} הל׳ {numbers}")
    if smag:
        parts.append("סמג " + " ".join(smag))
    for (section, siman), seifim in shulchan_arukh.items():
        numbers = " ".join(he(s) for s in sorted(seifim))
        book = "טוש״ע" if (section, siman) in tur else "שו״ע"
        parts.append(f"{book} {section} סי׳ {he(siman)} סעי׳ {numbers}")
    tur_only = collections.OrderedDict()  # part -> simanim the Shulchan Arukh's entries do not already name
    for (section, siman) in tur:
        if (section, siman) not in shulchan_arukh:
            tur_only.setdefault(section, []).append(siman)
    for section, simanim in tur_only.items():
        parts.append(f"טור {section} סי׳ " + " ".join(he(s) for s in sorted(simanim)))
    return ", ".join(parts)


def masoret(targets, titles):
    """One segment's Masoret HaShas entry: the parallel passages, each tractate once with its dafim."""
    bavli = collections.OrderedDict()  # tractate -> [marks]
    others = []
    for target in targets:
        if m := BAVLI_REF.match(target):
            name = BAVLI_HE[m.group(1)]
            name = BAVLI_SHORT.get(name, name)
            mark = amud_mark(m.group(2), m.group(3))
            marks = bavli.setdefault(name, [])
            if mark not in marks:
                marks.append(mark)
            continue
        m = NUMBERED.match(target)
        if not m:
            continue
        book = m.group(1)
        title = titles.get(book)
        if title is None:
            continue
        chapter = he(m.group(2))
        if book.startswith("Jerusalem Talmud "):
            entry = f"ירושלמי {title.removeprefix('תלמוד ירושלמי ')} {gershayim('פ' + chapter)}"
        elif book.startswith("Mishnah "):
            entry = f"{title.removeprefix('משנה ')} {gershayim('פ' + chapter)}" + (f" {gershayim('מ' + he(m.group(3)))}" if m.group(3) else "")
            entry = "משנה " + entry
        elif book.startswith("Tosefta "):
            entry = f"{re.sub(r' [(].*[)]$', '', title)} {gershayim('פ' + chapter)}"
        else:
            entry = f"{re.sub(r' [(].*[)]$', '', title)} {chapter}"
        if entry not in others:
            others.append(entry)
    parts = [f"{name} {' '.join(marks)}" for name, marks in bavli.items()] + others
    return ", ".join(parts)


def torah_or(targets):
    verses = []
    for target in targets:
        if m := VERSE.match(target):
            verse = f"{TANAKH[m.group(1)]} {he(m.group(2))}, {he(m.group(3))}"
            if verse not in verses:
                verses.append(verse)
    return "; ".join(verses)


def segment_key(address):
    """Sort key of "12a:5" or "12a" (a reference to the whole amud goes after its segments)."""
    m = re.match(r"(\d+)([ab])(?::(\d+))?$", address)
    return int(m.group(1)), m.group(2), int(m.group(3)) if m.group(3) else 10**6


def main():
    if sys.argv[1:] == ["lock"]:
        lock()
    elif sys.argv[1:]:
        raise SystemExit(__doc__)
    link_rows = [row for row in sources.read_lock(COMMENTARY_LOCK) if row[0] == "sefaria-links"]
    toc_rows = sources.read_lock(LOCK)
    data = sources.download(link_rows + toc_rows, build.CACHE)
    titles = hebrew_titles(json.loads(data[("sefaria-toc", "toc")]))

    # (tractate, address, kind) -> targets, in the links' order.
    found = collections.defaultdict(list)
    for (collection, name), content in sorted(data.items()):
        if collection != "sefaria-links":
            continue
        for row in csv.reader(io.StringIO(content.decode("utf-8"))):
            if len(row) < 7 or row[0] == "Citation 1":
                continue
            kind = row[2]
            for here, there in ((row[0], row[1]), (row[1], row[0])):
                m = BAVLI_REF.match(here)
                if not m:
                    continue
                address = f"{m.group(2)}{m.group(3)}" + (f":{m.group(4)}" if m.group(4) else "")
                if kind in EIN_MISHPAT and m.group(4):
                    found[(m.group(1), address, "E")].append(there)
                elif kind == MASORET:
                    found[(m.group(1), address, "M")].append(there)
                elif kind in QUOTATION and m.group(4) and VERSE.match(there):
                    found[(m.group(1), address, "T")].append(there)

    os.makedirs(OUT, exist_ok=True)
    for old in os.listdir(OUT):
        os.remove(os.path.join(OUT, old))
    counts = collections.Counter()
    for tractate in BAVLI:
        lines = []
        keys = sorted((k for k in found if k[0] == tractate), key=lambda k: (segment_key(k[1]), "EMT".index(k[2])))
        for _, address, kind in keys:
            targets = found[(tractate, address, kind)]
            text = {"E": lambda: ein_mishpat(targets, titles), "M": lambda: masoret(targets, titles),
                    "T": lambda: torah_or(targets)}[kind]()
            if text:
                lines.append(f"{address}\t{kind}\t{text}")
                counts[kind] += 1
        file_name = tractate.replace(" ", "_").replace("'", "") + ".tsv"
        with open(os.path.join(OUT, file_name), "w", encoding="utf-8", newline="\n") as out:
            out.write("\n".join(lines) + "\n")
    print("entries:", dict(counts))


if __name__ == "__main__":
    main()
