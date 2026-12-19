#!/usr/bin/env python3
"""Generate short 16kHz mono PCM16 animal-call bursts for bio-morse.

Only uses the Python standard library so it can be re-run anywhere.
Output: app/src/main/res/raw/{bark_dog,meow_cat,quack_duck}.wav
Each clip is exactly 120ms, matching MorseTiming.burstMs.
"""

from __future__ import annotations

import math
import os
import random
import struct
import wave

SAMPLE_RATE = 16000
BURST_MS = 120
N = SAMPLE_RATE * BURST_MS // 1000
OUT_DIR = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "res", "raw")


def envelope(t: float, dur: float, attack: float, decay: float) -> float:
    # 起音淡入 + 持续段 + 收尾淡出；持续段保持足够能量，避免只有起音尖峰被麦克风拾到
    if t < attack:
        a = t / attack
    else:
        a = 1.0
    fade = 0.008
    if t > dur - fade:
        rel = max(0.0, (dur - t) / fade)
    else:
        rel = 1.0
    sustain = 0.62 + 0.38 * math.exp(-t * decay)
    return a * rel * sustain


def normalize(samples: list[float], peak: float = 0.9) -> list[float]:
    m = max(abs(x) for x in samples) or 1.0
    return [x / m * peak for x in samples]


def to_pcm16(samples: list[float]) -> bytes:
    out = bytearray()
    for x in samples:
        v = int(max(-1.0, min(1.0, x)) * 32767)
        out += struct.pack("<h", v)
    return bytes(out)


def dog_bark() -> list[float]:
    random.seed(7)
    dur = BURST_MS / 1000.0
    out = []
    phase = 0.0
    noise_lp = 0.0
    for i in range(N):
        t = i / SAMPLE_RATE
        # pitch drops fast like a short "woof"
        f0 = 105.0 + 170.0 * math.exp(-t * 14.0)
        phase += 2 * math.pi * f0 / SAMPLE_RATE
        # 手机小喇叭对 500Hz 以下衰减很厉害：把能量放在谐波和亮噪声里
        tone = (
            0.40 * math.sin(phase)
            + 0.36 * math.sin(2 * phase + 0.4)
            + 0.30 * math.sin(3 * phase)
            + 0.24 * math.sin(4 * phase + 0.8)
            + 0.20 * math.sin(5 * phase)
            + 0.16 * math.sin(6 * phase + 0.3)
            + 0.12 * math.sin(7 * phase)
        )
        # 粗糙的 AM 让声音像吠叫
        tone *= 0.78 + 0.22 * math.sin(2 * math.pi * 78.0 * t)
        raw = random.uniform(-1.0, 1.0)
        noise_lp = noise_lp * 0.72 + raw * 0.28
        bright_noise = raw - noise_lp  # 去掉低频后的亮噪声，手机喇叭更容易发出来
        noise = bright_noise * 0.35
        env = envelope(t, dur, 0.006, 12.0)
        out.append((tone + noise) * env)
    return normalize(out)


def cat_meow() -> list[float]:
    dur = BURST_MS / 1000.0
    out = []
    phase = 0.0
    for i in range(N):
        t = i / SAMPLE_RATE
        # quick rise then fall = "meow"
        if t < 0.035:
            f0 = 560.0 + (920.0 - 560.0) * (t / 0.035)
        else:
            k = (t - 0.035) / (0.12 - 0.035)
            f0 = 920.0 + (480.0 - 920.0) * min(1.0, k)
        f0 += 18.0 * math.sin(2 * math.pi * 28.0 * t)
        phase += 2 * math.pi * f0 / SAMPLE_RATE
        tone = (
            0.70 * math.sin(phase)
            + 0.30 * math.sin(2 * phase + 0.2)
            + 0.16 * math.sin(3 * phase + 0.5)
            + 0.07 * math.sin(4 * phase)
        )
        env = envelope(t, dur, 0.012, 7.5)
        out.append(tone * env)
    return normalize(out)


def duck_quack() -> list[float]:
    dur = BURST_MS / 1000.0
    out = []
    phase = 0.0
    for i in range(N):
        t = i / SAMPLE_RATE
        f0 = 250.0 + 150.0 * math.exp(-t * 9.0)
        phase += 2 * math.pi * f0 / SAMPLE_RATE
        tone = 0.0
        for k in range(1, 10):
            amp = 1.0 / (k ** 0.75)
            tone += amp * math.sin(k * phase + 0.15 * k)
        tone /= 4.2
        # nasal buzzing AM
        tone *= 0.7 + 0.3 * math.sin(2 * math.pi * 96.0 * t)
        env = envelope(t, dur, 0.005, 11.0)
        out.append(tone * env)
    return normalize(out)


def write_wav(name: str, samples: list[float]) -> None:
    # 自检：按 App 的 20ms 帧 + 高通滤波计算 RMS，确保整段短叫都有足够能量（不是只有咔哒声）
    a = 0.97
    prev_in = 0.0
    prev_out = 0.0
    filtered = []
    for x in samples:
        xx = x
        yy = a * (prev_out + xx - prev_in)
        prev_in = xx
        prev_out = yy
        filtered.append(yy)
    frame = SAMPLE_RATE // 50  # 20ms
    rms_values = []
    for i in range(0, len(filtered), frame):
        seg = filtered[i:i + frame]
        rms_values.append(math.sqrt(sum(v * v for v in seg) / len(seg)))
    loud_frames = sum(1 for r in rms_values if r >= 0.08)
    if loud_frames < len(rms_values) - 1:
        raise SystemExit(f"{name}: envelope too weak, per-frame RMS = {[round(r, 3) for r in rms_values]}")

    path = os.path.join(OUT_DIR, name)
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SAMPLE_RATE)
        w.writeframes(to_pcm16(samples))
    print(f"wrote {path} ({len(samples)} samples, {len(samples) * 1000 // SAMPLE_RATE} ms),"
          f" frame RMS = {[round(r, 2) for r in rms_values]}")


def main() -> None:
    os.makedirs(OUT_DIR, exist_ok=True)
    write_wav("bark_dog.wav", dog_bark())
    write_wav("meow_cat.wav", cat_meow())
    write_wav("quack_duck.wav", duck_quack())


if __name__ == "__main__":
    main()