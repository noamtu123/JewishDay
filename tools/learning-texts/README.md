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

Each book is `<name>.txt` (one segment per line, UTF-8, nikud and teamim kept, `<b>…</b>` the only
markup) and `<name>.idx` (tab-separated: `S key line [title]` a section starts, `P page line` a Vilna
page starts, `C line` a line continues the segment above it, `N line` a line is a footnote to it). See `build.py` for the details, and
`core/.../reader/TextIndex.kt` for the reader's side.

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

Commentaries are not bundled: the reader downloads them one pack per commentary per corpus (Rashi on the Bavli,
Penei Moshe on the Yerushalmi, …). `commentary.py` builds them from the Sefaria export, pinned in
`commentary.lock.tsv` like the base texts:

```
python3 -I tools/learning-texts/commentary.py         # build/commentary-packs/<pack>.zip (not committed)
python3 -I tools/learning-texts/commentary.py lock    # re-pin to the current files, then build
python3 -I tools/learning-texts/commentary.py lock ID… # re-pin just those packs (a new one, say), then build
```

Each zip holds, per base book, `<book>.txt` (one comment per line, the dibbur hamatchil bold) and `<book>.idx`
(`address first count`: the base segment, numbered as the reader numbers it, and its comments' lines), plus
`pack.txt` with the pack's id. The build is deterministic (fixed timestamps, sorted entries), so a rebuild from the
same lock gives byte-identical zips. It writes, and these are committed:

- `app/src/main/assets/commentary-packs.tsv`: the manifest the app reads (id, names, licence, size, SHA-256, …).
- `tools/learning-texts/commentary-alignment.md`: how many of each pack's comments land on a segment of the
  bundled base text, the volumes left out for their licence field, and the first misses.

Most packs come from the Sefaria export. Two, `tanakh-wikisource-biur` and `mishnah-wikisource-biur`, are Hebrew
Wikisource's own ביאור of every chapter of Nach and of the Mishnah (CC BY-SA 4.0; `biur.py`): the word glosses
(`{{ב|word|gloss}}`) and notes on each verse or mishnah, with a Hebrew translation beside the Aramaic verses of
Daniel and Ezra. Each chapter page is pinned in the same lock by its revision id (`index.php?oldid=…&action=raw`,
which always gives the same bytes), with its size and SHA-256, and fetched fifty at a time through the API, which
gives those very bytes. Each zip carries `sources.txt`, every page and revision it was made from, for the licence's
attribution. A few Nach chapters number their verses as other editions do (I Samuel 24, Jeremiah 31); those
verses' glosses are filed by their text under the bundled text's number, and the alignment report lists them.

### A test build with the packs inside

Before the packs are published, downloads have nothing to fetch. To try the commentary on a phone anyway, build a
test APK with every pack inside it:

```
python3 -I tools/learning-texts/commentary.py
./gradlew :app:assembleRelease -PbundleCommentaryPacks
```

The zips in `build/commentary-packs/` go into the APK under `assets/commentary-bundled/`; at its first start the app
unpacks each into its packs folder, checked against the manifest's SHA-256 like a download. Settings shows them as
built in, with no Remove. The property is off by default and never used for a release: without it the build has no
extra task or asset, so the APK is the one F-Droid rebuilds. (The APK is about 60 MB larger.)

### Publishing (the owner runs this; nothing is uploaded by the build)

The manifest points at the GitHub release `texts-1`. After building, from the repository root:

```
gh release create texts-1 build/commentary-packs/*.zip --repo noamtu123/JewishDay \
  --title "Learning texts 1" --notes "Commentary packs for the in-app reader (see tools/learning-texts/README.md)." \
  --latest=false
```

The release has no APK, so the app's update check ignores it, and `--latest=false` keeps GitHub's "Latest" badge on
the app's own release. A changed pack set is published as a new tag (`texts-2`, …): change `RELEASE_TAG` in
`commentary.py`, rebuild, commit the manifest, and create that release; old releases stay for older app versions.

### Testing before publishing

In the hidden developer tools (tap the version in About seven times), "Commentary packs" offers:

- **Install a pack from a file**: pick a zip from `build/commentary-packs/` copied to the phone. It is installed only
  if its SHA-256 is the manifest's, exactly as a download would be.
- **Download from**: an https folder URL to fetch the packs from instead of the release, e.g. a draft or test release
  of your own (`https://github.com/<you>/<repo>/releases/download/<tag>/`). Android refuses plain http, so for files on
  the computer use the option above.
