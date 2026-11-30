"""Draw the collectible Pintland stickers: 16x16 pixel art from the grids below, given a white
die-cut edge like a real sticker (20x20 PNGs). Our own work, CC0.

    python tools/assets/make_stickers.py
"""
import pathlib

from PIL import Image

ROOT = pathlib.Path(__file__).resolve().parents[2]
OUT = ROOT / "pintland-log-server/src/main/resources/bundle/assets/pintland_log/textures/gui/stickers"

PAL = {
    ".": None, "k": (34, 26, 20), "w": (244, 240, 230), "g": (140, 140, 146), "G": (90, 90, 96), "y": (238, 196, 62),
    "Y": (176, 128, 30), "r": (176, 46, 38), "R": (120, 28, 22), "b": (60, 90, 160), "B": (30, 50, 100), "c": (90, 170, 200),
    "n": (130, 86, 52), "N": (88, 56, 32), "l": (96, 168, 64), "L": (52, 110, 40), "o": (230, 128, 40), "p": (150, 70, 160),
    "s": (220, 196, 150), "t": (60, 140, 120),
}

ART = {
    "anchor": [
        "......kk........", ".....kggk.......", ".....kggk.......", "......kk........", "...kkkggkkk.....", "......gg........",
        "......gg........", "......gg........", "......gg........", ".k....gg....k...", ".gk...gg...kg...", "..gk..gg..kg....",
        "...ggkggkgg.....", "....gggggg......", "......gg........", "................"],
    "rum-bottle": [
        "......kk........", "......nn........", "......nn........", ".....kNNk.......", "....kLLLLk......", "....kLLLLk......",
        "...kLLLLLLk.....", "...kLssssLk.....", "...kLsRRsLk.....", "...kLsRRsLk.....", "...kLssssLk.....", "...kLLLLLLk.....",
        "...kLLLLLLk.....", "...kLLLLLLk.....", "....kkkkkk......", "................"],
    "tankard": [
        "................", "...wwwwwww......", "..wwwwwwwww.....", "..kYYYYYYYk.....", "..kyyyyyyykkk...", "..kyYyyYyyk.k...",
        "..kyYyyYyyk.k...", "..kyYyyYyyk.k...", "..kyYyyYyyk.k...", "..kyYyyYyyk.k...", "..kyyyyyyykkk...", "..kYYYYYYYk.....",
        "..kkkkkkkkk.....", "................", "................", "................"],
    "compass-rose": [
        ".......k........", ".......r........", "......krk.......", "......krk.......", "..k..kRrRk..k...", "...kkRwwwRkk....",
        "....kwwkwwk.....", "kgggkwkkkwkgggk.", "....kwwkwwk.....", "...kkGwwwGkk....", "..k..kGgGk..k...", "......kgk.......",
        "......kgk.......", ".......g........", ".......k........", "................"],
    "ship": [
        ".......k........", ".......kr.......", "...w...k...w....", "..www..k..www...", "..wwww.k.wwww...", ".wwwww.kwwwww...",
        ".wwwww.kwwwww...", "..wwww.k.wwww...", ".......k........", "nnnnnnnnnnnnnnn.", ".NnnnnnnnnnnnN..", "..NNNNNNNNNNN...",
        "bbbbbbbbbbbbbbbb", ".bbccbbbccbbbcc.", "................", "................"],
    "parrot": [
        "......rrr.......", ".....rrrrr......", "....rrwkrrY.....", "....rrrrrYY.....", "....rrrrrY......", "...rrrrrr.......",
        "...rybbrr.......", "..rrybbrr.......", "..rrybbbr.......", "..rryybbr.......", "...rryybb.......", "....rrbbb.......",
        ".....kk.bb......", "....nnnnnnn.....", ".....k..k.......", "................"],
    "treasure-map": [
        "................", ".sssssssssssss..", ".snnsssssssssn..", ".ssssk.sssssss..", ".sssss.k.sssss..", ".ssssssss.kssss.",
        ".sssssssssss.s..", ".sssssssss.ssss.", ".ssssssss.sssss.", ".sssssrsr.ssss..", ".ssssssrsssssss.", ".sssssrsrsssss..",
        ".snsssssssssnss.", ".sssssssssssss..", "................", "................"],
    "skull": [
        "....wwwwwww.....", "...wwwwwwwww....", "..wwwwwwwwwww...", "..wkkwwwwwkkw...", "..wkkkwwwkkkw...", "..wkkwwwwwkkw...",
        "..wwwwwkwwwww...", "...wwwkkkwww....", "....wwwwwww.....", "....wkwkwkw.....", "w....wwwww....w.", ".ww.........ww..",
        "...ww.....ww....", ".....ww.ww......", "...ww.....ww....", ".ww.........ww.."],
    "cannon": [
        "................", "................", "................", ".kkkkkkkkkk.....", "kGGGGGGGGGGkk...", "kGgggggggggGGk..",
        "kGGGGGGGGGGkk...", ".kkkkkkkkkk.....", "...nnnnnn.......", "..nNNNNNNn......", ".knNk..knNk.....", ".kNNk..kNNk.....",
        "..kk....kk......", "................", "k.k.............", "................"],
    "lighthouse": [
        "......kyk.......", ".....kyyyk......", "....kkkkkkk.....", ".....kwwwk......", ".....krrrk......", ".....kwwwk......",
        "....kkrrrkk.....", "....kwwwwwk.....", "....krrrrrk.....", "....kwwwwwk.....", "...kkrrrrrkk....", "...kwwwwwwwk....",
        "..kkkkkkkkkkk...", ".ggggggggggggg..", "bbbbbbbbbbbbbbbb", "................"],
    "barrel": [
        "................", "....kkkkkkk.....", "...kNnnnnnNk....", "..kGGGGGGGGGk...", "..knnnnnnnnnk...", "..knNnnnnnNnk...",
        "..knNnnnnnNnk...", "..kGGGGGGGGGk...", "..knNnnnnnNnk...", "..knNnnnnnNnk...", "..knnnnnnnnnk...", "..kGGGGGGGGGk...",
        "...kNnnnnnNk....", "....kkkkkkk.....", "................", "................"],
    "kraken": [
        "......pppp......", ".....pppppp.....", "....pppppppp....", "....pwkppwkp....", "....pppppppp....", ".....pppppp.....",
        "...p.pppppp.p...", "..pp.pp..pp.pp..", ".pp..pp..pp..pp.", ".p..pp....pp..p.", ".pp.p......p.pp.", "..ppp......ppp..",
        "bbbbbbbbbbbbbbbb", ".bbccbbbbccbbbb.", "................", "................"],
    "crown": [
        "................", "................", "..y....y....y...", "..yy..yyy..yy...", "..yyy.yyy.yyy...", "..yyyyyyyyyyy...",
        "..yryyybyyyry...", "..yyyyyyyyyyy...", "..YYYYYYYYYYY...", "..yyyyyyyyyyy...", "...............", "................",
        "................", "................", "................", "................"],
    "aleforge": [
        "..kkkkkkkkkkk...", "..kYYYYYYYYYk...", "..kYyyyyyyyYk...", "..kYyykkkyyYk...", "..kYykwwwkyYk...", "..kYyykkkyyYk...",
        "..kYyyykyyyYk...", "..kYyykkkyyYk...", "..kYyyyyyyyYk...", "...kYyyyyyYk....", "...kYYyyyYYk....", "....kYYyYYk.....",
        ".....kYYYk......", "......kYk.......", ".......k........", "................"],
    "hoegaarden": [
        "................", "...kkkkkkkkk....", "..kbbbbbbbbbk...", "..kbwwwwwwwbk...", "..kbwbbbbbwbk...", "..kbwbwwwbwbk...",
        "..kbwbwbwbwbk...", "..kbwbwwwbwbk...", "..kbwbbbbbwbk...", "..kbwwwwwwwbk...", "..kbbbbbbbbbk...", "...kbbbbbbbk....",
        "....kbbbbbk.....", ".....kbbbk......", "......kbk.......", ".......k........"],
    "golden-ducket": [
        "................", ".....kkkkk......", "...kkyyyyykk....", "..kyyYYYYYyyk...", "..kyYyyyyyYyk...", ".kyYyykkkyyYyk..",
        ".kyYykyyykyYyk..", ".kyYykyyykyYyk..", ".kyYykyyykyYyk..", ".kyYyykkkyyYyk..", "..kyYyyyyyYyk...", "..kyyYYYYYyyk...",
        "...kkyyyyykk....", ".....kkkkk......", "................", "................"],
}


def sticker(rows):
    art = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = art.load()
    for y, row in enumerate(rows[:16]):
        for x, ch in enumerate(row[:16]):
            c = PAL.get(ch)
            if c:
                px[x, y] = c + (255,)
    out = Image.new("RGBA", (20, 20), (0, 0, 0, 0))
    o = out.load()
    for y in range(16):
        for x in range(16):
            if px[x, y][3]:
                for dy in (-1, 0, 1):  # white die-cut edge, one pixel around the art
                    for dx in (-1, 0, 1):
                        o[x + 2 + dx, y + 2 + dy] = (250, 248, 240, 255)
    # a faint shadow under the sticker
    shadow = Image.new("RGBA", (20, 20), (0, 0, 0, 0))
    sp = shadow.load()
    for y in range(20):
        for x in range(20):
            if o[x, y][3] and x + 1 < 20 and y + 1 < 20:
                sp[x + 1, y + 1] = (40, 30, 20, 70)
    shadow.alpha_composite(out)
    shadow.alpha_composite(art, (2, 2))
    return shadow


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    for name, rows in ART.items():
        sticker(rows).save(OUT / f"{name}.png")
    print("wrote", len(ART), "stickers to", OUT)


if __name__ == "__main__":
    main()
