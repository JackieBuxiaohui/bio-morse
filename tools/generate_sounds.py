#!/usr/bin/env python3
"""Prepare 120ms / 16kHz mono animal-call bursts for bio-morse.

Source recordings live in tools/sound_sources/{dog,cat,duck}.wav.
They were generated with a text-to-audio sound-effect model (single realistic
animal call, clean, no reverb). This script crops the useful syllable, resamples
to the protocol's 16kHz mono PCM16 format, normalizes loudness, and asserts that
the whole 120ms burst keeps enough RMS energy for phone-speaker playback.

Output: app/src/main/res/raw/{bark_dog,meow_cat,quack_duck}.wav
Each clip is exactly 120ms, matching MorseTiming.burstMs.
"""

from __future__ import annotations

import math
import os
import struct
import wave

SAMPLE_RATE = 16000
BURST_MS = 120
TARGET_N = SAMPLE_RATE * BURST_MS // 1000  # 1920 samples

ROOT = os.path.dirname(__file__)
SRC_DIR = os.path.join(ROOT, "sound_sources")
OUT_DIR = os.path.join(ROOT, "..", "app", "src", "main", "res", "raw")

# (source file, crop start ms, crop end ms, output file)
CLIPS = [
    ("dog.wav", 20, 140, "bark_dog.wav"),      # single "woof", already 120ms
    ("cat.wav", 30, 190, "meow_cat.wav"),      # main meow, compressed 160->120ms
    ("duck.wav", 290, 410, "quack_duck.wav"),  # main "quack" syllable, 120ms
]


def read_wav_mono(path: str) -> tuple[int, list[float]]:
    with wave.open(path, "rb") as w:
        sr = w.getframerate()
        channels = w.getnchannels()
        width = w.getsampwidth()
        frames = w.getnframes()
        raw = w.readframes(frames)
    if width != 2:
        raise SystemExit(f"{path}: expected 16-bit PCM, got width={width}")
    ints = struct.unpack("<%dh" % (frames * channels), raw)
    if channels == 1:
        mono = [x / 32768.0 for x in ints]
    elif channels == 2:
        mono = [(ints[i] + ints[i + 1]) / 2.0 / 32768.0 for i in range(0, len(ints), 2)]
    else:
        raise SystemExit(f"{path}: unsupported channels={channels}")
    return sr, mono


def resample_segment(mono: list[float], src_sr: int, start_ms: int, end_ms: int) -> list[float]:
    start = int(start_ms * src_sr / 1000)
    end = min(len(mono), int(end_ms * src_sr / 1000))
    seg = mono[start:end]
    if len(seg) < 2:
        raise SystemExit(f"empty source segment {start_ms}-{end_ms}ms")
    ratio = (len(seg) - 1) / (TARGET_N - 1)
    out = []
    for i in range(TARGET_N):
        pos = i * ratio
        k = int(pos)
        frac = pos - k
        a = seg[k]
        b = seg[min(k + 1, len(seg) - 1)]
        out.append(a + (b - a) * frac)
    return out


def normalize(samples: list[float], peak: float = 0.95) -> list[float]:
    m = max(abs(x) for x in samples) or 1.0
    return [x / m * peak for x in samples]


def apply_fades(samples: list[float], fade_ms: float = 3.0) -> list[float]:
    n = max(1, int(fade_ms * SAMPLE_RATE / 1000))
    out = list(samples)
    for i in range(min(n, len(out))):
        g = i / n
        out[i] *= g
        out[-1 - i] *= g
    return out


def to_pcm16(samples: list[float]) -> bytes:
    out = bytearray()
    for x in samples:
        v = int(max(-1.0, min(1.0, x)) * 32767)
        out += struct.pack("<h", v)
    return bytes(out)


def check_rms(name: str, samples: list[float]) -> list[float]:
    # 与 App 相同的 20ms 帧 + 一阶高通，确保整段短叫都有足够能量
    a = 0.97
    prev_in = 0.0
    prev_out = 0.0
    filtered = []
    for x in samples:
        yy = a * (prev_out + x - prev_in)
        prev_in = x
        prev_out = yy
        filtered.append(yy)
    frame = SAMPLE_RATE // 50
    rms_values = []
    for i in range(0, len(filtered), frame):
        seg = filtered[i:i + frame]
        rms_values.append(math.sqrt(sum(v * v for v in seg) / len(seg)))
    loud = sum(1 for r in rms_values if r >= 0.08)
    # 至少 4/6 帧（约 80ms）能量充足，且不能出现整段静音
    if loud < len(rms_values) - 2 or min(rms_values) < 0.02:
        raise SystemExit(f"{name}: envelope too weak, frame RMS = {[round(r, 3) for r in rms_values]}")
    return rms_values


def test_tone() -> list[float]:
    """880Hz short beep used to verify the whole audio/protocol pipeline first."""
    dur = BURST_MS / 1000.0
    fade = 0.008
    out = []
    for i in range(TARGET_N):
        t = i / SAMPLE_RATE
        s = 0.75 * math.sin(2.0 * math.pi * 880.0 * t) + 0.18 * math.sin(2.0 * math.pi * 1760.0 * t)
        if t < fade:
            env = t / fade
        elif t > dur - fade:
            env = max(0.0, (dur - t) / fade)
        else:
            env = 1.0
        out.append(s * env)
    return normalize(out, 0.8)


def write_clip(out_name: str, samples: list[float]) -> None:
    rms_values = check_rms(out_name, samples)
    out_path = os.path.join(OUT_DIR, out_name)
    with wave.open(out_path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SAMPLE_RATE)
        w.writeframes(to_pcm16(samples))
    print(
        f"wrote {os.path.normpath(out_path)} "
        f"({len(samples)} samples, {len(samples) * 1000 // SAMPLE_RATE} ms), "
        f"frame RMS = {[round(r, 2) for r in rms_values]}"
    )


def main() -> None:
    os.makedirs(OUT_DIR, exist_ok=True)
    write_clip("tone_test.wav", test_tone())
    for src_name, start_ms, end_ms, out_name in CLIPS:
        src_path = os.path.join(SRC_DIR, src_name)
        sr, mono = read_wav_mono(src_path)
        samples = resample_segment(mono, sr, start_ms, end_ms)
        samples = normalize(apply_fades(samples))
        write_clip(out_name, samples)


if __name__ == "__main__":
    main()