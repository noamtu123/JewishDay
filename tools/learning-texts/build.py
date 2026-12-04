# SPDX-License-Identifier: GPL-3.0-or-later
"""Builds the reader's bundled base texts into app/src/main/assets/texts. See README.md beside this file.

    python3 -I tools/learning-texts/build.py          # download what sources.lock.tsv pins, write the assets
    python3 -I tools/learning-texts/build.py lock     # re-pin to the editions' current files (then rebuild)

Every book becomes two files:
  <name>.txt  one segment per line, UTF-8; nikud and teamim kept; the only markup is <b>…</b>
  <name>.idx  tab-separated, one entry per line:
                S <key> <line> [<title>]   a section (amud, chapter, chapter:halacha, siman) starts at <line>
                P <page> <line>            a Vilna page starts at <line> (Yerushalmi only)
                C <line>                   <line> continues the segment above it (a segment cut at a page)
                N <line>                   <line> is a footnote to the segment above it (Shemirat HaLashon)
                H <line> <name>            the perek named <name> starts at <line>
                O <line> <address>         <line>'s segment is <address> in the Yerushalmi (Bavli Shekalim)
A segment's address is its section's key, a colon and its number in the section ("2a:5", "3:12"; just "84"
in a book with a single unnamed section), the way Sefaria numbers it, so commentary can be attached later.
Lines are 0-based. An empty line is a segment the edition leaves empty, kept so the numbering holds.
"""

import concurrent.futures
import html
import json
import os
import re
import shutil
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import blocks  # noqa: E402
import sources  # noqa: E402

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
LOCK = os.path.join(HERE, "sources.lock.tsv")
CACHE = os.path.join(ROOT, "build", "learning-texts-cache")
OUT = os.path.join(ROOT, "app", "src", "main", "assets", "texts")
SCHEDULE_DATA = os.path.join(ROOT, "core", "src", "main", "kotlin", "com", "noamtu", "jewishday", "core", "model",
                             "LearningScheduleData.kt")

# Dafim per Yerushalmi tractate in the Vilna edition, as KosherJava's YerushalmiYomiCalculator counts them.
YERUSHALMI_DAFIM = {
    "Berakhot": 68, "Peah": 37, "Demai": 34, "Kilayim": 44, "Sheviit": 31, "Terumot": 59, "Maasrot": 26,
    "Maaser Sheni": 33, "Challah": 28, "Orlah": 20, "Bikkurim": 13, "Shabbat": 92, "Eruvin": 65, "Pesachim": 71,
    "Beitzah": 22, "Rosh Hashanah": 22, "Yoma": 42, "Sukkah": 26, "Taanit": 26, "Shekalim": 33, "Megillah": 34,
    "Chagigah": 22, "Moed Katan": 19, "Yevamot": 85, "Ketubot": 72, "Sotah": 47, "Nedarim": 40, "Nazir": 47,
    "Gittin": 54, "Kiddushin": 48, "Bava Kamma": 44, "Bava Metzia": 37, "Bava Batra": 34, "Shevuot": 44,
    "Makkot": 9, "Sanhedrin": 57, "Avodah Zarah": 37, "Horayot": 19, "Niddah": 13,
}

# Dafim the edition never marks: Niddah breaks off in chapter 4, and its last page (13a) is not marked, so
# daf 12 runs to the end of the text and daf 13 has no text of its own.
YERUSHALMI_UNMARKED = {("Niddah", 13)}


def asset_name(name):
    return name.replace(" ", "_").replace("'", "")


# ---- Cleaning ----

BOLD_OPEN, BOLD_CLOSE = "\x01", "\x02"


def finish(text):
    """Entities decoded, whitespace collapsed, and bold back as <b>…</b> with empty or split runs merged."""
    text = re.sub(r"<[^>]*>", "", text)
    text = html.unescape(text)
    text = re.sub("[\\s\u00a0\u2009]+", " ", text).strip()
    # Nested bold (<big><strong>…) is one run; an unclosed run ends with the segment.
    flat, depth = [], 0
    for char in text:
        if char == BOLD_OPEN:
            depth += 1
            if depth > 1:
                continue
        elif char == BOLD_CLOSE:
            if depth == 0:
                continue
            depth -= 1
            if depth > 0:
                continue
        flat.append(char)
    text = "".join(flat) + (BOLD_CLOSE if depth else "")
    text = text.replace(BOLD_CLOSE + BOLD_OPEN, "").replace(BOLD_CLOSE + " " + BOLD_OPEN, " ")
    text = re.sub(BOLD_OPEN + r"(\s*)" + BOLD_CLOSE, r"\1", text)
    text = text.replace(BOLD_OPEN, "<b>").replace(BOLD_CLOSE, "</b>")
    return text.strip()


def bold_marks(text, tags):
    for tag in tags:
        text = re.sub(rf"<{tag}\b[^>]*>", BOLD_OPEN, text)
        text = text.replace(f"</{tag}>", BOLD_CLOSE)
    return text


def clean_talmud(text):
    text = re.sub(r"<img\b[^>]*>", "", text)
    text = re.sub(r"<i data-commentator=[^>]*>.*?</i>", "", text)
    text = re.sub(r"<sup class=\"footnote-marker\">.*?</sup><i class=\"footnote\">.*?</i>", "", text)
    text = re.sub(r"<br\s*/?>", " ", text)
    # <big><strong>מאימתי</strong></big>: the opening word, or the "משנה:"/"הלכה:" label.
    return finish(bold_marks(text, ("strong", "b", "big")))


def clean_mishnah(text):
    text = re.sub(r"<small>[^<]*</small>", "", text)  # the mishnah's own number
    text = text.replace("&lt;", "\x03").replace("&gt;", "\x04")
    return finish(text).replace("\x03", "<").replace("\x04", ">")


def clean_rambam(text):
    text = re.sub(r"<br\s*/?>", " ", text)
    return finish(bold_marks(text, ("b", "strong")))


def clean_tanakh(text):
    text = re.sub(r"<span class=\"mam-spi-(pe|samekh)\">[^<]*</span>", "", text)  # {פ} {ס}
    text = re.sub(r"<sup class=\"footnote-marker\">.*?</sup><i class=\"footnote\">.*?</i>", "", text)
    text = re.sub(r"<br\s*/?>", " ", text)
    # The only bold here is the paseq (׀); every other tag (ketiv/qere, large and small letters) just goes.
    return finish(text)


# ---- Wikisource (the Rambam fill-ins) ----

def expand_links(text):
    text = re.sub(r"\[\[(קטגוריה|תמונה|קובץ):(?:[^\[\]]|\[\[[^\]]*\]\])*\]\]", "", text)
    text = re.sub(r"\[\[([^\]|]*)\|([^\]]*)\]\]", r"\2", text)
    return re.sub(r"\[\[([^\]]*)\]\]", r"\1", text)


def clean_wikitext(text):
    text = re.sub(r"<!--.*?-->", "", text, flags=re.S)
    text = re.sub(r"<br\s*/?>", " ", text)
    text = re.sub(r"'''(.*?)'''", BOLD_OPEN + r"\1" + BOLD_CLOSE, text)
    text = text.replace("''", "")
    return finish(text)


def hebrew_value(letters):
    values = {"א": 1, "ב": 2, "ג": 3, "ד": 4, "ה": 5, "ו": 6, "ז": 7, "ח": 8, "ט": 9, "י": 10, "כ": 20, "ל": 30,
              "מ": 40, "נ": 50, "ס": 60, "ע": 70, "פ": 80, "צ": 90, "ק": 100, "ר": 200, "ש": 300, "ת": 400}
    return sum(values.get(letter, 0) for letter in letters)


# ---- Books ----

class Book:
    def __init__(self):
        self.lines = []
        self.index = []

    def section(self, key, title=None):
        entry = ["S", key, str(len(self.lines))]
        if title:
            entry.append(title)
        self.index.append(entry)

    def perek(self, line, name):
        self.index.append(["H", str(line), name])

    def page(self, page):
        self.index.append(["P", page, str(len(self.lines))])

    def line(self, text, continues=False, note=False):
        if "\n" in text or "\t" in text:
            raise SystemExit("A segment holds a line break")
        if continues:
            self.index.append(["C", str(len(self.lines))])
        if note:
            self.index.append(["N", str(len(self.lines))])
        self.lines.append(text)

    def write(self, directory, name):
        os.makedirs(directory, exist_ok=True)
        with open(os.path.join(directory, asset_name(name) + ".txt"), "w", encoding="utf-8", newline="\n") as out:
            out.write("\n".join(self.lines) + "\n")
        with open(os.path.join(directory, asset_name(name) + ".idx"), "w", encoding="utf-8", newline="\n") as out:
            out.write("".join("\t".join(entry) + "\n" for entry in self.index))


def amud(index):
    return f"{index // 2 + 1}{'ab'[index % 2]}"


# The Gemara's own markers, bold wherever the edition leaves them plain.
GEMARA_MARKER = re.compile(r"(?<![^\s>])(מתני['׳]|גמ['׳])(?=[\s:.]|$)")


def bold_markers(line):
    return GEMARA_MARKER.sub(lambda m: m.group(1) if line[max(0, m.start() - 3):m.start()] == "<b>" else f"<b>{m.group(1)}</b>", line)


MARKER_START = re.compile(r"^(?:<b>)?(מתני['׳]|גמ['׳])(?:</b>)?\s")


def bavli_book(data, index, vocalized):
    """
    The William Davidson vocalized text, amud by amud and segment by segment as Sefaria numbers them,
    with the מתני׳ / גמ׳ markers that edition leaves out taken from the Wikisource text, which lines up with it
    segment for segment (checked here).
    """
    plain = json.loads(data)["text"]
    pointed = json.loads(vocalized)["text"]
    if [len(amud_segments) for amud_segments in plain] != [len(amud_segments) for amud_segments in pointed]:
        raise SystemExit("Bavli: the vocalized edition does not line up with Wikisource")
    book = Book()
    lines_of = {}
    for position, segments in enumerate(pointed):
        if not segments:
            continue
        book.section(amud(position))
        for number, segment in enumerate(segments, start=1):
            lines_of[f"{amud(position)}:{number}"] = len(book.lines)
            text = clean_talmud(segment) or bold_markers(clean_talmud(plain[position][number - 1]))
            marker = MARKER_START.match(bold_markers(clean_talmud(plain[position][number - 1])))
            if marker and not MARKER_START.match(text):
                text = f"<b>{marker.group(1)}</b> {text}"
            book.line(text)
    for node in json.loads(index)["alts"]["Chapters"]["nodes"]:
        start = node["wholeRef"].rsplit(" ", 1)[1].split("-")[0]
        if start not in lines_of:
            raise SystemExit(f"Bavli perek {node['heTitle']} starts at {start}, not in the text")
        book.perek(lines_of[start], node["heTitle"].strip())
    return book


def perek_names(index, table):
    """The tractate's perek names in order, from its index's [table] of contents."""
    # Some indexes name them "פרק א"; the reader adds "פרק" itself.
    return [re.sub(r"^פרק\s+", "", node["heTitle"].strip()) for node in json.loads(index)["alts"][table]["nodes"]]


VILNA_PAGE = re.compile(r"<i data-overlay=\"Vilna Pages\" data-value=\"(\d+[ab])\"></i>")


def visible_letters(text):
    return len(re.findall(r"[א-ת]", re.sub(r"<[^>]*>", "", text)))


def yerushalmi_book(name, data, index):
    """Chapter:halacha sections, each segment cut where a Vilna page begins inside it."""
    book = Book()
    pages = []

    def start_page(page, line):
        # Peah marks 15a twice; the second mark is dropped. (An unmarked amud, like Demai 6b, is simply absent.)
        if page in pages:
            return
        pages.append(page)
        book.index.append(["P", page, str(line)])

    names = perek_names(index, "Vilna")
    for chapter, halachot in enumerate(json.loads(data)["text"], start=1):
        if chapter <= len(names):
            book.perek(len(book.lines), names[chapter - 1])
        for halacha, segments in enumerate(halachot, start=1):
            book.section(f"{chapter}:{halacha}")
            for segment in segments:
                pieces = VILNA_PAGE.split(segment)  # text, page, text, page, text…
                text, first, next_line_pages = pieces[0], True, []
                for page, after in zip(pieces[1::2], pieces[2::2]):
                    if first and visible_letters(text) < 10:
                        # The page begins with the segment (perhaps after its "משנה:" label).
                        start_page(page, len(book.lines))
                        text += after
                    elif visible_letters(after) < 10:
                        # The page begins just after the segment: on the next line.
                        next_line_pages.append(page)
                        text += after
                    else:
                        book.line(clean_talmud(text), continues=not first)
                        first = False
                        start_page(page, len(book.lines))
                        text = after
                book.line(clean_talmud(text), continues=not first)
                for page in next_line_pages:
                    start_page(page, len(book.lines))
    # Whatever comes before the tractate's first page mark belongs to its first page.
    first_page = next(entry for entry in book.index if entry[0] == "P")
    if first_page[1] != "1a":
        raise SystemExit(f"Yerushalmi {name}: starts on page {first_page[1]}")
    first_page[2] = "0"
    expected = [daf for daf in range(1, YERUSHALMI_DAFIM[name] + 1) if (name, daf) not in YERUSHALMI_UNMARKED]
    dafim = sorted({int(page[:-1]) for page in pages})
    if dafim != expected:
        missing = sorted(set(expected) - set(dafim))
        raise SystemExit(f"Yerushalmi {name}: Vilna dafim {dafim[:3]}…{dafim[-3:]}, missing {missing}")
    if [int(page[:-1]) for page in pages] != sorted(int(page[:-1]) for page in pages):
        raise SystemExit(f"Yerushalmi {name}: Vilna dafim out of order")
    return book


def rambam_fill(wikitext):
    """A Wikisource Rambam chapter page's printed ("דפוס") halachot, in order."""
    printed = re.search(r"^==\s*דפוס\s*==\s*$(.*?)(?=^==[^=]|\Z)", wikitext, re.M | re.S).group(1)
    halachot = re.split(r"^===.*?הלכה ([א-ת\"']+)\]*===\s*$", printed, flags=re.M)
    texts = []
    for number, body in zip(halachot[1::2], halachot[2::2]):
        if hebrew_value(number) != len(texts) + 1:
            raise SystemExit(f"Rambam fill: halacha {number} out of order")
        body = re.sub(r"<קטע (התחלה|סוף)=[^>]*/>", "", body)
        texts.append(clean_wikitext(expand_links(body)))
    if not texts or not all(texts):
        raise SystemExit("Rambam fill: no halachot")
    return texts


def filled(chapter, segments, printed):
    """
    [segments] with each empty one taken from the printed text (cleaned already, so marked with a tuple);
    empty ones at the end that the print does not have either are not halachot at all, and go.
    """
    segments = list(segments) + [""] * (len(printed) - len(segments))
    while segments and not segments[-1].strip() and len(segments) > len(printed):
        segments.pop()
    result = []
    for number, segment in enumerate(segments, start=1):
        if segment.strip():
            result.append(segment)
        elif number <= len(printed):
            result.append(("printed", printed[number - 1]))
        else:
            raise SystemExit(f"Rambam chapter {chapter}: halacha {number} is empty in both editions")
    if all(isinstance(segment, str) for segment in result):
        raise SystemExit(f"Rambam chapter {chapter}: a fill that fills nothing")
    return result


SHEKALIM_PAGES = os.path.join(HERE, "shekalim-bavli-pages.tsv")


def letters(text):
    """A word or text reduced to its Hebrew letters: no nikud, no punctuation, no markup."""
    return re.sub(r"[^א-ת]", "", re.sub(r"<[^>]*>", "", text))


def shekalim_bavli_book(data, index):
    """
    Shekalim as the Vilna Shas prints it, amud by amud (2a-22b): Guggenheimer's Yerushalmi text, cut where
    each Vilna page begins (shekalim-bavli-pages.tsv). A segment a page break falls in is split there.
    """
    pages = {}
    with open(SHEKALIM_PAGES, encoding="utf-8") as table:
        for row in table:
            if row.startswith("#") or not row.strip():
                continue
            amud_key, address, opening = row.rstrip("\n").split("\t")
            pages.setdefault(address, []).append((amud_key, opening.split()))
    names = perek_names(index, "Vilna")
    book = Book()
    placed = 0
    for chapter, halachot in enumerate(json.loads(data)["text"], start=1):
        perek_line = len(book.lines)
        for halacha, segments in enumerate(halachot, start=1):
            for number, segment in enumerate(segments, start=1):
                # A page mark between two words must not join them.
                words = clean_talmud(re.sub(r"<i data-overlay=[^>]*></i>", " ", segment)).split(" ")
                cuts = []
                for amud_key, opening in pages.get(f"{chapter}:{halacha}:{number}", []):
                    # The table's opening words leave out words of a single letter once ו and י are dropped
                    # (as the scan's OCR was matched); they may run on into the next segment.
                    kept = [i for i, w in enumerate(words) if len(re.sub("[וי]", "", letters(w))) >= 2]
                    found = [
                        kept[k] for k in range(len(kept))
                        if min(len(opening), len(kept) - k) >= 2
                        and [letters(words[i]) for i in kept[k:k + len(opening)]] == opening[:len(kept) - k]
                    ]
                    if len(found) != 1:
                        raise SystemExit(f"Shekalim {amud_key}: its opening words occur {len(found)} times in {chapter}:{halacha}:{number}")
                    cuts.append((found[0], amud_key))
                start = 0
                first_piece = True
                for cut, amud_key in sorted(cuts) + [(len(words), None)]:
                    if cut > start:
                        if not book.index:
                            raise SystemExit("Shekalim: text before 2a")
                        # Its address in the Yerushalmi too, where the Yerushalmi's commentaries file it.
                        book.index.append(["O", str(len(book.lines)), f"{chapter}:{halacha}:{number}"])
                        book.line(finish(" ".join(words[start:cut])), continues=not first_piece)
                        first_piece = False
                    if amud_key is not None:
                        book.section(amud_key)
                        placed += 1
                    start = cut
        if chapter <= len(names):
            book.perek(perek_line, names[chapter - 1])
    if placed != 42:
        raise SystemExit(f"Shekalim: {placed} of the 42 Vilna pages placed")
    return book


def chapters_book(data, clean, fills=None):
    """
    Chapter sections ("3"), or a single unnamed section for a book that is one list. [fills] gives the
    segments of chapters the edition leaves empty.
    """
    text = json.loads(data)["text"]
    fills = fills or {}
    book = Book()
    if text and isinstance(text[0], str):
        book.section("")
        for segment in text:
            book.line(clean(segment))
        return book
    text = text + [[]] * (max(fills, default=0) - len(text))
    for chapter, segments in enumerate(text, start=1):
        if chapter in fills:
            segments = filled(chapter, segments, fills[chapter])
        if not segments:
            continue
        book.section(str(chapter))
        for segment in segments:
            book.line(segment[1] if isinstance(segment, tuple) else clean(segment))
    return book


def skeleton(text):
    """Letters only, without the vowel letters ו and י, so plene and defective spellings compare equal."""
    return re.sub(r"[^א-ת]|[וי]", "", re.sub(r"<[^>]*>", "", text))


def add_mishnah_perek_names(book, candidates):
    """
    Names each chapter after its opening words, as the perakim are named, taking the Yerushalmi's or
    the Bavli's name for that chapter only where it really is how the chapter opens here.
    """
    named = 0
    for entry in [entry for entry in book.index if entry[0] == "S"]:
        chapter, first_line = int(entry[1]), int(entry[2])
        opening = skeleton(book.lines[first_line])
        for names in candidates:
            name = names[chapter - 1] if chapter <= len(names) else None
            if name and opening.startswith(skeleton(name)):
                book.perek(first_line, name)
                named += 1
                break
    return named


def clean_torat_emet(text):
    text = re.sub(r"<br\s*/?>", " ", text)
    return finish(bold_marks(text, ("b", "strong", "big")))


def kitzur_book(data, index):
    """Torat Emet's 221 simanim by se'if, each titled as Sefaria's index of the book names it."""
    simanim = json.loads(data)["text"]
    titles = {}
    for node in json.loads(index)["alts"]["Topic"]["nodes"]:
        siman = int(node["wholeRef"].rsplit(" ", 1)[1])
        # "[סימן א] דיני השכמת הבקר"
        titles[siman] = re.sub(r"^\[[^\]]*\]\s*", "", node["heTitle"]).strip()
    if len(simanim) != 221 or sorted(titles) != list(range(1, 222)) or not all(titles.values()):
        raise SystemExit("Kitzur: expected 221 simanim, each with a title")
    book = Book()
    for siman, seifim in enumerate(simanim, start=1):
        book.section(str(siman), titles[siman])
        for seif in seifim:
            text = clean_torat_emet(seif)
            if not text:
                raise SystemExit(f"Kitzur {siman}: an empty se'if")
            book.line(text)
    return book


FOOTNOTE = re.compile(r"<sup class=\"footnote-marker\">(.*?)</sup><i class=\"footnote\">(.*?)</i>", re.S)

# Shemirat HaLashon's parts, keyed as the schedule names them: book, then H(akdamah), Z(echirah),
# V (Tevunah), T(orah), E(pilogue), C (chelek bet's chapters).
SHEMIRAT_PARTS = [
    ("1.H", "Book I", "Introduction"),
    ("1.Z", "Book I", "The Gate of Remembering"),
    ("1.V", "Book I", "The Gate of Discerning"),
    ("1.T", "Book I", "The Gate of Torah"),
    ("1.E", "Book I", "Epilogue"),
    ("2.C", "Book II", ""),
    ("2.E", "Book II", "Epilogue"),
]


def shemirat_halashon_book(data):
    """
    Sections "1.H" (the introduction, one list), "1.Z.3", "2.C.19"…; a footnote is its own line (an N entry)
    right after its paragraph, which keeps the marker (*) where the note was.
    """
    text = json.loads(data)["text"]
    book = Book()

    def add(segment):
        notes = FOOTNOTE.findall(segment)
        book.line(clean_torat_emet(FOOTNOTE.sub(lambda m: m.group(1), segment)))
        for marker, note in notes:
            book.line(clean_torat_emet(f"{marker} {note}"), note=True)

    for key, part, node in SHEMIRAT_PARTS:
        content = text[part][node]
        if key == "1.H":
            book.section(key)
            for segment in content:
                add(segment)
            continue
        for chapter, segments in enumerate(content, start=1):
            book.section(f"{key}.{chapter}")
            for segment in segments:
                add(segment)
    if sum(1 for entry in book.index if entry[0] == "N") != 18:
        raise SystemExit("Shemirat HaLashon: expected its 18 footnotes")
    return book


NOTICES = {
    "bavli": """Talmud Bavli: the William Davidson Edition, vocalized Aramaic (Sefaria, sefaria.org), licensed
CC BY-NC 4.0, https://creativecommons.org/licenses/by-nc/4.0/ . The מתני׳ / גמ׳ markers it leaves out, and the
perek names, from the Wikisource Talmud Bavli (Hebrew Wikisource contributors, CC BY-SA 4.0) and Sefaria's index.
Reformatted for JewishDay: markup removed, one segment per line.
""",
    "rambam": """Mishneh Torah: the Torat Emet edition (Torat Emet 363 and 370), vocalized, as published by Sefaria
(sefaria.org); Torat Emet's terms are CC BY-NC-SA 2.5, https://creativecommons.org/licenses/by-nc-sa/2.5/ .
The four introductory books, Hilchot Chametz uMatzah 9 and a few halachot Torat Emet leaves empty: the
Wikisource Mishneh Torah (Hebrew Wikisource contributors, CC BY-SA 4.0), some chapters from he.wikisource's
own pages. Reformatted for JewishDay: markup removed, one halacha per line.
""",
    "kitzur": """Kitzur Shulchan Aruch (R. Shlomo Ganzfried), vocalized: the Torat Emet edition (Torat Emet 357),
as published by Sefaria (sefaria.org), which marks it public domain. Siman titles from Sefaria's index of
the book. Reformatted for JewishDay: markup removed, one se'if per line.
""",
    "shemirat-halashon": """Shemirat HaLashon (the Chafetz Chaim): the Torat Emet edition (Torat Emet 370), as published by
Sefaria (sefaria.org).
Torat Emet's terms: Creative Commons Attribution-NonCommercial-ShareAlike 2.5,
https://creativecommons.org/licenses/by-nc-sa/2.5/ — see https://www.toratemetfreeware.com/online/a_rights.html
Attribution: Torat Emet (toratemetfreeware.com). Non-commercial use only; adaptations under the same terms.
Reformatted for JewishDay: markup removed, one paragraph per line, each footnote on a line of its own.
""",
}


def book_chapters(book):
    """A chapters book's lines, chapter by chapter: {chapter: [lines]}."""
    starts = [(int(entry[1]), int(entry[2])) for entry in book.index if entry[0] == "S"]
    ends = [start for _, start in starts[1:]] + [len(book.lines)]
    return {chapter: book.lines[start:end] for (chapter, start), end in zip(starts, ends)}


def rambam_pointed_book(torat_emet, wikisource):
    """
    Torat Emet's vocalized chapters wherever it has them, its own halacha numbering kept; a chapter it
    lacks (Leavened Bread's ninth, the Haggadah) or a halacha it leaves empty comes from the Wikisource text.
    """
    pointed = json.loads(torat_emet)["text"]
    plain = book_chapters(wikisource)
    book = Book()
    from_wikisource = 0
    for chapter in sorted(set(plain) | set(range(1, len(pointed) + 1))):
        segments = pointed[chapter - 1] if chapter <= len(pointed) else []
        if not any(segment.strip() for segment in segments):
            book.section(str(chapter))
            for line in plain[chapter]:
                book.line(line)
            from_wikisource += 1
            continue
        book.section(str(chapter))
        for number, segment in enumerate(segments, start=1):
            text = clean_rambam(re.sub(r"<img\b[^>]*>", "", segment))
            if not text:
                fallback = plain.get(chapter, [])
                if number > len(fallback) or not fallback[number - 1]:
                    raise SystemExit(f"Rambam chapter {chapter}: halacha {number} is empty in both editions")
                text = fallback[number - 1]
            book.line(text)
    return book, from_wikisource


# ---- The app's own names (from its schedule tables) ----

def schedule_table(name):
    with open(SCHEDULE_DATA, encoding="utf-8") as kotlin:
        source = kotlin.read()
    table = re.search(rf"internal val {name}: String = \"\"\"\n(.*?)\"\"\"", source, re.S).group(1)
    return [line.split("|") for line in table.strip().split("\n")]


def normalized(name):
    return re.sub(r"[^a-z]", "", name.lower())


def by_app_name(collection, files, app_names, aliases=None):
    """The app's table name for each Sefaria book; every table name must be found exactly once."""
    aliases = aliases or {}
    wanted = {normalized(name): name for name in app_names}
    found = {}
    for (file_collection, sefaria_name), data in files.items():
        if file_collection != collection:
            continue
        key = aliases.get(normalized(sefaria_name), normalized(sefaria_name))
        if key in wanted:
            if wanted[key] in found:
                raise SystemExit(f"{collection}: two files for {wanted[key]}")
            found[wanted[key]] = data
    missing = [name for name in app_names if name not in found]
    if missing:
        raise SystemExit(f"{collection}: no file for {missing}")
    return found


def build():
    files = sources.download(sources.read_lock(LOCK), CACHE)
    if os.path.exists(OUT):
        shutil.rmtree(OUT)
    for (collection, name), data in files.items():
        if collection == "bavli":
            bavli_book(data, files[("bavli-index", name)], files[("bavli-vocalized", name)]).write(os.path.join(OUT, "bavli"), name)
        elif collection == "yerushalmi":
            yerushalmi_book(name, data, files[("yerushalmi-index", name)]).write(os.path.join(OUT, "yerushalmi"), name)
        elif collection == "tanakh":
            chapters_book(data, clean_tanakh).write(os.path.join(OUT, "tanakh"), name)
    shekalim_bavli_book(files[("yerushalmi", "Shekalim")], files[("yerushalmi-index", "Shekalim")]).write(
        os.path.join(OUT, "bavli"), "Shekalim")
    mishnah = by_app_name("mishnah", files, [row[0] for row in schedule_table("MishnahTractateTable")],
                          {"pirkeiavot": "avot"})
    named = 0
    for name, data in mishnah.items():
        book = chapters_book(data, clean_mishnah)
        candidates = []
        for collection, table in (("yerushalmi-index", "Vilna"), ("bavli-index", "Chapters")):
            match = next((key for key in files if key[0] == collection and normalized(key[1]) == normalized(name)), None)
            if match:
                candidates.append(perek_names(files[match], table))
        named += add_mishnah_perek_names(book, candidates)
        book.write(os.path.join(OUT, "mishnah"), name)
    print(f"Mishnah chapters named: {named}")
    rambam = by_app_name("rambam", files, [row[0] for row in schedule_table("MishnehTorahTable")])
    fills = {}
    for (collection, key), data in files.items():
        if collection == "rambam-fill":
            book, chapter = key.split("|")
            fills.setdefault(book, {})[int(chapter)] = rambam_fill(data.decode("utf-8"))
    pointed = {}
    for (collection, key), data in files.items():
        book, version = key.split("|") if "|" in key else (key, "")
        # The "censorship omissions reinserted" version is only a fragment of Kings and Wars 11.
        if collection == "rambam-pointed" and "censorship" not in version:
            pointed[normalized(book)] = data
    wikisource_chapters = 0
    for name, data in rambam.items():
        wikisource = chapters_book(data, clean_rambam, fills.pop(name, None))
        torat_emet = pointed.get(normalized(name))
        if torat_emet is None:
            wikisource.write(os.path.join(OUT, "rambam"), name)
            wikisource_chapters += sum(1 for entry in wikisource.index if entry[0] == "S")
            continue
        book, from_wikisource = rambam_pointed_book(torat_emet, wikisource)
        wikisource_chapters += from_wikisource
        book.write(os.path.join(OUT, "rambam"), name)
    print(f"Rambam chapters still from Wikisource: {wikisource_chapters}")
    if fills:
        raise SystemExit(f"Fills for unknown books: {list(fills)}")
    kitzur_book(files[("kitzur", "text")], files[("kitzur", "index")]).write(os.path.join(OUT, "kitzur"), "Kitzur Shulchan Arukh")
    shemirat_halashon_book(files[("shemirat-halashon", "text")]).write(os.path.join(OUT, "shemirat-halashon"), "Shemirat HaLashon")
    for collection, notice in NOTICES.items():
        with open(os.path.join(OUT, collection, "NOTICE.txt"), "w", encoding="utf-8", newline="\n") as out:
            out.write(notice)
    # Each book as brotli blocks (blocks.py), so the reader decodes only what it shows.
    blocks.check_encoder()
    with concurrent.futures.ThreadPoolExecutor(os.cpu_count() or 4) as pool:
        blocks.convert(OUT, pool, commentary=False)


if __name__ == "__main__":
    if sys.argv[1:] == ["lock"]:
        sources.lock(LOCK)
    elif not sys.argv[1:]:
        build()
    else:
        raise SystemExit(__doc__)
