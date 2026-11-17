package com.example.sunflix.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem

@Composable
fun HomeScreen(
    client: EmbyClient,
    onOpen: (EmbyItem) -> Unit,
    onSwitchProfile: (() -> Unit)? = null,
    profileName: String = "",
    onAchievements: (() -> Unit)? = null,
) {
    val refresh = rememberResumeCounter()
    val libraries by rememberLoad(client) { client.libraries() }
    val resume by rememberLoad(client, refresh) { client.resume() }
    val layout = com.example.sunflix.data.AppLayout

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "Sunflix") {
            if (onSwitchProfile != null) TextButton(onClick = onSwitchProfile) {
                Text("👤 ${profileName.ifBlank { "Profil" }}", maxLines = 1)
            }
        }
        Column(Modifier.verticalScroll(rememberScrollState())) {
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
                            e.id == layout.HERO -> HeroBanner(client, onOpen)
                            e.id == layout.ANNIVERSARY -> AnniversaryRow(client, onOpen)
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

@Composable
private fun LatestRow(client: EmbyClient, library: EmbyItem, onOpen: (EmbyItem) -> Unit) {
    val items by rememberLoad(library.id) { client.latestIn(library.id) }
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
