"""KI: Claude (Anthropic) oder OpenRouter – mit Prompt-Caching und Kostenerfassung."""
import re

import httpx

from . import db, services

ANTHROPIC = "https://api.anthropic.com/v1/messages"
OPENROUTER = "https://openrouter.ai/api/v1/chat/completions"
QUERY_MARKER = re.compile(r"\n\n(ANFRAGE|WUNSCH|SZENE|BEFEHL): ")


class AiError(Exception):
    pass


def configured() -> bool:
    if db.get("ai_provider") == "openrouter":
        return bool(db.get("openrouter_key").strip())
    return bool(db.get("anthropic_key").strip())


def model() -> str:
    return db.get("openrouter_model") if db.get("ai_provider") == "openrouter" else db.get("anthropic_model")


def _block(text: str, cached: bool) -> dict:
    b = {"type": "text", "text": text}
    if cached:
        b["cache_control"] = {"type": "ephemeral"}
    return b


def _cached_messages(messages: list) -> list:
    """Großen, gleichbleibenden Anfang der ersten Benutzer-Nachricht für den Cache markieren."""
    out, marked = [], False
    for m in messages:
        role = "assistant" if m.get("Role") == "assistant" else "user"
        content = m.get("Content") or ""
        if not marked and role == "user" and len(content) > 2000:
            hits = list(QUERY_MARKER.finditer(content))
            cut = hits[-1].start() if hits else -1
            blocks = [_block(content[:cut], True), _block(content[cut:], False)] if cut > 0 else [_block(content, True)]
            out.append({"role": role, "content": blocks})
            marked = True
        else:
            out.append({"role": role, "content": content})
    return out


def _error_message(resp: httpx.Response) -> str | None:
    try:
        e = resp.json().get("error")
        return e.get("message") if isinstance(e, dict) else str(e) if e else None
    except Exception:
        return None


async def ask(messages: list, temperature=None, max_tokens=None) -> tuple[str, dict, float]:
    """Liefert (Antwort, Token-Verbrauch, Kosten in US-Dollar)."""
    if not configured():
        raise AiError("Auf dem Sunflix-Server ist kein KI-Schlüssel eingetragen")
    if db.get("ai_provider") == "openrouter":
        return await _openrouter(messages, temperature, max_tokens)
    return await _anthropic(messages, max_tokens)


async def _anthropic(messages, max_tokens):
    system = "\n\n".join(m.get("Content") or "" for m in messages if m.get("Role") == "system")
    mdl = db.get("anthropic_model").strip() or "claude-haiku-5-5"
    req = {
        "model": mdl,
        "max_tokens": max_tokens or 8192,
        "messages": _cached_messages([m for m in messages if m.get("Role") != "system"]),
        "output_config": {"effort": "low"},
    }
    if system:
        req["system"] = [_block(system, True)]
    r = await services.client().post(ANTHROPIC, json=req, headers={
        "x-api-key": db.get("anthropic_key").strip(), "anthropic-version": "2023-06-01"}, timeout=180)
    if r.status_code // 100 != 2:
        msg = _error_message(r)
        code = r.status_code
        raise AiError(
            "Claude-Schlüssel ungültig" if code == 401 else
            "Claude-Guthaben aufgebraucht – in der Anthropic Console aufladen" if msg and "credit" in msg.lower() else
            f"Claude-Modell „{mdl}“ nicht gefunden" if code == 404 else
            "Zu viele Anfragen – kurz warten" if code == 429 else
            "Claude ist gerade überlastet – gleich nochmal versuchen" if code == 529 else
            f"KI-Fehler ({code})" + (f": {msg}" if msg else ""))
    data = r.json()
    text = "".join(b.get("text", "") for b in data.get("content", []) if b.get("type") == "text")
    u = data.get("usage", {})
    usage = {"in": u.get("input_tokens", 0), "out": u.get("output_tokens", 0),
             "cache_read": u.get("cache_read_input_tokens", 0) or 0,
             "cache_write": u.get("cache_creation_input_tokens", 0) or 0}
    pin, pout = db.num("price_in", 1.0), db.num("price_out", 5.0)
    cost = (usage["in"] * pin + usage["cache_write"] * pin * 1.25 + usage["cache_read"] * pin * 0.1
            + usage["out"] * pout) / 1_000_000
    return text, usage, cost


async def _openrouter(messages, temperature, max_tokens):
    mdl = db.get("openrouter_model").strip() or "google/gemini-2.5-flash"
    is_claude = mdl.startswith("anthropic/")
    if is_claude:
        msgs = [{"role": "system", "content": [_block(m.get("Content") or "", True)]}
                for m in messages if m.get("Role") == "system"]
        msgs += _cached_messages([m for m in messages if m.get("Role") != "system"])
    else:
        msgs = [{"role": m.get("Role") if m.get("Role") in ("system", "assistant") else "user",
                 "content": m.get("Content") or ""} for m in messages]
    req = {"model": mdl, "messages": msgs, "usage": {"include": True}}
    if not is_claude and temperature is not None:
        req["temperature"] = temperature
    if max_tokens:
        req["max_tokens"] = max_tokens
    r = await services.client().post(OPENROUTER, json=req, headers={
        "Authorization": "Bearer " + db.get("openrouter_key").strip(),
        "HTTP-Referer": "https://sunflix.local", "X-Title": "Sunflix"}, timeout=180)
    if r.status_code // 100 != 2:
        msg = _error_message(r)
        code = r.status_code
        raise AiError("OpenRouter-Schlüssel ungültig" if code == 401 else
                      "OpenRouter-Guthaben aufgebraucht" if code == 402 else
                      "Zu viele Anfragen – kurz warten" if code == 429 else
                      f"KI-Fehler ({code})" + (f": {msg}" if msg else ""))
    data = r.json()
    choices = data.get("choices") or []
    if not choices:
        raise AiError(_error_message(r) or "Leere KI-Antwort")
    text = (choices[0].get("message") or {}).get("content") or ""
    u = data.get("usage", {})
    usage = {"in": u.get("prompt_tokens", 0), "out": u.get("completion_tokens", 0),
             "cache_read": (u.get("prompt_tokens_details") or {}).get("cached_tokens", 0) or 0, "cache_write": 0}
    return text, usage, float(u.get("cost") or 0.0)
