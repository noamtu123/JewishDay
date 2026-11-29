# SPDX-License-Identifier: GPL-3.0-or-later
"""Hebrew Wikisource's ביאור (explanation) of the Mishnah and of Nach, as commentary packs (see commentary.py).

Hebrew Wikisource explains every chapter of the Mishnah ("ביאור:משנה שבת פרק כא") and of Nach ("ביאור:שמואל א ו")
on one page: the text, with short glosses on its words ({{ב|word|gloss}}) and, in the Mishnah, notes beside each
mishnah ({{הע-שמאל|…}}). Each mishnah is marked off as a section (<קטע התחלה=א/> … <קטע סוף=א/>) and each verse
starts with a marker ({{ביאור:אות-פסוק|…}}), so every gloss and note is filed under the segment it explains.

Pages are pinned by revision id (a permanent address: the same id always gives the same bytes), with each page's size
and SHA-256 in commentary.lock.tsv like every other source; they are fetched fifty at a time through the API, whose
text is byte for byte what index.php?action=raw gives for that revision.
"""

import json
import os
import re
import time
import urllib.parse

import build
import sources

# The Wikisource names of the books the app reads, and their asset names.
NACH = [
    ("יהושע", "Joshua"), ("שופטים", "Judges"), ("שמואל א", "I_Samuel"), ("שמואל ב", "II_Samuel"),
    ("מלכים א", "I_Kings"), ("מלכים ב", "II_Kings"), ("ישעיהו", "Isaiah"), ("ירמיהו", "Jeremiah"),
    ("יחזקאל", "Ezekiel"), ("הושע", "Hosea"), ("יואל", "Joel"), ("עמוס", "Amos"), ("עובדיה", "Obadiah"),
    ("יונה", "Jonah"), ("מיכה", "Micah"), ("נחום", "Nahum"), ("חבקוק", "Habakkuk"), ("צפניה", "Zephaniah"),
    ("חגי", "Haggai"), ("זכריה", "Zechariah"), ("מלאכי", "Malachi"), ("תהלים", "Psalms"), ("משלי", "Proverbs"),
    ("איוב", "Job"), ("שיר השירים", "Song_of_Songs"), ("רות", "Ruth"), ("איכה", "Lamentations"),
    ("קהלת", "Ecclesiastes"), ("אסתר", "Esther"), ("דניאל", "Daniel"), ("עזרא", "Ezra"), ("נחמיה", "Nehemiah"),
    ("דברי הימים א", "I_Chronicles"), ("דברי הימים ב", "II_Chronicles"),
]
MISHNAH = [
    ("ברכות", "Berakhot"), ("פאה", "Peah"), ("דמאי", "Demai"), ("כלאים", "Kilayim"), ("שביעית", "Sheviit"),
    ("תרומות", "Terumot"), ("מעשרות", "Maasrot"), ("מעשר שני", "Maaser_Sheni"), ("חלה", "Challah"),
    ("ערלה", "Orlah"), ("ביכורים", "Bikkurim"), ("שבת", "Shabbat"), ("ערובין", "Eruvin"), ("פסחים", "Pesachim"),
    ("שקלים", "Shekalim"), ("יומא", "Yoma"), ("סוכה", "Sukkah"), ("ביצה", "Beitzah"), ("ראש השנה", "Rosh_Hashanah"),
    ("תענית", "Taanit"), ("מגילה", "Megillah"), ("מועד קטן", "Moed_Katan"), ("חגיגה", "Chagigah"),
    ("יבמות", "Yevamot"), ("כתובות", "Ketubot"), ("נדרים", "Nedarim"), ("נזיר", "Nazir"), ("סוטה", "Sotah"),
    ("גיטין", "Gittin"), ("קידושין", "Kiddushin"), ("בבא קמא", "Bava_Kamma"), ("בבא מציעא", "Bava_Metzia"),
    ("בבא בתרא", "Bava_Batra"), ("סנהדרין", "Sanhedrin"), ("מכות", "Makkot"), ("שבועות", "Shevuot"),
    ("עדויות", "Eduyot"), ("עבודה זרה", "Avodah_Zarah"), ("אבות", "Avot"), ("הוריות", "Horayot"),
    ("זבחים", "Zevachim"), ("מנחות", "Menachot"), ("חולין", "Chullin"), ("בכורות", "Bekhorot"), ("ערכין", "Arakhin"),
    ("תמורה", "Temurah"), ("כריתות", "Keritot"), ("מעילה", "Meilah"), ("תמיד", "Tamid"), ("מידות", "Middot"),
    ("קינים", "Kinnim"), ("כלים", "Kelim"), ("אהלות", "Oholot"), ("נגעים", "Negaim"), ("פרה", "Parah"),
    ("טהרות", "Tahorot"), ("מקוואות", "Mikvaot"), ("נידה", "Niddah"), ("מכשירין", "Makhshirin"), ("זבים", "Zavim"),
    ("טבול יום", "Tevul_Yom"), ("ידיים", "Yadayim"), ("עוקצין", "Oktzin"),
]

# pack id: (corpus, the books, the page title of a chapter).
PAGES = {
    "tanakh-wikisource-biur": ("tanakh", NACH, lambda book, chapter: f"ביאור:{book} {chapter}"),
    "mishnah-wikisource-biur": ("mishnah", MISHNAH, lambda book, chapter: f"ביאור:משנה {book} פרק {chapter}"),
}


def chapters(corpus, asset):
    """The chapter numbers of a bundled book, from its index."""
    with open(os.path.join(build.OUT, corpus, asset + ".idx"), encoding="utf-8") as index:
        return [int(fields[1]) for fields in (line.rstrip("\n").split("\t") for line in index) if fields[0] == "S"]


def titles(pack_id):
    """{row name ("<asset book>|<chapter>"): page title} of a pack, every chapter of every book."""
    corpus, books, title = PAGES[pack_id]
    return {f"{asset}|{chapter}": title(hebrew, sources.hebrew_number(chapter))
            for hebrew, asset in books for chapter in chapters(corpus, asset)}


def api(query):
    query = dict(query, format="json", formatversion="2")
    answer = json.loads(sources.fetch(sources.WIKISOURCE_API + "?" + urllib.parse.urlencode(query), attempts=8))
    time.sleep(1)
    return answer


def current(names_to_titles):
    """{name: (revision id, wikitext bytes)} of each page as it is now, following redirects."""
    found = {}
    names = sorted(names_to_titles)
    for start in range(0, len(names), 50):
        batch = names[start:start + 50]
        answer = api({"action": "query", "titles": "|".join(names_to_titles[n] for n in batch), "redirects": "1",
                      "prop": "revisions", "rvprop": "ids|content", "rvslots": "main"})["query"]
        redirects = {item["from"]: item["to"] for item in answer.get("redirects", [])}
        normalized = {item["from"]: item["to"] for item in answer.get("normalized", [])}
        pages = {page["title"]: page for page in answer["pages"]}
        for name in batch:
            title = names_to_titles[name]
            title = normalized.get(title, title)
            page = pages[redirects.get(title, title)]
            if page.get("missing"):
                raise SystemExit(f"Wikisource page missing: {names_to_titles[name]}")
            revision = page["revisions"][0]
            found[name] = (revision["revid"], revision["slots"]["main"]["content"].encode("utf-8"))
        print(f"  {min(start + 50, len(names))}/{len(names)} pages")
    return found


def lock_rows(pack_id, cache):
    """Lock rows pinning every page of [pack_id] to its current revision (and the pages, cached by SHA-256)."""
    rows = []
    for name, (revision, data) in sorted(current(titles(pack_id)).items(), key=lambda item: row_order(item[0])):
        digest = sources.sha256(data)
        os.makedirs(cache, exist_ok=True)
        with open(os.path.join(cache, digest), "wb") as cached:
            cached.write(data)
        rows.append((pack_id, name, sources.WIKISOURCE_RAW.format(rev=revision), len(data), digest))
    return rows


def row_order(name):
    book, chapter = name.split("|")
    return book, int(chapter)


def prefetch(rows, cache):
    """Fetches the pinned revisions not in [cache] fifty at a time; download() then checks each as usual."""
    missing = {}
    for _, _, url, _, digest in rows:
        match = re.fullmatch(re.escape(sources.WIKISOURCE_RAW).replace(r"\{rev\}", r"(\d+)"), url)
        if match and not os.path.exists(os.path.join(cache, digest)):
            missing[int(match.group(1))] = digest
    revisions = sorted(missing)
    for start in range(0, len(revisions), 50):
        batch = revisions[start:start + 50]
        answer = api({"action": "query", "revids": "|".join(map(str, batch)), "prop": "revisions",
                      "rvprop": "ids|content", "rvslots": "main"})["query"]
        for page in answer["pages"]:
            for revision in page["revisions"]:
                data = revision["slots"]["main"]["content"].encode("utf-8")
                # Kept only if it is the pinned page; anything else is left for download() to fetch and refuse.
                if sources.sha256(data) == missing[revision["revid"]]:
                    os.makedirs(cache, exist_ok=True)
                    with open(os.path.join(cache, missing[revision["revid"]]), "wb") as cached:
                        cached.write(data)
        print(f"  {min(start + 50, len(revisions))}/{len(revisions)} Wikisource pages fetched")


# ---- Reading a page ----

def split_template(text, start):
    """The template that opens at text[start] ("{{"): its end and its fields, split on its own top-level "|"."""
    depth, fields, field, i = 0, [], [], start
    while i < len(text):
        pair = text[i:i + 2]
        if pair in ("{{", "[["):
            depth += 1
            if depth > 1:
                field.append(pair)
            i += 2
            continue
        if pair in ("}}", "]]"):
            depth -= 1
            if depth == 0:
                fields.append("".join(field))
                return i + 2, fields
            field.append(pair)
            i += 2
            continue
        if text[i] == "|" and depth == 1:
            fields.append("".join(field))
            field = []
        else:
            field.append(text[i])
        i += 1
    raise ValueError("unclosed template")


# Templates that are their text ({{קטן|(עפלי)}}, the ketiv), and those that print nothing a reader wants here.
TEXT_TEMPLATES = {"קטן", "גדול", "מודגש", "מוקטן", "מרכז", "צ", "כ", "כתיב", "קרי", "סמ", "פפ", "משל", "נמשל"}
# Pictures (their captions describe a picture the reader does not show) and navigation.
SKIPPED = {"איור", "סרגל ניווט", "מיזמים", "מגירה"}
NAMED_FIELD = re.compile(r"^\s*[\w\-]+\s*=")


def plain(text):
    """Wikitext as reading text: templates unwrapped or dropped, links as their label, bold kept."""
    text = re.sub(r"<!--.*?-->", "", text, flags=re.S)
    text = re.sub(r"<ref[^>/]*/>", "", text)
    text = re.sub(r"<ref[^>]*>.*?</ref>", "", text, flags=re.S)
    text = re.sub(r"<קטע[^>]*/>", "", text)
    # Tables and pictures do not survive as a line of text.
    text = re.sub(r"^\{\|.*?^\|\}", "", text, flags=re.S | re.M)
    text = re.sub(r"\[\[(?:File|Image|קובץ|תמונה):(?:[^\[\]]|\[\[[^\]]*\]\])*\]\]", "", text, flags=re.I)
    out, i = [], 0
    while i < len(text):
        if text.startswith("{{", i):
            try:
                end, fields = split_template(text, i)
            except ValueError:
                out.append(text[i:])
                break
            name = fields[0].strip()
            if name == "ב" and len(fields) >= 2:
                out.append(plain(fields[1]))
            elif name in TEXT_TEMPLATES and len(fields) >= 2:
                out.append(plain(next((f for f in fields[1:] if not NAMED_FIELD.match(f)), "")))
            elif name == "ש":
                out.append(" ")
            i = end
            continue
        out.append(text[i])
        i += 1
    text = build.expand_links("".join(out))
    text = re.sub(r"\[https?://\S+ ([^\]]*)\]", r"\1", text)
    text = re.sub(r"\s*\(?(?:ראו )?https?://\S+\)?", "", text)
    text = re.sub(r"<br\s*/?>", " ", text)
    text = re.sub(r"'''(.*?)'''", build.BOLD_OPEN + r"\1" + build.BOLD_CLOSE, text, flags=re.S)
    text = text.replace("''", "")
    text = re.sub(r"^[:*#;]+", "", text, flags=re.M)
    return build.finish(text)


def notes(text):
    """The glosses ("<b>word</b> – gloss") and notes of one verse or mishnah, in the order they come."""
    found, i = [], 0
    while i < len(text):
        if text.startswith("{{", i):
            try:
                end, fields = split_template(text, i)
            except ValueError:
                break
            name = fields[0].strip()
            positional = [f for f in fields[1:] if not NAMED_FIELD.match(f)]
            if name == "ב" and len(positional) >= 2:
                # {{ב|words|gloss|page}}: the third names a page that says more, which the reader cannot open.
                word, gloss = plain(positional[0]).rstrip(".,:; "), plain(positional[1])
                if word and gloss:
                    found.append(f"<b>{word}</b> – {gloss}")
                # A gloss on words inside a gloss ({{ב|…{{ב|…}}…|…}}) is its own.
                found += notes(positional[0])
            elif name in ("הע-שמאל", "הערה", "הע", "ביאור:הערה") and positional:
                # {{הע-שמאל|note|page}}: likewise, only the note.
                note = plain(positional[0])
                if note:
                    found.append(note)
            elif name not in SKIPPED:
                found += [n for field in fields[1:] for n in notes(field)]
            i = end
            continue
        if text.startswith("<ref", i):
            match = re.compile(r"<ref[^>/]*>(.*?)</ref>", re.S).match(text, i)
            if match:
                note = plain(match.group(1))
                if note:
                    found.append(note)
                i = match.end()
                continue
        i += 1
    return found


SECTION_START = re.compile(r"<קטע\s+התחלה\s*=\s*\"?([^\"/>]+?)\"?\s*/>")
VERSE = re.compile(r"\{\{ביאור:אות-פסוק\|[^|}]*\|([^|}]*)\|([^|}]*)\}\}")
NOTES_HEADING = re.compile(r"^==\s*הערות\s*==\s*$", re.M)
QUOTE = re.compile(r"[\"״“”]([^\"״“”]{4,}?)[\"״“”]")
VERSE_REFERENCE = re.compile(r"\(פסוק(?:ים)? ([א-ת\"'״׳]+)")


TRANSLATION_CELL = re.compile(r"</td>\s*<td[^>]*>\s*(\([א-ת\"']+\).*?)</td>", re.S)


def sections(wikitext):
    """(label, body start, body end) of every marked-off section ("<קטע התחלה=ו א/>…<קטע סוף=ו א/>"), nested or
    not, in order."""
    found = []
    for start in SECTION_START.finditer(wikitext):
        label = start.group(1).strip()
        end = re.compile(r"<קטע\s+סוף\s*=\s*\"?" + re.escape(label) + r"\"?\s*/>").search(wikitext, start.end())
        if end:
            found.append((label, start.end(), end.start()))
    return found


def letters_of(text):
    """Just the letters, final forms made plain, without the vowels: what two spellings of a verse share."""
    text = re.sub(r"[\u0591-\u05c7]", "", re.sub(r"<[^>]*>", "", text))
    text = re.sub(r"[^א-ת]", "", text)
    return text.translate(str.maketrans("ךםןףץ", "כמנפצ"))


def verse_texts(chapter, wikitext):
    """(verse, its letters) of a Nach chapter page, to find which verse of the bundled text it is."""
    texts = {}
    nach_segments(chapter, wikitext, texts)
    return sorted(texts.items())


def tail_start(body):
    """Where the templates that close [body] after its text begin (a heading, a note on what follows, a picture):
    they lead into the next verse."""
    end = len(body)
    while True:
        stripped = body[:end].rstrip(" \t\n:")
        if stripped.endswith("/>") and re.search(r"<קטע[^>]*/>$", stripped):
            end = re.search(r"<קטע[^>]*/>$", stripped).start()
            continue
        if not stripped.endswith("}}"):
            return end
        depth, i = 0, len(stripped)
        while i > 0:
            pair = stripped[i - 2:i]
            if pair == "}}":
                depth += 1
                i -= 2
            elif pair == "{{":
                depth -= 1
                i -= 2
                if depth == 0:
                    break
            else:
                i -= 1
        name = re.match(r"\{\{\s*([^|}]*)", stripped[i:]).group(1).strip() if depth == 0 else ""
        if depth != 0 or name not in LEADING:
            return end
        end = i


# What may stand between one verse's text and the next verse: headings, notes on the passage ahead, pictures, and the
# open and closed paragraph marks.
LEADING = {"כותרת1", "כותרת2", "כותרת3", "כותרת-קטנה", "הע-שמאל", "איור", "ביאור:פרשה סגורה", "ביאור:פרשה פתוחה",
           "ביאור:פרשה סגורה ללא ירידת שורה", "ש"}


def nach_segments(chapter, wikitext, texts=None):
    """
    (verse, its glosses and notes) for a Nach chapter page. A verse runs from its marker ({{ביאור:אות-פסוק|…}}) to
    the next one's, less what closes it and leads into the next verse (a heading, a note on the passage ahead),
    which goes with that verse; the page's sections ("<קטע התחלה=ו א/>") are not used for this, as some end
    mid-verse. Where the page sets a Hebrew translation beside an Aramaic verse (Daniel, Ezra), as a second section
    of the verse's label, it is a note on that verse. The notes after the chapter ("==הערות==") go with the verse they
    quote, or the verse they name. The verses' letters go in [texts].
    """
    texts = {} if texts is None else texts
    marks = [m for m in VERSE.finditer(wikitext) if build.hebrew_value(m.group(1).strip()) == chapter]
    first, again = set(), []
    for label, body_start, body_end in sections(wikitext):
        words = label.split()
        if len(words) == 2 and words[0] != "פרק" and build.hebrew_value(words[0]) == chapter:
            verse = build.hebrew_value(words[1])
            if verse in first:
                again.append((verse, body_start, body_end))
            first.add(verse)
    notes_at = NOTES_HEADING.search(wikitext)
    page_end = notes_at.start() if notes_at else len(wikitext)
    footer = wikitext.find("{{ביאור:כותרת תחתונה", marks[-1].end() if marks else 0)
    if footer >= 0:
        page_end = min(page_end, footer)
    bodies, start = {}, 0
    for i, mark in enumerate(marks):
        verse = build.hebrew_value(mark.group(2).strip())
        end = marks[i + 1].start() if i + 1 < len(marks) else page_end
        end = start + tail_start(wikitext[start:end]) if i + 1 < len(marks) else end
        # A translation column within the span is the translation's, not the verse's.
        cut = [(s, e) for _, s, e in again if start <= s and e <= end]
        pieces, at = [], start
        for s, e in sorted(cut):
            pieces.append(wikitext[at:s])
            at = e
        pieces.append(wikitext[at:end])
        bodies.setdefault(verse, []).extend(pieces)
        start = max(start, end)
    # Or the translation is the next cell of the verse's table row ("</td><td>(א) …").
    translated = {verse: [wikitext[start:end]] for verse, start, end in again}
    for verse, parts in bodies.items():
        body = "".join(parts)
        for cell in TRANSLATION_CELL.findall(body):
            translated.setdefault(verse, []).append(cell)
        bodies[verse] = [TRANSLATION_CELL.sub("</td>", body)]
    texts.update({verse: letters_of(plain("".join(parts))) for verse, parts in bodies.items()})
    segments = [(verse, notes("".join(parts))) for verse, parts in bodies.items()]
    for verse, cells in sorted(translated.items()):
        for cell in cells:
            translation = re.sub(r"^\s*\([א-ת\"']+\)\s*", "", plain(cell))
            if translation:
                segments.append((verse, ["תרגום: " + translation] + notes(cell)))
    if notes_at:
        body = wikitext[notes_at.end():]
        body = body[:re.search(r"^==[^=]", body, re.M).start()] if re.search(r"^==[^=]", body, re.M) else body
        for bullet in re.split(r"^\*+", body, flags=re.M)[1:]:
            note = plain(bullet)
            if not note:
                continue
            verse = None
            for quote in QUOTE.findall(note):
                quoted = letters_of(quote)
                matches = [v for v, text in texts.items() if quoted and quoted in text]
                if len(matches) == 1:
                    verse = matches[0]
                    break
            if verse is None:
                named = VERSE_REFERENCE.search(note)
                verse = build.hebrew_value(named.group(1)) if named else None
            if verse in bodies:
                segments.append((verse, [note]))
    return segments


def mishnah_segments(wikitext):
    """(mishnah, wikitext) of a Mishnah chapter page, each mishnah marked off as a section ("<קטע התחלה=א/>")."""
    seen = set()
    for label, start, end in sections(wikitext):
        if len(label.split()) == 1 and label not in seen:
            seen.add(label)
            yield build.hebrew_value(label), notes(wikitext[start:end])


def page_comments(corpus, chapter, wikitext, texts=None):
    """{segment number: [glosses and notes]} of a chapter page; a Nach page's verses' letters go in [texts]."""
    found = {}
    segments = nach_segments(chapter, wikitext, texts) if corpus == "tanakh" else mishnah_segments(wikitext)
    for number, comments in segments:
        comments = [c for c in comments if c]
        if number and comments:
            found.setdefault(number, []).extend(comments)
    return found
