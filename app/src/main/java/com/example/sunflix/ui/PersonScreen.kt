package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.ui.theme.NightSurface
import com.example.sunflix.ui.theme.SunYellow

/** „Woher kenne ich den?“ – Person mit allen Titeln aus der eigenen Sammlung. */
@Composable
fun PersonScreen(client: EmbyClient, personId: String, name: String, onOpen: (EmbyItem) -> Unit, onBack: () -> Unit) {
    val person by rememberLoad(personId) { client.person(personId) }
    val titles by rememberLoad(personId) { client.personItems(personId) }
    var bioOpen by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = name, onBack = onBack)
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.Top) {
            Box(
                Modifier.size(96.dp).clip(CircleShape).background(NightSurface),
                contentAlignment = Alignment.Center
            ) {
                Text(name.take(1), style = MaterialTheme.typography.headlineMedium)
                person.valueOrNull?.primaryTag?.let { tag ->
                    AsyncImage(
                        model = client.imageUrl(personId, tag, maxHeight = 300),
                        contentDescription = name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                titles.valueOrNull?.let {
                    Text(
                        "${it.size} Titel in deiner Sammlung",
                        color = SunYellow,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                person.valueOrNull?.overview?.let { bio ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        bio,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (bioOpen) Int.MAX_VALUE else 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable { bioOpen = !bioOpen }
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        LoadView(titles) { list ->
            if (list.isEmpty()) Text(
                "Sonst nichts in deiner Sammlung.",
                Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            ) else ItemGrid(list, client, onOpen)
        }
    }
}

/** Kompakte Liste für das X-Ray-Panel: „Auch bekannt aus …“ */
@Composable
fun KnownFromList(client: EmbyClient, personId: String, excludeItemId: String?) {
    val titles by rememberLoad(personId) { client.personItems(personId) }
    Column(Modifier.padding(start = 56.dp, bottom = 6.dp)) {
        when (val t = titles) {
            is Load.Loading -> Text("Suche in deiner Sammlung …", style = MaterialTheme.typography.labelSmall)
            is Load.Err -> Text(t.message, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            is Load.Ok -> {
                val others = t.value.filter { it.id != excludeItemId }
                if (others.isEmpty()) Text("Sonst nichts in deiner Sammlung", style = MaterialTheme.typography.labelSmall)
                else {
                    Text("Auch bekannt aus:", style = MaterialTheme.typography.labelSmall, color = SunYellow)
                    others.take(12).forEach {
                        Text(
                            "• ${it.name}${it.year?.let { y -> " ($y)" } ?: ""}",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (others.size > 12) Text("… und ${others.size - 12} weitere", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
