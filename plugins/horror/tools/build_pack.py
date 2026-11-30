"""Zips the resource pack and prints its SHA-1, ready to paste into config.yml.

    python tools/build_pack.py

Writes build/TipsyVibes-pack.zip from the resourcepack/ folder. The zip is deterministic
(sorted entries, fixed timestamps), so the hash only changes when the pack's contents change.
Upload the zip somewhere with a direct-download link, then set resource-pack.url and
resource-pack.sha1 in plugins/PintlandHorror/config.yml and run /horror reload.
"""
import hashlib
import os
import sys
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
PACK = os.path.normpath(os.path.join(HERE, "..", "resourcepack"))
OUT = os.path.normpath(os.path.join(HERE, "..", "build", "TipsyVibes-pack.zip"))
SKIP = {"README.md", ".DS_Store", "Thumbs.db"}


def main():
    if not os.path.isfile(os.path.join(PACK, "pack.mcmeta")):
        sys.exit(f"no pack.mcmeta in {PACK}")
    files = []
    for folder, _, names in os.walk(PACK):
        for name in names:
            if name not in SKIP:
                full = os.path.join(folder, name)
                files.append((os.path.relpath(full, PACK).replace(os.sep, "/"), full))
    files.sort()
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with zipfile.ZipFile(OUT, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        for arc, full in files:
            info = zipfile.ZipInfo(arc, date_time=(2026, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            with open(full, "rb") as f:
                z.writestr(info, f.read())
    with open(OUT, "rb") as f:
        data = f.read()
    sha1 = hashlib.sha1(data).hexdigest()
    print(f"pack:  {OUT}")
    print(f"size:  {len(data) / 1024:.1f} KB, {len(files)} files")
    print(f"sha1:  {sha1}")
    print()
    print("In plugins/PintlandHorror/config.yml:")
    print("resource-pack:")
    print('  url: "<your direct-download link>"')
    print(f'  sha1: "{sha1}"')


if __name__ == "__main__":
    main()
