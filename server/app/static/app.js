// Sunflix-Server – Weboberfläche (ohne Framework)
'use strict';

const $ = (s, el = document) => el.querySelector(s);
const esc = s => String(s ?? '').replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
const money = v => (Number(v) || 0).toLocaleString('de-DE', { minimumFractionDigits: 2, maximumFractionDigits: 2 }) + ' $';
const when = ts => new Date(ts * 1000).toLocaleString('de-DE', { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' });

async function api(path, opts = {}) {
  const r = await fetch(path, {
    method: opts.body ? 'POST' : (opts.method || 'GET'),
    headers: opts.body ? { 'Content-Type': 'application/json' } : {},
    body: opts.body ? JSON.stringify(opts.body) : undefined,
    credentials: 'same-origin',
  });
  if (r.status === 401 && !path.endsWith('login')) { state.user = null; render(); throw new Error('Bitte anmelden'); }
  const data = await r.json().catch(() => ({}));
  if (!r.ok) throw new Error(data.detail || ('Fehler ' + r.status));
  return data;
}

const state = { user: null, setup: false, version: '', page: 'overview' };

const PAGES = [
  ['overview', '📊', 'Übersicht'],
  ['settings', '🔑', 'Dienste & Schlüssel'],
  ['ai', '🤖', 'KI & Kosten'],
  ['history', '🕘', 'Verlauf'],
  ['voice', '🎙', 'Kinostimme'],
  ['auto', '🎄', 'Automatik'],
  ['quality', '🩺', 'Qualität'],
  ['logs', '📜', 'Protokoll'],
];

async function boot() {
  const s = await api('api/state');
  Object.assign(state, { user: s.user, setup: s.setup, version: s.version });
  render();
}

function render() {
  const app = $('#app');
  if (state.setup) return renderSetup(app);
  if (!state.user) return renderLogin(app);
  app.innerHTML = `
    <div class="shell">
      <nav class="side">
        <div class="brand">☀ SUNFLIX <small>Server</small></div>
        ${PAGES.map(([id, ic, t]) => `<button data-p="${id}" class="${state.page === id ? 'on' : ''}">${ic} ${t}</button>`).join('')}
        <div class="foot">${esc(state.user.name)} · <a href="#" id="logout">Abmelden</a><br>Version ${esc(state.version)}</div>
      </nav>
      <main id="main"></main>
    </div>`;
  app.querySelectorAll('nav button').forEach(b => b.onclick = () => { state.page = b.dataset.p; render(); });
  $('#logout').onclick = async e => { e.preventDefault(); await api('api/logout', { body: {} }); state.user = null; render(); };
  ({ overview, settings, ai: aiPage, history, voice: voicePage, auto, quality: qualityPage, logs })[state.page]($('#main'));
}

// ---------- Erster Start / Anmeldung ----------

function renderSetup(app) {
  app.innerHTML = `<div class="login">
    <div class="brand">☀ SUNFLIX</div>
    <p class="sub" style="text-align:center">Willkommen! Zuerst die Adresse deines Emby-Servers.</p>
    <div class="card">
      <label>Emby-Adresse</label><input id="url" placeholder="http://emby:8096 oder https://emby.example.org">
      <div class="hint">Am besten die interne Docker-Adresse, z. B. <code>http://emby:8096</code></div>
      <div class="bar"><button class="btn" id="go">Weiter</button></div>
      <div class="err" id="err"></div>
    </div></div>`;
  $('#go').onclick = async () => {
    try { await api('api/setup', { body: { emby_url: $('#url').value } }); state.setup = false; render(); }
    catch (e) { $('#err').textContent = e.message; }
  };
}

function renderLogin(app) {
  app.innerHTML = `<div class="login">
    <div class="brand">☀ SUNFLIX</div>
    <p class="sub" style="text-align:center">Mit deinem Emby-Administrator-Konto anmelden</p>
    <form class="card" id="f">
      <label>Benutzername</label><input id="u" autocomplete="username">
      <label>Passwort</label><input id="p" type="password" autocomplete="current-password">
      <div class="bar"><button class="btn" type="submit">Anmelden</button></div>
      <div class="err" id="err"></div>
    </form></div>`;
  $('#f').onsubmit = async e => {
    e.preventDefault();
    try { const r = await api('api/login', { body: { username: $('#u').value, password: $('#p').value } }); state.user = r.user; render(); }
    catch (err) { $('#err').textContent = err.message; }
  };
}

// ---------- Übersicht ----------

async function overview(main) {
  main.innerHTML = `<h1>Übersicht</h1><p class="sub">Alle Dienste, die die Sunflix-Apps über diesen Server nutzen.</p>
    <div class="grid" id="tiles"><div class="card">Prüfe Dienste …</div></div>
    <div class="grid" style="margin-top:4px">
      <div class="card"><h2>🤖 KI diesen Monat</h2><div id="cost" class="stat">…</div><div id="meter"></div></div>
      <div class="card"><h2>🎄 Weihnachtsfilme</h2><div id="xmas" class="hint">…</div></div>
      <div class="card"><h2>🎬 Letzte Anfragen</h2><div id="last" class="hint">…</div></div>
      <div class="card"><h2>🏆 Familien-Liga</h2><div id="league" class="hint">…</div></div>
    </div>`;
  api('api/admin/league').then(l => {
    const medal = ['🥇', '🥈', '🥉'];
    $('#league').innerHTML = `<b style="color:var(--text)">${esc(l.now.Month)}</b><br>` + (l.now.Ranking.map((r, i) => `${medal[i] || (i + 1) + '.'} ${esc(r.User)} – ${r.Points} Punkte`).join('<br>') || 'Noch keine Punkte')
      + (l.last.Ranking[0] ? `<br><br>👑 Filmkönig ${esc(l.last.Month)}: <b style="color:var(--sun)">${esc(l.last.Ranking[0].User)}</b>` : '');
  });
  api('api/admin/status').then(list => {
    $('#tiles').innerHTML = list.map(s => `<div class="card tile"><div class="dot ${s.ok === true ? 'ok' : s.ok === false ? 'err' : ''}"></div>
      <div><b>${esc(s.name)}</b><span>${esc(s.msg)}</span></div></div>`).join('');
  }).catch(e => $('#tiles').innerHTML = `<div class="card err">${esc(e.message)}</div>`);
  api('api/admin/usage').then(u => {
    $('#cost').innerHTML = money(u.month) + (u.limit > 0 ? ` <small>von ${money(u.limit)}</small>` : '');
    if (u.limit > 0) {
      const p = Math.min(100, u.month / u.limit * 100);
      $('#meter').innerHTML = `<div class="meter"><i class="${p > 85 ? 'hot' : ''}" style="width:${p}%"></i></div>`;
    }
  });
  api('api/admin/xmas').then(x => $('#xmas').innerHTML = esc(x.status || 'Noch nicht gelaufen').replace(/\n/g, '<br>'));
  api('api/admin/history').then(h => {
    $('#last').innerHTML = h.requests.slice(0, 5).map(r => `${when(r.ts)} · <b style="color:var(--text)">${esc(r.title || r.path)}</b> · ${esc(r.user)}`).join('<br>') || 'Noch keine';
  });
}

// ---------- Einstellungen ----------

const FIELDS = [
  ['🟦 Emby', [
    ['emby_url', 'Emby-Adresse', 'text', 'Für Anmeldung und Sammlungen, z. B. http://emby:8096'],
    ['emby_api_key', 'Emby-API-Schlüssel', 'secret', 'Emby-Dashboard → Erweitert → API-Schlüssel. Wird für die Weihnachts-Sammlung gebraucht.'],
  ]],
  ['🎬 Seerr', [['seerr_url', 'Adresse', 'text'], ['seerr_key', 'API-Schlüssel', 'secret', 'Seerr → Einstellungen → Allgemein']]],
  ['📺 Sonarr', [['sonarr_url', 'Adresse', 'text'], ['sonarr_key', 'API-Schlüssel', 'secret', 'Settings → General']]],
  ['🎞 Radarr', [['radarr_url', 'Adresse', 'text'], ['radarr_key', 'API-Schlüssel', 'secret', 'Settings → General']]],
  ['⬇ SABnzbd', [['sab_url', 'Adresse', 'text'], ['sab_key', 'API-Schlüssel', 'secret', 'Config → General']]],
  ['🎵 Song-Erkennung', [['audd_key', 'AudD-API-Schlüssel', 'secret', 'audd.io']]],
  ['▶ YouTube', [
    ['youtube_key', 'YouTube-API-Schlüssel', 'secret', 'Google Cloud Console → „YouTube Data API v3“ aktivieren → API-Schlüssel'],
    ['youtube_channels', 'Lieblingskanäle (einer pro Zeile, z. B. @MrBeast)', 'area'],
    ['youtube_for_all', 'Alle Benutzer dürfen YouTube nutzen', 'switch'],
  ]],
];

function field([k, label, type, hint], s) {
  const has = s._has?.[k];
  let input;
  if (type === 'secret') input = `<input data-k="${k}" type="password" autocomplete="off" placeholder="${has ? '•••••••• gespeichert – leer lassen zum Behalten' : 'nicht eingetragen'}">`;
  else if (type === 'area') input = `<textarea data-k="${k}" rows="4">${esc(s[k])}</textarea>`;
  else if (type === 'switch') return `<label class="switch"><input type="checkbox" data-k="${k}" ${s[k] === '1' ? 'checked' : ''}> ${esc(label)}</label>`;
  else if (type === 'select') input = `<select data-k="${k}">${hint.map(([v, t]) => `<option value="${v}" ${s[k] === v ? 'selected' : ''}>${t}</option>`).join('')}</select>`, hint = '';
  else input = `<input data-k="${k}" value="${esc(s[k])}" ${type === 'number' ? 'inputmode="decimal"' : ''}>`;
  return `<label>${esc(label)}</label>${input}${hint ? `<div class="hint">${esc(hint)}</div>` : ''}`;
}

function collect(root) {
  const out = {};
  root.querySelectorAll('[data-k]').forEach(el => out[el.dataset.k] = el.type === 'checkbox' ? (el.checked ? '1' : '0') : el.value);
  return out;
}

function saveBar(root, extra = '') {
  return `<div class="bar"><button class="btn" id="save">Speichern</button>${extra}<span class="saved" id="saved"></span></div>`;
}

function wireSave(root) {
  $('#save', root).onclick = async () => {
    try {
      await api('api/admin/settings', { body: collect(root) });
      $('#saved', root).textContent = '✓ Gespeichert';
      root.querySelectorAll('input[type=password]').forEach(i => { if (i.value) { i.value = ''; i.placeholder = '•••••••• gespeichert – leer lassen zum Behalten'; } });
      setTimeout(() => $('#saved', root) && ($('#saved', root).textContent = ''), 2500);
    } catch (e) { $('#saved', root).textContent = e.message; }
  };
}

async function settings(main) {
  const s = await api('api/admin/settings');
  main.innerHTML = `<h1>Dienste & Schlüssel</h1><p class="sub">Alle Schlüssel liegen nur hier auf dem Server. Die Apps brauchen keine.</p>
    ${FIELDS.map(([t, fs]) => `<div class="card"><h2>${t}</h2>${fs.map(f => field(f, s)).join('')}</div>`).join('')}
    ${saveBar(main, '<button class="btn ghost" id="test">Alles testen</button>')}`;
  wireSave(main);
  $('#test').onclick = async () => { await $('#save').onclick(); state.page = 'overview'; render(); };
}

// ---------- KI & Kosten ----------

async function aiPage(main) {
  const [s, u] = await Promise.all([api('api/admin/settings'), api('api/admin/usage')]);
  const max = Math.max(0.0001, ...u.days.map(d => d.cost || 0));
  main.innerHTML = `<h1>KI & Kosten</h1><p class="sub">Anbieter, Modell und Ausgaben-Limit für alle Sunflix-Apps.</p>
    <div class="card"><h2>🤖 Anbieter</h2>
      ${field(['ai_provider', 'Anbieter', 'select', [['anthropic', 'Claude (Anthropic) – direkt'], ['openrouter', 'OpenRouter – viele Modelle']]], s)}
      <div class="row"><div>${field(['anthropic_key', 'Claude-API-Schlüssel (sk-ant-…)', 'secret'], s)}</div>
        <div>${field(['anthropic_model', 'Claude-Modell', 'text', 'claude-haiku-5-5 (günstig) oder claude-sonnet-5-5 (klüger)'], s)}</div></div>
      <div class="row"><div>${field(['openrouter_key', 'OpenRouter-Schlüssel (sk-or-…)', 'secret'], s)}</div>
        <div>${field(['openrouter_model', 'OpenRouter-Modell', 'text'], s)}</div></div>
      ${field(['ai_for_all', 'Alle Benutzer dürfen die KI nutzen (sonst nur Administratoren)', 'switch'], s)}
    </div>
    <div class="card"><h2>💶 Limits & Preise</h2>
      <div class="row"><div>${field(['ai_monthly_limit', 'Monatslimit gesamt (US-Dollar, 0 = keins)', 'number'], s)}</div>
        <div>${field(['ai_user_limit', 'Limit pro Benutzer (US-Dollar, 0 = keins, gilt nicht für Admins)', 'number'], s)}</div></div>
      <div class="row"><div>${field(['price_in', 'Claude-Preis Eingabe (US-Dollar je 1 Mio. Token)', 'number'], s)}</div>
        <div>${field(['price_out', 'Claude-Preis Ausgabe (US-Dollar je 1 Mio. Token)', 'number', 'Laut Anthropic-Preisliste für dein Modell. Bei OpenRouter kommen die Kosten direkt von OpenRouter.'], s)}</div></div>
      ${saveBar(main)}
    </div>
    <div class="grid">
      <div class="card"><h2>Dieser Monat</h2><div class="stat">${money(u.month)}${u.limit > 0 ? ` <small>von ${money(u.limit)}</small>` : ''}</div>
        ${u.limit > 0 ? `<div class="meter"><i class="${u.month / u.limit > .85 ? 'hot' : ''}" style="width:${Math.min(100, u.month / u.limit * 100)}%"></i></div>` : ''}</div>
      <div class="card"><h2>Pro Benutzer (Monat)</h2>${u.users.length ? `<table>${u.users.map(x => `<tr><td>${esc(x.user)}</td><td class="num">${x.n}×</td><td class="num">${money(x.cost)}</td></tr>`).join('')}</table>` : '<div class="hint">Noch nichts</div>'}</div>
    </div>
    <div class="card"><h2>Letzte 30 Tage</h2>
      ${u.days.length ? `<div class="chart">${u.days.map(d => `<div style="height:${(d.cost || 0) / max * 100}%" data-t="${d.day.slice(8)}.${d.day.slice(5, 7)}.: ${money(d.cost)} · ${d.n} Anfragen"></div>`).join('')}</div>
      <table style="margin-top:10px"><tr><th>Tag</th><th class="num">Anfragen</th><th class="num">Token rein</th><th class="num">aus Cache</th><th class="num">Token raus</th><th class="num">Kosten</th></tr>
      ${u.days.slice().reverse().map(d => `<tr><td>${d.day.split('-').reverse().join('.')}</td><td class="num">${d.n}</td><td class="num">${(d.tin || 0).toLocaleString('de-DE')}</td><td class="num">${(d.cread || 0).toLocaleString('de-DE')}</td><td class="num">${(d.tout || 0).toLocaleString('de-DE')}</td><td class="num">${money(d.cost)}</td></tr>`).join('')}</table>` : '<div class="hint">Noch keine KI-Anfragen über den Server.</div>'}
    </div>`;
  wireSave(main);
}

// ---------- Verlauf ----------

async function history(main) {
  const h = await api('api/admin/history');
  main.innerHTML = `<h1>Verlauf</h1><p class="sub">Wer wann was angefragt hat.</p>
    <div class="card"><h2>🎬 Anfragen (Seerr)</h2>${h.requests.length ? `<table><tr><th>Zeit</th><th>Benutzer</th><th>Titel</th><th class="num">Status</th></tr>
      ${h.requests.map(r => `<tr><td>${when(r.ts)}</td><td>${esc(r.user)}</td><td>${esc(r.title || r.path)}</td><td class="num">${r.status >= 200 && r.status < 300 ? '✓' : esc(r.status)}</td></tr>`).join('')}</table>` : '<div class="hint">Noch keine</div>'}</div>
    <div class="card"><h2>🤖 KI-Anfragen</h2>${h.ai.length ? `<table><tr><th>Zeit</th><th>Benutzer</th><th>Frage</th><th class="num">Kosten</th></tr>
      ${h.ai.map(a => `<tr><td>${when(a.ts)}</td><td>${esc(a.user)}</td><td>${a.ok ? '' : '⚠ '}${esc(a.preview || '')}${a.error ? `<div class="hint" style="color:var(--err)">${esc(a.error)}</div>` : ''}</td><td class="num">${money(a.cost)}</td></tr>`).join('')}</table>` : '<div class="hint">Noch keine</div>'}</div>`;
}

// ---------- Kinostimme ----------

async function voicePage(main) {
  const v = await api('api/admin/voice');
  const s = v.config;
  const groups = [...new Set(v.voices.map(x => x.group))];
  main.innerHTML = `<h1>Kinostimme</h1><p class="sub">Die Stimme der Ansage vor dem Film (Kino-Vorfilm auf Handy und Fernseher).</p>
    <div class="card"><h2>🎙 Stimme</h2>
      ${v.cloud ? '' : '<div class="hint" style="color:var(--warn)">⚠ Für die Studiostimmen fehlt der OpenRouter-Schlüssel (KI & Kosten).</div>'}
      <label>Stimme</label><select data-k="voice_name">${groups.map(g => `<optgroup label="${esc(g)}">${v.voices.filter(x => x.group === g)
        .map(x => `<option value="${x.id}" ${s.voice_name === x.id ? 'selected' : ''}>${esc(x.name)}</option>`).join('')}</optgroup>`).join('')}</select>
      <div class="row"><div id="styleBox">${field(['voice_style', 'Stil', 'select', Object.entries(v.styles)], s)}</div>
        <div id="tempoBox">${field(['voice_tempo', 'Tempo', 'select', Object.entries(v.tempos).sort((a, b) => a[0] - b[0])], s)}</div></div>
      ${field(['voice_depth', 'Tiefe nachträglich', 'select', Object.entries(v.depths).sort((a, b) => b[0] - a[0])], s)}
      <div class="hint">„Normal“ klingt am natürlichsten.</div>
      ${field(['voice_hall', 'Kinohall', 'switch'], s)}
      <label>Text für die Hörprobe</label><input id="vt" maxlength="300" value="Handys aus. Popcorn raus. Heute Abend: Dune. Anschnallen, es geht los.">
      ${saveBar(main, '<button class="btn ghost" id="play">🔊 Probe hören</button>')}
      <div class="err" id="ve"></div>
    </div>
    <div class="card"><div class="hint">Studiostimmen laufen über OpenRouter und kosten je neue Ansage weit unter 1 Cent; gespeicherte Ansagen kosten nichts mehr.
      Übertragen wird nur der Ansagetext mit dem Filmtitel. Das Monatslimit von „KI & Kosten“ gilt auch hier. Ist OpenRouter nicht erreichbar, spricht Thorsten.<br><br>
      Einschalten in der App: Einstellungen → Wiedergabe → Kino-Vorfilm → Gesprochene Ansage.</div></div>`;
  wireSave(main);
  const sel = $('[data-k=voice_name]', main);
  const fit = () => {  // nur zeigen, was die gewählte Stimme auch kann
    $('#styleBox').style.visibility = sel.value.startsWith('g-') ? '' : 'hidden';
    $('#tempoBox').style.visibility = sel.value.startsWith('e-') ? 'hidden' : '';
  };
  sel.onchange = fit; fit();
  let audio = null;
  $('#play').onclick = async () => {
    const b = $('#play');
    if (audio) audio.pause();
    b.disabled = true; b.textContent = 'Lädt …'; $('#ve').textContent = '';
    try {
      const r = await api('api/admin/voice/preview', { body: { ...collect(main), text: $('#vt').value } });
      if (!b.isConnected) return;
      audio = new Audio('data:audio/wav;base64,' + r.audio);
      await audio.play();
    } catch (e) { if ($('#ve')) $('#ve').textContent = e.message; }
    b.disabled = false; b.textContent = '🔊 Probe hören';
  };
}

// ---------- Automatik ----------

async function auto(main) {
  const [s, x] = await Promise.all([api('api/admin/settings'), api('api/admin/xmas')]);
  main.innerHTML = `<h1>Automatik</h1><p class="sub">Läuft auf dem Server – auch ohne App. Ergebnisse erscheinen als Sammlung in jeder Emby-App.</p>
    <div class="card"><h2>🎄 Weihnachtsfilme</h2>
      <div class="hint">Fragt die beliebtesten Weihnachtsfilme über Seerr an und sortiert alle vorhandenen in die Sammlung „Weihnachtsfilme“. Täglich vom 1. November bis Heiligabend.</div>
      ${field(['xmas_enabled', 'Automatisch (täglich 1. Nov. – 24. Dez.)', 'switch'], s)}
      <div class="row"><div>${field(['xmas_target', 'Top-Filme, die immer da sein sollen', 'select', [['25', '25'], ['50', '50'], ['100', '100'], ['200', '200']]], s)}</div>
        <div>${field(['xmas_rating', 'Mindestbewertung (TMDB)', 'select', [['5.5', '★ 5,5'], ['6.0', '★ 6,0'], ['6.5', '★ 6,5'], ['7.0', '★ 7,0']]], s)}</div></div>
      ${s._has.emby_api_key ? '' : '<div class="hint" style="color:var(--warn)">⚠ Für die Sammlung wird der Emby-API-Schlüssel gebraucht (Dienste & Schlüssel).</div>'}
      ${saveBar(main, `<button class="btn ghost" id="run" ${x.running ? 'disabled' : ''}>🎄 Jetzt ausführen</button>`)}
      <pre id="xs">${esc(x.status || 'Noch nicht gelaufen')}${x.last ? `\n\nZuletzt: ${when(x.last)}` : ''}</pre>
    </div>
    <div class="card"><h2>Demnächst</h2><div class="hint">KI-Playlists pro Benutzer · Themen-Sammlungen (Halloween, Oscar-Gewinner …) · automatischer Lückenfinder · Benachrichtigungen</div></div>`;
  wireSave(main);
  $('#run').onclick = async () => {
    await $('#save').onclick();
    await api('api/admin/xmas/run', { body: {} });
    $('#run').disabled = true;
    const poll = setInterval(async () => {
      const r = await api('api/admin/xmas');
      if (!$('#xs')) return clearInterval(poll);
      $('#xs').textContent = r.status;
      if (!r.running) { clearInterval(poll); $('#run').disabled = false; }
    }, 2000);
  };
}

// ---------- Qualität ----------

async function qualityPage(main) {
  const [s, q] = await Promise.all([api('api/admin/settings'), api('api/admin/quality')]);
  main.innerHTML = `<h1>Qualität</h1><p class="sub">Findet schlechte Kopien und lässt Radarr nach besseren Versionen suchen.</p>
    <div class="card"><h2>🩺 Regeln</h2>
      <div class="row"><div>${field(['q_min_height', 'Mindestauflösung', 'select', [['480', '480p (SD)'], ['720', '720p (HD)'], ['1080', '1080p (Full HD)']]], s)}</div>
        <div>${field(['q_need_german', 'Deutscher Ton muss dabei sein', 'switch'], s)}
        ${field(['q_auto', 'Jede Woche automatisch prüfen und bessere Versionen suchen', 'switch'], s)}</div></div>
      ${s._has.emby_api_key ? '' : '<div class="hint" style="color:var(--warn)">⚠ Braucht den Emby-API-Schlüssel (Dienste & Schlüssel).</div>'}
      <div class="hint">Radarr ersetzt eine Datei nur, wenn sein Qualitätsprofil ein Upgrade erlaubt. Für „deutscher Ton“ in Radarr ein Custom Format „German“ anlegen und im Profil bevorzugen.</div>
      ${saveBar(main, `<button class="btn ghost" id="scan" ${q.running ? 'disabled' : ''}>🩺 Jetzt prüfen</button>`)}
      <pre id="qs">${esc(q.status || 'Noch nicht geprüft')}${q.last ? `\n\nZuletzt: ${when(q.last)}` : ''}</pre>
    </div>
    <div class="card"><h2>Gefunden: ${q.results.length}</h2>
      ${q.results.length ? `<div class="bar" style="margin:0 0 10px"><button class="btn" id="upAll">🔎 Alle verbessern</button><button class="btn ghost" id="upSel">Ausgewählte verbessern</button><span class="saved" id="upMsg"></span></div>
      <table><tr><th></th><th>Film</th><th>Mangel</th><th class="num">Bild</th></tr>
      ${q.results.map(r => `<tr><td>${r.tmdb ? `<input type="checkbox" class="qsel" value="${r.tmdb}" style="width:auto">` : ''}</td><td>${esc(r.name)}${r.year ? ` <span class="pill">${r.year}</span>` : ''}</td><td>${r.issues.map(esc).join('<br>')}</td><td class="num">${r.height ? r.height + 'p' : '–'}</td></tr>`).join('')}</table>` : '<div class="hint">Keine Mängel gefunden – oder noch nicht geprüft.</div>'}
    </div>`;
  wireSave(main);
  $('#scan').onclick = async () => {
    await $('#save').onclick();
    await api('api/admin/quality/scan', { body: {} });
    $('#scan').disabled = true;
    const poll = setInterval(async () => {
      const r = await api('api/admin/quality');
      if (!$('#qs')) return clearInterval(poll);
      $('#qs').textContent = r.status;
      if (!r.running) { clearInterval(poll); qualityPage(main); }
    }, 2000);
  };
  const up = async ids => {
    if (!ids.length) return;
    const r = await api('api/admin/quality/upgrade', { body: { tmdb: ids } });
    $('#upMsg').textContent = r.message;
  };
  if ($('#upAll')) $('#upAll').onclick = () => up(q.results.filter(r => r.tmdb).map(r => r.tmdb));
  if ($('#upSel')) $('#upSel').onclick = () => up([...main.querySelectorAll('.qsel:checked')].map(c => Number(c.value)));
}

// ---------- Protokoll ----------

async function logs(main) {
  const l = await api('api/admin/logs');
  main.innerHTML = `<h1>Protokoll</h1><p class="sub">Die letzten 500 Meldungen des Servers.</p>
    <div class="card log">${l.map(e => `<div class="${e.level}">${when(e.ts)} <span class="pill">${esc(e.level)}</span> ${esc(e.msg)}</div>`).join('') || 'Leer'}</div>`;
}

boot();
