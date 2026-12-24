package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sunflix.Screen
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.Settings
import com.example.sunflix.data.SortOption
import com.example.sunflix.ui.theme.NightSurface
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.launch

/** Inhalt einer Bibliothek, Serie oder Staffel als Raster – Bibliotheken & Sammlungen mit Sortierung. */
@Composable
fun FolderScreen(
    client: EmbyClient,
    folder: Screen.Folder,
    onOpen: (EmbyItem) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val sortable = client.isSortableFolder(folder.type, folder.collectionType)

    var sort by remember(folder.id) { mutableStateOf(settings.sortFor(folder.id)) }
    var descending by remember(folder.id) { mutableStateOf(settings.sortDescendingFor(folder.id)) }
    var unwatched by remember(folder.id) { mutableStateOf(settings.unwatchedFor(folder.id)) }

    val prefs = remember { context.getSharedPreferences("sunflix_views", android.content.Context.MODE_PRIVATE) }
    var view by remember(folder.id) { mutableStateOf(prefs.getString(folder.id, "grid") ?: "grid") }

    val detailed = view == "list"   // nur die Listenansicht zeigt Beschreibung und Genres
    val children by rememberPagedLoad(folder, sort, descending, unwatched, detailed, cached = {
        val off = client.offline()
        if (sortable) off.browse(folder.id, folder.type, folder.collectionType, sort, descending, unwatched, detailed)
        else off.browse(folder.id, folder.type, folder.collectionType)
    }) { showPart ->
        if (sortable) client.browse(folder.id, folder.type, folder.collectionType, sort, descending, unwatched, detailed, showPart)
        else client.browse(folder.id, folder.type, folder.collectionType)
    }

    val count = children.valueOrNull?.size
    Column(Modifier.fillMaxSize()) {
        TopBar(title = folder.title, onBack = onBack) {
            if (count != null && count > 0) {
                CountBadge(count)
                Spacer(Modifier.width(8.dp))
                ViewModeToggle(view = view) { next ->
                    view = next
                    prefs.edit().putString(folder.id, next).apply()
                }
            }
        }
        if (sortable) {
            SortPillsBar(
                sort = sort,
                descending = descending,
                unwatched = unwatched,
                onSort = { option ->
                    if (option == sort) {
                        if (option != SortOption.Random) {
                            descending = !descending
                            settings.setSortDescendingFor(folder.id, descending)
                        }
                    } else {
                        sort = option
                        descending = option.defaultDescending
                        settings.setSortFor(folder.id, option)
                        settings.setSortDescendingFor(folder.id, descending)
                    }
                },
                onToggleDirection = {
                    descending = !descending
                    settings.setSortDescendingFor(folder.id, descending)
                },
                onToggleUnwatched = {
                    unwatched = !unwatched
                    settings.setUnwatchedFor(folder.id, unwatched)
                },
            )
        }
        LoadView(children) { list ->
            if (list.isEmpty()) {
                Text(
                    if (unwatched && sortable) "Alles gesehen – nichts Ungesehenes hier." else "Dieser Ordner ist leer.",
                    Modifier.padding(24.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                FolderContent(
                    list = list,
                    client = client,
                    onOpen = onOpen,
                    view = view,
                    showAlphabet = sortable && sort == SortOption.Name && !descending
                )
            }
        }
    }
}

private val QUICK_SORTS = listOf(
    SortOption.Name,
    SortOption.DateAdded,
    SortOption.Year,
    SortOption.LastEpisodeAdded,
    SortOption.Runtime,
)

private val EXTRA_SORTS = listOf(
    SortOption.Rating,
    SortOption.DatePlayed,
    SortOption.PlayCount,
    SortOption.Random,
)

/**
 * Edle Sortierleiste mit Direkt-Kapseln (Name, Hinzugefügt, Jahr, Letzte Folge hinzugefügt, Laufzeit),
 * Weitere-Menü, Richtungswechsel und optionalem „Ungesehen“-Filter.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SortPillsBar(
    sort: SortOption,
    descending: Boolean,
    onSort: (SortOption) -> Unit,
    onToggleDirection: () -> Unit,
    modifier: Modifier = Modifier,
    unwatched: Boolean? = null,
    onToggleUnwatched: (() -> Unit)? = null,
) {
    val tv = isTvDevice()
    val wide = isWideLayout()
    var moreOpen by remember { mutableStateOf(false) }
    val hPad = if (tv || wide) 24.dp else 12.dp
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = if (isCrystal) 0.dp else hPad, vertical = 6.dp)
            .then(
                if (isCrystal) Modifier else Modifier.clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.68f))
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
            )
    ) {
        LazyRow(
            modifier = if (tv) Modifier.focusRestorer() else Modifier,
            contentPadding = PaddingValues(horizontal = if (isCrystal) hPad + 4.dp else 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items(QUICK_SORTS, key = { it.name }) { option ->
                val active = sort == option
                val arrow = if (active && option != SortOption.Random) (if (descending) " ↓" else " ↑") else ""
                PillButton(
                    text = "${option.label}$arrow",
                    onClick = { onSort(option) },
                    primary = active
                )
            }
            item(key = "more") {
                val activeExtra = sort in EXTRA_SORTS
                val label = if (activeExtra) {
                    val arrow = if (sort != SortOption.Random) (if (descending) " ↓" else " ↑") else ""
                    "⇅ ${sort.label}$arrow ▾"
                } else "Weitere ▾"
                Box {
                    PillButton(text = label, onClick = { moreOpen = true }, primary = activeExtra)
                    DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
                        EXTRA_SORTS.forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        (if (option == sort) "✓ " else "    ") + option.label,
                                        color = if (option == sort) SunYellow else MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                onClick = { moreOpen = false; onSort(option) }
                            )
                        }
                    }
                }
            }
            if (sort != SortOption.Random) {
                item(key = "dir") {
                    PillButton(
                        text = if (descending) "↓ Ab" else "↑ Auf",
                        onClick = onToggleDirection,
                        primary = false
                    )
                }
            }
            if (unwatched != null && onToggleUnwatched != null) {
                item(key = "unwatched") {
                    PillButton(
                        text = if (unwatched) "✓ Ungesehen" else "Ungesehen",
                        onClick = onToggleUnwatched,
                        primary = unwatched
                    )
                }
            }
        }
    }
}

@Composable
private fun CountBadge(count: Int) {
    Text(
        "$count Titel",
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.78f))
            .border(1.dp, Color.White.copy(alpha = 0.09f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp)
    )
}

@Composable
private fun ViewModeToggle(view: String, onSelect: (String) -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.78f))
            .border(1.dp, Color.White.copy(alpha = 0.09f), RoundedCornerShape(10.dp))
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        listOf("grid" to "▦", "list" to "☰", "wide" to "▭").forEach { (id, icon) ->
            val selected = view == id
            Box(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .tvFocus(RoundedCornerShape(8.dp))
                    .clickable { onSelect(id) }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    icon,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun ItemGrid(list: List<EmbyItem>, client: EmbyClient, onOpen: (EmbyItem) -> Unit) {
    val tv = isTvDevice()
    val wide = remember(list) { list.count { it.isWide } > list.size / 2 }
    val minWidth = when {
        wide && tv -> 224.dp
        wide -> 190.dp
        tv -> 136.dp
        else -> 112.dp
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minWidth),
        contentPadding = PaddingValues(horizontal = if (tv) 28.dp else 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(if (tv) 16.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (tv) 20.dp else 16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(list, key = { it.id }) { item ->
            PosterCard(item, client, onClick = { onOpen(item) }, width = null, modifier = Modifier, wide = wide)
        }
    }
}

/** Inhalt in der gewählten Ansicht, mit schwebender A–Z-Schnellleiste bei alphabetischer Sortierung. */
@Composable
private fun FolderContent(list: List<EmbyItem>, client: EmbyClient, onOpen: (EmbyItem) -> Unit, view: String, showAlphabet: Boolean) {
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    val listState = rememberLazyListState()
    val tv = isTvDevice()
    val hPad = if (tv) 28.dp else 16.dp
    // Erster Eintrag pro Anfangsbuchstabe (Zahlen/Sonderzeichen unter „#“)
    val letters = remember(list) {
        list.mapIndexed { i, it -> letterOf(it.name) to i }.distinctBy { it.first }
    }
    Box(Modifier.fillMaxSize()) {
        val rightPad = if (showAlphabet && letters.size > 3) 40.dp else hPad
        when (view) {
            "list" -> LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = hPad, end = rightPad, top = 8.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(list, key = { it.id }) { item -> ListRow(item, client) { onOpen(item) } }
            }
            else -> {
                val wideView = view == "wide"
                val preferWide = remember(list, wideView) { wideView || (list.count { it.isWide } > list.size / 2) }
                val minWidth = when {
                    wideView && tv -> 290.dp
                    wideView -> 260.dp
                    preferWide && tv -> 224.dp
                    preferWide -> 190.dp
                    tv -> 136.dp
                    else -> 112.dp
                }
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(minWidth),
                    contentPadding = PaddingValues(start = hPad, end = rightPad, top = 12.dp, bottom = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (tv) 16.dp else 12.dp),
                    verticalArrangement = Arrangement.spacedBy(if (tv) 20.dp else 16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(list, key = { it.id }) { item ->
                        PosterCard(item, client, onClick = { onOpen(item) }, width = null, modifier = Modifier, wide = preferWide)
                    }
                }
            }
        }
        if (showAlphabet && letters.size > 3) {
            Column(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 6.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(NightSurface.copy(alpha = 0.82f))
                    .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(16.dp))
                    .padding(vertical = 6.dp, horizontal = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                letters.forEach { (letter, index) ->
                    Text(
                        letter,
                        Modifier
                            .tvFocus(RoundedCornerShape(6.dp))
                            .clickable {
                                scope.launch { if (view == "list") listState.scrollToItem(index) else gridState.scrollToItem(index) }
                            }
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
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

/** Edle Kino-Listenzeile mit Cover, Fortschritt, Gesehen-Status, Metadaten und Kurzbeschreibung. */
@Composable
private fun ListRow(item: EmbyItem, client: EmbyClient, onClick: () -> Unit) {
    val back = rememberReturnFocus("zeile", item.id)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(NightSurface.copy(alpha = 0.68f))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
            .tvFocus(RoundedCornerShape(14.dp))
            .then(back.modifier)
            .clickable { back.mark(); onClick() }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .width(66.dp)
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            CoverImage(item, client, wide = false)
            if (item.played) {
                Text(
                    "✓",
                    Modifier.align(Alignment.TopEnd).padding(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.primary)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            val total = item.runTimeTicks?.div(10_000) ?: 0L
            if (item.resumeMs > 0 && total > 0) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.25f))) {
                    Box(Modifier.fillMaxWidth((item.resumeMs.toFloat() / total).coerceIn(0.02f, 1f)).height(3.dp).background(MaterialTheme.colorScheme.primary))
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                listOfNotNull(
                    item.year?.toString(),
                    item.runtimeMinutes?.let { "$it Min." },
                    item.officialRating,
                    item.communityRating?.let { "★ %.1f".format(java.util.Locale.GERMANY, it) },
                    item.genres.take(2).joinToString(", ").ifBlank { null },
                ).joinToString("  ·  "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            item.overview?.let {
                Spacer(Modifier.height(4.dp))
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
