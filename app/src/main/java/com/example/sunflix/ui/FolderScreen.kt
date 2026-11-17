package com.example.sunflix.ui

import androidx.compose.foundation.layout.Arrangement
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

    val children by rememberLoad(folder, sort, descending, unwatched) {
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
                ItemGrid(list, client, onOpen)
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
            OutlinedButton(onClick = { menuOpen = true }) { Text("⇅ ${sort.label}") }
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
            OutlinedButton(onClick = onToggleDirection) {
                Text(if (descending) "↓" else "↑")
            }
        }
        Spacer(Modifier.width(8.dp))
        FilterChip(
            selected = unwatched,
            onClick = onToggleUnwatched,
            label = { Text("Ungesehen") }
        )
        Spacer(Modifier.weight(1f))
        count?.let { Text("$it", color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
fun ItemGrid(list: List<EmbyItem>, client: EmbyClient, onOpen: (EmbyItem) -> Unit) {
    val wide = list.count { it.isWide } > list.size / 2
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
