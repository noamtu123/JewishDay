# SPDX-License-Identifier: GPL-3.0-or-later
"""Books stored as independent brotli blocks, so the reader decodes only the part of a book it shows (see README.md).

A book `<name>.txt` (a line per segment or comment) becomes:
- `<name>.tb`: its lines in blocks of about BLOCK bytes, each encoded with a byte per Hebrew letter or point (ENCODING)
  and then compressed on its own (brotli, quality 11), one after another;
- `<name>.blk`: a line per block, "first-line line-count offset length", tab-separated.
A commentary's blocks end only between two addresses of its .idx, so one segment's comments are always in one block.

Why this, measured on 64 KB blocks of Rashi on the Bavli, the vocalized Bavli and the Tanakh with teamim (sizes as a
share of deflate's, which is what the APK did): xz -9e 89-91%, brotli q11 87-89%, zstd -22 with a dictionary trained
per corpus 83-103%, PPMd order 32 75-83%; a byte per Hebrew character before each: brotli 80-82%, xz 81-84%, zstd 75-90%,
PPMd 68-73%; the nikud in a stream of its own made it worse (83-111%). PPMd would be the smallest, but no decoder for it
fits a phone (no Java one; it needs about 256 MB to decode at that order, and decodes several times slower); zstd with
a dictionary needs a native library on every ABI and loses on the Tanakh. So brotli (org.brotli:dec, pure Java, MIT),
with a byte per Hebrew character first: 18-20% smaller than deflate, and a 64 KB block decodes in about 0.5 ms on a
desktop JVM, where reading a whole tractate with deflate took 2.6 ms. The output depends only on the input and the
encoder's version, which is checked (ENCODER).

Measured again (December 2026) on 26 MB of these blocks (the Bavli, Rashi, Tosafot and Steinsaltz on it, the Kessef
Mishneh, the Tanakh), against them as they are: 128 KB blocks -3.9%, 256 KB blocks -6.9%; a dictionary trained per
work (zstd's trainer, 96 KB) given to brotli -7.5%, to zstd -7.9%; zstd with no dictionary +1.1%; a 96 KB dictionary
and 256 KB blocks together -10.8% (on the four Bavli works). Kept as it is: 256 KB blocks take four times as long to
decode (1.98 ms against 0.57 on a desktop JVM, about 10-15 ms against 3-5 on a mid phone) and four times the memory
for each kept block; brotli's raw dictionary (-D) is not read reliably by org.brotli:dec 0.1.2, the decoder on Maven
(8 of 160 blocks failed), so it would mean carrying a newer decoder's source; zstd needs a native library. Ten percent
of the texts is about 5 MB of the APK; a compressor of our own (PPMd-like, the best measured) would add only a few
percent more, at many times the decoding cost.

ENCODING: a character below U+0080 is its own byte; U+0590-U+05FF (Hebrew letters, nikud, teamim, maqaf, geresh) is
0x80 + (its code - 0x0590), 0x80-0xEF; any other is 0xFF followed by its UTF-8 bytes.

    python3 -I tools/learning-texts/blocks.py texts DIR…       # convert every base text's <name>.txt under DIR, in place
    python3 -I tools/learning-texts/blocks.py commentary DIR…  # the same, for commentaries (cut by their .idx)
"""

import concurrent.futures
import functools
import os
import subprocess
import sys

BLOCK = 64 * 1024
WINDOW = 16  # 2^16 bytes: a block fits, and the decoder needs no more memory than that
QUALITY = 11
ENCODER = "brotli 1.2.0"


def check_encoder():
    found = subprocess.run(["brotli", "--version"], capture_output=True, text=True, check=True).stdout.strip()
    if found != ENCODER:
        raise SystemExit(f"blocks.py needs {ENCODER} for byte-identical output; found {found!r}")


def compress(data):
    return subprocess.run(["brotli", "-q", str(QUALITY), "-w", str(WINDOW), "-c"], input=data, capture_output=True,
                          check=True).stdout


def encode(text):
    """A text with a byte per Hebrew character (ENCODING in the docstring)."""
    out = bytearray()
    for char in text:
        code = ord(char)
        if code < 0x80:
            out.append(code)
        elif 0x0590 <= code <= 0x05FF:
            out.append(0x80 + code - 0x0590)
        else:
            out.append(0xFF)
            out += char.encode("utf-8")
    return bytes(out)


def decode(data):
    """encode, undone."""
    out, i = [], 0
    while i < len(data):
        byte = data[i]
        if byte < 0x80:
            out.append(chr(byte))
            i += 1
        elif byte < 0xF0:
            out.append(chr(0x0590 + byte - 0x80))
            i += 1
        elif byte == 0xFF:
            lead = data[i + 1]
            size = 1 if lead < 0x80 else 2 if lead < 0xE0 else 3 if lead < 0xF0 else 4
            out.append(data[i + 1:i + 1 + size].decode("utf-8"))
            i += 1 + size
        else:
            raise ValueError(f"Byte {byte:#x} is not in the encoding")
    return "".join(out)


def decompress(data):
    return subprocess.run(["brotli", "-d", "-c"], input=data, capture_output=True, check=True).stdout


@functools.lru_cache(maxsize=None)
def read_text(base):
    """A book's text from <base>.txt, or from its blocks (<base>.tb, <base>.blk), as the app would read it."""
    if os.path.exists(base + ".txt"):
        with open(base + ".txt", encoding="utf-8") as text:
            return text.read()
    packed = open(base + ".tb", "rb").read()
    parts = []
    for row in open(base + ".blk", encoding="utf-8").read().splitlines():
        _, _, offset, length = (int(field) for field in row.split("\t"))
        parts.append(decode(decompress(packed[offset:offset + length])))
    return "".join(parts)


def cuts(lines, breaks):
    """Where each block starts (line numbers): every BLOCK bytes or so, at a line in [breaks] (None: any line)."""
    starts, size = [0], 0
    for number, line in enumerate(lines):
        if number and size >= BLOCK and (breaks is None or number in breaks):
            starts.append(number)
            size = 0
        size += len(encode(line)) + 1
    return starts


def blocked(text, breaks=None, pool=None):
    """(.tb bytes, .blk text) for a book's text ([breaks]: the lines a block may start at)."""
    lines = text.decode("utf-8").removesuffix("\n").split("\n")
    starts = cuts(lines, breaks)
    bounds = list(zip(starts, starts[1:] + [len(lines)]))
    chunks = [encode("\n".join(lines[a:b]) + "\n") for a, b in bounds]
    packed = list((pool.map(compress, chunks) if pool else map(compress, chunks)))
    table, offset = [], 0
    for (a, b), data in zip(bounds, packed):
        table.append(f"{a}\t{b - a}\t{offset}\t{len(data)}")
        offset += len(data)
    return b"".join(packed), ("\n".join(table) + "\n").encode()


def index_breaks(index):
    """The lines a commentary's block may start at: the first line of each address in its .idx."""
    return {int(row.split("\t")[1]) for row in index.decode().splitlines() if row}


def convert(directory, pool, commentary):
    """Turns each <name>.txt under [directory] into <name>.tb and <name>.blk ([commentary]: cut only by its .idx)."""
    for root, _, files in os.walk(directory):
        for name in sorted(files):
            if not name.endswith(".txt") or name in ("NOTICE.txt", "pack.txt", "sources.txt"):
                continue
            base = os.path.join(root, name[:-4])
            text = open(base + ".txt", "rb").read()
            breaks = index_breaks(open(base + ".idx", "rb").read()) if commentary else None
            packed, table = blocked(text, breaks, pool)
            with open(base + ".tb", "wb") as out:
                out.write(packed)
            with open(base + ".blk", "wb") as out:
                out.write(table)
            os.remove(base + ".txt")


if __name__ == "__main__":
    check_encoder()
    if sys.argv[1:2] not in (["texts"], ["commentary"]):
        raise SystemExit(__doc__)
    with concurrent.futures.ThreadPoolExecutor(os.cpu_count() or 4) as threads:
        for folder in sys.argv[2:]:
            convert(folder, threads, sys.argv[1] == "commentary")
