"""🎙 Kinostimme für die Ansage vor dem Film.

Studiostimmen (Google, ElevenLabs, Microsoft) kommen über OpenRouter mit dem Schlüssel von „KI & Kosten“. Fertige
Ansagen werden gespeichert, jede kostet also nur einmal. Klappt das nicht, spricht „Thorsten“ (CC0) direkt auf dem Server.
"""
import asyncio
import hashlib
import io
import logging
import os
import re
import wave

from . import db, services

MODEL = os.environ.get("SUNFLIX_VOICE", "/srv/voice/thorsten.onnx")
CACHE = os.path.join(db.DATA_DIR, "voice")
SPEECH = "https://openrouter.ai/api/v1/audio/speech"
MAX_TEXT = 300
KEEP = 300                 # so viele fertige Ansagen bleiben gespeichert
STYLE = "3"                # erhöhen, wenn sich der Klang ändert – sonst käme die alte Aufnahme aus dem Speicher

GEMINI, ELEVEN, MAI = "google/gemini-3.8-flash-tts", "elevenlabs/eleven-v4", "microsoft/mai-voice-2.1"
# US-Dollar je Zeichen bzw. bei Gemini je Sekunde Ton (rund 32 Token zu 9 $ je Million)
PRICE = {GEMINI: 0.0003, ELEVEN: 0.00008, MAI: 0.000022}

# Auswahl → (Gruppe, Name, Modell, Stimme)
G, L, M = "Google (hört auf den Stil)", "ElevenLabs", "Microsoft"
VOICES = {
    "g-algenib": (G, "Algenib – rau und kratzig", GEMINI, "Algenib"),
    "g-charon": (G, "Charon – Sprecher", GEMINI, "Charon"),
    "g-orus": (G, "Orus – fest", GEMINI, "Orus"),
    "g-alnilam": (G, "Alnilam – bestimmt", GEMINI, "Alnilam"),
    "g-algieba": (G, "Algieba – weich", GEMINI, "Algieba"),
    "g-enceladus": (G, "Enceladus – hauchig", GEMINI, "Enceladus"),
    "g-fenrir": (G, "Fenrir – aufgeregt", GEMINI, "Fenrir"),
    "g-gacrux": (G, "Gacrux – reif", GEMINI, "Gacrux"),
    "g-sulafat": (G, "Sulafat – warm", GEMINI, "Sulafat"),
    "e-brian": (L, "Brian", ELEVEN, "brian"),
    "e-bill": (L, "Bill", ELEVEN, "bill"),
    "e-adam": (L, "Adam", ELEVEN, "adam"),
    "e-george": (L, "George", ELEVEN, "george"),
    "e-daniel": (L, "Daniel", ELEVEN, "daniel"),
    "e-callum": (L, "Callum", ELEVEN, "callum"),
    "e-sarah": (L, "Sarah", ELEVEN, "sarah"),
    "m-klaus": (M, "Klaus", MAI, "de-DE-Klaus:MAI-Voice-2.1"),
    "m-grant": (M, "Grant", MAI, "de-DE-Grant:MAI-Voice-2.1"),
    "m-mia": (M, "Mia", MAI, "de-DE-Mia:MAI-Voice-2.1"),
    "thorsten": ("Ohne Internet, einfache Qualität", "Thorsten", None, None),
}
STYLES = {
    "trailer": ("Kinotrailer", "Epic movie trailer narration: powerful, gravelly and dramatic, with weighty pauses."),
    "cool": ("Lässig und trocken", "Dry, laconic and cool, rough and unhurried, with a slight smirk."),
    "classic": ("Eleganter Kinosprecher", "Elegant cinema announcer: warm, calm and welcoming."),
    "dark": ("Düster", "Dark, ominous and tense, almost whispered."),
    "none": ("Neutral", ""),
}
DEPTHS = {"1.0": "Normal", "0.95": "Etwas tiefer", "0.9": "Tief", "0.84": "Sehr tief"}   # kleiner = tiefer
TEMPOS = {"1.0": "Normal", "1.12": "Ruhig", "1.3": "Langsam"}

log = logging.getLogger("sunflix.voice")
_local = None
_busy = asyncio.Lock()


class VoiceError(Exception):
    pass


def available() -> bool:
    return os.path.exists(MODEL) or cloud_ready()


def cloud_ready() -> bool:
    return bool(db.get("openrouter_key").strip())


def config(given: dict | None = None) -> dict:
    """Gespeicherte oder übergebene Auswahl, ungültige Werte werden ersetzt."""
    def pick(key, allowed, default):
        v = str((given or {}).get(key) or db.get(key))
        return v if v in allowed else default
    return {"voice_name": pick("voice_name", VOICES, "g-algenib" if cloud_ready() else "thorsten"),
            "voice_style": pick("voice_style", STYLES, "trailer"), "voice_depth": pick("voice_depth", DEPTHS, "1.0"),
            "voice_tempo": pick("voice_tempo", TEMPOS, "1.0"), "voice_hall": pick("voice_hall", ("0", "1"), "1")}


def clean(text: str) -> str:
    return re.sub(r"\s+", " ", re.sub(r"[\x00-\x1f<>{}\[\]|]", " ", text or "")).strip()[:MAX_TEXT]


# ---------- Klang ----------

def _finish(x, rate: int, c: dict, boost: bool) -> bytes:
    import numpy as np
    deep = float(c["voice_depth"])
    if deep < 1:                                             # langsamer abgespielt = tiefer
        x = np.interp(np.arange(0, len(x) - 1, deep), np.arange(len(x)), x)
    x = x / max(1e-6, np.abs(x).max())
    if boost:
        x = np.tanh(x * 1.8) / np.tanh(1.8)                  # gleichmäßiger laut
    if c["voice_hall"] == "1":                               # dezenter Saalhall: abklingendes, gedämpftes Rauschen
        n = int(rate * 1.1)
        ir = np.random.default_rng(7).standard_normal(n) * np.exp(-np.arange(n) / (rate * 0.24))
        ir = np.convolve(ir, np.ones(6) / 6, "same")
        ir[: int(rate * 0.022)] = 0
        ir /= np.sqrt((ir ** 2).sum())
        size = 1 << (len(x) + n).bit_length()
        hall = np.fft.irfft(np.fft.rfft(x, size) * np.fft.rfft(ir, size), size)[: len(x) + n]
        x = np.pad(x, (0, n)) + 0.13 * hall
        fade = int(rate * 0.25)
        x[-fade:] *= np.linspace(1, 0, fade)
    pcm = (x / max(1e-6, np.abs(x).max()) * 0.92 * 32767).astype("<i2").tobytes()
    buf = io.BytesIO()
    with wave.open(buf, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(rate)
        w.writeframes(pcm)
    return buf.getvalue()


# ---------- Stimme auf dem Server ----------

def _make_local(text: str, c: dict) -> bytes:
    global _local
    import numpy as np
    from piper_tts import PiperVoice, SynthesisConfig
    if _local is None:
        _local = PiperVoice.load(MODEL)
    tempo, deep = float(c["voice_tempo"]), float(c["voice_depth"])
    parts, rate = [], 22050
    for sentence in re.split(r"(?<=[.!?…])\s+", text):
        for chunk in _local.synthesize(sentence, SynthesisConfig(length_scale=tempo * deep)):
            rate = chunk.sample_rate
            parts.append(chunk.audio_float_array.astype(np.float64))
        parts.append(np.zeros(int(rate * 0.3 * tempo * deep)))
    return _finish(np.concatenate(parts), rate, c, True)


# ---------- Studiostimmen über OpenRouter ----------

def _decode(data: bytes, c: dict) -> tuple[bytes, float]:
    import miniaudio
    import numpy as np
    d = miniaudio.decode(data, output_format=miniaudio.SampleFormat.SIGNED16, nchannels=1, sample_rate=24000)
    x = np.asarray(d.samples, dtype=np.float64) / 32768
    if len(x) < 2400:
        raise VoiceError("Es kam kein Ton zurück")
    return _finish(x, 24000, c, False), len(x) / 24000


async def _make_cloud(text: str, c: dict, user: dict, timeout: float) -> bytes:
    if not cloud_ready():
        raise VoiceError("Unter „KI & Kosten“ ist kein OpenRouter-Schlüssel eingetragen")
    limit = db.num("ai_monthly_limit")
    if limit > 0 and db.month_cost() >= limit:
        raise VoiceError(f"Monatslimit für die KI erreicht ({limit:.2f} $)")
    _, label, model, name = VOICES[c["voice_name"]]
    tempo = float(c["voice_tempo"])
    req = {"model": model, "input": text, "voice": name, "response_format": "wav" if model == GEMINI else "mp3"}
    if model == GEMINI:
        pace = {"1.12": " Calm, steady pace.", "1.3": " Very slow pace."}.get(c["voice_tempo"], "")
        if how := (STYLES[c["voice_style"]][1] + pace).strip():
            req["instructions"] = how
    elif model == MAI and tempo != 1:
        req["speed"] = round(1 / tempo, 2)
    r = await services.client().post(SPEECH, json=req, timeout=timeout, headers={
        "Authorization": "Bearer " + db.get("openrouter_key").strip(), "HTTP-Referer": "https://sunflix.local", "X-Title": "Sunflix"})
    if r.status_code // 100 != 2:
        try:
            msg = str((r.json().get("error") or {}).get("message") or "")[:200]
        except Exception:
            msg = ""
        raise VoiceError({401: "OpenRouter-Schlüssel ungültig", 402: "OpenRouter-Guthaben aufgebraucht",
                          429: "Zu viele Anfragen – kurz warten"}.get(r.status_code, f"OpenRouter-Fehler {r.status_code}: {msg}"))
    try:
        data, seconds = await asyncio.to_thread(_decode, r.content, c)
    except VoiceError:
        raise
    except Exception as e:
        log.warning("Ton nicht lesbar (%s, %d Bytes): %s", r.headers.get("content-type"), len(r.content), e)
        raise VoiceError("Der Ton von OpenRouter ist nicht lesbar")
    cost = PRICE[model] * (seconds if model == GEMINI else len(text))
    db.log_ai(user["name"], user["id"], model, {}, cost, True, preview="🎙 " + text)
    return data


# ---------- Speicher ----------

def _path(text: str, c: dict) -> str:
    return os.path.join(CACHE, hashlib.sha256(f"{STYLE}|{sorted(c.items())}|{text}".encode()).hexdigest()[:32] + ".wav")


def _load(path: str) -> bytes | None:
    try:
        os.utime(path)
        with open(path, "rb") as f:
            return f.read()
    except OSError:
        return None


def _store(path: str, data: bytes) -> None:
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


async def _speak(text: str, c: dict, user: dict, timeout: float) -> bytes:
    path = _path(text, c)
    async with _busy:                                        # dieselbe Ansage nie doppelt bezahlen
        if data := _load(path):
            return data
        if VOICES[c["voice_name"]][2]:
            data = await _make_cloud(text, c, user, timeout)
        elif os.path.exists(MODEL):
            data = await asyncio.to_thread(_make_local, text, c)
        else:
            raise VoiceError("Auf diesem Server ist keine Stimme installiert")
        _store(path, data)
        return data


async def preview(text: str, given: dict, user: dict) -> bytes:
    """Hörprobe: Fehler werden angezeigt statt überspielt."""
    return await _speak(text, config(given), user, 60)


async def speak(text: str, user: dict) -> bytes:
    """Ansage für die App: Fällt die Studiostimme aus, spricht der Server selbst."""
    c = config()
    try:
        return await _speak(text, c, user, 14)
    except Exception as e:
        if c["voice_name"] == "thorsten" or not os.path.exists(MODEL):
            raise
        log.warning("Studiostimme nicht erreichbar, nehme Thorsten: %s", e or type(e).__name__)
        return await _speak(text, c | {"voice_name": "thorsten"}, user, 14)
