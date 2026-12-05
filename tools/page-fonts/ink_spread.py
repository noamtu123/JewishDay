# SPDX-License-Identifier: GPL-3.0-or-later
"""Thickens a font's letters by a letterpress's ink spread, for the page view (tzurat hadaf).

    python3 -I tools/page-fonts/ink_spread.py <in.ttf> <out.ttf> <spread> <family>

The print's letters are heavier than the fonts cut after them: its ink spread round each piece of type. Each glyph's
outline is grown by <spread> (a share of the em, half on each side), round-cornered, and its advance width kept, so
lines break as they did; the result is named <family>. Baked into the font, the weight costs the phone nothing to draw,
and the app and the screenshot test draw the same file. Needs fontTools and skia-pathops.
"""

import sys

import pathops
from fontTools.pens.cu2quPen import Cu2QuPen
from fontTools.pens.ttGlyphPen import TTGlyphPen
from fontTools.ttLib import TTFont


def thicken(font, spread):
    glyf = font["glyf"]
    width = spread * font["head"].unitsPerEm
    glyphs = font.getGlyphSet()
    for name in font.getGlyphOrder():
        glyph = glyf[name]
        if glyph.isComposite() or glyph.numberOfContours <= 0:
            continue
        path = pathops.Path()
        glyphs[name].draw(path.getPen())
        outline = pathops.Path()
        outline.addPath(path)
        stroke = pathops.Path()
        stroke.addPath(path)
        stroke.stroke(width, pathops.LineCap.ROUND_CAP, pathops.LineJoin.ROUND_JOIN, 4)
        stroke.convertConicsToQuads()
        outline = pathops.op(outline, stroke, pathops.PathOp.UNION, fix_winding=True, keep_starting_points=False)
        outline.convertConicsToQuads()
        pen = TTGlyphPen(None)
        # TrueType's outer contours run clockwise; skia's fixed winding runs them the other way.
        outline.draw(Cu2QuPen(pen, max_err=1.0, reverse_direction=True))
        glyf[name] = pen.glyph()
    # Bounds and side bearings follow the new outlines; the advances stay.
    for name in font.getGlyphOrder():
        glyph = glyf[name]
        glyph.recalcBounds(glyf)
        advance, _ = font["hmtx"][name]
        font["hmtx"][name] = (advance, getattr(glyph, "xMin", 0))
    font["head"].recalcBBoxes = True


def rename(font, family):
    for record in font["name"].names:
        if record.nameID in (1, 4, 16, 21):
            record.string = family
        elif record.nameID == 6:
            record.string = family.replace(" ", "")
        elif record.nameID == 3:
            record.string = family + " (ink spread)"


def main():
    source, target, spread, family = sys.argv[1], sys.argv[2], float(sys.argv[3]), sys.argv[4]
    font = TTFont(source)
    # Tables tied to the old outlines' pixels.
    for table in ("hdmx", "LTSH", "VDMX", "DSIG"):
        if table in font:
            del font[table]
    thicken(font, spread)
    rename(font, family)
    font.save(target)


if __name__ == "__main__":
    main()
