package com.example.sunflix.ui

import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    client: EmbyClient,
    onOpen: (EmbyItem) -> Unit,
    onSwitchProfile: (() -> Unit)? = null,
    profileName: String = "",
    onVoice: (() -> Unit)? = null,
    onFavorites: (() -> Unit)? = null,
    onLeague: (() -> Unit)? = null,
    onAchievements: (() -> Unit)? = null,
) {
    val refresh = rememberResumeCounter()
    // Sofortstart: erst der gespeicherte Stand, dann frisch vom Server
    val libraries by rememberCachedLoad(client, refresh, cached = { client.offline().libraries() }) { client.libraries() }
    val resume by rememberCachedLoad(client, refresh, cached = { client.offline().resume() }) { client.resume() }
    val layout = com.example.sunflix.data.AppLayout

    val tv = isTvDevice()
    val homeFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    TvInitialFocus(homeFocus, libraries is Load.Ok)
    val crystal = isCrystal
    val actions: @Composable () -> Unit = if (crystal) ({
        androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            if (onVoice != null && !com.example.sunflix.data.Platform.isDesktop) GlassIconButton(Glyph.Mic, "Sprachsuche", onVoice)
            if (onFavorites != null) GlassIconButton(Glyph.Star, "Favoriten", onFavorites)
            if (onLeague != null && com.example.sunflix.data.League.available) GlassIconButton(Glyph.Trophy, "Familien-Liga", onLeague)
            if (onSwitchProfile != null) GlassIconButton(Glyph.Person, "Profil wechseln: ${profileName.ifBlank { "Profil" }}", onSwitchProfile)
        }
    }) else ({
        val btnMod = Modifier.tvFocus(androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
        // Sprachsuche direkt von der Startseite
        if (onVoice != null && !com.example.sunflix.data.Platform.isDesktop)
            androidx.compose.material3.TextButton(onClick = onVoice, modifier = btnMod) { Text("🎙") }
        // Favoriten: Stern links neben dem Benutzernamen
        if (onFavorites != null) TextButton(onClick = onFavorites, modifier = btnMod) { Text("⭐") }
        // 🏆 Familien-Liga (mit Sunflix-Server)
        if (onLeague != null && com.example.sunflix.data.League.available) TextButton(onClick = onLeague, modifier = btnMod) { Text("🏆") }
        if (onSwitchProfile != null) TextButton(onClick = onSwitchProfile, modifier = btnMod) {
            Text("👤 ${profileName.ifBlank { "Profil" }}", maxLines = 1)
        }
    })
    val density = androidx.compose.ui.platform.LocalDensity.current
    val pinRows = remember(density) { pinnedBringIntoView(with(density) { 44.dp.toPx() }) }

    Column(Modifier.fillMaxSize()) {
        // Fernseher: oben Bild & Infos zum gewählten Cover, sonst die normale Titelleiste
        if (tv) TvSpotlightHeader(client, resume.valueOrNull?.firstOrNull(), actions)
        else TopBar(title = "Sunflix") { actions() }
        // Hinweis, wenn gar keine Cover laden (zur Fehlersuche)
        com.example.sunflix.ui.ImageDiag.lastError?.takeIf { com.example.sunflix.ui.ImageDiag.loaded == 0 }?.let { err ->
            Text(
                "⚠ Cover können nicht geladen werden:\n$err",
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                color = androidx.compose.material3.MaterialTheme.colorScheme.error,
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall
            )
        }
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides
                (if (tv) pinRows else androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current)
        ) {
        Column(Modifier.focusRequester(homeFocus).verticalScroll(rememberReturnScrollState())) {
            when (val libs = libraries) {
                is Load.Loading, is Load.Err -> {
                    // Solange die Bibliotheken laden: Standard-Reihenfolge
                    resume.valueOrNull?.takeIf { it.isNotEmpty() }?.let {
                        SectionTitle("Weiterschauen")
                        PosterRow(it, client, onOpen)
                    }
                    SectionTitle("Meine Medien")
                    LoadView(libs) { }
                }
                is Load.Ok -> {
                    // Abzeichen-Hinweis nur, wenn in den Einstellungen eingeschaltet
                    if (com.example.sunflix.data.Settings(androidx.compose.ui.platform.LocalContext.current).badgeHint)
                        onAchievements?.let { com.example.sunflix.ui.NewBadgeHint(client, it) }
                    // Reihenfolge und Sichtbarkeit aus „Layout & Skalierung“
                    val entries = layout.merge(layout.home, layout.homeIds(libs.value)).filter { it.visible }
                    val libOrder = entries.mapNotNull { e ->
                        e.id.removePrefix(com.example.sunflix.data.AppLayout.LATEST_PREFIX).takeIf { e.id.startsWith(layout.LATEST_PREFIX) }
                    }
                    // „Meine Medien“ in derselben Reihenfolge wie die Reihen, übrige Bibliotheken hinten an
                    val sortedLibs = libs.value.sortedBy { lib -> libOrder.indexOf(lib.id).let { if (it < 0) Int.MAX_VALUE else it } }

                    entries.forEach { e ->
                        when {
                            e.id == layout.RESUME -> resume.valueOrNull?.takeIf { it.isNotEmpty() }?.let {
                                SectionTitle("Weiterschauen")
                                PosterRow(it, client, onOpen)
                            }
                            e.id == layout.HERO -> {
                                if (!tv) HeroBanner(client, onOpen)
                                // Reiter unter dem Banner: Filme, Serien, DEFA, Weihnachtsfilme …
                                LibraryTabs(sortedLibs, onOpen)
                            }
                            e.id == layout.ANNIVERSARY -> AnniversaryRow(client, onOpen)
                            e.id == layout.BIRTH_YEAR -> BirthYearRow(client, onOpen)
                            e.id == layout.CHRISTMAS -> if (com.example.sunflix.data.Christmas.isSeason()) {
                                val xmas by rememberLoad(client, refresh) { com.example.sunflix.data.Christmas.homeItems(client) }
                                val (episodes, films) = xmas.valueOrNull.orEmpty().partition { it.type == "Episode" }
                                if (films.isNotEmpty()) {
                                    SectionTitle("🎄 Weihnachtsfilme")
                                    PosterRow(films, client, onOpen)
                                }
                                if (episodes.isNotEmpty()) {
                                    SectionTitle("🎄 Weihnachtsfolgen")
                                    PosterRow(episodes, client, onOpen)
                                }
                            }
                            e.id == layout.FAVORITES -> {
                                val favs by rememberLoad(client, refresh) { client.favorites() }
                                favs.valueOrNull?.takeIf { it.isNotEmpty() }?.let {
                                    SectionTitle("⭐ Meine Liste")
                                    PosterRow(it, client, onOpen)
                                }
                            }
                            e.id == layout.LIBRARIES -> {
                                SectionTitle("Meine Medien")
                                PosterRow(sortedLibs, client, onOpen)
                            }
                            e.id.startsWith(layout.LATEST_PREFIX) -> {
                                val id = e.id.removePrefix(layout.LATEST_PREFIX)
                                libs.value.firstOrNull { it.id == id }?.let { lib -> LatestRow(client, lib, onOpen) }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
        }
    }
}

@Composable
private fun LatestRow(client: EmbyClient, library: EmbyItem, onOpen: (EmbyItem) -> Unit) {
    val items by rememberCachedLoad(library.id, cached = { client.offline().latestIn(library.id) }) { client.latestIn(library.id) }
    val list = items.valueOrNull ?: return
    if (list.isEmpty()) return
    SectionTitle("Neu in ${library.name}")
    PosterRow(list, client, onOpen)
}

/** „Heute vor 30 Jahren“ – Jubiläen aus der eigenen Sammlung. */
@Composable
private fun AnniversaryRow(client: EmbyClient, onOpen: (EmbyItem) -> Unit) {
    val data by rememberLoad(client) {
        com.example.sunflix.data.Anniversaries.find(com.example.sunflix.data.CatalogCache.get(client))
    }
    val (title, list) = data.valueOrNull ?: return
    if (list.isEmpty()) return
    val labels = list.associate { it.item.id to com.example.sunflix.data.Anniversaries.label(it) }
    SectionTitle(title)
    PosterRow(list.map { it.item }.take(30), client, onOpen, subtitleOf = { labels[it.id] })
}

/** „Dein Jahrgang im Kino“ – Filme aus dem Geburtsjahr + was damals im Kino los war (KI). */
@Composable
private fun BirthYearRow(client: EmbyClient, onOpen: (EmbyItem) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val settings = androidx.compose.runtime.remember { com.example.sunflix.data.Settings(context) }
    val year = settings.birthYear
    if (year < 1900) return
    val films by rememberLoad(client, year) {
        com.example.sunflix.data.CatalogCache.get(client)
            .filter { it.year == year }
            .sortedByDescending { it.communityRating ?: 0.0 }
    }
    val fact by rememberLoad(year) {
        val prefs = context.getSharedPreferences("sunflix_birthyear", android.content.Context.MODE_PRIVATE)
        prefs.getString("fact_$year", null) ?: run {
            if (settings.aiKey.isBlank()) "" else
                com.example.sunflix.data.AiClient.from(settings).cinemaYear(year)
                    .also { t -> prefs.edit().putString("fact_$year", t).apply() }
        }
    }
    val list = films.valueOrNull.orEmpty()
    if (list.isEmpty()) return
    SectionTitle("🍼 Dein Jahrgang $year im Kino")
    fact.valueOrNull?.takeIf { it.isNotBlank() }?.let {
        Text(
            it,
            androidx.compose.ui.Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    PosterRow(list.take(30), client, onOpen)
}


/** Reiter-Leiste mit allen Bibliotheken (unter dem Banner). */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun LibraryTabs(all: List<EmbyItem>, onOpen: (EmbyItem) -> Unit) {
    // Reihenfolge und Sichtbarkeit aus „Layout & Skalierung“
    val libs = remember(all, com.example.sunflix.data.AppLayout.libTabs) {
        val order = com.example.sunflix.data.AppLayout.merge(com.example.sunflix.data.AppLayout.libTabs, all.map { it.id })
        order.filter { it.visible }.mapNotNull { e -> all.firstOrNull { it.id == e.id } }
    }
    if (libs.isEmpty()) return
    val tv = isTvDevice()
    androidx.compose.foundation.lazy.LazyRow(
        modifier = if (tv) Modifier.focusRestorer() else Modifier,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = if (tv) 28.dp else if (isCrystal) 20.dp else 16.dp, vertical = 12.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)
    ) {
        items(libs.size, key = { libs[it].id }) { i ->
            val lib = libs[i]
            val icon = when {
                lib.type == "BoxSet" && lib.name == com.example.sunflix.data.Christmas.COLLECTION -> "🎄"
                lib.collectionType == "movies" -> "🎬"
                lib.collectionType == "tvshows" -> "📺"
                lib.collectionType == "music" -> "🎵"
                lib.collectionType == "homevideos" -> "📷"
                lib.collectionType == "boxsets" -> "📚"
                lib.collectionType == "livetv" -> "📡"
                else -> "📁"
            }
            val back = rememberReturnFocus("reiter", lib.id)
            PillButton(if (isCrystal) lib.name else "$icon  ${lib.name}", { back.mark(); onOpen(lib) }, modifier = back.modifier, glyph = glyphForLibrary(lib))
        }
    }
}
