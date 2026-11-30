"""Turns your own pictures into the pack's full-screen scare images.

    python tools/import_images.py --catch art/scares/4.jpg --ambush art/scares/2.jpg art/scares/3.webp ...

--catch    one picture; four "lunge" frames are made from it (each zoomed further in and a
           little brighter), which the catch scare swaps between every few ticks for motion.
--ambush   up to five pictures, one per ambush flash (E010.. in config.yml).

Every image is fitted inside a 16:9 black frame (nothing is cropped), so pictures of any shape
work. Output goes to resourcepack/assets/tipsyvibes/textures/font/ as catch_0..3.png and
ambush_0..N.png, the names scare.json already points at. Needs Pillow: pip install pillow
"""
import argparse
import os

from PIL import Image, ImageEnhance

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "resourcepack", "assets", "tipsyvibes", "textures", "font")
W, H = 960, 540


def load(path):
    im = Image.open(path)
    if im.mode in ("RGBA", "LA", "P"):
        im = im.convert("RGBA")
        bg = Image.new("RGBA", im.size, (0, 0, 0, 255))
        im = Image.alpha_composite(bg, im)
    return im.convert("RGB")


def letterbox(im, zoom=1.0):
    """Fits `im` inside W x H on black, then zooms in on the centre by `zoom`."""
    scale = min(W / im.width, H / im.height) * zoom
    resized = im.resize((max(1, round(im.width * scale)), max(1, round(im.height * scale))), Image.LANCZOS)
    frame = Image.new("RGB", (W, H), (0, 0, 0))
    frame.paste(resized, ((W - resized.width) // 2, (H - resized.height) // 2))
    return frame


def save(im, name):
    path = os.path.join(OUT, name)
    im.save(path, optimize=True)
    print(f"{name}: {os.path.getsize(path) // 1024} KB")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--catch", dest="catch_src")
    ap.add_argument("--ambush", nargs="*", default=[])
    args = ap.parse_args()
    os.makedirs(OUT, exist_ok=True)
    if args.catch_src:
        src = load(args.catch_src)
        for i, (zoom, bright) in enumerate([(1.0, 1.0), (1.12, 1.08), (1.26, 1.16), (1.42, 1.25)]):
            save(ImageEnhance.Brightness(letterbox(src, zoom)).enhance(bright), f"catch_{i}.png")
    for i, path in enumerate(args.ambush[:5]):
        save(letterbox(load(path)), f"ambush_{i}.png")


if __name__ == "__main__":
    main()
