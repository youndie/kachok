#!/usr/bin/env python3
"""A Material Symbols glyph taken from a design canvas and put into the window's icon font.

    python3 scripts/glyph_from_canvas.py ARTBOARD.dc.html U+E32C PATH_START

`subset_icon_font.sh` cuts the font from the whole Material Symbols, fifteen megabytes that are not in
this repository. A canvas carries the outlines of the glyphs it draws, at the weight, fill and optical
size this UI uses, so one more glyph does not need the download (B-202). PATH_START is how the `d` of
the glyph's `<path>` begins, enough of it to name one.

The glyph added has that one shape at every weight, where a cut one varies; this UI asks for one weight.
Needs fontTools. The next run of `subset_icon_font.sh` replaces the glyph with the font's own.
"""

import re
import sys
from pathlib import Path

from fontTools.pens.transformPen import TransformPen
from fontTools.pens.ttGlyphPen import TTGlyphPen
from fontTools.svgLib.path import parse_path
from fontTools.ttLib import TTFont

FONT = Path(__file__).resolve().parent.parent / "ui/src/desktopMain/resources/fonts/MaterialSymbolsRounded.ttf"
EM = 960


def main() -> None:
    artboard, code, start = sys.argv[1:]
    codepoint = int(code.removeprefix("U+"), 16)
    paths = {d for d in re.findall(r'<path[^>]* ?d="([^"]*)"', Path(artboard).read_text()) if d.startswith(start)}
    if len(paths) != 1:
        sys.exit(f"{len(paths)} outlines in {artboard} begin with {start!r}")
    font = TTFont(FONT)
    if codepoint in font.getBestCmap():
        sys.exit(f"{code} is in the font already")
    if font["head"].unitsPerEm != EM:
        sys.exit(f"the font's em is {font['head'].unitsPerEm}, the canvas draws in {EM}")
    pen = TTGlyphPen(None)
    parse_path(paths.pop(), TransformPen(pen, (1, 0, 0, -1, 0, EM)))
    name = f"uni{codepoint:04X}"
    glyph = pen.glyph()
    # Every table is read by the old order of the glyphs before there is a new one.
    font.ensureDecompiled()
    font.setGlyphOrder([*font.getGlyphOrder(), name])
    font["glyf"][name] = glyph
    glyph.recalcBounds(font["glyf"])
    font["hmtx"][name] = (EM, glyph.xMin)
    font["gvar"].variations[name] = []
    for table in font["cmap"].tables:
        if table.isUnicode():
            table.cmap[codepoint] = name
    font.save(FONT)
    print(f"{code} added, {len(font.getBestCmap())} glyphs, {FONT.stat().st_size} bytes")


if __name__ == "__main__":
    main()
