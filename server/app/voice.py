"""🎙 Kinostimme: spricht Ansagen mit freien deutschen Stimmen, auf Wunsch tiefer gestellt und mit Kinohall.

Nur Stimmen unter CC0, deren Sprecher sie ausdrücklich zur freien Nutzung gespendet haben.
„Thorsten“ steckt im Abbild, die anderen lädt der Server bei der ersten Auswahl nach /config.
"""
import asyncio
import hashlib
import io
import logging
import os
import re
import threading
import urllib.request
import wave

from . import db

MODEL = os.environ.get("SUNFLIX_VOICE", "/srv/voice/thorsten.onnx")
CACHE = os.path.join(db.DATA_DIR, "voice")
MAX_TEXT = 300
KEEP = 300                 # so viele fertige Ansagen bleiben gespeichert
STYLE = "2"                # erhöhen, wenn sich der Klang ändert – sonst käme die alte Aufnahme aus dem Speicher
MODELS = os.path.join(db.DATA_DIR, "voice-models")
SOURCE = "https://huggingface.co/rhasspy/piper-voices/resolve/v1.0.0/de/de_DE/"
# Datei → (Pfad, Prüfsumme Modell, Prüfsumme Beschreibung)
FILES = {
    "thorsten_emotional": ("thorsten_emotional/medium/de_DE-thorsten_emotional-medium.onnx",
                           "c1764e652266cd6dcebf1b95c61973df5970a5f5272e94b655ff1ddf9a99d1ff",
                           "92895b9e99f7cfc13f4a9879da615c3d6e0baa4d660e26d7b685abdd27a6d1d3"),
    "kerstin": ("kerstin/low/de_DE-kerstin-low.onnx",
                "d352a7641892cebf2903859af94e9ba81a141110215fe3943bcda7f7da401b7a",
                "56e708556b7b9b7a53c4f8957e021421e69f11a600962bba554cffbe72cf2d47"),
}
# Auswahl → (Name, Datei, Sprecher in der Datei)
VOICES = {
    "thorsten": ("Thorsten – klar (Mann)", "thorsten", None),
    "amused": ("Thorsten – amüsiert", "thorsten_emotional", 0),
    "angry": ("Thorsten – wütend", "thorsten_emotional", 1),
    "disgusted": ("Thorsten – angewidert", "thorsten_emotional", 2),
    "drunk": ("Thorsten – betrunken", "thorsten_emotional", 3),
    "sleepy": ("Thorsten – müde", "thorsten_emotional", 5),
    "surprised": ("Thorsten – überrascht", "thorsten_emotional", 6),
    "whisper": ("Thorsten – flüsternd", "thorsten_emotional", 7),
    "kerstin": ("Kerstin (Frau)", "kerstin", None),
}
DEPTHS = {"1.0": "Normal", "0.92": "Etwas tiefer", "0.84": "Tief", "0.75": "Sehr tief"}   # kleiner = tiefer
TEMPOS = {"1.0": "Normal", "1.12": "Ruhig", "1.3": "Langsam und dramatisch"}

log = logging.getLogger("sunflix.voice")
_voice = (None, None)      # zuletzt benutzte Datei und geladenes Modell
_loading: set[str] = set()
_lock = threading.Lock()


def available() -> bool:
    return os.path.exists(MODEL)


def config(given: dict | None = None) -> dict:
    """Gespeicherte oder übergebene Auswahl, ungültige Werte werden ersetzt."""
    def pick(key, allowed, default):
        v = str((given or {}).get(key) or db.get(key))
        return v if v in allowed else default
    return {"voice_name": pick("voice_name", VOICES, "thorsten"), "voice_depth": pick("voice_depth", DEPTHS, "0.75"),
            "voice_tempo": pick("voice_tempo", TEMPOS, "1.12"), "voice_hall": pick("voice_hall", ("0", "1"), "1")}


def _model_path(file: str) -> str:
    return MODEL if file == "thorsten" else os.path.join(MODELS, file + ".onnx")


def ready(name: str) -> bool:
    return os.path.exists(_model_path(VOICES[name][1]))


_fetch_lock = threading.Lock()


def _fetch(name: str) -> None:
    """Lädt die Stimme einmalig herunter und prüft sie."""
    file = VOICES[name][1]
    with _fetch_lock:
        if ready(name):
            return
        path, model_sum, json_sum = FILES[file]
        os.makedirs(MODELS, exist_ok=True)
        target = _model_path(file)
        # Beschreibung zuerst: Erst wenn das Modell daliegt, gilt die Stimme als vorhanden
        for end, want in ((".json", json_sum), ("", model_sum)):
            digest = hashlib.sha256()
            with urllib.request.urlopen(SOURCE + path + end, timeout=60) as r, open(target + end + ".tmp", "wb") as f:
                while chunk := r.read(1 << 20):
                    digest.update(chunk)
                    f.write(chunk)
            if digest.hexdigest() != want:
                os.remove(target + end + ".tmp")
                raise RuntimeError("Prüfsumme der Stimme stimmt nicht")
            os.replace(target + end + ".tmp", target + end)
        log.info("Stimme geladen: %s", VOICES[name][0])


async def fetch(name: str) -> None:
    if not ready(name):
        await asyncio.to_thread(_fetch, name)


async def fetch_quietly(name: str) -> None:
    if name in _loading:
        return
    _loading.add(name)
    try:
        await fetch(name)
    except Exception as e:
        log.warning("Stimme %s nicht geladen: %s", VOICES[name][0], e)
    finally:
        _loading.discard(name)


def clean(text: str) -> str:
    return re.sub(r"\s+", " ", re.sub(r"[\x00-\x1f<>{}\[\]|]", " ", text or "")).strip()[:MAX_TEXT]


def _smooth_band(np, x, rate, low, high, gain):
    """Hebt oder senkt einen Frequenzbereich mit weichen Rändern."""
    spec = np.fft.rfft(x)
    f = np.fft.rfftfreq(len(x), 1 / rate)
    edge = 1 / (1 + np.exp(-(f - low) / (low * 0.12 + 1))) * (1 / (1 + np.exp((f - high) / (high * 0.12))))
    return np.fft.irfft(spec * (1 + (gain - 1) * edge), len(x))


def _cinema(np, x, rate, hall_on=True):
    x = _smooth_band(np, x, rate, 85, 230, 1.7)          # Brustton
    x = _smooth_band(np, x, rate, 5200, 11000, 0.65)     # weniger Schärfe
    x = x / max(1e-6, np.abs(x).max())
    x = np.tanh(x * 2.2) / np.tanh(2.2)                  # etwas Rauheit, gleichmäßig laut
    if not hall_on:
        return x * 0.92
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


def _make(text: str, c: dict | None = None) -> bytes:
    global _voice
    import numpy as np
    from piper_tts import PiperVoice, SynthesisConfig
    c = c or config()
    _, file, speaker = VOICES[c["voice_name"]]
    if _voice[0] != file:
        _voice = (file, PiperVoice.load(_model_path(file)))
    deep, tempo = float(c["voice_depth"]), float(c["voice_tempo"])
    # Langsamer abgespielt klingt eine Aufnahme tiefer; damit das Tempo stimmt, vorher entsprechend schneller sprechen
    cfg = SynthesisConfig(speaker_id=speaker, length_scale=tempo * deep, noise_scale=0.6, noise_w_scale=0.7)
    parts, rate = [], 22050
    for sentence in re.split(r"(?<=[.!?…])\s+", text):
        for chunk in _voice[1].synthesize(sentence, cfg):
            rate = chunk.sample_rate
            parts.append(chunk.audio_float_array.astype(np.float64))
        parts.append(np.zeros(int(rate * 0.3 * tempo * deep)))  # Kunstpause
    x = np.concatenate(parts)
    if deep < 1:
        x = np.interp(np.arange(0, len(x) - 1, deep), np.arange(len(x)), x)
    pcm = (_cinema(np, x, rate, c["voice_hall"] == "1") * 32767).astype("<i2").tobytes()
    buf = io.BytesIO()
    with wave.open(buf, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(rate)
        w.writeframes(pcm)
    return buf.getvalue()


def _speak(text: str, c: dict) -> bytes:
    path = os.path.join(CACHE, hashlib.sha256(f"{STYLE}|{sorted(c.items())}|{text}".encode()).hexdigest()[:32] + ".wav")
    with _lock:  # immer nur eine Ansage gleichzeitig rechnen
        if os.path.exists(path):
            os.utime(path)
            with open(path, "rb") as f:
                return f.read()
        data = _make(text, c)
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


async def speak(text: str, given: dict | None = None) -> bytes:
    c = config(given)
    if given is not None:
        await fetch(c["voice_name"])            # Hörprobe: auf den Download warten
    elif not ready(c["voice_name"]):
        asyncio.create_task(fetch_quietly(c["voice_name"]))
        c["voice_name"] = "thorsten"            # der Film soll nicht auf den Download warten
    return await asyncio.to_thread(_speak, text, c)
