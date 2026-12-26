"""Sunflix-Server: KI und Dienste für die Sunflix-Apps – mit Weboberfläche."""
import asyncio
import base64
import collections
import json
import logging
import os
import re
import secrets
import time
import urllib.parse

import httpx
from fastapi import FastAPI, HTTPException, Request
from fastapi.responses import FileResponse, JSONResponse
from fastapi.staticfiles import StaticFiles

from . import ai, christmas, db, quality, services, voice

VERSION = os.environ.get("SUNFLIX_VERSION", "dev")
STATIC = os.path.join(os.path.dirname(__file__), "static")

# ---------- Protokoll (die letzten 500 Zeilen für die Weboberfläche) ----------
LOG = collections.deque(maxlen=500)


class _Ring(logging.Handler):
    def emit(self, record):
        LOG.append({"ts": record.created, "level": record.levelname, "name": record.name, "msg": record.getMessage()})


logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")
logging.getLogger().addHandler(_Ring())
for noisy in ("httpx", "uvicorn.access"):
    logging.getLogger(noisy).setLevel(logging.WARNING)
log = logging.getLogger("sunflix")

app = FastAPI(title="Sunflix-Server", docs_url=None, redoc_url=None, openapi_url=None)


@app.on_event("startup")
async def _startup():
    log.info("Sunflix-Server %s gestartet", VERSION)
    asyncio.create_task(christmas.scheduler())
    asyncio.create_task(quality.scheduler())


@app.on_event("shutdown")
async def _shutdown():
    await services.close_client()


# ---------- Anmeldung ----------

def _app_token(request: Request) -> str | None:
    t = request.headers.get("X-Emby-Token")
    if t:
        return t
    for h in ("X-Emby-Authorization", "Authorization"):
        m = re.search(r'Token="([^"]+)"', request.headers.get(h, ""))
        if m:
            return m.group(1)
    return None


async def app_user(request: Request) -> dict:
    """Benutzer der App über sein Emby-Token (wird bei Emby geprüft)."""
    user = await services.emby_user(_app_token(request) or "", request.headers.get("X-Sunflix-User", ""))
    if not user:
        raise HTTPException(401, "Nicht angemeldet")
    return user


def web_user(request: Request) -> dict:
    tok = request.cookies.get("sunflix_session", "")
    rows = db.query("SELECT user, user_id, expires FROM sessions WHERE token=?", (tok,)) if tok else []
    if not rows or rows[0]["expires"] < time.time():
        raise HTTPException(401, "Bitte anmelden")
    return {"name": rows[0]["user"], "id": rows[0]["user_id"]}


# ---------- Weboberfläche ----------

class _Static(StaticFiles):
    """Nach einem Update soll der Browser nicht die alte Oberfläche zeigen: immer kurz nachfragen (304)."""
    async def get_response(self, path, scope):
        r = await super().get_response(path, scope)
        r.headers["Cache-Control"] = "no-cache"
        return r


app.mount("/static", _Static(directory=STATIC), name="static")


@app.get("/")
async def index():
    return FileResponse(os.path.join(STATIC, "index.html"), headers={"Cache-Control": "no-cache"})


@app.get("/api/state")
async def state(request: Request):
    try:
        u = web_user(request)
    except HTTPException:
        u = None
    return {"version": VERSION, "setup": not db.get("emby_url"), "user": u}


@app.post("/api/setup")
async def setup(request: Request):
    """Erster Start: nur solange noch keine Emby-Adresse eingetragen ist."""
    if db.get("emby_url"):
        raise HTTPException(403, "Schon eingerichtet")
    body = await request.json()
    url = services.norm(body.get("emby_url", ""))
    try:
        async with httpx.AsyncClient(timeout=10) as c:
            r = await c.get(url + "/System/Info/Public")
        r.raise_for_status()
        name = r.json().get("ServerName", "")
    except Exception as e:
        raise HTTPException(400, f"Emby unter {url} nicht erreichbar: {e}")
    db.put("emby_url", url)
    log.info("Emby-Adresse gesetzt: %s (%s)", url, name)
    return {"ok": True, "server": name}


@app.post("/api/login")
async def login(request: Request):
    body = await request.json()
    try:
        u = await services.emby_login(body.get("username", ""), body.get("password", ""))
    except PermissionError as e:
        raise HTTPException(401, str(e))
    except Exception as e:
        raise HTTPException(502, f"Emby nicht erreichbar: {e}")
    if not u["admin"]:
        raise HTTPException(403, "Nur Emby-Administratoren dürfen den Sunflix-Server verwalten")
    tok = secrets.token_urlsafe(32)
    db.execute("INSERT INTO sessions(token,user,user_id,expires) VALUES(?,?,?,?)", (tok, u["name"], u["id"], time.time() + 30 * 86400))
    log.info("Anmeldung Weboberfläche: %s", u["name"])
    resp = JSONResponse({"ok": True, "user": u})
    resp.set_cookie("sunflix_session", tok, max_age=30 * 86400, httponly=True, samesite="lax",
                    secure=request.url.scheme == "https" or request.headers.get("x-forwarded-proto") == "https")
    return resp


@app.post("/api/logout")
async def logout(request: Request):
    db.execute("DELETE FROM sessions WHERE token=?", (request.cookies.get("sunflix_session", ""),))
    resp = JSONResponse({"ok": True})
    resp.delete_cookie("sunflix_session")
    return resp


@app.get("/api/admin/settings")
async def get_settings(request: Request):
    web_user(request)
    s = db.all_settings()
    # Schlüssel nie zurückschicken – nur ob einer gespeichert ist
    return {k: ("" if k in db.SECRETS else v) for k, v in s.items()} | {"_has": {k: bool(s.get(k)) for k in db.SECRETS}}


@app.post("/api/admin/settings")
async def save_settings(request: Request):
    web_user(request)
    body = await request.json()
    clear = set(body.pop("_clear", []) or [])
    for k, v in body.items():
        if k not in db.DEFAULTS or k in ("xmas_last", "xmas_status", "q_last", "q_status", "q_results"):
            continue
        v = str(v).strip()
        if k in db.SECRETS and not v and k not in clear:
            continue  # leer = gespeicherten Schlüssel behalten
        db.put(k, v)
    for k in clear:
        if k in db.SECRETS:
            db.put(k, "")
    log.info("Einstellungen gespeichert")
    return {"ok": True}


@app.get("/api/admin/status")
async def status(request: Request):
    web_user(request)
    out = []

    async def emby():
        try:
            async with httpx.AsyncClient(timeout=10) as c:
                r = await c.get(services.emby_base() + "/System/Info/Public")
            d = r.json()
            ok_key = "–"
            if db.get("emby_api_key"):
                try:
                    await services.emby_api("GET", "/System/Info")
                    ok_key = "API-Schlüssel ✓"
                except Exception:
                    ok_key = "API-Schlüssel ✗"
            return {"name": "Emby", "ok": True, "msg": f"{d.get('ServerName', '')} {d.get('Version', '')} · {ok_key}"}
        except Exception as e:
            return {"name": "Emby", "ok": False, "msg": f"nicht erreichbar ({e})"}

    async def ai_check():
        if not ai.configured():
            return {"name": "KI", "ok": None, "msg": "kein Schlüssel"}
        try:
            text, _, _ = await ai.ask([{"Role": "user", "Content": "Antworte nur mit: OK"}], None, 16)
            return {"name": "KI", "ok": True, "msg": f"{ai.model()}: {text.strip()[:30]}"}
        except Exception as e:
            return {"name": "KI", "ok": False, "msg": str(e)}

    async def svc(name, label):
        if not services.has(name):
            return {"name": label, "ok": None, "msg": "nicht eingerichtet"}
        try:
            code, text = await services.forward(name, "GET", services.SERVICES[name][2], None)
            if code // 100 == 2:
                v = ""
                try:
                    j = json.loads(text)
                    v = j.get("version") or ""
                except Exception:
                    pass
                return {"name": label, "ok": True, "msg": f"Version {v}" if v else "verbunden"}
            return {"name": label, "ok": False, "msg": "API-Schlüssel ungültig" if code in (401, 403) else f"Fehler {code}"}
        except Exception as e:
            return {"name": label, "ok": False, "msg": f"nicht erreichbar ({e})"}

    async def youtube():
        if not db.get("youtube_key"):
            return {"name": "YouTube", "ok": None, "msg": "kein Schlüssel"}
        try:
            async with httpx.AsyncClient(timeout=15) as c:
                r = await c.get("https://www.googleapis.com/youtube/v3/videoCategories",
                                params={"part": "snippet", "regionCode": "DE", "key": db.get("youtube_key")})
            return {"name": "YouTube", "ok": r.status_code == 200,
                    "msg": "verbunden" if r.status_code == 200 else "Schlüssel ungültig oder API nicht aktiviert"}
        except Exception as e:
            return {"name": "YouTube", "ok": False, "msg": str(e)}

    out = await asyncio.gather(emby(), ai_check(), svc("seerr", "Seerr"), svc("sonarr", "Sonarr"),
                               svc("radarr", "Radarr"), svc("sabnzbd", "SABnzbd"), youtube())
    out = list(out) + [{"name": "Song-Erkennung", "ok": True if db.get("audd_key") else None,
                        "msg": "Schlüssel eingetragen" if db.get("audd_key") else "kein Schlüssel"}]
    return out


@app.get("/api/admin/usage")
async def usage(request: Request, days: int = 30):
    web_user(request)
    since = time.time() - days * 86400
    per_day = db.query(
        "SELECT date(ts,'unixepoch','localtime') AS day, COUNT(*) AS n, SUM(cost) AS cost, SUM(in_tok) AS tin, "
        "SUM(out_tok) AS tout, SUM(cache_read) AS cread FROM ai_usage WHERE ts>=? GROUP BY day ORDER BY day", (since,))
    per_user = db.query(
        "SELECT user, COUNT(*) AS n, SUM(cost) AS cost FROM ai_usage WHERE ts>=? GROUP BY user ORDER BY cost DESC",
        (db.month_start(),))
    return {"days": per_day, "users": per_user, "month": db.month_cost(),
            "limit": db.num("ai_monthly_limit"), "user_limit": db.num("ai_user_limit")}


@app.get("/api/admin/history")
async def history(request: Request):
    web_user(request)
    return {
        "ai": db.query("SELECT ts,user,model,in_tok,out_tok,cache_read,cost,ok,error,preview FROM ai_usage ORDER BY id DESC LIMIT 150"),
        "requests": db.query("SELECT ts,user,service,method,path,title,status FROM requests ORDER BY id DESC LIMIT 150"),
    }


@app.get("/api/admin/logs")
async def logs(request: Request):
    web_user(request)
    return list(LOG)[::-1]


@app.post("/api/admin/xmas/run")
async def xmas_run(request: Request):
    web_user(request)
    if not christmas.running:
        asyncio.create_task(christmas.run())
    return {"ok": True}


@app.get("/api/admin/xmas")
async def xmas_state(request: Request):
    web_user(request)
    return {"running": christmas.running, "status": db.get("xmas_status"), "last": db.num("xmas_last")}


@app.get("/api/admin/voice")
async def voice_options(request: Request):
    web_user(request)
    return {"config": voice.config(), "cloud": voice.cloud_ready(), "depths": voice.DEPTHS, "tempos": voice.TEMPOS,
            "styles": {k: v[0] for k, v in voice.STYLES.items()},
            "voices": [{"id": k, "group": v[0], "name": v[1], "cloud": bool(v[2])} for k, v in voice.VOICES.items()]}


@app.post("/api/admin/voice/preview")
async def voice_preview(request: Request):
    """Hörprobe mit der Auswahl aus dem Formular, ohne sie zu speichern."""
    u = web_user(request)
    body = await request.json()
    text = voice.clean(str(body.get("text") or "")) or "Handys aus. Popcorn raus."
    try:
        return {"audio": base64.b64encode(await voice.preview(text, body, u)).decode()}
    except voice.VoiceError as e:
        raise HTTPException(502, str(e))
    except httpx.TimeoutException:
        raise HTTPException(504, "OpenRouter hat zu lange gebraucht – bitte nochmal versuchen")
    except Exception as e:
        log.warning("Hörprobe: %s", e)
        raise HTTPException(502, "Die Stimme konnte nicht sprechen, siehe Protokoll")


@app.get("/api/admin/quality")
async def quality_state(request: Request):
    web_user(request)
    return {"running": quality.running, "status": db.get("q_status"), "last": db.num("q_last"), "results": quality.results()}


@app.post("/api/admin/quality/scan")
async def quality_scan(request: Request):
    web_user(request)
    if not quality.running:
        asyncio.create_task(quality.scan())
    return {"ok": True}


@app.post("/api/admin/quality/upgrade")
async def quality_upgrade(request: Request):
    web_user(request)
    ids = [int(i) for i in (await request.json()).get("tmdb", []) if str(i).isdigit()]
    return {"message": await quality.upgrade(ids)}


# ---------- Schnittstelle für die Apps (gleich wie beim Emby-Plugin) ----------

def _channels() -> list[str]:
    return [c.strip() for c in re.split(r"[,;\n\r]+", db.get("youtube_channels")) if c.strip()]


def _ai_allowed(u: dict) -> bool:
    return u["admin"] or db.get("ai_for_all") == "1"


def _yt_allowed(u: dict) -> bool:
    return u["admin"] or db.get("youtube_for_all") == "1"


@app.get("/Sunflix/Info")
async def info(request: Request):
    u = await app_user(request)
    return {
        "Kind": "server", "Version": VERSION,
        "Ai": ai.configured() and _ai_allowed(u), "AiProvider": db.get("ai_provider"), "AiModel": ai.model(),
        "Seerr": services.has("seerr"), "SeerrUrl": db.get("seerr_url"),
        "Sonarr": services.has("sonarr"), "Radarr": services.has("radarr"), "Sab": services.has("sabnzbd"),
        "SongId": bool(db.get("audd_key")),
        "YouTube": bool(db.get("youtube_key")) and _yt_allowed(u), "YouTubeChannels": _channels(),
        "ChristmasServer": db.get("xmas_enabled") == "1",
        "League": True,
        "Quality": True,
        "Voice": voice.available(),
    }


@app.post("/Sunflix/Ai")
async def ai_endpoint(request: Request):
    u = await app_user(request)
    if not _ai_allowed(u):
        return {"Error": "Die KI ist auf diesem Server nur für Administratoren freigegeben"}
    limit, ulimit = db.num("ai_monthly_limit"), db.num("ai_user_limit")
    if limit > 0 and db.month_cost() >= limit:
        return {"Error": f"Monatslimit für die KI erreicht ({limit:.2f} $) – im Sunflix-Server erhöhen"}
    if ulimit > 0 and not u["admin"] and db.month_cost(u["id"]) >= ulimit:
        return {"Error": "Dein KI-Kontingent für diesen Monat ist aufgebraucht"}
    body = await request.json()
    msgs = body.get("Messages") or []
    preview = next((m.get("Content", "") for m in reversed(msgs) if m.get("Role") == "user"), "")
    m = re.findall(r"(?:ANFRAGE|WUNSCH|SZENE|BEFEHL): (.*)", preview)
    preview = (m[-1] if m else preview[-200:]).strip()
    try:
        text, usage_, cost = await ai.ask(msgs, body.get("Temperature"), body.get("MaxTokens"))
        db.log_ai(u["name"], u["id"], ai.model(), usage_, cost, True, preview=preview)
        return {"Text": text}
    except ai.AiError as e:
        db.log_ai(u["name"], u["id"], ai.model(), {}, 0.0, False, str(e), preview)
        log.warning("KI-Fehler für %s: %s", u["name"], e)
        return {"Error": str(e)}
    except httpx.TimeoutException:
        return {"Error": "Die KI hat zu lange gebraucht – bitte nochmal versuchen"}
    except Exception as e:
        log.error("KI nicht erreichbar: %s", e)
        return {"Error": f"KI nicht erreichbar: {e}"}


@app.post("/Sunflix/Proxy")
async def proxy(request: Request):
    u = await app_user(request)
    if not u["admin"]:
        raise HTTPException(403, "Nur für Administratoren")
    body = await request.json()
    service = (body.get("Service") or "").lower()
    if service not in services.SERVICES:
        return {"Status": 400, "Body": "Unbekannter Dienst"}
    if not services.has(service):
        return {"Status": 503, "Body": f"{service} ist auf dem Sunflix-Server nicht eingerichtet"}
    path = body.get("Path") or "/"
    if not path.startswith("/") or path.startswith("//") or "://" in path or ".." in path or "#" in path:
        return {"Status": 400, "Body": "Ungültiger Pfad"}
    method = (body.get("Method") or "GET").upper()
    if method not in ("GET", "POST", "PUT", "DELETE"):
        return {"Status": 400, "Body": "Ungültige Methode"}
    try:
        code, text = await services.forward(service, method, path, body.get("Body"))
    except Exception as e:
        log.warning("%s nicht erreichbar: %s", service, e)
        return {"Status": 502, "Body": f"{service} nicht erreichbar: {e}"}
    if service == "seerr" and method == "POST" and path.startswith("/api/v1/request"):
        title = ""
        try:
            j = json.loads(text)
            media = j.get("media") or {}
            title = j.get("subject") or ""
            if not title:
                req = json.loads(body.get("Body") or "{}")
                mtype = "tv" if req.get("mediaType") == "tv" else "movie"
                c2, t2 = await services.forward("seerr", "GET", f"/api/v1/{mtype}/{req.get('mediaId')}?language=de", None)
                d2 = json.loads(t2) if c2 // 100 == 2 else {}
                title = d2.get("title") or d2.get("name") or f"TMDB {req.get('mediaId')}"
        except Exception:
            pass
        db.log_request(u["name"], "seerr", method, path, title, code)
        log.info("Seerr-Anfrage von %s: %s (%s)", u["name"], title, code)
    return {"Status": code, "Body": text}


@app.post("/Sunflix/SongId")
async def song_id(request: Request):
    await app_user(request)
    key = db.get("audd_key").strip()
    if not key:
        return {"Status": 503, "Body": "Auf dem Sunflix-Server ist kein AudD-Schlüssel eingetragen"}
    body = await request.json()
    raw_b64 = body.get("AudioBase64") or ""
    if len(raw_b64) > 7_000_000:
        return {"Status": 413, "Body": "Audiodatei zu groß"}
    try:
        audio = base64.b64decode(raw_b64, validate=True)
    except Exception:
        return {"Status": 400, "Body": "Ungültige Audiodaten"}
    try:
        r = await services.client().post(
            "https://api.audd.io/", data={"api_token": key, "return": "spotify"},
            files={"file": ("snippet.mp3", audio, "audio/mpeg")}, timeout=60
        )
        return {"Status": r.status_code, "Body": r.text}
    except Exception as e:
        return {"Status": 502, "Body": f"AudD nicht erreichbar: {e}"}


@app.post("/Sunflix/Voice")
async def voice_endpoint(request: Request):
    """🎙 Ansage für den Kino-Vorfilm als WAV (Base64)."""
    u = await app_user(request)
    if not voice.available():
        return {"Error": "Auf diesem Server ist keine Stimme installiert"}
    text = voice.clean(str((await request.json()).get("Text") or ""))
    if not text:
        return {"Error": "Kein Text"}
    try:
        return {"Audio": base64.b64encode(await voice.speak(text, u)).decode()}
    except Exception as e:
        log.error("Kinostimme: %s", e)
        return {"Error": "Die Ansage konnte nicht gesprochen werden"}


YT_ALLOWED = ("/search?", "/videos?", "/channels?", "/playlistItems?", "/videoCategories?")


@app.post("/Sunflix/YouTube")
async def youtube(request: Request):
    u = await app_user(request)
    if not _yt_allowed(u):
        return {"Status": 403, "Body": "YouTube ist auf diesem Server nur für Administratoren freigegeben"}
    key = db.get("youtube_key").strip()
    if not key:
        return {"Status": 503, "Body": "Auf dem Sunflix-Server ist kein YouTube-Schlüssel eingetragen"}
    path = (await request.json()).get("Path") or ""
    if not path.startswith(YT_ALLOWED) or "://" in path or ".." in path or "#" in path:
        return {"Status": 400, "Body": "Ungültige YouTube-Anfrage"}
    try:
        r = await services.client().get(
            "https://www.googleapis.com/youtube/v3" + path + "&key=" + urllib.parse.quote_plus(key), timeout=30
        )
        return {"Status": r.status_code, "Body": r.text}
    except Exception as e:
        return {"Status": 502, "Body": f"YouTube nicht erreichbar: {e}"}


# ---------- 🩺 Qualität (für die App, nur Administratoren) ----------

async def _admin(request: Request) -> dict:
    u = await app_user(request)
    if not u["admin"]:
        raise HTTPException(403, "Nur für Administratoren")
    return u


@app.get("/Sunflix/Quality")
async def app_quality(request: Request):
    await _admin(request)
    return {"Running": quality.running, "Status": db.get("q_status"), "Last": db.num("q_last"),
            "MinHeight": int(db.num("q_min_height", 720)), "NeedGerman": db.get("q_need_german") == "1",
            "Auto": db.get("q_auto") == "1", "HasEmbyKey": bool(db.get("emby_api_key")),
            "Results": [{"Name": r["name"], "Year": r.get("year"), "Tmdb": r.get("tmdb"), "Height": r.get("height"),
                         "Issues": r.get("issues", [])} for r in quality.results()]}


@app.post("/Sunflix/Quality")
async def app_quality_post(request: Request):
    await _admin(request)
    body = await request.json()
    action = body.get("Action")
    if "MinHeight" in body:
        try:
            db.put("q_min_height", str(int(body["MinHeight"])))
        except (TypeError, ValueError):
            raise HTTPException(400, "Ungültiges MinHeight")
    if "NeedGerman" in body:
        db.put("q_need_german", "1" if body["NeedGerman"] else "0")
    if "Auto" in body:
        db.put("q_auto", "1" if body["Auto"] else "0")
    if action == "scan" and not quality.running:
        asyncio.create_task(quality.scan())
        return {"Message": "Prüfung läuft …"}
    if action == "upgrade":
        ids = [int(i) for i in (body.get("Tmdb") or []) if str(i).isdigit()]
        if not ids:
            ids = [r["tmdb"] for r in quality.results() if r.get("tmdb")]
        return {"Message": await quality.upgrade(ids)}
    return {"Message": "Gespeichert"}


# ---------- 🏆 Familien-Liga ----------

LEAGUE_POINTS = {"movie": 10, "episode": 3, "bingo": 20}  # Quiz: 5 je richtige Antwort (max. 10 Fragen)
LEAGUE_LABEL = {"movie": "🎬 Filme", "episode": "📺 Folgen", "quiz": "❓ Quiz", "bingo": "🎯 Bingo"}


def _month_bounds(offset: int = 0) -> tuple[float, float, str]:
    t = time.localtime()
    y, m = t.tm_year, t.tm_mon - offset
    while m <= 0:
        m += 12
        y -= 1
    start = time.mktime((y, m, 1, 0, 0, 0, 0, 0, -1))
    ny, nm = (y + 1, 1) if m == 12 else (y, m + 1)
    end = time.mktime((ny, nm, 1, 0, 0, 0, 0, 0, -1))
    names = ["Januar", "Februar", "März", "April", "Mai", "Juni", "Juli", "August", "September", "Oktober", "November", "Dezember"]
    return start, end, f"{names[m - 1]} {y}"


def _ranking(offset: int = 0) -> dict:
    start, end, name = _month_bounds(offset)
    rows = db.query("SELECT user, kind, SUM(points) AS p, COUNT(*) AS n FROM league WHERE ts>=? AND ts<? GROUP BY user, kind",
                    (start, end))
    users: dict[str, dict] = {}
    for r in rows:
        u = users.setdefault(r["user"], {"User": r["user"], "Points": 0, "Parts": []})
        u["Points"] += r["p"] or 0
        u["Parts"].append({"Label": LEAGUE_LABEL.get(r["kind"], r["kind"]), "Points": r["p"] or 0, "Count": r["n"]})
    ranking = sorted(users.values(), key=lambda x: -x["Points"])
    return {"Month": name, "Ranking": ranking}


@app.get("/Sunflix/League")
async def league_get(request: Request):
    await app_user(request)
    now, last = _ranking(0), _ranking(1)
    champ = last["Ranking"][0] if last["Ranking"] else None
    return {"Month": now["Month"], "Ranking": now["Ranking"],
            "LastMonth": last["Month"], "Champion": champ}


@app.post("/Sunflix/League")
async def league_post(request: Request):
    u = await app_user(request)
    body = await request.json()
    kind = (body.get("Kind") or "").lower()
    detail = str(body.get("Detail") or "")[:120]
    if kind == "quiz":
        try:
            correct = int(body.get("Correct") or 0)
        except (TypeError, ValueError):
            return {"Ok": False, "Points": 0}
        points = max(0, min(correct, 10)) * 5
    elif kind in LEAGUE_POINTS:
        points = LEAGUE_POINTS[kind]
    else:
        return {"Ok": False, "Points": 0}
    start, _, _ = _month_bounds(0)
    # Jeder Film / jede Folge / jedes Quiz / Bingo zählt pro Monat nur einmal
    if detail and db.query("SELECT 1 FROM league WHERE user_id=? AND kind=? AND detail=? AND ts>=?", (u["id"], kind, detail, start)):
        return {"Ok": True, "Points": 0, "Duplicate": True}
    if points > 0:
        db.execute("INSERT INTO league(ts,user,user_id,kind,points,detail) VALUES(?,?,?,?,?,?)",
                   (time.time(), u["name"], u["id"], kind, points, detail))
        log.info("Liga: %s +%d (%s)", u["name"], points, kind)
    return {"Ok": True, "Points": points}


@app.get("/api/admin/league")
async def league_admin(request: Request):
    web_user(request)
    return {"now": _ranking(0), "last": _ranking(1)}


@app.get("/health")
async def health():
    return {"ok": True, "version": VERSION}
