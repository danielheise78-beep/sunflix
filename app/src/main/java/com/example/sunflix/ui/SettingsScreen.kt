package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.SessionStore
import com.example.sunflix.data.Settings
import com.example.sunflix.ui.theme.NightSurface
import kotlinx.coroutines.launch
import com.example.sunflix.ui.theme.SunYellow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Button

@Composable
fun SettingsScreen(
    client: EmbyClient,
    store: SessionStore,
    onLogout: () -> Unit,
    onServerStatus: () -> Unit = {},
    onGapFinder: () -> Unit = {},
    onDoctor: () -> Unit = {},
    onLayout: () -> Unit = {},
    onSwitchProfile: () -> Unit = {},
    onAchievements: () -> Unit = {},
    onUsers: () -> Unit = {},
    onAdminTool: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    var player by remember { mutableStateOf(settings.player) }
    var bitrate by remember { mutableIntStateOf(settings.maxBitrate) }
    var aiKey by remember { mutableStateOf(settings.openRouterKey) }
    val isAdmin = com.example.sunflix.data.AdminState.isAdmin
    val pluginOn = com.example.sunflix.data.ServerPlugin.installed
    // Geänderte Schlüssel beim Verlassen automatisch auf den Server (Admin-Konto) übertragen
    val before = remember { com.example.sunflix.data.ConfigSync.snapshot(context) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            if (com.example.sunflix.data.AdminState.isAdmin && com.example.sunflix.data.ConfigSync.snapshot(context) != before) {
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                    runCatching { com.example.sunflix.data.ConfigSync.push(context, client) }
                }
            }
        }
    }
    var aiModel by remember { mutableStateOf(settings.aiModel) }

    // Übersicht mit Untermenüs – kompakter als eine lange Liste
    var section by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    androidx.activity.compose.BackHandler(enabled = section != null) { section = null }
    val sections = listOf(
        Triple("account", "👤 Konto & Profil", "Server, Profil wechseln, Abmelden"),
        Triple("look", "🎨 Darstellung", "Layout, Skalierung, Skins, Optik"),
        Triple("play", "▶ Wiedergabe", "Player, Sprache, Qualität, Ton & Bild"),
        Triple("connection", "🌐 Verbindung", "Adresse unterwegs, Wake-on-LAN, Messen"),
        Triple("notify", "🔔 Benachrichtigungen", "Neue Titel, Widget"),
        Triple("services", if (isAdmin) "🔑 Dienste & API-Schlüssel" else "🙋 Wünsche & Jahrgang",
            if (isAdmin) "Seerr, Sonarr, Radarr, SABnzbd, KI, AudD" else "Seerr-Anmeldung, Geburtsjahr"),
        Triple("kids", "🧒 Kinder-Modus", "Altersgrenze und PIN"),
        Triple("tools", "🧰 Werkzeuge", "Erfolge, Rückblick" + if (isAdmin) ", Server-Verwaltung, Qualitäts-Wächter" else ""),
        Triple("about", "🩺 Diagnose & Info", "Fehlersuche, Absturzberichte, Version"),
    )
    Column(Modifier.fillMaxSize()) {
        TopBar(
            title = sections.firstOrNull { it.first == section }?.second ?: "Einstellungen",
            onBack = if (section != null) ({ section = null }) else null
        )
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.fillMaxWidth().widthIn(max = 840.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
        ) {
            if (com.example.sunflix.data.KidsMode.active) { KidsCard(settings); return@Column }
            if (section == "kids") KidsCard(settings)

            if (section == null) Card("🔄 Updates") {
                Text("Installiert: Sunflix ${com.example.sunflix.BuildConfig.VERSION_NAME}")
                if (!com.example.sunflix.data.Updater.available) {
                    Text("Selbst-Update ist in diesem Build nicht eingerichtet.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    var auto by remember { mutableStateOf(com.example.sunflix.data.Updater.autoCheck(context)) }
                    var checking by remember { mutableStateOf(false) }
                    var result by remember { mutableStateOf<String?>(null) }
                    var found by remember { mutableStateOf<com.example.sunflix.data.UpdateInfo?>(null) }
                    val updateScope = androidx.compose.runtime.rememberCoroutineScope()
                    Choice("Automatisch nach Updates suchen", auto) {
                        auto = !auto; com.example.sunflix.data.Updater.setAutoCheck(context, auto)
                    }
                    OutlinedButton(enabled = !checking, modifier = Modifier.tvFocus(RoundedCornerShape(20.dp)), onClick = {
                        checking = true; result = null
                        updateScope.launch {
                            result = try {
                                val u = com.example.sunflix.data.Updater.check(context)
                                found = u
                                if (u == null) "✓ Du hast die neueste Version." else null
                            } catch (e: Exception) { "Fehler: ${e.message}" }
                            checking = false
                        }
                    }) { Text(if (checking) "Suche …" else "Nach Updates suchen") }
                    result?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    found?.let { com.example.sunflix.ui.UpdateDialog(it, onDismiss = { found = null }) }
                }
            }

            if (section == null) {
                sections.forEach { (key, title, sub) ->
                    Row(
                        Modifier.padding(vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                            .tvFocus(RoundedCornerShape(12.dp)).clickable { section = key }.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(title, fontWeight = FontWeight.SemiBold)
                            Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (section == "tools") {
                Card("🧰 Werkzeuge") {
                    val toolBtn = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(20.dp))
                    OutlinedButton(onClick = onAchievements, modifier = toolBtn) { Text("🏅 Erfolge & Abzeichen") }
                    if (isAdmin) {
                    OutlinedButton(onClick = onServerStatus, modifier = toolBtn) { Text("📡 Server-Status") }
                    OutlinedButton(onClick = onUsers, modifier = toolBtn) { Text("👥 Benutzerverwaltung") }
                    OutlinedButton(onClick = { onAdminTool("tools") }, modifier = toolBtn) { Text("⚙️ Server-Werkzeuge") }
                    OutlinedButton(onClick = { onAdminTool("collections") }, modifier = toolBtn) { Text("🗂 KI-Sammlungen") }
                    OutlinedButton(onClick = { onAdminTool("cleanup") }, modifier = toolBtn) { Text("🧹 Aufräum-Vorschläge") }
                    OutlinedButton(onClick = { onAdminTool("quality") }, modifier = toolBtn) { Text("🩺 Qualitäts-Wächter (schlechte Kopien ersetzen)") }
                    OutlinedButton(onClick = onGapFinder, modifier = toolBtn) { Text("🧩 Lückenfinder für Filmreihen") }
                    OutlinedButton(onClick = onDoctor, modifier = toolBtn) { Text("🩺 Mediathek-Doktor") }
                    }
                }

            }
            if (section == "account") {
                Card("Konto") {
                    Text("Server: ${client.baseUrl}")
                    Text(
                        "Aktiv: ${com.example.sunflix.data.ServerAddress.map(client.baseUrl)} · Bilder geladen: ${com.example.sunflix.ui.ImageDiag.loaded}" +
                            (com.example.sunflix.ui.ImageDiag.lastError?.let { "\n⚠ Letzter Bildfehler: $it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text("Benutzer: ${store.userName}")
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onSwitchProfile) { Text("👥 Profil wechseln") }
                        OutlinedButton(onClick = onLogout) { Text("Abmelden") }
                    }
                    var picker by remember { mutableStateOf(store.pickerOnStart) }
                    Choice("„Wer schaut?“ beim Start zeigen", picker) { picker = !picker; store.pickerOnStart = picker }
                }

            }
            if (section == "look") {
                Card("🏅 Abzeichen") {
                    var hint by remember { mutableStateOf(settings.badgeHint) }
                    Choice("Hinweis auf neue Abzeichen oben auf der Startseite", hint) { hint = !hint; settings.badgeHint = hint }
                }
                Card("🖼 Cover-Gestaltung") {
                    val ca = CoverArt
                    Text("Hüllen-Look, TV-Rahmen für Folgen und Plaketten (Auflösung, HDR, Ton) auf den Covern – wie das Emby-Plugin CoverArt, direkt in der App.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Stil", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                    ca.STYLES.forEach { (v, l) -> Choice(l, ca.style == v) { ca.style = v; ca.save(context) } }
                    if (ca.style != "off") {
                        Text("Plaketten-Ecke", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                        ca.CORNERS.forEach { (v, l) -> Choice(l, ca.corner == v) { ca.corner = v; ca.save(context) } }
                        Text("Plaketten", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                        Choice("Auflösung (4K, 1080p …)", ca.showRes) { ca.showRes = !ca.showRes; ca.save(context) }
                        Choice("HDR / Dolby Vision", ca.showHdr) { ca.showHdr = !ca.showHdr; ca.save(context) }
                        Choice("Ton (Atmos, 5.1 …)", ca.showAudio) { ca.showAudio = !ca.showAudio; ca.save(context) }
                        Choice("Untertitel vorhanden (UT)", ca.showSubs) { ca.showSubs = !ca.showSubs; ca.save(context) }
                        Choice("TV-Rahmen für Folgen", ca.tvFrame) { ca.tvFrame = !ca.tvFrame; ca.save(context) }
                    }
                }
            }
            if (section == "look") {
                Card("🧩 Layout & Skalierung") {
                    Text("Reihen der Startseite und Reiter unten anordnen oder ausblenden, Größe der Oberfläche anpassen.")
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onLayout) { Text("Layout anpassen") }
                }

            }
            if (section == "look") {
                Card("✨ Optik") {
                    var trailer by remember { mutableStateOf(settings.autoTrailer) }
                    Choice("Trailer stumm im Hintergrund der Detailseite", trailer) { trailer = !trailer; settings.autoTrailer = trailer }
                    var anim by remember { mutableStateOf(settings.startAnimation) }
                    Choice("Start-Animation", anim) { anim = !anim; settings.startAnimation = anim }
                    var sound by remember { mutableStateOf(settings.startSound) }
                    Choice("Klang beim Start", sound) { sound = !sound; settings.startSound = sound }
                    Text(
                        "Tipp: Lange auf ein Cover drücken öffnet das Schnellmenü. Langes Drücken auf das App-Symbol zeigt Kurzbefehle.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

            }
            if (section == "notify") {
                Card("🔔 Benachrichtigungen & Widget") {
                    var notify by remember { mutableStateOf(settings.notifyNew) }
                    Choice("Bei neuen Filmen und Folgen benachrichtigen", notify) {
                        notify = !notify
                        settings.notifyNew = notify
                    }
                    Text(
                        if (com.example.sunflix.data.Platform.isDesktop) "Sunflix schaut alle 3 Stunden nach Neuem und meldet sich unten rechts in Windows."
                        else "Sunflix schaut alle 3 Stunden nach Neuem. Das Widget „Sunflix – Weiterschauen“ findest du " +
                            "über langes Drücken auf den Startbildschirm → Widgets.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = { com.example.sunflix.data.BackgroundSync.runOnce(context) }) {
                        Text("Jetzt prüfen & Widget aktualisieren")
                    }
                }

            }
            if (section == "look") {
                Card("Design") {
                    var skin by remember { mutableStateOf(settings.skin) }
                    fun choose(v: String) {
                        skin = v
                        settings.skin = v
                        com.example.sunflix.ui.theme.SkinState.setting = v
                        if (v == "party") com.example.sunflix.data.Stats.inc(context, com.example.sunflix.data.Stats.SKIN_PARTY)
                    }
                    Choice("Automatisch (Weihnachten im Dezember)", skin == "auto") { choose("auto") }
                    com.example.sunflix.ui.theme.Skins.all.forEach { s ->
                        Choice(s.label, skin == s.id) { choose(s.id) }
                    }
                }

            }
            if (section == "play") {
                if (com.example.sunflix.data.Platform.isDesktop) Card("📂 Direkt von der Freigabe abspielen") {
                    Text(
                        "Liegen deine Filme auf einer Netzwerkfreigabe, spielt Sunflix die Dateien direkt ab – ohne Umweg " +
                            "über den Server und mit echten DVD-/Blu-ray-Menüs (auch VIDEO_TS/BDMV-Ordner).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    var from by remember { mutableStateOf(settings.pathFrom) }
                    var to by remember { mutableStateOf(settings.pathTo) }
                    SunflixTextField(from, { from = it; settings.pathFrom = it },
                        label = { Text("Pfad auf dem Server, z. B. /mnt/media") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    SunflixTextField(to, { to = it; settings.pathTo = it },
                        label = { Text("Pfad unter Windows, z. B. \\\\NAS\\media oder Z:\\") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }

            }
            if (section == "play") {
                if (!com.example.sunflix.data.Platform.isDesktop) Card("Player") {
                    Choice("Automatisch (ExoPlayer, VLC für Discs)", player == "auto") {
                        player = "auto"; settings.player = "auto"
                    }
                    Choice("Immer VLC-Engine", player == "vlc") {
                        player = "vlc"; settings.player = "vlc"
                    }
                }
                Card("🌙 Nachtmodus") {
                    var night by remember { mutableStateOf(settings.nightMode) }
                    Text("Macht Dialoge lauter und Explosionen leiser. Dolby/DTS wird dafür in der App dekodiert statt an den Receiver durchgeleitet. In der VLC-Engine werden Bässe abgesenkt und Stimmen angehoben.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Choice("Nachtmodus an", night) { night = !night; settings.nightMode = night }
                    Text("Nachtmodus und Einschlaf-Timer im Player: " +
                        if (com.example.sunflix.data.Platform.isDesktop) "Taste T oder das Zahnrad in der Player-Steuerung." else "auf der Fernbedienung ▲ drücken, sonst über das Zahnrad in der Player-Steuerung.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!com.example.sunflix.data.Platform.isDesktop) Card("🎵 Titelmusik") {
                    var theme by remember { mutableStateOf(settings.themeMusic) }
                    Text("Spielt leise die Titelmusik, solange eine Serienseite offen ist (wenn der Server eine hat).",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Choice("Titelmusik bei Serien abspielen", theme) { theme = !theme; settings.themeMusic = theme }
                }
                if (!com.example.sunflix.data.Platform.isDesktop) Card("🍿 Kino-Vorfilm") {
                    var cinema by remember { mutableStateOf(settings.cinemaIntro) }
                    Text("Vor Filmen: Vorhang und Gong wie im Kino – Taste oder Tippen überspringt.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Choice("Kino-Vorfilm vor Filmen zeigen", cinema) { cinema = !cinema; settings.cinemaIntro = cinema }
                    var voice by remember { mutableStateOf(settings.cinemaVoice) }
                    val deep = com.example.sunflix.data.ServerPlugin.info?.voice == true
                    if (cinema) Choice(if (deep) "Gesprochene Ansage (tiefe Kinostimme)" else "Gesprochene Ansage (Systemstimme)", voice) { voice = !voice; settings.cinemaVoice = voice }
                    if (cinema && voice) {
                        val voiceScope = androidx.compose.runtime.rememberCoroutineScope()
                        var loading by remember { mutableStateOf(false) }
                        TextButton(enabled = !loading, modifier = Modifier.tvFocus(RoundedCornerShape(10.dp)), onClick = {
                            loading = true
                            voiceScope.launch {
                                val text = com.example.sunflix.data.CinemaVoice.text("Dein Lieblingsfilm")
                                val file = com.example.sunflix.data.CinemaVoice.file(context, text)
                                if (file != null) com.example.sunflix.data.Platform.playClip(file) else com.example.sunflix.data.Platform.speak(context, text)
                                loading = false
                            }
                        }) { Text(if (loading) "Lädt …" else "🔊 Probe hören") }
                    }
                }

            }
            if (section == "play") {
                Card("Sprache") {
                    var audio by remember { mutableStateOf(settings.audioLanguage) }
                    var subs by remember { mutableStateOf(settings.subtitleMode) }
                    Text("Tonspur", fontWeight = FontWeight.SemiBold)
                    listOf("de" to "Deutsch", "en" to "Englisch", "orig" to "Original / Standard der Datei").forEach { (v, l) ->
                        Choice(l, audio == v) { audio = v; settings.audioLanguage = v }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Untertitel", fontWeight = FontWeight.SemiBold)
                    listOf(
                        "forced" to "Nur erzwungene (z. B. fremdsprachige Stellen)",
                        "de" to "Deutsch",
                        "en" to "Englisch",
                        "off" to "Aus",
                    ).forEach { (v, l) ->
                        Choice(l, subs == v) { subs = v; settings.subtitleMode = v }
                    }
                    Text(
                        "Im Player lässt sich beides jederzeit umschalten: CC-Knopf bzw. Zahnrad (normaler Player) " +
                            "oder 🔊 / 💬 (VLC-Engine).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

            }
            if (section == "play") {
                Card("Streaming-Qualität") {
                    Settings.QUALITIES.forEach { (value, label) ->
                        Choice(label, bitrate == value) {
                            bitrate = value; settings.maxBitrate = value
                        }
                    }
                    Text(
                        "„Original“ spielt die Datei ohne Umwandlung ab. Geringere Qualität lässt den Server umwandeln – gut unterwegs.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

            }
            if (section == "services") {
                val plugin = com.example.sunflix.data.ServerPlugin.info
                Card("🖥 Sunflix-Server") {
                    val scope = androidx.compose.runtime.rememberCoroutineScope()
                    var serverUrl by remember { mutableStateOf(settings.sunflixServer) }
                    var checking by remember { mutableStateOf(false) }
                    if (plugin != null) {
                        Text(
                            (if (com.example.sunflix.data.ServerPlugin.isContainer) "✓ Sunflix-Server (Docker) verbunden" else "✓ Emby-Plugin aktiv") +
                                " · Version ${plugin.version} – alle Schlüssel liegen auf dem Server.",
                            style = MaterialTheme.typography.bodyMedium, color = SunYellow)
                        Text(
                            listOf(
                                (if (plugin.ai) "✓" else "–") + " KI" + if (plugin.ai) " (${plugin.aiModel})" else "",
                                (if (plugin.seerr) "✓" else "–") + " Seerr",
                                (if (plugin.sonarr) "✓" else "–") + " Sonarr",
                                (if (plugin.radarr) "✓" else "–") + " Radarr",
                                (if (plugin.sab) "✓" else "–") + " SABnzbd",
                                (if (plugin.songId) "✓" else "–") + " Song-Erkennung",
                                (if (plugin.youTube) "✓" else "–") + " YouTube",
                            ).joinToString("   "),
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        Text(
                            "Nicht gefunden. Mit dem Sunflix-Server (Docker) oder dem Emby-Plugin liegen alle Schlüssel auf dem Server – " +
                                "die App braucht dann keine.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    SunflixTextField(
                        value = serverUrl, onValueChange = { serverUrl = it }, singleLine = true,
                        label = { Text("Adresse des Sunflix-Servers (leer = automatisch)") },
                        placeholder = { Text("https://sunflix.example.org") },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                        androidx.compose.material3.OutlinedButton(enabled = !checking, onClick = {
                            settings.sunflixServer = serverUrl
                            checking = true
                            scope.launch {
                                runCatching { com.example.sunflix.data.ServerPlugin.detect(client, serverUrl) }
                                checking = false
                            }
                        }) { Text(if (checking) "Suche …" else "Verbinden") }
                        val web = com.example.sunflix.data.ServerPlugin.containerUrl
                        if (isAdmin && web != null) androidx.compose.material3.OutlinedButton(onClick = {
                            runCatching {
                                context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("$web/"))
                                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        }) { Text("🖥 Weboberfläche") }
                    }
                }
                if (!isAdmin) SeerrUserCard(settings, store)

            }
            if (section == "services") {
                if (isAdmin && !pluginOn) AdminSyncCard(client)

            }
            if (section == "services") {
                if (isAdmin && !pluginOn) Card("Seerr (Anfragen)") {
                    var seerrUrl by remember { mutableStateOf(settings.seerrUrl) }
                    var seerrKey by remember { mutableStateOf(settings.seerrKey) }
                    SunflixTextField(
                        value = seerrUrl,
                        onValueChange = { seerrUrl = it; settings.seerrUrl = it },
                        label = { Text("Seerr-Adresse") },
                        placeholder = { Text("http://192.168.1.10:5055") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    SunflixTextField(
                        value = seerrKey,
                        onValueChange = { seerrKey = it; settings.seerrKey = it },
                        label = { Text("API-Schlüssel") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "Zu finden in Seerr unter Einstellungen → Allgemein. Wird vom Lückenfinder zum Anfragen genutzt.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

            }
            if (section == "services") {
                if (isAdmin && com.example.sunflix.data.ServerPlugin.info?.christmasServer == true) Card("🎄 Weihnachtsfilme") {
                    Text("Läuft automatisch auf dem Sunflix-Server – Einstellungen dort unter „Automatik“.",
                        style = MaterialTheme.typography.bodySmall, color = SunYellow)
                    ChristmasAiStatus(client)
                } else if (isAdmin) Card("🎄 Weihnachtsfilme") {
                    val xmas = com.example.sunflix.data.Christmas
                    val scope = androidx.compose.runtime.rememberCoroutineScope()
                    var auto by remember { mutableStateOf(xmas.enabled(context)) }
                    var target by remember { mutableStateOf(xmas.target(context)) }
                    var rating by remember { mutableStateOf(xmas.minRating(context)) }
                    Text(
                        "Holt die beliebtesten Weihnachtsfilme über Seerr auf den Server und sortiert alle in die Sammlung " +
                            "„Weihnachtsfilme“, dazu die Weihnachtsfolgen deiner Serien. Vom 1. November bis 6. Januar erscheint alles auf der Startseite.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Choice("Automatisch (täglich 1. Nov. – 6. Jan.)", auto) { auto = !auto; xmas.setEnabled(context, auto) }
                    Text("Top-Filme, die immer da sein sollen", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        xmas.TARGETS.forEach { n ->
                            androidx.compose.material3.FilterChip(selected = target == n, onClick = { target = n; xmas.setTarget(context, n) },
                                label = { Text("$n") })
                        }
                    }
                    Text("Mindestbewertung (TMDB)", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        xmas.RATINGS.forEach { r ->
                            androidx.compose.material3.FilterChip(selected = rating == r, onClick = { rating = r; xmas.setMinRating(context, r) },
                                label = { Text("★ " + "%.1f".format(java.util.Locale.GERMANY, r)) })
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    androidx.compose.material3.OutlinedButton(
                        onClick = { scope.launch { xmas.run(context, client) } },
                        enabled = !xmas.running
                    ) { Text(if (xmas.running) "Läuft …" else "🎄 Jetzt ausführen") }
                    val st = xmas.status.ifBlank { xmas.lastStatus(context) }
                    if (st.isNotBlank()) Text(st, style = MaterialTheme.typography.bodySmall, color = SunYellow)
                    ChristmasAiStatus(client)
                }

            }
            if (section == "services") {
                if (isAdmin && !pluginOn) Card("Sonarr · Radarr · SABnzbd") {
                    Text(
                        "Für Kalender, Speicherplatz und Download-Monitor. Die API-Schlüssel findest du in Sonarr/Radarr unter " +
                            "Settings → General, bei SABnzbd unter Config → General.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    ServiceFields("Sonarr", "http://192.168.1.10:8989", settings.sonarrUrl, settings.sonarrKey,
                        { settings.sonarrUrl = it }, { settings.sonarrKey = it })
                    ServiceFields("Radarr", "http://192.168.1.10:7878", settings.radarrUrl, settings.radarrKey,
                        { settings.radarrUrl = it }, { settings.radarrKey = it })
                    ServiceFields("SABnzbd", "http://192.168.1.10:8080", settings.sabUrl, settings.sabKey,
                        { settings.sabUrl = it }, { settings.sabKey = it })
                }

            }
            if (section == "services") {
                Card(if (isAdmin && !pluginOn) "🎵 Song-Erkennung · 🍼 Jahrgang" else "🍼 Jahrgang") {
                    var audd by remember { mutableStateOf(settings.auddKey) }
                    var birth by remember { mutableStateOf(settings.birthYear.takeIf { it > 0 }?.toString() ?: "") }
                    if (isAdmin && !pluginOn) {
                    SunflixTextField(
                        value = audd, onValueChange = { audd = it; settings.auddKey = it },
                        label = { Text("AudD-API-Schlüssel (audd.io)") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth()
                    )
                    Text("Für „🎵 Welcher Song läuft?“ im Pause-Panel des Players.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    }
                    SunflixTextField(
                        value = birth,
                        onValueChange = { v -> birth = v.filter { it.isDigit() }.take(4); settings.birthYear = birth.toIntOrNull() ?: 0 },
                        label = { Text("Dein Geburtsjahr") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth()
                    )
                    Text("Zeigt auf der Startseite „Dein Jahrgang im Kino“.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

            }
            if (section == "services") {
                if (isAdmin && !pluginOn) Card("🤖 KI") {
                    var provider by remember { mutableStateOf(settings.aiProvider) }
                    Choice("Claude (Anthropic) – direkt", provider == "anthropic") { provider = "anthropic"; settings.aiProvider = "anthropic" }
                    Choice("OpenRouter – viele Modelle (Gemini, Claude, GPT …)", provider == "openrouter") { provider = "openrouter"; settings.aiProvider = "openrouter" }
                    Spacer(Modifier.height(8.dp))
                    if (provider == "anthropic") {
                        var key by remember { mutableStateOf(settings.anthropicKey) }
                        var model by remember { mutableStateOf(settings.anthropicModel) }
                        SunflixTextField(
                            value = key, onValueChange = { key = it; settings.anthropicKey = it },
                            label = { Text("Claude-API-Schlüssel (sk-ant-…)") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        SunflixTextField(
                            value = model, onValueChange = { model = it; settings.anthropicModel = it },
                            label = { Text("Modell") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("claude-haiku-5-5" to "Haiku (günstig)", "claude-sonnet-5-5" to "Sonnet (klüger)").forEach { (id, label) ->
                                androidx.compose.material3.FilterChip(
                                    selected = model == id,
                                    onClick = { model = id; settings.anthropicModel = id },
                                    label = { Text(label) }
                                )
                            }
                        }
                        Text(
                            "Schlüssel bekommst du unter console.anthropic.com → API Keys (Guthaben nötig, getrennt vom Claude-Abo).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        SunflixTextField(
                            value = aiKey,
                            onValueChange = { aiKey = it; settings.openRouterKey = it },
                            label = { Text("OpenRouter-Schlüssel") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        SunflixTextField(
                            value = aiModel,
                            onValueChange = { aiModel = it; settings.aiModel = it },
                            label = { Text("Modell") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Text(
                        "Wird mit deinem Admin-Konto auf dem Server gesichert. Andere Benutzer brauchen den Sunflix-Server oder das Emby-Plugin.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

            }
            if (section == "connection") {
                ConnectionCard(client)

            }
            if (section == "play") {
                Card("🔈 Ton & Bild") {
                    var pass by remember { mutableStateOf(settings.audioPassthrough) }
                    Choice("Ton-Durchleitung an AV-Receiver (Dolby Digital, DTS, TrueHD)", pass) { pass = !pass; settings.audioPassthrough = pass }
                    if (!com.example.sunflix.data.Platform.isDesktop) {
                        var fr by remember { mutableStateOf(settings.matchFrameRate) }
                        Choice("Bildwiederholrate anpassen (24p/25p/50p – kein Ruckeln)", fr) { fr = !fr; settings.matchFrameRate = fr }
                    }
                    Text(
                        "Durchleitung nur einschalten, wenn ein Receiver oder Soundbar per HDMI angeschlossen ist. " +
                            "HDR und Dolby Vision werden automatisch genutzt, wenn Gerät und Fernseher es können.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

            }
            if (section == "about") {
                Card("Diagnose") {
                    var result by remember { mutableStateOf<String?>(null) }
                    val scope = androidx.compose.runtime.rememberCoroutineScope()
                    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
                    val crashes = remember { com.example.sunflix.data.CrashReporter.reports() }
                    if (crashes.isNotEmpty()) {
                        OutlinedButton(onClick = {
                            clipboard.setText(androidx.compose.ui.text.AnnotatedString(crashes.take(3).joinToString("\n\n-----\n\n") { it.readText() }))
                            android.widget.Toast.makeText(context, "Absturzbericht kopiert – einfach im Chat einfügen", android.widget.Toast.LENGTH_LONG).show()
                        }) { Text("📋 Absturzberichte kopieren (${crashes.size})") }
                        TextButton(onClick = { com.example.sunflix.data.CrashReporter.clear() }) { Text("Berichte löschen") }
                    }
                    Text(
                        "Bilder geladen: ${com.example.sunflix.ui.ImageDiag.loaded}" +
                            (com.example.sunflix.ui.ImageDiag.lastError?.let { "\nLetzter Bildfehler: $it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onClick = {
                        result = "Prüfe …"
                        scope.launch { result = runCatching { client.testImage() }.getOrElse { "Fehler: ${it.message}" } }
                    }) { Text("Cover-Laden testen") }
                    result?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                }

            }
            if (section == "about") {
                Card("Info") {
                    Text("Sunflix ${com.example.sunflix.BuildConfig.VERSION_NAME}")
                }
            }
            Spacer(Modifier.height(32.dp))
        }
        }
    }
}

@Composable
private fun Card(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier
            .padding(top = 12.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(NightSurface)
            .padding(16.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .tvFocus(RoundedCornerShape(10.dp))
            .selectable(selected = selected, role = androidx.compose.ui.semantics.Role.RadioButton, onClick = onSelect)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.widthIn(min = 8.dp))
        Text(label)
    }
}

/** Kinder-Modus: einrichten (Altersgrenze, PIN) bzw. mit PIN beenden. */
@Composable
private fun KidsCard(settings: Settings) {
    val kids = com.example.sunflix.data.KidsMode
    var maxAge by remember { mutableIntStateOf(settings.kidsMaxAge) }
    var showUnrated by remember { mutableStateOf(settings.kidsShowUnrated) }
    var pin by remember { mutableStateOf("") }
    var askPin by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf<String?>(null) }

    Card(if (kids.active) "🧸 Kinder-Modus ist an" else "🧸 Kinder-Modus") {
        if (kids.active) {
            Text("Es werden nur Inhalte bis FSK ${kids.maxAge} gezeigt.")
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = { askPin = true; pinInput = ""; pinError = null }) { Text("Kinder-Modus beenden …") }
        } else {
            Text("Zeigt nur Filme und Serien bis zur gewählten Altersfreigabe. Beenden geht nur mit PIN.")
            Spacer(Modifier.height(8.dp))
            Text("Höchste Freigabe", fontWeight = FontWeight.SemiBold)
            com.example.sunflix.data.KidsMode.AGE_OPTIONS.forEach { age ->
                Choice("FSK $age", maxAge == age) { maxAge = age }
            }
            Choice("Auch Titel ohne Altersfreigabe zeigen", showUnrated) { showUnrated = !showUnrated }
            Spacer(Modifier.height(8.dp))
            SunflixTextField(
                value = pin,
                onValueChange = { v -> pin = v.filter { it.isDigit() }.take(4) },
                label = { Text("PIN (4 Ziffern)") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            androidx.compose.material3.Button(
                enabled = pin.length == 4,
                onClick = {
                    settings.kidsPin = pin
                    settings.kidsMaxAge = maxAge
                    settings.kidsShowUnrated = showUnrated
                    settings.kidsActive = true
                    kids.load(settings)
                }
            ) { Text("Kinder-Modus starten") }
        }
    }

    if (askPin) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { askPin = false },
            title = { Text("PIN eingeben") },
            text = {
                Column {
                    SunflixTextField(
                        value = pinInput,
                        onValueChange = { v -> pinInput = v.filter { it.isDigit() }.take(4) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    )
                    pinError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    if (pinInput == settings.kidsPin) {
                        settings.kidsActive = false
                        kids.load(settings)
                        askPin = false
                    } else {
                        pinError = "Falsche PIN"
                    }
                }) { Text("Beenden") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { askPin = false }) { Text("Abbrechen") }
            }
        )
    }
}

/** Adresse + API-Schlüssel eines Dienstes. */
@Composable
private fun ServiceFields(
    name: String, placeholder: String, initialUrl: String, initialKey: String,
    onUrl: (String) -> Unit, onKey: (String) -> Unit,
) {
    var url by remember { mutableStateOf(initialUrl) }
    var key by remember { mutableStateOf(initialKey) }
    Spacer(Modifier.height(8.dp))
    Text(name, fontWeight = FontWeight.SemiBold)
    SunflixTextField(
        value = url, onValueChange = { url = it; onUrl(it) },
        label = { Text("Adresse") }, placeholder = { Text(placeholder) }, singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    SunflixTextField(
        value = key, onValueChange = { key = it; onKey(it) },
        label = { Text("API-Schlüssel") }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth()
    )
}

/** Admin: Schlüssel mit dem Server abgleichen. */
@Composable
private fun AdminSyncCard(client: EmbyClient) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    Card("☁ Schlüssel für alle deine Geräte") {
        Text(
            "Du bist Administrator. Seerr-, Sonarr-, Radarr-, SABnzbd-, AudD- und KI-Schlüssel werden in deinem Admin-Konto " +
                "auf dem Server gesichert. Melde dich auf einem anderen Gerät als Admin an – dort sind sie automatisch da. " +
                "Andere Benutzer sehen weder die Schlüssel noch die Verwaltung.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                scope.launch {
                    status = runCatching { com.example.sunflix.data.ConfigSync.push(context, client); "✓ Auf dem Server gespeichert" }
                        .getOrElse { "Fehler: ${it.message}" }
                }
            }) { Text("⬆ Hochladen") }
            OutlinedButton(onClick = {
                scope.launch {
                    status = runCatching { "✓ ${com.example.sunflix.data.ConfigSync.pull(context, client)} Werte übernommen – Einstellungen neu öffnen" }
                        .getOrElse { "Fehler: ${it.message}" }
                }
            }) { Text("⬇ Vom Server holen") }
        }
        status?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = SunYellow) }
    }
}

/** Normale Benutzer: mit dem eigenen Konto bei Seerr anmelden, um Wünsche zu stellen. */
@Composable
private fun SeerrUserCard(settings: Settings, store: SessionStore) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var url by remember { mutableStateOf(settings.seerrUrl.ifBlank { com.example.sunflix.data.ServerPlugin.info?.seerrUrl ?: "" }) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    val loggedIn = settings.seerrCookie.isNotBlank() && settings.seerrCookieUser == com.example.sunflix.data.AdminState.userId
    Card("🙋 Wünsche (Seerr)") {
        Text(
            if (loggedIn) "✓ Du bist bei Seerr angemeldet und kannst dir unter „Entdecken“ Filme und Serien wünschen."
            else "Melde dich mit deinem ${store.userName ?: ""}-Konto bei Seerr an, um dir Filme und Serien zu wünschen.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        SunflixTextField(
            value = url, onValueChange = { url = it; settings.seerrUrl = it },
            label = { Text("Seerr-Adresse") }, placeholder = { Text("http://192.168.1.10:5055") },
            singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        if (!loggedIn) SunflixTextField(
            value = password, onValueChange = { password = it },
            label = { Text("Dein Passwort (wie bei ${store.userName ?: "Emby"})") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!loggedIn) Button(enabled = !busy && url.isNotBlank(), onClick = {
                busy = true
                scope.launch {
                    status = runCatching {
                        val cookie = com.example.sunflix.data.SeerrClient.login(url, store.userName ?: "", password)
                        settings.seerrCookie = cookie
                        settings.seerrCookieUser = com.example.sunflix.data.AdminState.userId ?: ""
                        password = ""
                        "✓ Angemeldet"
                    }.getOrElse { it.message ?: "Fehler" }
                    busy = false
                }
            }) { Text(if (busy) "Melde an …" else "Anmelden") }
            else OutlinedButton(onClick = { settings.seerrCookie = ""; status = "Abgemeldet" }) { Text("Abmelden") }
        }
        status?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = SunYellow) }
    }
}

/** Server-Verbindung: Adresse für unterwegs, Wake-on-LAN, Geschwindigkeit. */
@Composable
private fun ConnectionCard(client: EmbyClient) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val sa = com.example.sunflix.data.ServerAddress
    var ext by remember { mutableStateOf(sa.externalUrl(context, client.baseUrl)) }
    var mac by remember { mutableStateOf(sa.mac(context, client.baseUrl)) }
    var bc by remember { mutableStateOf(sa.broadcast(context, client.baseUrl)) }
    var info by remember { mutableStateOf<String?>(null) }
    Card("🌐 Verbindung") {
        Text(
            "Aktiv: ${sa.map(client.baseUrl)}" + (sa.status?.let { " · $it" } ?: ""),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        SunflixTextField(
            value = ext, onValueChange = { ext = it; sa.setExternalUrl(context, client.baseUrl, it) },
            label = { Text("Adresse für unterwegs (z. B. https://emby.meinedomain.de)") }, singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Text("Zu Hause nimmt Sunflix automatisch die lokale Adresse, sonst diese.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        SunflixTextField(
            value = mac, onValueChange = { mac = it; sa.setMac(context, client.baseUrl, it) },
            label = { Text("MAC-Adresse des Servers für Wake-on-LAN (optional)") }, placeholder = { Text("AA:BB:CC:DD:EE:FF") },
            singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        if (mac.isNotBlank()) SunflixTextField(
            value = bc, onValueChange = { bc = it; sa.setBroadcast(context, client.baseUrl, it) },
            label = { Text("Broadcast-Adresse (optional, z. B. 192.168.1.255)") }, singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                info = "Prüfe …"
                scope.launch {
                    val changed = sa.check(context, client.baseUrl)
                    if (changed) com.example.sunflix.data.DataRefresh.bump()
                    info = sa.status
                }
            }) { Text("Prüfen") }
            if (mac.isNotBlank()) OutlinedButton(onClick = {
                scope.launch {
                    info = runCatching {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { sa.wake(mac, bc, client.baseUrl) }
                        "Weckruf gesendet – der Server braucht meist 20–60 Sekunden"
                    }.getOrElse { it.message }
                }
            }) { Text("⏰ Wecken") }
            OutlinedButton(onClick = {
                info = "Messe …"
                scope.launch {
                    info = runCatching {
                        val mbps = com.example.sunflix.data.NetSpeed.measure(client)
                        val tip = when {
                            mbps >= 80 -> "reicht für 4K-Originaldateien"
                            mbps >= 30 -> "reicht für Full-HD-Originale, 4K teils umgewandelt"
                            mbps >= 10 -> "Full-HD meist mit Umwandlung"
                            else -> "langsam – „Automatisch“ empfohlen"
                        }
                        "%.0f Mbit/s – %s".format(java.util.Locale.GERMANY, mbps, tip)
                    }.getOrElse { "Messung fehlgeschlagen: ${it.message}" }
                }
            }) { Text("📶 Messen") }
        }
        info?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = SunYellow) }
    }
}
