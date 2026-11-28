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
| `bavli` | Wikisource Talmud Bavli | Sefaria export | CC-BY-SA |
| `yerushalmi` | H. W. Guggenheimer, *The Jerusalem Talmud* (De Gruyter 1999–2015), Hebrew text | Sefaria export | CC-BY |
| `mishnah` | Mishnah after the Kaufmann manuscript, ed. Dan Be'eri | Sefaria export | Public domain |
| `rambam` | Wikisource Mishneh Torah (a few lost halachot from he.wikisource's own chapter pages) | Sefaria export, he.wikisource | CC-BY-SA |
| `tanakh` | Miqra al pi ha-Masorah | Sefaria export | CC-BY-SA |
| `kitzur` | קיצור שולחן ערוך מנוקד | he.wikisource | CC-BY-SA |

Shemirat HaLashon is not bundled: its only digital edition (Torat Emet) is non-commercial.

## Format

Each book is `<name>.txt` (one segment per line, UTF-8, nikud and teamim kept, `<b>…</b>` the only
markup) and `<name>.idx` (tab-separated: `S key line [title]` a section starts, `P page line` a Vilna
page starts, `C line` a line continues the segment above it). See `build.py` for the details, and
`core/.../reader/TextIndex.kt` for the reader's side.

What the edition does not have, the reader does not open: the Bavli cycle's Shekalim, Kinnim and Middot
(no amud-by-amud text in this edition), Yerushalmi Niddah 13 (the edition breaks off without marking
it), the Kitzur's "Klalim" day and Adar II's Hilchot Shmita (the review offered beside it is shown).
