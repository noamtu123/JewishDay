# SPDX-License-Identifier: GPL-3.0-or-later
"""Where each comment of a Sefaria commentary belongs in the bundled base text (see README.md, "Placing comments").

Three ways, tried in this order for each comment:

1. Its own address, when the work is keyed the way the base text is (chapter, mishnah, comment; daf, line, comment):
   the address up to the base text's depth is the segment's.
2. Sefaria's links: a link of type commentary, parshanut or targum from the comment (or from a range holding it) to a
   segment of the base text. Only these types: a plain link is a citation, often of another passage.
3. Its dibbur hamatchil, for a work keyed by daf or chapter only: the segment of that daf or chapter whose words hold
   the headword, the comments kept in their order. Used for a work only when, tried on its comments that have a
   link, it finds the linked segment for nearly all of them (DH_PRECISION).

A comment none of these places is left out, and counted.
"""

import bisect
import collections
import csv
import os
import re

import biur
import blocks
import build

# Link types that tie a comment to the passage it explains (Sefaria's "commentary" links, the Torah works'
# "parshanut", a targum's "targum"). Every other type cites a passage the comment quotes.
LINK_TYPES = ("commentary", "parshanut", "targum")

# How deep each base text is (as in commentary.BASE_DEPTH) and what its last level is called in a commentary keyed
# by it: a work whose node names that level at that depth is keyed by the base text's own segments.
BASE_DEPTH = {"bavli": 2, "yerushalmi": 3, "mishnah": 2, "rambam": 2, "tanakh": 2}
SEGMENT_NAMES = {
    "bavli": {"Line"},
    "yerushalmi": {"Segment", "Integer"},
    "mishnah": {"Mishnah", "Mishna"},
    "rambam": {"Halakhah", "Halacha"},
    "tanakh": {"Verse", "Pasuk", "Passuk"},
}
# What a corpus's base books are called in Sefaria's links ("Mishnah Berakhot", "Jerusalem Talmud Berakhot", ...).
LINK_PREFIX = {"bavli": "", "yerushalmi": "Jerusalem Talmud ", "mishnah": "Mishnah ", "rambam": "Mishneh Torah, ", "tanakh": ""}
# The Torah books by their Hebrew names, as some works' nodes call them.
BOOK_ALIASES = {"bereshit": "genesis", "bereishit": "genesis", "shemot": "exodus", "vayikra": "leviticus",
                "bamidbar": "numbers", "devarim": "deuteronomy"}

# Dibbur hamatchil matching is used for a work only if, on its linked comments, it finds the linked segment for at
# least this share of them, and only for comments whose headword matches at least MIN_SCORE of its words in order.
DH_PRECISION = 0.95
MIN_SCORE = 0.75
# How many of a comment's opening words place_in_order matches (the Rosh quotes a passage's first words).
OPENING_WORDS = 6
MIN_DH_TRIALS = 20


class Comment:
    __slots__ = ("text_name", "parts", "position", "node", "raw", "book", "address", "how", "until")

    def __init__(self, text_name, parts, position, node, raw):
        self.text_name, self.parts, self.position, self.node, self.raw = text_name, parts, position, node, raw
        # .until: the last segment of the passage a link ties the comment to, when it is a range.
        self.book = self.address = self.how = self.until = None


def address_part(address_type, index):
    return build.amud(index) if address_type == "Talmud" else str(index + 1)


def comments_of(title, schema, text):
    """Every comment of a version, in order, with the name Sefaria's links give its node and its address there."""
    found = []

    def leaves(node, value, text_name, path):
        types = node.get("addressTypes", [])

        def walk(x, position):
            if isinstance(x, str):
                if x.strip():
                    parts = [address_part(t, p) for t, p in zip(types, position)]
                    found.append(Comment(text_name, parts, tuple(position), (node, path), x))
            elif isinstance(x, list):
                for i, y in enumerate(x):
                    walk(y, position + [i])
        walk(value, [])

    def nodes(node, value, text_name, path):
        if not node.get("nodes"):
            leaves(node, value, text_name, path)
            return
        for child in node["nodes"]:
            if child.get("default"):
                sub = value.get("") if isinstance(value, dict) else None
                if sub is not None:
                    nodes(child, sub, text_name, path)
            else:
                sub = value.get(child["title"]) if isinstance(value, dict) else None
                if sub is not None:
                    nodes(child, sub, f"{text_name}, {child['title']}", path + (child["title"],))
    nodes(schema, text if not (isinstance(text, dict) and not schema.get("nodes")) else text.get("", []), title, ())
    return found


# ---- The base text ----

class Base:
    """A corpus's bundled books (and, for the Tanakh, the Torah's verses): addresses and each segment's words."""

    def __init__(self, corpus, books, torah=None):
        self.corpus = corpus
        self.books = books  # {normalized name: (asset name, {address: [words]})}
        if torah:
            self.books.update(torah)

    def book(self, sefaria_name):
        key = build.normalized(sefaria_name)
        key = BOOK_ALIASES.get(key, key)
        key = {"pirkeiavot": "avot", "deot": "humandispositions"}.get(key, key)
        if self.corpus == "mishnah" and key.startswith("mishnah"):
            key = key[len("mishnah"):]
        return self.books.get(key)

    def linked_book(self, link_text):
        prefix = LINK_PREFIX[self.corpus]
        if not link_text.startswith(prefix):
            return None
        return self.book(link_text[len(prefix):])


def words_of(text):
    return [w for w in (biur.letters_of(word) for word in re.split(r"[\s־]+", re.sub(r"<[^>]*>", " ", text))) if w]


def bundled_book(directory, name):
    """{address: [words]} of a bundled book, in its order (as commentary.base_books numbers it)."""
    lines = blocks.read_text(os.path.join(directory, name)).split("\n")
    sections, continues = {}, set()
    with open(os.path.join(directory, name + ".idx"), encoding="utf-8") as index:
        for entry in index:
            fields = entry.rstrip("\n").split("\t")
            if fields[0] == "S":
                sections[int(fields[2])] = fields[1]
            elif fields[0] in ("C", "N"):
                continues.add(int(fields[1]))
    segments, key, number = {}, "", 0
    for line, content in enumerate(lines):
        if line in sections:
            key, number = sections[line], 0
        if line not in continues:
            number += 1
        where = f"{key}:{number}" if key else str(number)
        segments.setdefault(where, []).extend(words_of(content))
    return segments


def bundled(corpus, directory):
    books = {}
    for file in sorted(os.listdir(directory)):
        if file.endswith(".idx"):
            name = file[:-4]
            books[build.normalized(name.replace("_", " "))] = (name, bundled_book(directory, name))
    return books


def verses(name, text):
    """{chapter:verse: [words]} of a Sefaria version of a Tanakh book."""
    return (name, {f"{c + 1}:{v + 1}": words_of(verse) for c, chapter in enumerate(text) for v, verse in enumerate(chapter)
                   if verse})


# ---- Sefaria's links ----

def key_of(parts):
    """A sortable key of an address ("12b", "3") list; None for one that is not numeric."""
    out = []
    for part in parts:
        match = re.fullmatch(r"(\d+)([ab]?)", part)
        if not match:
            return None
        number = int(match.group(1))
        out.append(number * 2 + (match.group(2) == "b") if match.group(2) else number)
    return tuple(out)


REF = re.compile(r"^(.*) ([0-9ab:]+)(?:-([0-9ab:]+))?$")


def split_ref(ref):
    match = REF.match(ref)
    if not match:
        return None
    name, start, end = match.groups()
    start = start.split(":")
    end = end.split(":") if end else start
    end = start[:len(start) - len(end)] + end
    return name, start, end


def read_links(paths, wanted):
    """
    {text name: [(start key, end key, link type, other text name, its start parts, its end parts)]} for the
    [wanted] names.
    """
    found = collections.defaultdict(list)
    for path in paths:
        with open(path, encoding="utf-8", newline="") as file:
            rows = csv.reader(file)
            next(rows)
            for row in rows:
                if len(row) < 5 or row[2] not in LINK_TYPES:
                    continue
                for mine, other, mine_text, other_text in ((row[0], row[1], row[3], row[4]), (row[1], row[0], row[4], row[3])):
                    if mine_text not in wanted:
                        continue
                    a, b = split_ref(mine), split_ref(other)
                    if not a or not b:
                        continue
                    start, end = key_of(a[1]), key_of(a[2])
                    if start is None or end is None:
                        continue
                    found[a[0]].append((start, end, row[2], b[0], b[1], b[2]))
    return found


# ---- Placing ----

def keyed_by_base(corpus, node, depth_needed):
    """Whether a node's addresses are the base text's own, to [depth_needed] levels."""
    names, types = node.get("sectionNames", []), node.get("addressTypes", [])
    if len(names) < depth_needed:
        return False
    if corpus == "bavli":
        return types[:1] == ["Talmud"] and names[1] in SEGMENT_NAMES["bavli"]
    if corpus == "yerushalmi":
        return names[:2] == ["Chapter", "Halakhah"] and names[2] in SEGMENT_NAMES["yerushalmi"]
    return names[depth_needed - 1] in SEGMENT_NAMES[corpus]


def section_keyed(corpus, node):
    """Whether a node's first level is the base text's daf or chapter (so a headword can be looked for there)."""
    names, types = node.get("sectionNames", []), node.get("addressTypes", [])
    if not names:
        return False
    if corpus == "bavli":
        return types[:1] == ["Talmud"]
    return names[0] in ("Chapter", "Perek")


def node_book(base, node_path, base_titles):
    """The base book a node comments on: the one its title names (Chizkuni, Genesis), else the work's only one."""
    for name in reversed(node_path):
        found = base.book(name)
        if found:
            return found
    books = [b for b in (base.linked_book(t) or base.book(t) for t in base_titles) if b]
    return books[0] if len({b[0] for b in books}) == 1 else None


# Words a headword opens with that say where the quotation is from, not what it quotes: "בגמ׳", "תוס׳ ד״ה", "שם".
LEADERS = {"גמ", "גמרא", "בגמ", "בגמרא", "מתני", "במתני", "משנה", "במשנה", "שם", "דה", "בדה", "תדה", "תוס", "תוספות",
           "בתוס", "בתוספות", "רשי", "ברשי", "פרשי", "בפרשי", "פירשי", "בפירשי", "בפירוש", "פירוש", "הגהה", "בא", "באד",
           "בסוגיא", "בסה", "סה", "ובד"}
# A comment that goes on with the one before it ("בא״ד", in the same passage) belongs where that one does.
SAME_PLACE = {"באד", "בסוד"}
# As words_of leaves them: final letters made plain ("שם" is "שמ"), so they compare.
LEADERS = {biur.letters_of(word) for word in LEADERS}
SAME_PLACE = {biur.letters_of(word) for word in SAME_PLACE}


def is_leader(word):
    return word in LEADERS or (word.startswith("ו") and word[1:] in LEADERS)


# A bold word that opens a paragraph going on with the comment before it ("ודע", "ועוד") rather than a quotation.
GOES_ON = {biur.letters_of(word) for word in ("ודע", "ועוד", "והנה", "ואמנם", "אמנם", "ולכאורה", "ונראה", "ומיהו", "ואולי",
                                               "ואפשר", "ולפי", "ולפ\"ז", "ובזה", "וזהו", "וזה", "ולכן", "ועפ\"ז", "אך", "אכן")}
# The end of a chapter ("סליק פרק במה מדליקין"): a heading, not a comment.
HEADING = re.compile(r"^\s*(?:<b>)?\s*(?:סליק|הדרן)\b")


def is_heading(comment):
    return bool(HEADING.match(comment)) and len(words_of(comment)) <= 8


def headword(comment):
    """
    The words the comment quotes from the base text: its bold opening and the quotation it runs into (up to a
    full stop or "כו׳"), without the words that say whose words they are; else its first words. ("same", []) for a
    comment that continues the one before it.
    """
    plain = re.sub(r"<(?!/?b>)[^>]*>", "", comment).strip()
    bold = re.match(r"<b>(.*?)</b>(.*)", plain)
    quote = (bold.group(1) + " " + bold.group(2)) if bold else plain
    quote = re.split(r"[.:]|\bכו['׳]|\bוכו['׳]|\bוגו['׳]|\bעכ\"?ל", re.sub(r"</?b>", "", quote), maxsplit=1)[0]
    words = words_of(quote)
    if words and words[0] in SAME_PLACE:
        return "same", []
    if bold and words_of(bold.group(1))[:1] and words_of(bold.group(1))[0] in GOES_ON and len(words_of(bold.group(1))) == 1:
        return "same", []
    while words and is_leader(words[0]):
        words = words[1:]
    if not words and bold and [w for w in words_of(bold.group(1)) if w != "שמ"] == []:
        return "same", []
    return "quote", words[:8]


def dh_score(words, segment):
    """The longest run of the headword's words found in order in the segment, as a share of the headword."""
    if not words or not segment:
        return 0.0
    best = 0
    for start in range(len(segment)):
        run, i = 0, start
        for word in words:
            if i < len(segment) and (segment[i] == word or (len(word) > 2 and segment[i].startswith(word))):
                run, i = run + 1, i + 1
            elif run:
                break
        best = max(best, run)
        if best == len(words):
            break
    return best / len(words)


def dh_place(comment, candidates, low, high):
    """
    The segment, of [candidates] ([(address, words)] in order), that the comment's headword is in, between [low]
    (the index of the segment of the comment before) and [high] (that of the next comment a link places), either
    of which may be unknown (None). Comments go in the order of the text, so between two comments on one segment a
    comment is on that segment too. The best match in that stretch, else, for a headword of at least three words
    found whole, the one place it is in; None when there is no clear match.
    """
    kind, words = headword(comment)
    if low is not None and low == high:
        return candidates[low][0], low
    if kind == "same":
        return (candidates[low][0], low) if low is not None else None
    if not words or (len(words) == 1 and len(words[0]) < 4):
        return None
    scored = [(dh_score(words, segment), i, address) for i, (address, segment) in enumerate(candidates)]
    stretch = [s for s in scored if (low is None or s[1] >= low) and (high is None or s[1] <= high)]
    if len(words) == 1:
        # One word: only where it is in just one segment of the stretch.
        hits = [s for s in stretch if s[0] == 1]
        return (hits[0][2], hits[0][1]) if len(hits) == 1 else None
    top = max((s[0] for s in stretch), default=0)
    if top >= MIN_SCORE:
        choice = next(s for s in stretch if s[0] == top)
        return choice[2], choice[1]
    top = max(s[0] for s in scored)
    best = [s for s in scored if s[0] == top]
    if top >= 0.99 and len(words) >= 3 and len(best) == 1:
        return best[0][2], best[0][1]
    return None


# For a Bavli work that comments on Rashi and Tosafot as much as on the Gemara (the Maharsha, the Rashash): the words
# that say which of them a comment quotes, and the headwords of Rashi and Tosafot on each segment to match it with.
RASHI = {biur.letters_of(w) for w in ("רד\"ה", "ברד\"ה", "רש\"י", "ברש\"י", "פרש\"י", "בפרש\"י", "פירש\"י", "בפירש\"י", "ופרש\"י", "ורש\"י")}
TOSAFOT = {biur.letters_of(w) for w in ("תוס'", "תוספות", "בתוס'", "בתוספות", "ותוס'", "תד\"ה", "בתד\"ה")}
GEMARA = {biur.letters_of(w) for w in ("גמ'", "גמרא", "בגמ'", "בגמרא", "מתני'", "במתני'", "משנה", "במשנה", "בברייתא")}
# "בד״ה", "בא״ד", "שם": in what the comment before quoted.
SAME_SOURCE = {biur.letters_of(w) for w in ("בד\"ה", "ד\"ה", "בא\"ד", "שם", "בסה\"ד", "ובד\"ה")}


def named_source(comment):
    """"rashi", "tosafot" or "gemara" when the comment's opening words say whose words it quotes; "same" for one
    that goes on quoting where the one before did; None when they say nothing."""
    plain = re.sub(r"<[^>]*>", " ", comment)
    for word in words_of(plain)[:2]:
        if word in RASHI:
            return "rashi"
        if word in TOSAFOT:
            return "tosafot"
        if word in GEMARA:
            return "gemara"
        if word in SAME_SOURCE:
            return "same"
    return None


def effective_sources(group):
    """Each comment's source, a "same" or a silent one taking that of the comment before (the Gemara at first)."""
    sources, current = [], "gemara"
    for comment in group:
        named = named_source(comment.raw)
        if named in ("rashi", "tosafot", "gemara"):
            current = named
        sources.append(current if named in ("same", None) and named != "gemara" else named)
    return sources


# Paragraphs that go on with the comment before (glossed_place only): "מיהו", "נמצא", "אלא", "והא דמקשה".
GLOSSED_GOES_ON = GOES_ON | {biur.letters_of(w) for w in ("מיהו", "נמצא", "אלא", "והא", "ולכן", "אבל", "ולפי", "ולפ\"ז", "ואם",
                                                           "וא\"ת", "וי\"ל", "ואין", "ומה", "ועל", "וכן", "וזהו", "ובזה", "ועי'")}


def cited_tokens(comment):
    """
    For glossed_place: the quotation's words as tokens, ("word", letters), ("abbr", letters) for an abbreviation
    (ר״ע) or ("any", "") for a number (ד׳); without whose words they are and the notes on where in that comment
    ("(בסה״ד)"); after a bare "במשנה." the quotation that follows it. ("same", None) for a paragraph going on.
    """
    plain = re.sub(r"<(?!/?b>)[^>]*>", "", comment).strip()
    plain = re.sub(r"\([^)]{0,20}\)", " ", plain)
    bold = re.match(r"<b>(.*?)</b>(.*)", plain)
    if bold and len(words_of(bold.group(1))) == 1 and words_of(bold.group(1))[0] in GLOSSED_GOES_ON:
        return "same", None
    text = re.sub(r"</?b>", "", (bold.group(1) + " " + bold.group(2)) if bold else plain)
    leaders = LEADERS | RASHI | TOSAFOT | GEMARA | SAME_SOURCE | {"תי", "שמ"}
    for sentence in re.split(r"[.:]|\bכו['׳]|\bוכו['׳]|\bוגו['׳]|\bעכ\"?ל", text)[:2]:
        tokens = []
        for raw in re.split(r"[\s־]+", re.sub(r"[\u0591-\u05c7]", "", sentence)):
            letters = biur.letters_of(raw)
            if not letters:
                continue
            if re.search(r'["״]', raw) and len(letters) >= 2:
                tokens.append(("abbr", letters))
            elif re.search(r"['׳]$", raw) and len(letters) <= 2 and letters not in leaders:
                tokens.append(("any", letters))
            else:
                tokens.append(("word", letters))
        while tokens and (tokens[0][1] in leaders or (tokens[0][1].startswith("ו") and tokens[0][1][1:] in leaders)):
            tokens = tokens[1:]
        if tokens:
            return "quote", tokens[:8]
    return "quote", []


LOOSE = str.maketrans("", "", "ויאה")
QUOTE_RUN = 4


def token_length(token, words, at):
    """How many of [words] from [at] the token stands for (0 when it does not match there)."""
    kind, letters = token
    if at >= len(words):
        return 0
    if kind == "any":
        return 1
    if kind == "word":
        word = words[at]
        same = word == letters or word.translate(LOOSE) == letters.translate(LOOSE)
        return 1 if same or (len(letters) > 2 and word.startswith(letters)) else 0
    # An abbreviation: each word gives its first letter, or the first two where the first is a prefix (דר״ע: דרבי עקיבא).
    def match(rest, i):
        if not rest:
            return i - at
        if i >= len(words) or i - at > 6:
            return 0
        word = words[i]
        for take in (2, 1):
            if len(rest) >= take and word.startswith(rest[:take]) and (take == 1 or word[0] in "דובלהשמכ"):
                found = match(rest[take:], i + 1)
                if found:
                    return found
        return 0
    return match(letters, at)


def fuzzy_score(tokens, words):
    """The longest run of the quotation's tokens found in order in [words], as a share of the tokens."""
    if not tokens or not words:
        return 0.0
    best = 0
    for start in range(len(words)):
        run, i = 0, start
        for token in tokens:
            used = token_length(token, words, i)
            if used:
                run, i = run + 1, i + used
            elif run:
                break
        best = max(best, run)
        if best == len(tokens):
            break
    # A quotation often runs on into the commentator's own words: four words found in a row are enough to count
    # as a match; the longer run still wins.
    return min(1.0, best / min(len(tokens), QUOTE_RUN)) + best / 1000


def glossed_place(comment, source, candidates, glosses, low, high, named):
    """
    As dh_place, for a work that quotes Rashi and Tosafot as often as the Gemara: a comment is matched with their
    headwords on each segment ([glosses]: {address: {"rashi": [words], "tosafot": [words]}}) as well as with the
    Gemara's words, allowing for abbreviations and plene spelling: only with the one it names, when it names one
    ([named]), else with all three. A paragraph that goes on with the comment before goes where it does.
    """
    if low is not None and low == high:
        return candidates[low][0], low
    kind, _ = headword(comment)
    quote, tokens = cited_tokens(comment)
    if (kind == "same" or quote == "same") and low is not None:
        return candidates[low][0], low
    if not tokens or (len(tokens) == 1 and (tokens[0][0] != "word" or len(tokens[0][1]) < 4)):
        return None
    kinds = [source] if named else [source] + [k for k in ("gemara", "rashi", "tosafot") if k != source]
    scored = []
    for i, (address, segment) in enumerate(candidates):
        best = 0.0
        for k in kinds:
            heads = [segment] if k == "gemara" else glosses.get(address, {}).get(k, [])
            best = max([best] + [fuzzy_score(tokens, head) for head in heads])
        scored.append((best, i, address))
    stretch = [s for s in scored if (low is None or s[1] >= low) and (high is None or s[1] <= high)]
    if len(tokens) == 1:
        hits = [s for s in stretch if s[0] >= 1]
        return (hits[0][2], hits[0][1]) if len(hits) == 1 else None
    top = max((s[0] for s in stretch), default=0)
    if top < MIN_SCORE:
        # Out of order: only a long quotation (QUOTE_RUN words in a row) found on just one segment of the daf.
        top = max(s[0] for s in scored)
        best = [s for s in scored if s[0] == top]
        if top >= 1 + QUOTE_RUN / 1000 and len(best) == 1:
            return best[0][2], best[0][1]
        return None
    first = next(s for s in stretch if s[0] == top)
    return first[2], first[1]


def within(address, start, until):
    """Whether a segment is the linked one, or in the linked range."""
    if address == start:
        return True
    if not until:
        return False
    key, low, high = key_of(address.split(":")), key_of(start.split(":")), key_of(until.split(":"))
    return None not in (key, low, high) and low <= key <= high


def section_of(corpus, address):
    return address.rsplit(":", 1)[0] if ":" in address else ""


def place(corpus, base, comments, base_titles, links, glosses=None):
    """
    Sets each comment's .book (asset name), .address and .how ("address", "link", "headword"; "heading" for a
    chapter's closing line, which is no comment); returns a report {"address", "link", "headword", "heading",
    "unplaced", "agree", "both", "dh_tried", "dh_right", "dh_trusted"}.
    """
    depth = BASE_DEPTH[corpus]
    report = collections.Counter()
    by_text = {}
    found = []
    work_books = {b[0] for b in (base.linked_book(t) or base.book(t) for t in base_titles) if b}
    for comment in comments:
        if is_heading(comment.raw):
            comment.how = "heading"
            continue
        node, path = comment.node
        book = node_book(base, path, base_titles)
        allowed = {book[0]} if book else work_books
        # 1. By its own address.
        own = None
        if book and keyed_by_base(corpus, node, depth) and len(comment.parts) >= depth:
            where = ":".join(comment.parts[:depth])
            if where in book[1]:
                own = (book, where)
        # 2. By a link.
        linked = None
        key = key_of(comment.parts)
        if key is not None:
            entries = by_text.get(comment.text_name)
            if entries is None:
                entries = by_text[comment.text_name] = sorted(links.get(comment.text_name, []), key=lambda e: e[0])
            best = None
            for start, end, link_type, other, other_parts, other_end in entries:
                n = min(len(start), len(key))
                if not (start[:n] <= key[:n] <= end[:n]):
                    continue
                target = base.linked_book(other)
                # Only to what the work comments on: a link to another tractate or book cites it.
                if not target or target[0] not in allowed or len(other_parts) < depth:
                    continue
                where = ":".join(other_parts[:depth])
                if where not in target[1]:
                    continue
                rank = (-len(start), LINK_TYPES.index(link_type), key_of(other_parts[:depth]) or ())
                if best is None or rank < best[0]:
                    best = (rank, target, where, ":".join(other_end[:depth]))
            if best:
                linked = (best[1], best[2], best[3])
        if own and linked:
            report["both"] += 1
            report["agree"] += own[0][0] == linked[0][0] and own[1] == linked[1]
        found.append((comment, own, linked))
    # A work whose addresses and links mostly disagree is not keyed as its index says (Marit HaAyin's "10b:2" is its
    # second note on 10b, not the daf's second line): its links place it. Where they agree as often as not, the
    # address is the work's own, and the links that differ cite another verse it speaks of.
    keyed = not (report["both"] >= 10 and report["agree"] < 0.5 * report["both"])
    report["address_trusted"] = int(keyed)
    for comment, own, linked in found:
        chosen = (own if keyed else None) or linked
        if chosen:
            comment.book, comment.address = chosen[0][0], chosen[1]
            if chosen is linked and linked[2] != linked[1]:
                comment.until = linked[2]
            comment.how = "link" if chosen is linked else "address"
    # 3. By the headword, within the daf or chapter the comment's own address names.
    sections = {}
    trials = []  # (comment, book name, section, candidates) for every comment of a section-keyed node
    for comment in comments:
        node, path = comment.node
        if comment.how == "address" or not section_keyed(corpus, node) or not comment.parts:
            continue
        book = node_book(base, path, base_titles)
        if not book:
            continue
        section = ":".join(comment.parts[:depth - 1])
        if book[0] not in sections:
            grouped = collections.defaultdict(list)
            for address, words in book[1].items():
                grouped[section_of(corpus, address)].append((address, words))
            sections[book[0]] = grouped
        candidates = sections[book[0]].get(section)
        if candidates:
            trials.append((comment, book[0], section, candidates))
    groups = collections.defaultdict(list)
    for comment, book, section, candidates in trials:
        groups[(book, section)].append(comment)
    for (book, section), group in groups.items():
        candidates = sections[book][section]
        index = {a: i for i, (a, _) in enumerate(candidates)}
        # Where a link places each comment of the daf or chapter (its segment's index), or None.
        anchors = [index.get(c.address) if c.how == "link" and c.book == book else None for c in group]
        linked = [i for i, at in enumerate(anchors) if at is not None]
        cited = effective_sources(group) if glosses is not None else None

        def find(i, low, high):
            if cited is None:
                return dh_place(group[i].raw, candidates, low, high)
            return glossed_place(group[i].raw, cited[i], candidates, glosses.get(book, {}), low, high,
                                 named_source(group[i].raw) in ("rashi", "tosafot", "gemara"))
        # Tried first on the linked comments, each between its linked neighbours: does the headword find the
        # segment the link names?
        for k, i in enumerate(linked):
            low = anchors[linked[k - 1]] if k else None
            high = anchors[linked[k + 1]] if k + 1 < len(linked) else None
            if cited is not None:
                # Such a work goes through the Gemara, Rashi and Tosafot of a daf one after the other: each is in
                # the text's order only among comments on the same.
                same = [j for j in linked if cited[j] == cited[i]]
                at = same.index(i)
                low = anchors[same[at - 1]] if at else None
                high = anchors[same[at + 1]] if at + 1 < len(same) else None
            if low is not None and low == high:
                continue  # placed by its neighbours alone, not by its headword
            found = find(i, low, high)
            if found:
                report["dh_tried"] += 1
                report["dh_right"] += within(found[0], group[i].address, group[i].until)
    trusted = report["dh_tried"] >= MIN_DH_TRIALS and report["dh_right"] >= DH_PRECISION * report["dh_tried"]
    if trusted:
        for (book, section), group in groups.items():
            candidates = sections[book][section]
            index = {a: i for i, (a, _) in enumerate(candidates)}
            anchors = [index.get(c.address) if c.how == "link" and c.book == book else None for c in group]
            cited = effective_sources(group) if glosses is not None else None
            low = None
            lows = {}  # glossed: the last placed segment of each source
            for i, comment in enumerate(group):
                if anchors[i] is not None:
                    low = anchors[i]
                    if cited is not None:
                        lows[cited[i]] = anchors[i]
                    continue
                if comment.how:
                    continue
                if cited is None:
                    high = next((at for at in anchors[i + 1:] if at is not None), None)
                    found = dh_place(comment.raw, candidates, low, high)
                else:
                    low = lows.get(cited[i])
                    high = next((at for j, at in enumerate(anchors[i + 1:], i + 1) if at is not None and cited[j] == cited[i]), None)
                    found = glossed_place(comment.raw, cited[i], candidates, glosses.get(book, {}), low, high,
                                          named_source(comment.raw) in ("rashi", "tosafot", "gemara"))
                if found:
                    comment.book, comment.address, comment.how = book, found[0], "headword"
                    low = found[1]
                    if cited is not None:
                        lows[cited[i]] = found[1]
    for comment in comments:
        report[comment.how or "unplaced"] += 1
    report["dh_trusted"] = int(trusted)
    return report


def steady_run(positions):
    """The indexes of the longest run of [positions] (None skipped) that never goes back: the comments in the text's order."""
    tails, links, ends = [], {}, []  # patience sorting, non-decreasing
    for i, at in enumerate(positions):
        if at is None:
            continue
        k = bisect.bisect_right(tails, at)
        if k == len(tails):
            tails.append(at)
            ends.append(i)
        else:
            tails[k] = at
            ends[k] = i
        links[i] = ends[k - 1] if k else None
    run, i = [], ends[-1] if ends else None
    while i is not None:
        run.append(i)
        i = links[i]
    return set(run)


def opening_place(comment, candidates, low, high):
    """
    The index of the segment, of [candidates] between [low] and [high] (either None), that the comment's opening
    words quote: the best run of them found there, the first such segment; None when no segment has most of them.
    """
    words = words_of(re.split(r"[.:]", re.sub(r"<[^>]*>", "", comment), maxsplit=1)[0])
    while words and is_leader(words[0]):
        words = words[1:]
    words = words[:OPENING_WORDS]
    if len(words) < 3:
        return None
    best, at = 0.0, None
    for i in range(low or 0, (high if high is not None else len(candidates) - 1) + 1):
        score = dh_score(words, candidates[i][1])
        if score > best:
            best, at = score, i
    return at if best >= MIN_SCORE else None


def place_in_order(base, comments, base_titles):
    """
    For a work that goes through each tractate in order, a comment per passage that opens with the passage's own
    words (the Rosh, by chapter and siman): places each comment nothing placed yet on the segment its opening words
    quote, between the comments before and after it that are placed in the text's order. Tried first on those placed
    comments, each between its neighbours; used only if that finds their amud DH_PRECISION of the time (at least
    MIN_DH_TRIALS tries). Returns {"tried", "right", "right_line", "placed", "trusted"}.
    """
    report = collections.Counter()
    groups = collections.defaultdict(list)
    for comment in comments:
        if comment.how == "heading":
            continue
        book = node_book(base, comment.node[1], base_titles)
        if book:
            groups[book[0]].append((comment, book))
    plans = []
    for name, group in groups.items():
        candidates = list(group[0][1][1].items())
        index = {address: i for i, (address, _) in enumerate(candidates)}
        at = [index.get(c.address) if c.how and c.book == name else None for c, _ in group]
        steady = steady_run(at)
        anchors = [at[i] if i in steady else None for i in range(len(group))]
        kept = sorted(steady)
        for k, i in enumerate(kept):
            low = anchors[kept[k - 1]] if k else None
            high = anchors[kept[k + 1]] if k + 1 < len(kept) else None
            found = opening_place(group[i][0].raw, candidates, low, high)
            if found is not None:
                report["tried"] += 1
                report["right_line"] += found == anchors[i]
                report["right"] += section_of("bavli", candidates[found][0]) == section_of("bavli", candidates[anchors[i]][0])
        plans.append((name, group, candidates, anchors))
    trusted = report["tried"] >= MIN_DH_TRIALS and report["right"] >= DH_PRECISION * report["tried"]
    report["trusted"] = int(trusted)
    if not trusted:
        return report
    for name, group, candidates, anchors in plans:
        low = None
        for i, (comment, _) in enumerate(group):
            if anchors[i] is not None:
                low = anchors[i]
                continue
            if comment.how:
                continue
            high = next((a for a in anchors[i + 1:] if a is not None), None)
            found = opening_place(comment.raw, candidates, low, high)
            if found is not None:
                comment.book, comment.address, comment.how = name, candidates[found][0], "headword"
                low = found
                report["placed"] += 1
    return report
