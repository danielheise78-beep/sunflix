"""🩺 Qualitäts-Wächter: findet schlechte Kopien (zu niedrige Auflösung, kein deutscher Ton)
und lässt Radarr nach besseren Versionen suchen."""
import asyncio
import json
import logging
import time

from . import db, services

log = logging.getLogger("sunflix.quality")
GERMAN = {"ger", "deu", "de", "german", "deutsch"}
running = False


async def scan() -> dict:
    global running
    if running:
        return {"running": True}
    running = True
    db.put("q_status", "🩺 Prüfe Mediathek …")
    try:
        min_h = int(db.num("q_min_height", 720))
        need_de = db.get("q_need_german") == "1"
        data = await services.emby_api(
            "GET", "/Items?Recursive=true&IncludeItemTypes=Movie&Fields=MediaSources,ProviderIds,ProductionYear&EnableImages=false")
        items = (data or {}).get("Items", [])
        found = []
        for it in items:
            srcs = it.get("MediaSources") or []
            streams = (srcs[0].get("MediaStreams") if srcs else None) or []
            heights = [s.get("Height") or 0 for s in streams if s.get("Type") == "Video"]
            h = max(heights) if heights else 0
            langs = sorted({(s.get("Language") or "").lower() for s in streams if s.get("Type") == "Audio"} - {""})
            issues = []
            if h and h < min_h:
                issues.append(f"nur {h}p")
            if need_de and langs and not (set(langs) & GERMAN):
                issues.append("kein deutscher Ton (" + ", ".join(langs) + ")")
            if issues:
                tm = (it.get("ProviderIds") or {}).get("Tmdb")
                found.append({"id": it.get("Id"), "name": it.get("Name"), "year": it.get("ProductionYear"),
                              "tmdb": int(tm) if tm and str(tm).isdigit() else None,
                              "height": h, "audio": langs, "issues": issues})
        found.sort(key=lambda x: (x["height"] or 9999, x["name"] or ""))
        db.put("q_results", json.dumps(found, ensure_ascii=False))
        db.put("q_last", str(time.time()))
        status = f"✓ {len(items)} Filme geprüft · {len(found)} mit Mängeln"
        db.put("q_status", status)
        log.info(status)
        return {"ok": True}
    except Exception as e:
        db.put("q_status", f"Fehler: {e}")
        log.error("Qualitäts-Prüfung: %s", e)
        return {"ok": False, "error": str(e)}
    finally:
        running = False


def results() -> list:
    try:
        return json.loads(db.get("q_results") or "[]")
    except Exception:
        return []


async def upgrade(tmdb_ids: list[int]) -> str:
    """Radarr soll für diese Filme nach besseren Versionen suchen."""
    if not services.has("radarr"):
        return "Radarr ist nicht eingerichtet"
    movie_ids, missing = [], 0
    for tm in tmdb_ids:
        code, text = await services.forward("radarr", "GET", f"/api/v3/movie?tmdbId={int(tm)}", None)
        lst = json.loads(text) if code // 100 == 2 and text else []
        if lst:
            movie_ids.append(lst[0]["id"])
        else:
            missing += 1
    if movie_ids:
        code, _ = await services.forward("radarr", "POST", "/api/v3/command",
                                         json.dumps({"name": "MoviesSearch", "movieIds": movie_ids}))
        if code // 100 != 2:
            return f"Radarr-Fehler {code}"
    msg = f"🔎 Radarr sucht für {len(movie_ids)} Filme eine bessere Version" + (f" · {missing} nicht in Radarr" if missing else "")
    log.info(msg)
    db.log_request("🩺 Qualität", "radarr", "POST", "MoviesSearch", f"{len(movie_ids)} Filme", 201)
    return msg


async def scheduler():
    """Wöchentlich prüfen und (falls eingeschaltet) bessere Versionen suchen."""
    await asyncio.sleep(120)
    while True:
        try:
            if db.get("q_auto") == "1" and time.time() - db.num("q_last") > 7 * 86400 and db.get("emby_api_key"):
                await scan()
                ids = [r["tmdb"] for r in results() if r.get("tmdb")]
                if ids:
                    db.put("q_status", db.get("q_status") + "\n" + await upgrade(ids))
        except Exception as e:
            log.error("Qualitäts-Zeitplan: %s", e)
        await asyncio.sleep(3600)
