"""Emby-Anmeldung und Weiterleitung an Seerr, Sonarr, Radarr, SABnzbd, AudD, YouTube."""
import re
import time
import urllib.parse

import httpx

from . import db

SERVICES = {
    "seerr": ("seerr_url", "seerr_key", "/api/v1/status"),
    "sonarr": ("sonarr_url", "sonarr_key", "/api/v3/system/status"),
    "radarr": ("radarr_url", "radarr_key", "/api/v3/system/status"),
    "sabnzbd": ("sab_url", "sab_key", "/api?output=json&mode=version"),
}

_USER_ID_RE = re.compile(r"^[a-zA-Z0-9_-]{1,128}$")
_http_client: httpx.AsyncClient | None = None


def client() -> httpx.AsyncClient:
    global _http_client
    if _http_client is None or _http_client.is_closed:
        _http_client = httpx.AsyncClient(timeout=60, limits=httpx.Limits(max_connections=40, max_keepalive_connections=20))
    return _http_client


async def close_client() -> None:
    global _http_client
    if _http_client is not None and not _http_client.is_closed:
        await _http_client.aclose()
    _http_client = None


def norm(url: str) -> str:
    u = (url or "").strip().rstrip("/")
    if u and not u.lower().startswith(("http://", "https://")):
        u = "http://" + u
    return u


def has(service: str) -> bool:
    url_key, key_key, _ = SERVICES[service]
    return bool(db.get(url_key).strip() and db.get(key_key).strip())


async def forward(service: str, method: str, path: str, body: str | None) -> tuple[int, str]:
    url_key, key_key, _ = SERVICES[service]
    key = db.get(key_key).strip()
    url = norm(db.get(url_key)) + path
    headers = {"Accept": "application/json"}
    if service == "sabnzbd":
        url += ("&" if "?" in path else "?") + "apikey=" + urllib.parse.quote(key)
    else:
        headers["X-Api-Key"] = key
    if body:
        headers["Content-Type"] = "application/json"
    r = await client().request(
        (method or "GET").upper(), url, content=body.encode() if body else None, headers=headers,
        timeout=60, follow_redirects=False
    )
    return r.status_code, r.text


# ---------- Emby ----------

_user_cache: dict[str, tuple[float, dict]] = {}


def emby_base() -> str:
    return norm(db.get("emby_url"))


def auth_header(token: str | None = None) -> str:
    h = 'MediaBrowser Client="Sunflix-Server", Device="Server", DeviceId="sunflix-server", Version="1.0"'
    return h + (f', Token="{token}"' if token else "")


async def emby_user(token: str, user_id: str) -> dict | None:
    """Prüft das Emby-Token der App: gibt Name/Admin zurück oder None."""
    if not token or not user_id or not _USER_ID_RE.match(user_id) or not emby_base():
        return None
    ck = token + "|" + user_id
    now = time.time()
    hit = _user_cache.get(ck)
    if hit and now - hit[0] < 600:
        return hit[1]
    try:
        r = await client().get(
            f"{emby_base()}/Users/{user_id}",
            headers={"X-Emby-Token": token, "X-Emby-Authorization": auth_header(token),
                     "Authorization": auth_header(token)},
            timeout=15
        )
        if r.status_code != 200:
            return None
        u = r.json()
        user = {"id": u.get("Id"), "name": u.get("Name"),
                "admin": bool((u.get("Policy") or {}).get("IsAdministrator"))}
    except Exception:
        return None
    if len(_user_cache) >= 256:
        expired = [k for k, (ts, _) in _user_cache.items() if now - ts >= 600]
        for k in expired:
            _user_cache.pop(k, None)
        if len(_user_cache) >= 256:
            _user_cache.pop(next(iter(_user_cache)), None)
    _user_cache[ck] = (now, user)
    return user


async def emby_login(username: str, password: str) -> dict:
    r = await client().post(
        f"{emby_base()}/Users/AuthenticateByName", json={"Username": username, "Pw": password},
        headers={"X-Emby-Authorization": auth_header(), "Authorization": auth_header()},
        timeout=20
    )
    if r.status_code != 200:
        raise PermissionError("Benutzername oder Passwort falsch")
    d = r.json()
    u = d.get("User") or {}
    return {"id": u.get("Id"), "name": u.get("Name"), "admin": bool((u.get("Policy") or {}).get("IsAdministrator"))}


async def emby_api(method: str, path: str) -> dict | list | None:
    """Emby/Jellyfin mit dem Server-API-Schlüssel (für Sammlungen)."""
    key = db.get("emby_api_key").strip()
    if not key:
        raise RuntimeError("Kein Emby-API-Schlüssel eingetragen (Emby-Dashboard → API-Schlüssel)")
    sep = "&" if "?" in path else "?"
    r = await client().request(
        method, f"{emby_base()}{path}{sep}api_key={urllib.parse.quote(key)}",
        headers={"Accept": "application/json", "X-Emby-Token": key},
        timeout=60
    )
    r.raise_for_status()
    return r.json() if r.content else None
