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
