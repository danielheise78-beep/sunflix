package com.example.sunflix.ui

import androidx.compose.foundation.lazy.items as listItems

import kotlinx.coroutines.launch

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.sunflix.Screen
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.Settings
import com.example.sunflix.data.SortOption
import com.example.sunflix.ui.theme.SunYellow

/** Inhalt einer Bibliothek, Serie oder Staffel als Raster – Bibliotheken mit Sortierung wie in Emby. */
@Composable
fun FolderScreen(
    client: EmbyClient,
    folder: Screen.Folder,
    onOpen: (EmbyItem) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val sortable = client.libraryTypes(folder.type, folder.collectionType) != null

    var sort by remember { mutableStateOf(settings.sort) }
    var descending by remember { mutableStateOf(settings.sortDescending) }
    var unwatched by remember { mutableStateOf(settings.unwatchedOnly) }

    val children by rememberCachedLoad(folder, sort, descending, unwatched, cached = {
        val off = client.offline()
        if (sortable) off.browse(folder.id, folder.type, folder.collectionType, sort, descending, unwatched)
        else off.browse(folder.id, folder.type, folder.collectionType)
    }) {
        if (sortable) client.browse(folder.id, folder.type, folder.collectionType, sort, descending, unwatched)
        else client.browse(folder.id, folder.type, folder.collectionType)
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = folder.title, onBack = onBack)
        if (sortable) {
            SortBar(
                sort = sort,
                descending = descending,
                unwatched = unwatched,
                count = children.valueOrNull?.size,
                onSort = { option ->
                    // Neue Sortierung → passende Standardrichtung (z. B. Neueste zuerst)
                    if (option != sort) {
                        sort = option; descending = option.defaultDescending
                        settings.sort = option; settings.sortDescending = descending
                    }
                },
                onToggleDirection = { descending = !descending; settings.sortDescending = descending },
                onToggleUnwatched = { unwatched = !unwatched; settings.unwatchedOnly = unwatched },
            )
        }
        LoadView(children) { list ->
            if (list.isEmpty()) {
                Text(
                    if (unwatched && sortable) "Alles gesehen – nichts Ungesehenes hier." else "Dieser Ordner ist leer.",
                    Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val prefs = remember { context.getSharedPreferences("sunflix_views", android.content.Context.MODE_PRIVATE) }
                var view by remember(folder.id) { mutableStateOf(prefs.getString(folder.id, "grid") ?: "grid") }
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Ansicht:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    listOf("grid" to "▦ Raster", "list" to "☰ Liste", "wide" to "▭ Groß").forEach { (v, label) ->
                        androidx.compose.material3.TextButton(
                            onClick = { view = v; prefs.edit().putString(folder.id, v).apply() },
                            modifier = Modifier.tvFocus(androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                        ) {
                            Text(label, color = if (view == v) SunYellow else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                FolderContent(list, client, onOpen, view, showAlphabet = sortable && sort == SortOption.Name && !descending)
            }
        }
    }
}

@Composable
private fun SortBar(
    sort: SortOption,
    descending: Boolean,
    unwatched: Boolean,
    count: Int?,
    onSort: (SortOption) -> Unit,
    onToggleDirection: () -> Unit,
    onToggleUnwatched: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box {
            OutlinedButton(onClick = { menuOpen = true }, modifier = Modifier.tvFocus(androidx.compose.foundation.shape.RoundedCornerShape(20.dp))) {
                Text("⇅ ${sort.label}")
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                SortOption.entries.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                (if (option == sort) "✓ " else "    ") + option.label,
                                color = if (option == sort) SunYellow else MaterialTheme.colorScheme.onSurface
                            )
                        },
                        onClick = { menuOpen = false; onSort(option) }
                    )
                }
            }
        }
        if (sort != SortOption.Random) {
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = onToggleDirection, modifier = Modifier.tvFocus(androidx.compose.foundation.shape.RoundedCornerShape(20.dp))) {
                Text(if (descending) "↓" else "↑")
            }
        }
        Spacer(Modifier.width(8.dp))
        FilterChip(
            selected = unwatched,
            onClick = onToggleUnwatched,
            label = { Text("Ungesehen") },
            modifier = Modifier.tvFocus(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
        )
        Spacer(Modifier.weight(1f))
        count?.let { Text("$it", color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
fun ItemGrid(list: List<EmbyItem>, client: EmbyClient, onOpen: (EmbyItem) -> Unit) {
    val wide = remember(list) { list.count { it.isWide } > list.size / 2 }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (wide) 190.dp else 112.dp),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(list, key = { it.id }) { item ->
            PosterCard(item, client, onClick = { onOpen(item) }, width = null, modifier = Modifier, wide = wide)
        }
    }
}

/** Inhalt in der gewählten Ansicht, mit A–Z-Schnellleiste bei alphabetischer Sortierung. */
@Composable
private fun FolderContent(list: List<EmbyItem>, client: EmbyClient, onOpen: (EmbyItem) -> Unit, view: String, showAlphabet: Boolean) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    // Erster Eintrag pro Anfangsbuchstabe (Zahlen/Sonderzeichen unter „#“)
    val letters = remember(list) {
        list.mapIndexed { i, it -> letterOf(it.name) to i }.distinctBy { it.first }
    }
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
        when (view) {
            "list" -> androidx.compose.foundation.lazy.LazyColumn(state = listState, contentPadding = PaddingValues(start = 16.dp, end = 36.dp, top = 8.dp, bottom = 16.dp)) {
                listItems(list, key = { it.id }) { item -> ListRow(item, client) { onOpen(item) } }
            }
            else -> {
                val wideView = view == "wide"
                val preferWide = remember(list, wideView) { wideView || (list.count { it.isWide } > list.size / 2) }
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(if (wideView) 260.dp else if (preferWide) 190.dp else 112.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = if (showAlphabet) 36.dp else 16.dp, top = 16.dp, bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(list, key = { it.id }) { item ->
                        PosterCard(item, client, onClick = { onOpen(item) }, width = null, modifier = Modifier,
                            wide = preferWide)
                    }
                }
            }
        }
        if (showAlphabet && letters.size > 3) {
            Column(
                Modifier.align(Alignment.CenterEnd).padding(end = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                letters.forEach { (letter, index) ->
                    Text(
                        letter,
                        Modifier
                            .tvFocus(androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                            .clickable {
                                scope.launch { if (view == "list") listState.scrollToItem(index) else gridState.scrollToItem(index) }
                            }
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                        color = SunYellow,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }
}

private fun letterOf(name: String): String {
    val c = name.trim().removePrefix("Der ").removePrefix("Die ").removePrefix("Das ").removePrefix("The ")
        .firstOrNull()?.uppercaseChar() ?: '#'
    return when {
        c in 'A'..'Z' -> c.toString()
        c == 'Ä' -> "A"; c == 'Ö' -> "O"; c == 'Ü' -> "U"
        else -> "#"
    }
}

/** Kompakte Listenzeile mit kleinem Cover und Kurzbeschreibung. */
@Composable
private fun ListRow(item: EmbyItem, client: EmbyClient, onClick: () -> Unit) {
    Row(
        Modifier.padding(vertical = 4.dp).fillMaxWidth().tvFocus(androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
            .clickable(onClick = onClick).padding(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        androidx.compose.foundation.layout.Box(
            Modifier.width(60.dp)
                .aspectRatio(2f / 3f)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            CoverImage(item, client, wide = false)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.name, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(
                listOfNotNull(item.year?.toString(), item.runtimeMinutes?.let { "$it Min." }, item.officialRating,
                    item.communityRating?.let { "★ %.1f".format(java.util.Locale.GERMANY, it) }).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            item.overview?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
    }
}
