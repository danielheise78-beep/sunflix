"""🎄 Weihnachtsfilme auf dem Server: fehlende Top-Filme über Seerr anfragen, Sammlung pflegen."""
import asyncio
import datetime
import json
import logging
import re
import time
import urllib.parse

from . import db, services

log = logging.getLogger("sunflix.xmas")
COLLECTION = "Weihnachtsfilme"
SEARCH_TERMS = ["Weihnachten", "Christmas", "Xmas", "Santa", "Grinch", "Nikolaus", "Christkind", "Weihnachtsmann"]
TITLE_RE = re.compile(r"weihnacht|christmas|xmas|x-mas|santa|grinch|nikolaus|christkind|noel|nöel|rentier|reindeer|mistletoe|mistelzweig", re.I)

running = False


def loading_season(d: datetime.date | None = None) -> bool:
    d = d or datetime.date.today()
    return d.month == 11 or (d.month == 12 and d.day <= 24)


async def _seerr(path: str, method: str = "GET", body: dict | None = None):
    code, text = await services.forward("seerr", method, path, json.dumps(body) if body else None)
    if code // 100 != 2:
        raise RuntimeError(f"Seerr-Fehler {code}")
    return json.loads(text) if text else {}


def _media(o: dict) -> dict:
    info = o.get("mediaInfo") or {}
    st = info.get("status", 0)
    return {"id": o.get("id"), "title": o.get("title") or o.get("name") or "", "rating": o.get("voteAverage"),
            "votes": o.get("voteCount") or 0, "status": st, "server_id": info.get("jellyfinMediaId") or info.get("embyMediaId"),
            "type": o.get("mediaType")}


async def _candidates() -> list[dict]:
    found: dict[int, dict] = {}
    kw = await _seerr("/api/v1/search/keyword?query=christmas")
    ids = [k["id"] for k in sorted(kw.get("results", []), key=lambda k: 0 if k.get("name", "").lower() == "christmas" else 1)
           if "christmas" in k.get("name", "").lower()][:3]
    if ids:
        joined = "%7C".join(str(i) for i in ids)
        for page in range(1, 16):
            try:
                d = await _seerr(f"/api/v1/discover/movies?keywords={joined}&page={page}&sortBy=popularity.desc&language=de")
            except Exception:
                break
            res = d.get("results", [])
            for o in res:
                m = _media({**o, "mediaType": "movie"})
                found.setdefault(m["id"], m)
            if page >= (d.get("totalPages") or 1):
                break
    for term in SEARCH_TERMS:
        for page in range(1, 6):
            try:
                d = await _seerr(f"/api/v1/search?query={urllib.parse.quote(term)}&page={page}&language=de")
            except Exception:
                break
            for o in d.get("results", []):
                m = _media(o)
                if m["type"] == "movie" and TITLE_RE.search(m["title"]):
                    found.setdefault(m["id"], m)
            if page >= (d.get("totalPages") or 1):
                break
    return sorted(found.values(), key=lambda m: m["votes"], reverse=True)


async def run() -> str:
    global running
    if running:
        return db.get("xmas_status")
    running = True
    db.put("xmas_status", "🎄 Läuft …")
    try:
        lib = await services.emby_api("GET", "/Items?Recursive=true&IncludeItemTypes=Movie&Fields=ProviderIds&EnableImages=false")
        in_lib: dict[int, str] = {}
        for it in (lib or {}).get("Items", []):
            pid = (it.get("ProviderIds") or {})
            tm = pid.get("Tmdb") or pid.get("tmdb")
            if tm and str(tm).isdigit():
                in_lib[int(tm)] = it["Id"]

        requested = failed = good = have = pending = 0
        cands: list[dict] = []
        if services.has("seerr"):
            cands = await _candidates()
            min_r, target = db.num("xmas_rating", 6.0), int(db.num("xmas_target", 50))
            top = [m for m in cands if not m["rating"] or (m["rating"] >= min_r and m["votes"] >= 30)][:target]
            good = len(top)
            present = lambda m: m["status"] in (4, 5) or m["id"] in in_lib
            have = sum(1 for m in top if present(m))
            pending = sum(1 for m in top if m["status"] in (2, 3) and not present(m))
            for m in top:
                if present(m) or m["status"] in (2, 3):
                    continue
                try:
                    await _seerr("/api/v1/request", "POST", {"mediaType": "movie", "mediaId": m["id"]})
                    db.log_request("🎄 Automatik", "seerr", "POST", "/api/v1/request", m["title"], 201)
                    requested += 1
                except Exception:
                    failed += 1

        ids: list[str] = []
        for m in cands:
            sid = in_lib.get(m["id"]) or (m["server_id"] if m["status"] in (4, 5) else None)
            if sid and sid not in ids:
                ids.append(sid)
        for term in ["Weihnacht", "Christmas", "Xmas", "Grinch", "Santa Clause", "Nikolaus", "Christkind"]:
            d = await services.emby_api("GET", f"/Items?Recursive=true&IncludeItemTypes=Movie&SearchTerm={urllib.parse.quote(term)}")
            for it in (d or {}).get("Items", []):
                if it["Id"] not in ids:
                    ids.append(it["Id"])

        added = 0
        if ids:
            d = await services.emby_api("GET", f"/Items?Recursive=true&IncludeItemTypes=BoxSet&SearchTerm={urllib.parse.quote(COLLECTION)}")
            col = next((i for i in (d or {}).get("Items", []) if i.get("Name", "").lower() == COLLECTION.lower()), None)
            if col is None:
                r = await services.emby_api("POST", f"/Collections?Name={urllib.parse.quote(COLLECTION)}&IsLocked=false&Ids={','.join(ids[:40])}")
                cid = (r or {}).get("Id")
                if cid:
                    for i in range(40, len(ids), 40):
                        await services.emby_api("POST", f"/Collections/{cid}/Items?Ids={','.join(ids[i:i + 40])}")
                added = len(ids) if cid else 0
            else:
                d = await services.emby_api("GET", f"/Items?ParentId={col['Id']}")
                existing = {i["Id"] for i in (d or {}).get("Items", [])}
                new = [i for i in ids if i not in existing]
                for i in range(0, len(new), 40):
                    await services.emby_api("POST", f"/Collections/{col['Id']}/Items?Ids={','.join(new[i:i + 40])}")
                added = len(new)

        status = f"✓ {len(ids)} Weihnachtsfilme in der Sammlung" + (f" (+{added} neu)" if added else "")
        if services.has("seerr"):
            status += (f"\nTMDB: {len(cands)} gefunden · {good} mit genug ★ · {have} schon da · "
                       f"{pending} bereits angefragt · {requested} neu angefragt" + (f" · {failed} fehlgeschlagen" if failed else ""))
        else:
            status += "\nSeerr nicht eingerichtet – es wird nichts nachgeladen"
        db.put("xmas_status", status)
        db.put("xmas_last", str(time.time()))
        log.info(status.replace("\n", " · "))
        return status
    except Exception as e:
        db.put("xmas_status", f"Fehler: {e}")
        log.error("Weihnachtsfilme: %s", e)
        return f"Fehler: {e}"
    finally:
        running = False


async def scheduler():
    """Läuft dauerhaft: vom 1. Nov. bis 24. Dez. höchstens alle 20 Stunden."""
    await asyncio.sleep(60)
    while True:
        try:
            if db.get("xmas_enabled") == "1" and loading_season() and time.time() - db.num("xmas_last") > 20 * 3600:
                await run()
        except Exception as e:
            log.error("Zeitplan: %s", e)
        await asyncio.sleep(1800)
