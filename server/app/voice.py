"""🎙 Kinostimme: spricht Ansagen mit der freien deutschen Stimme „Thorsten“ (CC0), tiefer gestellt und mit Kinohall.

Es wird keine echte Person nachgeahmt: Thorsten Müller hat seine Stimme ausdrücklich zur freien Nutzung gespendet.
"""
import asyncio
import hashlib
import io
import logging
import os
import re
import threading
import wave

from . import db

MODEL = os.environ.get("SUNFLIX_VOICE", "/srv/voice/thorsten.onnx")
CACHE = os.path.join(db.DATA_DIR, "voice")
MAX_TEXT = 300
KEEP = 300                 # so viele fertige Ansagen bleiben gespeichert
STYLE = "1"                # erhöhen, wenn sich der Klang ändert – sonst käme die alte Aufnahme aus dem Speicher
DEEP = 0.84                # 1.0 = normale Stimme, kleiner = tiefer

log = logging.getLogger("sunflix.voice")
_voice = None
_lock = threading.Lock()


def available() -> bool:
    return os.path.exists(MODEL)


def clean(text: str) -> str:
    return re.sub(r"\s+", " ", re.sub(r"[\x00-\x1f<>{}\[\]|]", " ", text or "")).strip()[:MAX_TEXT]


def _smooth_band(np, x, rate, low, high, gain):
    """Hebt oder senkt einen Frequenzbereich mit weichen Rändern."""
    spec = np.fft.rfft(x)
    f = np.fft.rfftfreq(len(x), 1 / rate)
    edge = 1 / (1 + np.exp(-(f - low) / (low * 0.12 + 1))) * (1 / (1 + np.exp((f - high) / (high * 0.12))))
    return np.fft.irfft(spec * (1 + (gain - 1) * edge), len(x))


def _cinema(np, x, rate):
    x = _smooth_band(np, x, rate, 85, 230, 1.7)          # Brustton
    x = _smooth_band(np, x, rate, 5200, 11000, 0.65)     # weniger Schärfe
    x = x / max(1e-6, np.abs(x).max())
    x = np.tanh(x * 2.2) / np.tanh(2.2)                  # etwas Rauheit, gleichmäßig laut
    # Dezenter Saalhall: abklingendes, gedämpftes Rauschen
    n = int(rate * 1.1)
    rng = np.random.default_rng(7)
    ir = rng.standard_normal(n) * np.exp(-np.arange(n) / (rate * 0.24))
    ir = np.convolve(ir, np.ones(6) / 6, "same")
    ir[: int(rate * 0.022)] = 0
    ir /= np.sqrt((ir ** 2).sum())
    size = 1 << (len(x) + n).bit_length()
    hall = np.fft.irfft(np.fft.rfft(x, size) * np.fft.rfft(ir, size), size)[: len(x) + n]
    out = np.pad(x, (0, n)) + 0.16 * hall
    fade = int(rate * 0.25)
    out[-fade:] *= np.linspace(1, 0, fade)
    return out / max(1e-6, np.abs(out).max()) * 0.92


def _make(text: str) -> bytes:
    global _voice
    import numpy as np
    from piper_tts import PiperVoice, SynthesisConfig
    if _voice is None:
        _voice = PiperVoice.load(MODEL)
    # Langsamer abgespielt klingt eine Aufnahme tiefer; damit das Tempo stimmt, vorher entsprechend schneller sprechen
    cfg = SynthesisConfig(length_scale=1.12 * DEEP, noise_scale=0.6, noise_w_scale=0.7)
    parts, rate = [], 22050
    for sentence in re.split(r"(?<=[.!?…])\s+", text):
        for c in _voice.synthesize(sentence, cfg):
            rate = c.sample_rate
            parts.append(c.audio_float_array.astype(np.float64))
        parts.append(np.zeros(int(rate * 0.34 * DEEP)))  # Kunstpause
    x = np.concatenate(parts)
    x = np.interp(np.arange(0, len(x) - 1, DEEP), np.arange(len(x)), x)
    pcm = (_cinema(np, x, rate) * 32767).astype("<i2").tobytes()
    buf = io.BytesIO()
    with wave.open(buf, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(rate)
        w.writeframes(pcm)
    return buf.getvalue()


def _speak(text: str) -> bytes:
    path = os.path.join(CACHE, hashlib.sha256(f"{STYLE}|{text}".encode()).hexdigest()[:32] + ".wav")
    with _lock:  # immer nur eine Ansage gleichzeitig rechnen
        if os.path.exists(path):
            os.utime(path)
            with open(path, "rb") as f:
                return f.read()
        data = _make(text)
        try:
            os.makedirs(CACHE, exist_ok=True)
            with open(path + ".tmp", "wb") as f:
                f.write(data)
            os.replace(path + ".tmp", path)
            files = sorted((os.path.join(CACHE, n) for n in os.listdir(CACHE) if n.endswith(".wav")), key=os.path.getmtime)
            for old in files[:-KEEP]:
                os.remove(old)
        except OSError as e:
            log.warning("Ansage nicht gespeichert: %s", e)
        return data


async def speak(text: str) -> bytes:
    return await asyncio.to_thread(_speak, text)
