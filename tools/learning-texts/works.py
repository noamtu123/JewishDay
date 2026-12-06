# SPDX-License-Identifier: GPL-3.0-or-later
"""The commentaries taken whole from the Sefaria export, one pack each (commentary-works.tsv; see README.md).

Locking picks, for each book a work comments on, the version with the freest licence (public domain or CC0, then
CC BY, then CC BY-SA, then non-commercial), the fullest of those; a version whose licence field is "unknown" or empty
is never taken, and is listed in commentary-unknown-licences.tsv for the owner to ask Sefaria about. It pins that
file and the book's index (schemas/…, which says how the work is keyed and what it comments on), Sefaria's links
(links/links*.csv) and the Torah's text (to place the Torah commentaries, though the reader has no Torah yet).

Building places every comment on a segment of the base text (placement.py) and makes a pack of a work only if at
least MIN_PLACED of its comments are placed; the rest are reported with the reason.
"""

import bisect
import collections
import concurrent.futures
import functools
import json
import os
import re
import urllib.parse

import build
import placement
import sources

HERE = os.path.dirname(os.path.abspath(__file__))
WORKS = os.path.join(HERE, "commentary-works.tsv")
UNKNOWN = os.path.join(HERE, "commentary-unknown-licences.tsv")

LINKS_ROW = "sefaria-links"
TORAH_ROW = "torah-text"
TORAH = ("Genesis", "Exodus", "Leviticus", "Numbers", "Deuteronomy")
TORAH_VERSION = "Miqra according to the Masorah"
SCHEMA = "schema|"

MIN_PLACED = 0.90
# Works that go through each tractate in order, a comment per passage opening with its words: what links leave
# unplaced is placed by those words, between its placed neighbours (placement.place_in_order).
IN_ORDER = {"bavli-rosh"}

# A Bavli work keyed by daf that places under MIN_PLACED of its comments on their lines: the rest are filed under
# the amud itself (the address "12b"), which the reader shows below a line's own comments, when the work's dafs
# are the Gemara's own (its linked comments' links are on the amud it files them under, AMUD_AGREEMENT of the time
# and at least AMUD_TRIALS of them), and it is made a pack if then AMUD_MIN of its comments are placed one way or
# the other.
# The same for the Mishnah, the Tanakh and the Mishneh Torah, by chapter (the address "12"; the reader shows those
# under "On this chapter"). Not the Yerushalmi, whose segments are numbered within each halacha.
SECTIONED = {"bavli", "mishnah", "tanakh", "rambam"}
AMUD_AGREEMENT = 0.98
AMUD_TRIALS = 50
AMUD_MIN = 0.98

# Works that quote Rashi and Tosafot as often as the Gemara: their comments are also matched with Rashi's and
# Tosafot's headwords on the daf (placement.glossed_place), read from the Rashi and Tosafot packs.
GLOSSED = {"bavli-chidushei-halachot", "bavli-chidushei-agadot", "bavli-rashash", "bavli-penei-yehoshua",
           "bavli-shita-mekubetzet"}
GLOSS_PACKS = {"rashi": "bavli-rashi", "tosafot": "bavli-tosafot"}


def glosses(work_files):
    """{book: {address: {"rashi": [headword words], "tosafot": [...]}}} from the built Rashi and Tosafot ({name: bytes})."""
    found = collections.defaultdict(lambda: collections.defaultdict(lambda: collections.defaultdict(list)))
    for source, pack_id in GLOSS_PACKS.items():
        files = work_files[pack_id]
        for name, content in files.items():
            if not name.endswith(".idx"):
                continue
            book = name[:-4]
            lines = files[book + ".txt"].decode().split("\n")
            for entry in content.decode().splitlines():
                address, first, count = entry.split("\t")
                for line in lines[int(first):int(first) + int(count)]:
                    bold = re.match(r"<b>(.*?)</b>", line)
                    words = [w for w in placement.words_of(bold.group(1) if bold else "") if w not in ("וכו", "כו")]
                    if words:
                        found[book][address][source].append(words)
    return found

# Freest first. Torat Emet's texts are the non-commercial terms of Torat Emet, whatever their field says. A version
# whose field is "unknown" or empty is taken last, as CC BY-NC: Sefaria's guidance (developers.sefaria.org, "Copyright
# and Data Use") is that unknown licences "should be treated as CC-BY-NC unless clarified otherwise".
LICENCE_RANK = {"Public Domain": 0, "PD": 0, "CC0": 0, "CC-BY": 1, "CC-BY-SA": 2, "CC-BY-NC": 3}
UNSTATED = "unknown"

# Works held back whatever their licence field, with the reason.
HELD = {"yerushalmi-steinsaltz": "Steinsaltz's commentaries other than the Bavli wait for the Steinsaltz Center"}
TORAT_EMET = re.compile(r"Torat[ -]?Emet", re.IGNORECASE)


@functools.lru_cache(maxsize=None)
def works():
    """[{id, corpus, name_en, name_he, patterns}] from commentary-works.tsv, in its order."""
    found = []
    with open(WORKS, encoding="utf-8") as file:
        for line in file:
            if line.startswith("#") or not line.strip():
                continue
            fields = line.rstrip("\n").split("\t")
            pack_id, corpus, name_en, name_he, patterns = fields[:5]
            found.append({"id": pack_id, "corpus": corpus, "name_en": name_en, "name_he": name_he,
                          "patterns": patterns.split("|"), "of": fields[5] if len(fields) > 5 else ""})
    return found


def ids():
    return [work["id"] for work in works()]


@functools.lru_cache(maxsize=None)
def id_set():
    return frozenset(ids())


def is_row(pack_id):
    """Whether a lock row belongs here (a work's file, the links, the Torah) rather than to commentary.PACKS."""
    return pack_id in (LINKS_ROW, TORAH_ROW) or pack_id in id_set()


# ---- Locking ----

def matcher(pattern):
    return re.compile("^" + re.escape(pattern).replace(re.escape("{*}"), "(.+)") + "$")


def leaves(node):
    if isinstance(node, str):
        return 1 if node.strip() else 0
    if isinstance(node, list):
        return sum(leaves(child) for child in node)
    if isinstance(node, dict):
        return sum(leaves(child) for child in node.values())
    return 0


def licence_of(version):
    """(rank, field as the pack shows it, non-commercial), or None for a field that cannot be taken."""
    field = version.get("license") or ""
    if TORAT_EMET.search(version.get("versionTitle", "")):
        return 3, "Torat Emet", True
    if field in ("", "unknown"):
        return 4, UNSTATED, True
    if field not in LICENCE_RANK:
        return None
    return LICENCE_RANK[field], field, field == "CC-BY-NC"


def keep(data):
    """Stores fetched bytes in the build's cache by their SHA-256, so the build need not fetch them again."""
    digest = sources.sha256(data)
    path = os.path.join(build.CACHE, digest)
    if not os.path.exists(path):
        os.makedirs(build.CACHE, exist_ok=True)
        with open(path + ".tmp", "wb") as out:
            out.write(data)
        os.replace(path + ".tmp", path)
    return digest


def fetch_all(urls):
    with concurrent.futures.ThreadPoolExecutor(12) as pool:
        return dict(zip(urls, pool.map(sources.fetch, urls)))


def lock_rows(only):
    """Lock rows for the works in [only] (every work when it is empty), and for the links and the Torah."""
    listing = sources.sefaria_names("json/")
    pinned = collections.defaultdict(set)
    for row in sources.read_lock(os.path.join(HERE, "commentary.lock.tsv")):
        pinned[row[0]].add(row[1])
    chosen_rows, unknown = [], []
    for work in works():
        if (only and work["id"] not in only) or work["id"] in HELD:
            continue
        rules = [matcher(pattern) for pattern in work["patterns"]]
        by_title = collections.defaultdict(list)
        for path in listing:
            parts = path.split("/")
            if parts[-2] == "Hebrew" and parts[-1] != "merged.json" and any(rule.match(path) for rule in rules):
                # A pack that adds books to a published one takes only the books that one lacks.
                if not (work["of"] and parts[-3] in pinned[work["of"]]):
                    by_title[parts[-3]].append(path)
        url_of = {path: sources.SEFARIA_FILES + urllib.parse.quote(path) for paths in by_title.values() for path in paths}
        fetched = fetch_all(sorted(url_of.values()))
        schema_url = {title: sources.SEFARIA_FILES + urllib.parse.quote(f"schemas/{title.replace(' ', '_')}.json")
                      for title in by_title}
        chosen = {}
        for title, paths in sorted(by_title.items()):
            candidates = []
            for path in sorted(paths):
                data = fetched[url_of[path]]
                version = json.loads(data)
                licence = licence_of(version)
                if licence is None:
                    continue
                if licence[1] == UNSTATED:
                    unknown.append((work["id"], title, version.get("versionTitle", ""), version.get("license") or "(empty)", path))
                candidates.append((licence[0], -leaves(version.get("text")), path))
            if candidates:
                chosen[title] = min(candidates)[2]
        schemas = fetch_all(sorted(schema_url[title] for title in chosen))
        for title, path in sorted(chosen.items()):
            data = fetched[url_of[path]]
            chosen_rows.append((work["id"], title, url_of[path], len(data), keep(data)))
            schema = schemas[schema_url[title]]
            chosen_rows.append((work["id"], SCHEMA + title, schema_url[title], len(schema), keep(schema)))
        print(work["id"], f"{len(chosen)} of {len(by_title)} books")
    if not only or LINKS_ROW in only:
        names = [name for name in sorted(sources.sefaria_names("links/links")) if re.fullmatch(r"links/links\d+\.csv", name)]
        files = fetch_all([sources.SEFARIA_FILES + name for name in names])
        for name in names:
            data = files[sources.SEFARIA_FILES + name]
            chosen_rows.append((LINKS_ROW, name.split("/")[-1], sources.SEFARIA_FILES + name, len(data), keep(data)))
        for book in TORAH:
            url = sources.SEFARIA_FILES + urllib.parse.quote(f"json/Tanakh/Torah/{book}/Hebrew/{TORAH_VERSION}.json")
            data = sources.fetch(url)
            chosen_rows.append((TORAH_ROW, book, url, len(data), keep(data)))
    return chosen_rows, unknown


def write_unknown(unknown, only):
    """Rewrites the list of versions left out for their licence field (keeping other works' rows when [only])."""
    kept = []
    if only and os.path.exists(UNKNOWN):
        with open(UNKNOWN, encoding="utf-8") as file:
            kept = [tuple(line.rstrip("\n").split("\t")) for line in file if not line.startswith("#") and line.strip()]
        kept = [row for row in kept if row[0] not in only]
    rows = sorted(set(kept) | set(unknown))
    with open(UNKNOWN, "w", encoding="utf-8", newline="\n") as out:
        out.write("# Versions of commentaries whose licence field Sefaria gives as \"unknown\" or empty: taken, when no "
                  "freer version of the book exists, as CC BY-NC per Sefaria's guidance (works.py writes this file).\n"
                  "# pack\tbook\tversion\tlicence field\texport path\n")
        for row in rows:
            out.write("\t".join(row) + "\n")


@functools.lru_cache(maxsize=None)
def work_order():
    return {pack_id: i for i, pack_id in enumerate(ids())}


def row_order(row):
    order = work_order()
    if row[0] == LINKS_ROW:
        return (len(order), 0, int(re.sub(r"\D", "", row[1]) or 0), "")
    if row[0] == TORAH_ROW:
        return (len(order) + 1, 0, TORAH.index(row[1]), "")
    return (order[row[0]], 0, 0, row[1].removeprefix(SCHEMA), row[1].startswith(SCHEMA))


# ---- Building ----

def cached_path(row):
    """The local copy of a pinned file, fetched and checked if it is not there yet."""
    _, _, url, size, digest = row
    path = os.path.join(build.CACHE, digest)
    if not os.path.exists(path):
        data = sources.fetch(url)
        if len(data) != size or sources.sha256(data) != digest:
            raise SystemExit(f"Checksum mismatch: {url}")
        os.makedirs(build.CACHE, exist_ok=True)
        with open(path + ".tmp", "wb") as out:
            out.write(data)
        os.replace(path + ".tmp", path)
    return path


def read_checked(row):
    with open(cached_path(row), "rb") as file:
        data = file.read()
    if len(data) != row[3] or sources.sha256(data) != row[4]:
        raise SystemExit(f"Checksum mismatch for {row[0]}/{row[1]}")
    return data


def hebrew_marks(text):
    """Sefaria's ASCII quotation marks in a Hebrew name as the gershayim and geresh the other packs use."""
    text = re.sub(r'(?<=[א-ת])"(?=[א-ת])', "״", text)
    return re.sub(r"(?<=[א-ת])'", "׳", text).replace("‎", "").strip()


def credits(schemas, versions):
    """(English, Hebrew) credit: the work's authors, the edition most of its books come in, and Sefaria."""
    authors = []
    for schema in schemas:
        for author in schema.get("authors") or []:
            if author not in authors:
                authors.append(author)
    counts = collections.Counter((v.get("versionTitle", "").strip().rstrip("."), v.get("versionTitleInHebrew", "").strip().rstrip("."))
                                 for v in versions)
    (edition, edition_he), _ = counts.most_common(1)[0]
    more = len(counts) > 1
    en = "; ".join(a["en"] for a in authors)
    he = "; ".join(hebrew_marks(a.get("he") or a["en"]) for a in authors)
    en = (f"{en}; " if en else "") + edition + (", and other editions" if more else "") + ". Via Sefaria."
    he = (f"{he}; " if he else "") + hebrew_marks(edition_he or edition) + (", ומהדורות נוספות" if more else "") + ". דרך ספריא."
    return en, he


def bases(rows):
    """The base text of each corpus to place comments on: the bundled books, and for the Tanakh the Torah too."""
    torah = {}
    for row in rows:
        if row[0] == TORAH_ROW:
            text = json.loads(read_checked(row))["text"]
            torah[build.normalized(row[1])] = placement.verses(row[1], text)
    return {corpus: placement.Base(corpus, placement.bundled(corpus, os.path.join(build.OUT, corpus)),
                                   torah if corpus == "tanakh" else None)
            for corpus in placement.BASE_DEPTH}


def link_names(rows):
    """Every name Sefaria's links may give a node of the works' books ("Chizkuni, Genesis")."""
    wanted = set()
    for row in rows:
        if row[0] in (LINKS_ROW, TORAH_ROW) or not row[1].startswith(SCHEMA):
            continue
        schema = json.loads(read_checked(row))

        def names(node, prefix):
            yield prefix
            for child in node.get("nodes") or []:
                if not child.get("default"):
                    yield from names(child, f"{prefix}, {child['title']}")
        wanted.update(names(schema["schema"], row[1].removeprefix(SCHEMA)))
    return wanted


def trusted_check(check, fallback=None):
    """Whether a work's (or a book's) dafs are the Gemara's own: enough linked comments, nearly all on their amud."""
    if check[1] >= AMUD_TRIALS:
        return check[0] >= AMUD_AGREEMENT * check[1]
    return fallback if fallback is not None else False


def amud_fallback(sequences, work_check, neighbours):
    """
    The amud each comment no line holds belongs to, where that is sure: [(book, amud, text, row)].
      - By its own address, in a book whose linked comments are on the amud they are filed under AMUD_AGREEMENT of
        the time (or, with too few links to tell, in a work whose are).
      - Else by its neighbours: between two comments a line placement puts on one amud, it is on that amud too.
        Used only if, tried on the comments placed on a line, that gives their amud AMUD_AGREEMENT of the time
        ([neighbours] is set to [right, tried]).
    """
    work_trusted = trusted_check(work_check)
    for sequence, _ in sequences:
        lines = [i for i, entry in enumerate(sequence) if entry[0]]
        for k in range(1, len(lines) - 1):
            before, here, after = (sequence[lines[j]][0] for j in (k - 1, k, k + 1))
            if before == after:
                neighbours[1] += 1
                neighbours[0] += here == before
    by_neighbours = neighbours[1] >= AMUD_TRIALS and neighbours[0] >= AMUD_AGREEMENT * neighbours[1]
    filed = []
    for sequence, title_check in sequences:
        own_trusted = trusted_check(title_check, work_trusted)
        lines = [i for i, entry in enumerate(sequence) if entry[0]]
        for i, (line, text, own, row) in enumerate(sequence):
            if line:
                continue
            if own and own_trusted:
                filed.append((own[0], own[1], text, row))
                continue
            if by_neighbours:
                k = bisect.bisect(lines, i)
                if 0 < k < len(lines) and sequence[lines[k - 1]][0] == sequence[lines[k]][0]:
                    book, amud = sequence[lines[k]][0]
                    filed.append((book, amud, text, row))
    return filed


def build_work(work, rows, base, links, clean, gloss=None):
    """
    The pack's files ({name: bytes}) and its report: {"comments", "placed", "how": Counter, "books", "licences":
    {book: field}, "non_commercial", "credit", "credit_he", "excluded": reason or None, "dh": (right, tried)}.
    """
    if work["id"] in HELD:
        return {}, {"comments": 0, "placed": 0, "how": collections.Counter(), "books": 0, "excluded": HELD[work["id"]]}
    titles = [row for row in rows if not row[1].startswith(SCHEMA)]
    schemas = {row[1].removeprefix(SCHEMA): row for row in rows if row[1].startswith(SCHEMA)}
    how = collections.Counter()
    placed = collections.defaultdict(lambda: collections.defaultdict(list))  # book -> address -> comments
    versions, used_schemas, licences, non_commercial, no_base, unlinked = [], [], {}, False, set(), set()
    dh = [0, 0]
    in_order = collections.Counter()
    amud_check = [0, 0]  # linked comments of daf-keyed nodes whose link is on their own amud, of how many
    sequences = []  # per book of the work: [(amud a line placement puts it on or None, text, own amud or None, row)]
    for row in titles:
        version = json.loads(read_checked(row))
        schema = json.loads(read_checked(schemas[row[1]]))
        licence = licence_of(version)
        if licence is None:
            raise SystemExit(f"{work['id']}/{row[1]}: licence {version.get('license')!r} cannot be taken")
        base_titles = [title["en"] for title in schema.get("base_text_titles") or []]
        comments = placement.comments_of(row[1], schema["schema"], version["text"])
        report = placement.place(work["corpus"], base, comments, base_titles, links,
                                 gloss if work["id"] in GLOSSED else None)
        dh[0] += report["dh_right"]
        dh[1] += report["dh_tried"]
        if work["id"] in IN_ORDER:
            ordered = placement.place_in_order(base, comments, base_titles)
            for key in ("tried", "right", "right_line", "placed", "trusted"):
                in_order[key] += ordered[key]
            in_order["titles"] += 1
        books = set()
        sequence, title_check = [], [0, 0]
        sequences.append((sequence, title_check))
        for comment in comments:
            if comment.how == "heading":
                continue
            # Direction marks some files leave inside the Hebrew (קב״\u200eה) are taken out.
            text = re.sub("[\u200e\u200f\u202a-\u202e]", "", clean(comment.raw))
            if not text:
                continue
            how[comment.how or "unplaced"] += 1
            if comment.how:
                placed[comment.book][comment.address].append(text)
                books.add(comment.book)
            if work["corpus"] not in SECTIONED:
                continue
            node, path = comment.node
            own = None
            if placement.section_keyed(work["corpus"], node) and comment.parts:
                own = comment.parts[0]
                if comment.how == "link":
                    for check in (amud_check, title_check):
                        check[1] += 1
                        check[0] += placement.section_of("bavli", comment.address) == own
                book = placement.node_book(base, path, base_titles)
                if not (book and any(placement.section_of("bavli", a) == own for a in book[1])):
                    own = None
            line = (comment.book, placement.section_of("bavli", comment.address)) if comment.how else None
            sequence.append((line, text, (placement.node_book(base, path, base_titles)[0], own) if own else None, row))
        if not books and comments:
            # Nothing placed: either it is on a text the reader lacks, or it is keyed its own way, unlinked.
            known = [t for t in base_titles if base.linked_book(t) or base.book(t)]
            (unlinked if known else no_base).update(known or base_titles or [row[1]])
        for book in books:
            licences[book.replace("_", " ")] = licence[1]
        if books:
            versions.append(version)
            used_schemas.append(schema)
            non_commercial |= licence[2]
    total = sum(how.values())
    share = (total - how["unplaced"]) / total if total else 0
    by_amud = False
    neighbours = [0, 0]
    if share < MIN_PLACED and work["corpus"] in SECTIONED:
        by_amud = True
        filed = amud_fallback(sequences, amud_check, neighbours)
        for book, amud, text, row in filed:
            placed[book][amud].append(text)
            how["amud"] += 1
            how["unplaced"] -= 1
            if book.replace("_", " ") not in licences:
                licence = licence_of(json.loads(read_checked(row)))
                licences[book.replace("_", " ")] = licence[1]
                non_commercial |= licence[2]
        share = (total - how["unplaced"]) / total
        by_amud = bool(filed)
    files = {"pack.txt": f"{work['id']}\n".encode()}
    order = {name: list(segments) for name, segments in ((b[0], b[1]) for b in base.books.values())}
    for book in sorted(placed):
        sequence = {address: i for i, address in enumerate(order.get(book, []))}
        # An amud's own entry ("12b") goes just before its first line.
        for i, address in reversed(list(enumerate(order.get(book, [])))):
            sequence[placement.section_of("bavli", address) if ":" in address else address + "#"] = i - 0.5
        lines, index = [], []
        for address in sorted(placed[book], key=lambda a: sequence.get(a, len(sequence))):
            index.append(f"{address}\t{len(lines)}\t{len(placed[book][address])}")
            lines += placed[book][address]
        files[f"{book}.txt"] = ("\n".join(lines) + "\n").encode()
        files[f"{book}.idx"] = ("\n".join(index) + "\n").encode()
    excluded = None
    if not placed:
        if unlinked:
            excluded = (f"places none of its comments: on {', '.join(sorted(unlinked))}, but keyed by its own sections "
                        "(parsha, chapter and paragraph) with no links to the verses or segments")
        elif no_base:
            excluded = f"comments on {', '.join(sorted(no_base))}, which the reader does not have"
        else:
            excluded = "no comments"
    elif by_amud and share < AMUD_MIN:
        excluded = (f"places only {share:.1%} of its comments even on their amud ({how['amud'] / total:.1%} of them "
                    "on the amud alone)")
    elif share < MIN_PLACED and not by_amud:
        excluded = f"places only {share:.1%} of its comments"
        if work["corpus"] in SECTIONED:
            excluded += ", and none of the rest can be filed under its amud for sure"
        if in_order["tried"]:
            excluded += (f"; by its opening words, in order, its linked comments land on the amud the link names "
                         f"{in_order['right'] / in_order['tried']:.1%} of the time ({in_order['tried']} tried; "
                         f"{placement.DH_PRECISION:.0%} needed)")
    credit, credit_he = credits(used_schemas, versions) if versions else ("", "")
    return files, {"comments": total, "placed": share, "how": how, "books": len(placed), "licences": licences,
                   "non_commercial": non_commercial, "credit": credit, "credit_he": credit_he, "excluded": excluded,
                   "dh": dh, "in_order": in_order, "by_amud": by_amud, "amud_check": amud_check, "neighbours": neighbours, "torah_only": bool(placed) and all(book in TORAH for book in placed),
                   "torah": sum(1 for book in placed if book in TORAH)}
