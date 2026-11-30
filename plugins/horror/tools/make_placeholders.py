"""Writes placeholder scare images into the resource pack so everything runs before real art exists.

WARNING: this overwrites the real scare images. Use tools/import_images.py for your own pictures.

    python tools/make_placeholders.py

Creates resourcepack/assets/tipsyvibes/textures/font/catch_0..3.png (catch scare frames) and
ambush_0..4.png (ambush flash images). Replace any of them with real art of the same name;
keep them 16:9. Standard library only.
"""
import math
import os
import random
import struct
import zlib

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "resourcepack", "assets", "tipsyvibes", "textures", "font")
W, H = 160, 90


def png(path, pixels):
    """pixels: list of rows, each a list of (r, g, b, a)."""
    raw = b"".join(b"\x00" + bytes(c for px in row for c in px) for row in pixels)

    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)

    with open(path, "wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n")
        f.write(chunk(b"IHDR", struct.pack(">IIBBBBB", W, H, 8, 6, 0, 0, 0)))
        f.write(chunk(b"IDAT", zlib.compress(raw, 9)))
        f.write(chunk(b"IEND", b""))


def canvas(seed, base=12, noise=22):
    rnd = random.Random(seed)
    return [[[min(255, base + rnd.randint(0, noise))] * 3 + [255] for _ in range(W)] for _ in range(H)]


def ellipse(img, cx, cy, rx, ry, shade, soft=1.0):
    for y in range(max(0, int(cy - ry - 2)), min(H, int(cy + ry + 3))):
        for x in range(max(0, int(cx - rx - 2)), min(W, int(cx + rx + 3))):
            d = ((x - cx) / rx) ** 2 + ((y - cy) / ry) ** 2
            if d <= 1:
                k = 1 - (d ** 4) * (1 - soft)
                for i in range(3):
                    img[y][x][i] = int(img[y][x][i] * (1 - k) + shade * k)


def face(img, dx=0, dy=0, mouth=10, eye=6, pale=200):
    cx, cy = W / 2 + dx, H / 2 + dy
    ellipse(img, cx, cy, 30, 40, pale, 0.3)          # head
    ellipse(img, cx - 11, cy - 8, eye, eye * 1.4, 0)  # eye sockets
    ellipse(img, cx + 11, cy - 8, eye, eye * 1.4, 0)
    ellipse(img, cx, cy + 18, 8, mouth, 0)           # mouth


def silhouette(img, cx, height, shade=0):
    top = H - height
    ellipse(img, cx, top + 7, 6, 7, shade)
    for y in range(top + 13, H):
        half = 9 if y < top + 45 else 5
        for x in range(int(cx - half), int(cx + half)):
            if 0 <= x < W:
                img[y][x][:3] = [shade] * 3


def main():
    os.makedirs(ROOT, exist_ok=True)
    # Catch frames: a pale face lurching closer, with the mouth stretching.
    for i in range(4):
        img = canvas(100 + i)
        face(img, dx=(-2, 2, -1, 1)[i], dy=(0, -1, 1, 0)[i], mouth=8 + i * 3, eye=5 + i, pale=180 + i * 15)
        png(os.path.join(ROOT, f"catch_{i}.png"), img)
    # Ambush flashes: five different images.
    img = canvas(200, base=40, noise=40)
    silhouette(img, W / 2, 70)
    png(os.path.join(ROOT, "ambush_0.png"), img)
    img = canvas(201, base=4, noise=8)
    ellipse(img, W / 2 - 14, H / 2, 4, 3, 230)
    ellipse(img, W / 2 + 14, H / 2, 4, 3, 230)
    png(os.path.join(ROOT, "ambush_1.png"), img)
    img = canvas(202)
    face(img, mouth=22, eye=9, pale=235)
    png(os.path.join(ROOT, "ambush_2.png"), img)
    img = canvas(203, base=60, noise=120)
    png(os.path.join(ROOT, "ambush_3.png"), img)
    img = canvas(204, base=10, noise=15)
    for k in range(5):
        silhouette(img, 20 + k * 30, 40 + (k % 2) * 25, shade=2)
    png(os.path.join(ROOT, "ambush_4.png"), img)
    print("wrote placeholder images to", os.path.normpath(ROOT))


if __name__ == "__main__":
    main()
