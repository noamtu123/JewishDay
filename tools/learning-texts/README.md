# Learning texts

The base texts the in-app reader shows, built into `app/src/main/assets/texts/`. The assets are
committed, so a normal Gradle build needs no network; this tool only rebuilds them.

```
python3 -I tools/learning-texts/build.py        # download what sources.lock.tsv pins, rewrite the assets
python3 -I tools/learning-texts/build.py lock   # re-pin to the editions' current files, then rebuild
```

Python 3.10+, standard library only. Downloads are cached in `build/learning-texts-cache/` by checksum;
a file whose size or SHA-256 differs from the lock stops the build.

## Editions

| Collection | Edition | Source | Licence |
|---|---|---|---|
| `bavli` | William Davidson Edition, vocalized Aramaic; מתני׳/גמ׳ markers from the Wikisource Talmud Bavli (same segments); perek names from Sefaria's index | Sefaria export | CC-BY-NC (markers CC-BY-SA) |
| `yerushalmi` | H. W. Guggenheimer, *The Jerusalem Talmud* (De Gruyter 1999–2015), Hebrew text | Sefaria export | CC-BY |
| `mishnah` | Mishnah after the Kaufmann manuscript, ed. Dan Be'eri | Sefaria export | Public domain |
| `rambam` | Torat Emet 363/370, vocalized; the four introductory books, Chametz uMatzah 9 and empty halachot from the Wikisource Mishneh Torah (some lost halachot of that from he.wikisource's own chapter pages) | Sefaria export, he.wikisource | CC BY-NC-SA 2.5 / CC-BY-SA |
| `tanakh` | Miqra al pi ha-Masorah | Sefaria export | CC-BY-SA |
| `kitzur` | Kitzur Shulchan Aruch, Torat Emet 357 (vocalized); siman titles from Sefaria's index of the book | Sefaria export (`json/` and `schemas/`) | Public domain (as Sefaria marks it) |
| `shemirat-halashon` | Shemirat HaLashon, Torat Emet 370 (vocalized), footnotes kept on lines of their own | Sefaria export | CC BY-NC-SA 2.5 (Torat Emet's terms) |

Each of the last two collections carries its own `NOTICE.txt` with its source and licence.

## Format

Each book is its text (one segment per line, UTF-8, nikud and teamim kept, `<b>…</b>` the only markup) and
`<name>.idx` (tab-separated: `S key line [title]` a section starts, `P page line` a Vilna
page starts, `C line` a line continues the segment above it, `N line` a line is a footnote to it). See `build.py` for the details, and
`core/.../reader/TextIndex.kt` for the reader's side.

The text is stored in blocks (`blocks.py`), so the reader decodes only the part of a book it shows: `<name>.tb` holds
its lines in blocks of about 64 KB, each written with one byte per Hebrew letter or point and then compressed alone with
brotli (quality 11, a 64 KB window); `<name>.blk` has a line per block, `first-line line-count offset length`. The
`.tb` files are stored uncompressed in the APK (`noCompress`), so the app reads a block straight from the asset and
decodes it with `org.brotli:dec` (pure Java, MIT). Against deflate, which the APK used before, this is 18–20% smaller,
and a block decodes in about half a millisecond; `blocks.py`'s docstring has the other formats measured (xz, zstd with a
dictionary, PPMd) and why they lost. The output depends only on the text and on the encoder's version, which the build
checks (`brotli 1.2.0`). A commentary's blocks are cut only where an address of its `.idx` starts.

The Bavli cycle's tractates without a Bavli of their own are read from the other books: Kinnim and Middot
from the Mishnah (each Vilna daf's mishnayot are listed in `core/.../reader/ReadingPlans.kt`), and Shekalim
from the Guggenheimer Yerushalmi, cut into the Vilna Shas's own pages 2a-22b by `shekalim-bavli-pages.tsv`
(each amud's opening words, read from a public-domain scan of the Vilna Shas on archive.org and checked
against the page images; the scan is only a reference and nothing of it is shipped). Yerushalmi Niddah ends
with mishnayot the edition leaves out (4:2-4:7, no gemara); they are read from the Kaufmann Mishnah, 13a
starting at 4:6 as Sefaria's Mechon-Mamre Yerushalmi marks it.

The Kitzur's 15 Elul "Klalim" and its leap-year Adar II Hilchot Shmita v'Terumot (the "הלכות תלויות בארץ" at
the back of the Blum edition) have no free text; the reader opens on those days with a note, and in Adar II
shows the review of the laws of brachot that the calendar offers beside it.

## Commentary packs

Each commentary is built as a "pack" of its own (one per commentary per corpus: Rashi on the Bavli, Penei Moshe on the
Yerushalmi, …) from the Sefaria export, pinned in `commentary.lock.tsv` like the base texts, and then put where the app
gets it:

- **Built in and shown** (tier `basic`). What learning the day's portion quickly needs, listed in `TIERS`
  (commentary.py: an easy-to-edit list per corpus): on the Bavli Rashi (or whoever the Vilna prints in his column),
  Tosafot and Steinsaltz. They go into the app at `app/src/main/assets/commentary/<pack>/`, committed like the base
  texts.
- **Built in for the page** (tier `margin`). The works the Vilna page prints in its margins, so the page view is whole
  without a download; the reader shows them once switched on.
- **Simple** (tier `simple`). The next layer, small: the app offers it in one step, each still its own file.
- **Extended** (tier `extended`). Every other commentary the build takes; its one step gets the simple ones too, so
  everything.

Every commentary that is not built in is one file, `build/commentary-packs/<pack>.zip` (not committed): `pack.txt`
naming it, and its files, flat. Published as assets of the release `texts-3`; the manifest is the index.

A few works are reshaped as the printed page has them. `MERGES` folds a work Sefaria keeps in two (a licence split, "…,
more tractates") into one commentary. `SPLITS` cuts Rashi where the Vilna Shas prints another commentary in his place
(Rashbam on Bava Batra from 29a, Riban on Makkot from 19b, Rabbeinu Gershom at the end of Makkot), each at the printed
note, so each is shown under its own name; `NOTES` (written to the pack's `notes.tsv`) adds a quiet line where the
attribution is doubted (Rashi on Nedarim, Nazir, Ta'anit, Mo'ed Katan, Horayot, Me'ilah; on Pesachim from 99b).

```
python3 -I tools/learning-texts/commentary.py         # build the commentaries, the built-in ones and the downloads
python3 -I tools/learning-texts/commentary.py lock    # re-pin to the current files, then build
python3 -I tools/learning-texts/commentary.py lock ID… # re-pin just those packs (a new one, say), then build
```

Each commentary holds, per base book, its comments in blocks (`<book>.tb` and `<book>.blk`, one comment per line, the
dibbur hamatchil bold) and `<book>.idx` (`address first count`: the base segment, numbered as the reader numbers it, and its comments' lines),
and `NOTICE.txt`: its name, who it is by, the edition, and its licence. The build is deterministic (fixed timestamps,
sorted entries), so a rebuild from the same lock gives byte-identical zips. It writes, and these are committed:

- `app/src/main/assets/commentary-packs.tsv`: the manifest the app reads, a row per commentary: its id, corpus, names,
  licence in English and in Hebrew (the commonest first, then each other with its books, a book that mixes two marked
  "in part") and its link (the strictest's), whether it is non-commercial, tier, file, size and SHA-256 (empty when
  built in), books, credit and kind.
- `tools/learning-texts/commentary-alignment.md`: how many of each commentary's comments land on a segment of the
  bundled base text, the volumes left out for their licence field, and the first misses.

Most packs come from the Sefaria export. Two, `tanakh-wikisource-biur` and `mishnah-wikisource-biur`, are Hebrew
Wikisource's own ביאור of every chapter of Nach and of the Mishnah (CC BY-SA 4.0; `biur.py`): the word glosses
(`{{ב|word|gloss}}`) and notes on each verse or mishnah, with a Hebrew translation beside the Aramaic verses of
Daniel and Ezra. Each chapter page is pinned in the same lock by its revision id (`index.php?oldid=…&action=raw`,
which always gives the same bytes), with its size and SHA-256, and fetched fifty at a time through the API, which
gives those very bytes. Each zip carries `sources.txt`, every page and revision it was made from, for the licence's
attribution. A few Nach chapters number their verses as other editions do (I Samuel 24, Jeremiah 31); those
verses' glosses are filed by their text under the bundled text's number, and the alignment report lists them.

One pack is not commentary on lines: `rambam-steinsaltz-introductions` holds Rabbi Steinsaltz's introduction to each
set of laws, filed in each book under the address `intro`. The manifest's last column, `kind`, marks it
`introduction` (every other pack is `commentary`). The reader offers it where a set of laws begins, and in the title's
list of places, never in a line's sheet.

### Publishing (the owner runs this; nothing is uploaded by the build)

The manifest points at the GitHub release `texts-3`. After building, from the repository root:

```
gh release create texts-3 build/commentary-packs/*.zip --repo noamtu123/JewishDay \
  --title "Learning texts 3" --notes "Commentary packs for the in-app reader (see tools/learning-texts/README.md)." \
  --latest=false
```

The release has no APK, so the app's update check ignores it, and `--latest=false` keeps GitHub's "Latest" badge on
the app's own release. A changed pack set is published as a new tag (`texts-4`, …): change `RELEASE_TAG` in
`commentary.py`, rebuild, commit the manifest, and create that release; old releases stay for older app versions.

### Testing before publishing

In the hidden developer tools (tap the version in About seven times), "Commentary packs" offers:

- **Install a pack from a file**: pick a commentary's zip from `build/commentary-packs/` copied to the phone. It is installed only
  if its SHA-256 is the manifest's, exactly as a download would be.
- **Download from**: an https folder URL to fetch the packs from instead of the release, e.g. a draft or test release
  of your own (`https://github.com/<you>/<repo>/releases/download/<tag>/`). Android refuses plain http, so for files on
  the computer use the option above.

### Works taken whole

Most commentaries come in whole from the Sefaria export, one pack each: every work listed in
`commentary-works.tsv` (its id, its names, the export paths of its Hebrew versions). `works.py` and `placement.py`
make them:

```
python3 -I tools/learning-texts/commentary.py lock works         # re-pin them all (and Sefaria's links), then build
python3 -I tools/learning-texts/commentary.py lock bavli-rashba  # re-pin one
```

- **Versions.** For each book a work comments on, the lock takes the version with the freest licence (public domain
  or CC0, then CC BY, then CC BY-SA, then non-commercial; Torat Emet's texts count as non-commercial whatever their
  field says), the fullest of those. A version whose licence field is "unknown" or empty comes last: Sefaria's guidance
  (developers.sefaria.org, "Copyright and Data Use") is that unknown licences "should be treated as CC-BY-NC unless
  clarified otherwise", so it is taken only for a book no other version has, and the pack is non-commercial, its
  licence shown as "Licence not stated by Sefaria; treated as CC BY-NC per Sefaria's guidance".
  `commentary-unknown-licences.tsv` lists every such version. It pins the version, the book's index
  (`schemas/…`: how the work is keyed and what it comments on), Sefaria's links (`links/links*.csv`, 700 MB) and the
  Torah's text.
- **More books for a published pack.** A published pack never changes. When books turn up for one (a book only an
  unknown-licence version has, say), they go into a pack of their own beside it, `<id>-more` ("Radak, more books"),
  named in the last column of `commentary-works.tsv`; its lock takes only the books the published pack lacks.
- **Held.** `works.HELD` keeps a work out whatever its licence (Steinsaltz on the Yerushalmi, for now).
- **Placing.** Each comment goes on a segment of the bundled text by the first of these that works (`placement.py`):
  1. its own address, when the work is keyed as the base text is (chapter, mishnah, comment). A work whose addresses
     and links mostly disagree is not keyed as its index says (Marit HaAyin's "10b:2" is its second note on 10b), and
     goes by its links;
  2. a link of type commentary, parshanut or targum from it to a segment of the book it comments on (other links
     cite other passages);
  3. its dibbur hamatchil, for a work keyed by daf or chapter only: the segment of that daf whose words hold it, the
     comments kept in their order and between their linked neighbours. Used only for a work where, tried on its
     linked comments, it finds the linked segment at least 95% of the time.
  4. for five works that quote Rashi and Tosafot as often as the Gemara (the Maharsha's two, the Rashash, Penei
     Yehoshua, Shita Mekubetzet; `works.GLOSSED`), the headword is also matched with Rashi's and Tosafot's own
     headwords on the daf, read from those packs: only with the one a comment names ("רש״י ד״ה", "תוס׳"), else with
     all three. Abbreviations (דר״ע for דרבי עקיבא) and plene spelling are allowed for, and each source is kept in
     order only among comments on that source, since these works go through a daf's Gemara, Rashi and Tosafot in turn.
     The same 95% check decides whether it is used.
- **On the amud or chapter.** A work on the Bavli, the Mishnah, the Tanakh or the Mishneh Torah that places under
  90% of its comments on a line files the rest under their amud (the address `12b` in its `.idx`) or chapter (`12`),
  which the reader shows below a line's own comments, under "On this amud" or "On this chapter", on every line of it. Only where the amud is sure: by the comment's own daf in a tractate whose linked comments
  are on the amud they are filed under 98% of the time (at least 50 of them), else by its neighbours, a comment
  between two that lines place on one amud being on that amud, used only if that rule gives the right amud for
  98% of the comments lines place. Such a work is a pack when 98% of its comments are placed on a line or an amud.
- **Taken or not.** A work is made a pack when at least 90% of its comments are placed (on a line, or as above). The alignment report lists
  each pack's share by each way, and every work left out with the reason.
- **Torah.** The reader has no Torah yet. A commentary's Torah books are placed on the Torah's own text and kept in
  its pack (`Genesis.txt`, …), ready for when it does. A work only on the Torah is built into
  `build/commentary-packs/torah-only/` and left out of the manifest until then; the report marks those packs.
- **Publishing.** Upload the zips in `build/commentary-packs/` itself (each one the manifest names, a file per
  commentary not built in), never `torah-only/`.

## The page view's margins (experimental)

The reader's experimental page view (tzurat hadaf) sets an amud as a Vilna page: the Gemara from the bundled text, Rashi
and Tosafot (and Rabbeinu Chananel, Rabbeinu Gershom, Tosafot Yeshanim, Gilyon HaShas in the margins) from the
commentary packs on the phone, and three references from Sefaria's links, built into `app/src/main/assets/tzurat-hadaf/`
(committed, about 4 MB, 0.65 MB compressed):

```
python3 -I tools/learning-texts/tzurat_hadaf.py        # rewrite the margins from the pinned links
python3 -I tools/learning-texts/tzurat_hadaf.py lock   # re-pin Sefaria's table of contents (the Hebrew titles), then rebuild
```

| Margin | From | Licence |
|---|---|---|
| עין משפט נר מצוה | Sefaria's links of type "ein mishpat / ner mitsvah" and "ein mishpat" from a Gemara segment to the Mishneh Torah, Smag, Tur and Shulchan Arukh | Sefaria's links (no licence field; CC BY-NC, as Sefaria's guidance treats unmarked data) |
| מסורת הש״ס | links of type "mesorat hashas" (to the Bavli, Yerushalmi, Mishnah, Tosefta, midrashim) | as above |
| תורה אור | links from a Gemara segment to a verse of Tanakh (most carry no type) | as above |

The links are the ones `commentary.lock.tsv` pins (`sefaria-links`); the Hebrew titles come from Sefaria's
`table_of_contents.json`, pinned in `tzurat-hadaf.lock.tsv`. Each entry is worded by the script, in the abbreviations a
Vilna page uses ("מיי׳ פ״א מהל׳ קריאת שמע הל׳ ט, סמג עשין יח, טוש״ע או״ח סי׳ רלה סעי׳ א"); nothing is taken from a printed
or digital page. Hagahot HaBach is not on Sefaria, so the page has none.

The layout is the app's own (`core/.../dafpage/DafPageLayout.kt`). Its fonts are Culmus's and the Mekorot project's,
cut after the old printed faces: Mekorot-Vilna (regular and bold, GPL 2.0) for the square letters, after the Vilna
print's own type, and Mekorot (SIL OFL 1.1) for the Rashi script. Each ships as a font file of its own, with
its licence in `app/src/main/assets/fonts/`. The two text faces are thickened by the print's ink spread (0.014 em for
the square letters, 0.010 em for the Rashi script; their advance widths kept, so no line moves) by
`tools/page-fonts/ink_spread.py` (fontTools and skia-pathops), from the upstream files:

```
python3 -I tools/page-fonts/ink_spread.py Mekorot-Vilna.ttf app/src/main/res/font/mekorot_vilna.ttf 0.014 "Mekorot-Vilna Daf"
python3 -I tools/page-fonts/ink_spread.py Mekorot-Medium.ttf app/src/main/res/font/mekorot_medium.ttf 0.010 "Mekorot Daf"
```

Baked into the fonts, the weight costs the phone nothing to draw, and the app and the screenshot test draw the same
files. They have no ׳ ״ ־, so `printable()` sets ' " - in their place. To
look at pages on a computer, `DafPageScreenshotTest` draws them as PNGs with the same code and fonts:

```
./gradlew :core:test --tests '*DafPageScreenshotTest' --rerun -PdafPageScreenshots=/some/folder -PdafPagePacks=/unpacked/packs
```

Two more flags help to measure a page against the print. `-PdafPageScans=/folder` takes JPEGs named like the PNGs
(`Berakhot-2a.jpg`) and writes `<page>-compare.png`, the scan on the left and the render on the right at one height.
The Vilna scans used were the Internet Archive's `Talmud_Bavli_Vilna_images` (Public Domain Mark), and they stay
outside the repository. `-PdafPageWording=/folder` sets the Gemara in the Vilna wording from its downloads unpacked there
(`vilna-berakhot/Berakhot.tb` …), and `-PdafPageSquareFont=/file.ttf` sets it in another font, to try one.

The proportions in `DafPageSpec` were measured on the scans of Berakhot 2a, 39b and 64a and Bava Metzia 59b: the column
widths and gaps, the margins, the line pitch of each kind of text, the size of the opening frame. Only those
measurements were taken; nothing of the scans is in the app. The layout follows the print's rules: under the Gemara, the
commentary with more to come widens over its place; the long margin works fill the outer margin and run on across the
foot; lines are justified by their spaces, then by widening the letters a little (at most 8%).

### The Gemara in the Vilna wording

The reader's Bavli (the William Davidson text) spells out the abbreviations every printed Gemara keeps (ר׳, א״ר, אח״כ,
ת״ר, whatever the edition: Vilna, Oz VeHadar, Metivta, Steinsaltz) and is punctuated as a translation is. The page view
sets it instead in Hebrew Wikisource's Talmud Bavli (CC BY-SA 4.0, by way of Sefaria's export, already pinned in
`sources.lock.tsv`): the printed wording, abbreviations and all, with a colon where a passage ends, segment for segment
as the Davidson text. Without the download, the page sets the reader's text without its periods and colons, a colon
ending each passage before a mishnah, its Gemara or a new perek.

```
python3 -I tools/learning-texts/vilna_wording.py          # build/page-texts/vilna-<tractate>.zip and the manifest
python3 -I tools/learning-texts/vilna_wording.py survey   # what is left in brackets, to check the cleaning
```

Changed: the markup (as `build.py` cleans the Bavli), the verse references Wikisource adds in brackets (the print gives
them in its Torah Or margin), and ASCII quote marks, which become ׳ and ״. A bracket of Vilna's own ("(לא)", "(אמר
רב)") has no book name, and stays.

Each tractate is a download of its own, 11-212 KB (3.4 MB for all 37; Shekalim has none, its Vilna pages being the
Yerushalmi's), in the commentary packs' format, listed in `app/src/main/assets/tzurat-hadaf/vilna-wording.tsv` and kept
apart from the commentaries, so the reader never lists it. The page uses an amud's wording only where its segments
match the reader's text, and sets the reader's text otherwise or without the download. Publishing: upload
`build/page-texts/*.zip` to the release the manifest's `#base` names (texts-3), with the commentary packs.

Square fonts tried against the scans, side by side: Frank Ruhl Libre, Noto Serif Hebrew (62.5-100% of its width),
David Libre, Ezra SIL, and Culmus's Frank Ruehl, Hadasim, Keter YG, Shofar and Mekorot-Vilna. For the Rashi script:
Noto Rashi Hebrew and Mekorot (Regular, Medium, Rashi). Mekorot-Vilna has the Vilna type's shapes and breaks lines as
the print does; Mekorot Medium is the nearest to the print's Rashi script in shape and colour.

### Portal HaDaf HaYomi

The page view and the Daf Yomi reader link to the amud's "צורת הדף" page on Portal HaDaf HaYomi
(`https://www.daf-yomi.com/DafYomi_Page.aspx?vt=1&id=N`, an address the site itself lists as a permanent link). The
page opens in a window of the app's own (`app/.../feature/dafpage/PortalScreen.kt`), live from the site and unchanged,
with the site's name over it; nothing of it is downloaded or kept. The site's terms allow its pages for personal use and
forbid publishing them (§8). Its ids run one per amud through the Shas in the Daf Yomi's order from 1 (Berakhot 2a) to 5406 (Niddah 73a),
each tractate over its Vilna amudim; Kinnim's 22a is Meilah 22a's page (5232, titled "מעילה קנים כב ע״א"), and Kinnim
runs 22b-25a (5233-5238), Tamid 25b-33b, Middot 34a-37b. `core/.../dafpage/VilnaShas.kt` has each tractate's first id;
`VilnaShasTest` checks 77 ids against the titles of the Portal's own pages, read on 3 December 2026 (every tractate's first amud, the last ones, the Kinnim seam, 16 at random).
