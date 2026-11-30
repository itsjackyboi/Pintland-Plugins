"""Builds the pack's sounds from free sound packs and writes sounds.json.

    python tools/import_sounds.py <folder with the downloaded packs, extracted>

Downloads (all from opengameart.org; licences in PRIVATE-ASSETS.md):
    radio_noise_loop.wav                 Radio Noise 1                         CC0
    heartbeat.mp3_.flac                  Heartbeat (single sound)              CC0
    horror_hit_soundpack_1.zip           Horror Hit Soundpack 1                CC0
    qubodup-GhostMoans.zip               Ghost Monster Voice Moaning & Growling CC0
    ghostbreath.flac                     Ghost breath                          CC0
    Fantozzi-footsteps.7z                Fantozzi's Footsteps                  CC0
    100-CC0-wood-metal-SFX.zip           100 CC0 metal and wood SFX            CC0
    creaky_door_hinge.wav                Creaky Door Hinge Spooky              CC0
    Horror Sound Library.zip             Horror Sound Effects Library          CC-BY 3.0 (Little Robot Sound Factory)

Archives must be extracted into <folder>/extracted/<archive name without extension>/.

Every clip is mixed to mono (Minecraft only places mono sounds in 3D), trimmed, faded at both
ends so retriggering never clicks, peak-normalised and saved as Ogg Vorbis under
resourcepack/assets/tipsyvibes/sounds/. Several variants per sound are kept; Minecraft picks one at
random each time it plays. Needs: pip install soundfile numpy scipy
"""
import glob
import json
import os
import shutil
import sys

import numpy as np
import soundfile as sf
from scipy.signal import butter, resample_poly, sosfilt

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "resourcepack", "assets", "tipsyvibes"))
OUT = os.path.join(ROOT, "sounds")
SR = 44100


# ---- audio helpers ----------------------------------------------------------------------------

def load(path, sr=SR):
    data, rate = sf.read(path, always_2d=True, dtype="float64")
    mono = data.mean(axis=1)
    if rate != sr:
        g = np.gcd(rate, sr)
        mono = resample_poly(mono, sr // g, rate // g)
    return mono


def rms(x):
    return float(np.sqrt(np.mean(x ** 2))) if len(x) else 0.0


def trim(x, sr=SR, threshold_db=-45.0, keep_tail=0.05):
    """Cuts leading and trailing near-silence."""
    level = np.abs(x)
    limit = level.max() * 10 ** (threshold_db / 20)
    loud = np.nonzero(level > limit)[0]
    if len(loud) == 0:
        return x
    end = min(len(x), loud[-1] + int(keep_tail * sr))
    return x[max(0, loud[0] - int(0.005 * sr)):end]


def fade(x, sr=SR, fade_in=0.01, fade_out=0.05):
    x = x.copy()
    n_in, n_out = min(len(x) // 2, int(fade_in * sr)), min(len(x) // 2, int(fade_out * sr))
    if n_in:
        x[:n_in] *= np.linspace(0, 1, n_in)
    if n_out:
        x[-n_out:] *= np.linspace(1, 0, n_out)
    return x


def normalise(x, peak_db=-1.0):
    peak = np.abs(x).max()
    return x if peak == 0 else x * (10 ** (peak_db / 20) / peak)


def lowpass(x, hz, sr=SR, order=4):
    return sosfilt(butter(order, hz, "low", fs=sr, output="sos"), x)


def highpass(x, hz, sr=SR, order=4):
    return sosfilt(butter(order, hz, "high", fs=sr, output="sos"), x)


def pitch(x, factor):
    """Plays the clip `factor` times faster (and higher); below 1 is slower and deeper."""
    up, down = 100, int(round(100 * factor))
    return resample_poly(x, up, down)


def limit_length(x, seconds, sr=SR, fade_out=0.3):
    if len(x) > seconds * sr:
        x = fade(x[: int(seconds * sr)], sr, 0.0, fade_out)
    return x


def segments(x, length, sr=SR, step=0.25):
    """All windows of `length` seconds, every `step` seconds."""
    n, hop = int(length * sr), int(step * sr)
    return [x[i:i + n] for i in range(0, len(x) - n, hop)]


def crest(x):
    r = rms(x)
    return float(np.abs(x).max() / r) if r else 0.0


def punch(x, sr=SR):
    """Loudness of the first 300 ms after the attack: how hard a hit lands."""
    x = trim(x, sr, -30)
    return rms(x[: int(0.3 * sr)])


# ---- writing ----------------------------------------------------------------------------------

events = {}


def save(event, x, sr=SR):
    """Writes one variant of `event` (e.g. "static.hiss") and records it for sounds.json."""
    folder = event.replace(".", "/")
    os.makedirs(os.path.join(OUT, folder), exist_ok=True)
    names = events.setdefault(event, [])
    name = f"{folder}/{len(names) + 1}"
    sf.write(os.path.join(OUT, name + ".ogg"), np.clip(x, -1, 1).astype("float32"), sr, format="OGG", subtype="VORBIS")
    names.append(name)


def find(src, pattern):
    hits = sorted(glob.glob(os.path.join(src, pattern), recursive=True))
    if not hits:
        sys.exit(f"missing source: {pattern}")
    return hits


# ---- the sounds -------------------------------------------------------------------------------

def build(src):
    ex = os.path.join(src, "extracted")
    lib = os.path.join(ex, "Horror Sound Library", "Horror Sound Library", "Wav")
    if not os.path.isdir(lib):
        lib = find(ex, "**/Horror Sound Library/Wav")[0]

    # Static: real radio noise. Hiss = the steadiest seconds, softened; crackle = the seconds
    # with the most pops; harsh = the loudest seconds, driven into distortion. 1 s clips with
    # short fades, retriggered every second by the plugin.
    radio = load(find(src, "radio_noise_loop.wav")[0])
    windows = segments(radio, 1.0)
    steady = sorted(windows, key=crest)[:3]
    poppy = sorted(windows, key=crest, reverse=True)[:3]
    loud = sorted(windows, key=rms, reverse=True)[:3]
    for w in steady:
        save("static.hiss", normalise(fade(lowpass(highpass(w, 300), 3500), SR, 0.01, 0.01), -6))
    for w in poppy:
        save("static.crackle", normalise(fade(w, SR, 0.01, 0.01), -3))
    for w in loud:
        driven = np.tanh(normalise(w, 0) * 4.0)
        save("static.harsh", normalise(fade(highpass(driven, 200), SR, 0.01, 0.01), -1))

    # Heartbeat: one "bum-bum", as short as possible so fast tempos stay clean.
    beat = trim(load(find(src, "heartbeat.mp3_.flac")[0]), SR, -35)
    save("heartbeat", normalise(fade(limit_length(beat, 0.9, SR, 0.15), SR, 0.003, 0.15)))

    # Jumpscare hits: the hardest-landing bassy hits for the catch, the sharpest higher ones
    # for ambush stings. Long reverb tails are cut so a scare is a jolt, not a drone.
    hits = os.path.join(ex, "horror_hit_soundpack_1", "**", "Pitches")
    bassy = [p for p in find(src, os.path.join(hits, "*Bassy*", "*.wav"))]
    higher = [p for p in find(src, os.path.join(hits, "Mid", "*.wav"))] + find(src, os.path.join(hits, "High", "*.wav"))
    for p in sorted(bassy, key=lambda p: punch(load(p)), reverse=True)[:3]:
        save("catch.scare", normalise(fade(limit_length(trim(load(p), SR, -30), 2.5), SR, 0.002, 0.4)))
    for p in sorted(higher, key=lambda p: punch(load(p)), reverse=True)[:4]:
        save("ambush.sting", normalise(fade(limit_length(trim(load(p), SR, -30), 1.6), SR, 0.002, 0.3)))

    # Phantom hit: bone cracks (Little Robot Sound Factory, CC-BY).
    for p in find(src, os.path.join(lib, "Bonecrack_0*.wav")):
        save("killer.hit", normalise(fade(trim(load(p)), SR, 0.002, 0.05)))

    # Screams (Little Robot Sound Factory, CC-BY). The catch scream is muffled (others hear it
    # through walls); the false scream is muffled further and slowed, as if far away.
    screams = find(src, os.path.join(lib, "Scream_Male_0*.wav"))
    for p in screams:
        save("catch.scream", normalise(fade(lowpass(trim(load(p)), 1400), SR, 0.01, 0.1)))
    for p in screams[:3]:
        save("illusion.scream", normalise(fade(lowpass(pitch(trim(load(p)), 0.85), 900), SR, 0.02, 0.2)))

    # Stalker: ragged, scared breathing (Little Robot, CC-BY) plus a slowed ghost breath (CC0).
    for p in find(src, os.path.join(lib, "Breath Scared", "Breath_Scared_0*.wav"))[:6]:
        save("killer.stalker_breath", normalise(fade(trim(load(p)), SR, 0.02, 0.1)))
    save("killer.stalker_breath", normalise(fade(limit_length(trim(load(find(src, "ghostbreath.flac")[0])), 2.5), SR, 0.05, 0.3)))

    # Whispers: short stretches of the ghost voices, thinned out and kept quiet and breathy.
    voices = find(src, os.path.join(ex, "qubodup-GhostMoans", "**", "wav", "*.wav"))
    count = 0
    for p in voices:
        v = highpass(load(p), 700)
        best = sorted(segments(v, 1.6, SR, 0.4), key=rms, reverse=True)[:2]
        for w in best:
            save("illusion.whisper", normalise(fade(w, SR, 0.15, 0.4), -4))
            count += 1
    # Footsteps behind you: stone steps.
    for p in find(src, os.path.join(ex, "Fantozzi-footsteps", "**", "flac", "Fantozzi-Stone*.flac")):
        save("illusion.footstep", normalise(fade(trim(load(p)), SR, 0.002, 0.05)))

    # Heavy thuds: wooden slams and falls, slowed right down and darkened. The Phantom's step
    # and the distant thud behind you share the same family on purpose.
    wood = find(src, os.path.join(ex, "100-CC0-wood-metal-SFX", "**", "wood_slam_0*.ogg")) \
        + find(src, os.path.join(ex, "100-CC0-wood-metal-SFX", "**", "wood_falling_0[1256].ogg"))
    for i, p in enumerate(wood):
        thud = normalise(fade(lowpass(pitch(trim(load(p)), 0.55), 700), SR, 0.003, 0.15))
        save("killer.phantom_step" if i % 2 == 0 else "illusion.thud", thud)

    # Ghost knock: three knocks on wood, or a slow creak.
    knocks = find(src, os.path.join(ex, "100-CC0-wood-metal-SFX", "**", "wood_hit_0*.ogg"))
    for start in (0, 3, 6):
        parts = []
        for k in range(3):
            hit = trim(load(knocks[(start + k) % len(knocks)]))[: int(0.25 * SR)]
            gap = np.zeros(int((0.18 if k < 2 else 0.0) * SR))
            parts += [lowpass(hit, 2500), gap]
        save("ghost.knock", normalise(fade(np.concatenate(parts), SR, 0.002, 0.08)))
    creak = trim(load(find(src, "creaky_door_hinge.wav")[0]))
    save("ghost.knock", normalise(fade(limit_length(creak, 2.5), SR, 0.02, 0.3)))


def write_sounds_json():
    # Positional sounds stream=false; all are short. No subtitles, so captions give nothing away.
    data = {event: {"sounds": [{"name": f"tipsyvibes:{n}"} for n in names]} for event, names in sorted(events.items())}
    with open(os.path.join(ROOT, "sounds.json"), "w", encoding="utf8") as f:
        json.dump(data, f, indent=2)
        f.write("\n")


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    if os.path.isdir(OUT):
        shutil.rmtree(OUT)
    build(sys.argv[1])
    write_sounds_json()
    total = sum(os.path.getsize(os.path.join(r, f)) for r, _, fs in os.walk(OUT) for f in fs)
    for event, names in sorted(events.items()):
        print(f"{event:24} {len(names)} variants")
    print(f"total {total / 1024:.0f} KB")


if __name__ == "__main__":
    main()
