"""Kleine SQLite-Datenbank in /config: Einstellungen, KI-Verbrauch, Verlauf, Anmeldungen."""
import json
import os
import sqlite3
import threading
import time

DATA_DIR = os.environ.get("SUNFLIX_DATA", "/config")
os.makedirs(DATA_DIR, exist_ok=True)
DB_PATH = os.path.join(DATA_DIR, "sunflix.db")

_lock = threading.Lock()
_conn = sqlite3.connect(DB_PATH, check_same_thread=False)
_conn.row_factory = sqlite3.Row

with _lock:
    _conn.execute("PRAGMA journal_mode=WAL")
    _conn.execute("PRAGMA synchronous=NORMAL")
    _conn.executescript(
        """
        CREATE TABLE IF NOT EXISTS settings (key TEXT PRIMARY KEY, value TEXT);
        CREATE TABLE IF NOT EXISTS ai_usage (
            id INTEGER PRIMARY KEY AUTOINCREMENT, ts REAL, user TEXT, user_id TEXT, model TEXT,
            in_tok INTEGER, out_tok INTEGER, cache_read INTEGER, cache_write INTEGER,
            cost REAL, ok INTEGER, error TEXT, preview TEXT);
        CREATE TABLE IF NOT EXISTS requests (
            id INTEGER PRIMARY KEY AUTOINCREMENT, ts REAL, user TEXT, service TEXT,
            method TEXT, path TEXT, title TEXT, status INTEGER);
        CREATE TABLE IF NOT EXISTS league (
            id INTEGER PRIMARY KEY AUTOINCREMENT, ts REAL, user TEXT, user_id TEXT, kind TEXT, points INTEGER, detail TEXT);
        CREATE INDEX IF NOT EXISTS league_ts ON league(ts);
        CREATE TABLE IF NOT EXISTS sessions (token TEXT PRIMARY KEY, user TEXT, user_id TEXT, expires REAL);
        CREATE INDEX IF NOT EXISTS ai_usage_ts ON ai_usage(ts);
        CREATE INDEX IF NOT EXISTS requests_ts ON requests(ts);
        """
    )
    _conn.commit()

# Standardwerte – alles ist in der Weboberfläche änderbar
DEFAULTS = {
    "emby_url": "",
    "emby_api_key": "",
    "ai_provider": "anthropic",
    "anthropic_key": "",
    "anthropic_model": "claude-haiku-5-5",
    "openrouter_key": "",
    "openrouter_model": "google/gemini-2.5-flash",
    # Preise in US-Dollar je 1 Mio. Token (Claude) – laut Anthropic-Preisliste anpassen
    "price_in": "1.0",
    "price_out": "5.0",
    "ai_monthly_limit": "10",       # US-Dollar pro Monat, 0 = kein Limit
    "ai_user_limit": "0",           # US-Dollar pro Benutzer und Monat, 0 = kein Limit
    "ai_for_all": "1",              # 1 = alle Benutzer, 0 = nur Administratoren
    "seerr_url": "", "seerr_key": "",
    "sonarr_url": "", "sonarr_key": "",
    "radarr_url": "", "radarr_key": "",
    "sab_url": "", "sab_key": "",
    "audd_key": "",
    "youtube_key": "",
    "youtube_channels": "",
    "youtube_for_all": "1",
    "voice_name": "",               # Stimme der Kino-Ansage, siehe voice.py (leer = automatisch)
    "voice_style": "trailer",
    "voice_depth": "1.0",
    "voice_tempo": "1.0",
    "voice_hall": "1",
    "xmas_enabled": "0",
    "xmas_target": "50",
    "xmas_rating": "6.0",
    "xmas_last": "0",
    "xmas_status": "",
    "q_min_height": "720",
    "q_need_german": "1",
    "q_auto": "0",
    "q_last": "0",
    "q_status": "",
    "q_results": "[]",
}

SECRETS = {"emby_api_key", "anthropic_key", "openrouter_key", "seerr_key", "sonarr_key",
           "radarr_key", "sab_key", "audd_key", "youtube_key"}


def get(key: str) -> str:
    with _lock:
        row = _conn.execute("SELECT value FROM settings WHERE key=?", (key,)).fetchone()
    return row["value"] if row else DEFAULTS.get(key, "")


def all_settings() -> dict:
    with _lock:
        rows = _conn.execute("SELECT key, value FROM settings").fetchall()
    out = dict(DEFAULTS)
    out.update({r["key"]: r["value"] for r in rows})
    return out


def put(key: str, value: str) -> None:
    with _lock:
        _conn.execute("INSERT INTO settings(key, value) VALUES(?, ?) ON CONFLICT(key) DO UPDATE SET value=excluded.value",
                      (key, value))
        _conn.commit()


def num(key: str, default: float = 0.0) -> float:
    try:
        return float(get(key).replace(",", "."))
    except ValueError:
        return default


def execute(sql: str, args: tuple = ()) -> None:
    with _lock:
        _conn.execute(sql, args)
        _conn.commit()


def query(sql: str, args: tuple = ()) -> list:
    with _lock:
        return [dict(r) for r in _conn.execute(sql, args).fetchall()]


def log_ai(user, user_id, model, usage: dict, cost: float, ok: bool, error: str = "", preview: str = ""):
    execute(
        "INSERT INTO ai_usage(ts,user,user_id,model,in_tok,out_tok,cache_read,cache_write,cost,ok,error,preview) "
        "VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
        (time.time(), user, user_id, model, usage.get("in", 0), usage.get("out", 0), usage.get("cache_read", 0),
         usage.get("cache_write", 0), cost, 1 if ok else 0, error, preview[:200]),
    )


def log_request(user, service, method, path, title, status):
    execute("INSERT INTO requests(ts,user,service,method,path,title,status) VALUES(?,?,?,?,?,?,?)",
            (time.time(), user, service, method, path, title, status))


def month_start() -> float:
    t = time.localtime()
    return time.mktime((t.tm_year, t.tm_mon, 1, 0, 0, 0, 0, 0, -1))


def month_cost(user_id: str | None = None) -> float:
    if user_id:
        rows = query("SELECT COALESCE(SUM(cost),0) AS c FROM ai_usage WHERE ts>=? AND user_id=?", (month_start(), user_id))
    else:
        rows = query("SELECT COALESCE(SUM(cost),0) AS c FROM ai_usage WHERE ts>=?", (month_start(),))
    return float(rows[0]["c"]) if rows else 0.0


def dumps(o) -> str:
    return json.dumps(o, ensure_ascii=False)
