package com.example.sunflix.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.Person
import com.example.sunflix.data.SortOption

/** Reiter „Favoriten“: alles, was auf dem Server als Favorit markiert ist – mit voller Sortierung. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun FavoritesScreen(client: EmbyClient, onOpen: (EmbyItem) -> Unit, onPerson: (Person) -> Unit, onBack: (() -> Unit)? = null) {
    val refresh = rememberResumeCounter()
    var filter by rememberSaveable { mutableStateOf("all") }
    var sort by rememberSaveable { mutableStateOf(SortOption.DateAdded) }
    var descending by rememberSaveable { mutableStateOf(true) }

    val items by rememberCachedLoad(client, refresh, sort, descending, cached = {
        client.offline().favoritesAll(sort.apiValue, descending)
    }) {
        client.favoritesAll(sort.apiValue, descending)
    }
    val people by rememberLoad(client, refresh) { client.favoritePeople() }

    val tv = isTvDevice()
    val hPad = if (tv || isWideLayout()) 24.dp else 16.dp

    Column(Modifier.fillMaxSize()) {
        TopBar("⭐ Favoriten", onBack = onBack)
        val all = items.valueOrNull.orEmpty()
        val (filters, counts) = remember(all) {
            val f = listOf(
                "all" to "Alle",
                "Movie" to "Filme",
                "Series" to "Serien",
                "Episode" to "Folgen",
                "BoxSet" to "Sammlungen",
            ).filter { (k, _) -> k == "all" || all.any { it.type == k } }
            val c = all.groupingBy { it.type }.eachCount()
            f to c
        }
        LazyRow(
            modifier = if (tv) Modifier.focusRestorer() else Modifier,
            contentPadding = PaddingValues(horizontal = hPad, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filters, key = { it.first }) { (k, label) ->
                val n = if (k == "all") all.size else counts[k] ?: 0
                FilterChip(
                    selected = filter == k,
                    onClick = { filter = k },
                    label = { Text("$label ($n)") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.tvFocus(RoundedCornerShape(8.dp))
                )
            }
        }
        SortPillsBar(
            sort = sort,
            descending = descending,
            onSort = { option ->
                if (option == sort) {
                    if (option != SortOption.Random) descending = !descending
                } else {
                    sort = option
                    descending = option.defaultDescending
                }
            },
            onToggleDirection = { descending = !descending }
        )
        LoadView(items) { _ ->
            val shown = remember(all, filter) { if (filter == "all") all else all.filter { it.type == filter } }
            val favPeople = people.valueOrNull.orEmpty()
            if (shown.isEmpty() && favPeople.isEmpty()) {
                Text(
                    "Noch keine Favoriten. Halte ein Cover gedrückt und wähle „☆ Auf meine Liste“ – " +
                        "oder markiere Titel in der Emby-App mit dem Herz.",
                    Modifier.padding(24.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                return@LoadView
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(if (tv) 136.dp else 112.dp),
                contentPadding = PaddingValues(horizontal = if (tv) 28.dp else 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(if (tv) 16.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(if (tv) 20.dp else 16.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                // Lieblings-Schauspieler oben
                if (favPeople.isNotEmpty() && filter == "all") {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column {
                            Text("Schauspieler", fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(8.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(favPeople, key = { it.id }) { p -> PersonChip(client, p) { onPerson(p) } }
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                    }
                }
                items(shown, key = { it.id }) { item ->
                    PosterCard(item, client, onClick = { onOpen(item) }, wide = false)
                }
            }
        }
    }
}
