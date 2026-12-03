package com.nativebeat.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nativebeat.app.data.Shelf
import com.nativebeat.app.data.Track
import com.nativebeat.app.vm.SearchState

private data class Category(val title: String, val query: String, val color: Color)

private val categories = listOf(
    Category("Поп", "Поп хиты", Color(0xFF7A4A62)),
    Category("Рок", "Рок хиты", Color(0xFF6B2C3A)),
    Category("Электроника", "Электронная музыка", Color(0xFF2F4E86)),
    Category("Хип-хоп", "Хип-хоп", Color(0xFF4A3470)),
    Category("Джаз", "Джаз", Color(0xFF6B4A2F)),
    Category("Спокойная музыка", "Спокойная музыка", Color(0xFF4A5E70)),
)

private val tabsTitles = listOf("Все", "Треки", "Исполнители", "Альбомы")

@Composable
fun CatalogScreen(
    query: String,
    state: SearchState,
    shelves: List<Shelf>,
    currentId: String?,
    isPlaying: Boolean,
    actions: TrackActions,
    contentPadding: PaddingValues,
    onQueryChange: (String) -> Unit,
    onSubmit: (String) -> Unit,
    onLoadMore: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onOpenLog: () -> Unit,
) {
    val focus = LocalFocusManager.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val searching = state.searched || state.loading

    Column(
        Modifier
            .fillMaxSize()
            .padding(top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding())
    ) {
        // ---- закреплённая строка поиска ----
        TextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            placeholder = { Text("Треки, исполнители, альбомы...") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { onQueryChange("") }) { Icon(Icons.Rounded.Close, "Очистить") }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                focus.clearFocus()
                tab = 0
                onSubmit(query)
            }),
            shape = RoundedCornerShape(16.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .height(56.dp),
        )

        if (!searching) {
            BrowseContent(shelves, currentId, isPlaying, actions, onSubmit = {
                tab = 0
                onSubmit(it)
            }, onPlay = onPlay)
        } else {
            // ---- вкладки результатов ----
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(tabsTitles) { i, t ->
                    FilterChip(
                        selected = tab == i,
                        onClick = { tab = i },
                        label = { Text(t) },
                        border = null,
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                            selectedLabelColor = MaterialTheme.colorScheme.primary,
                        ),
                    )
                }
            }
            Box(Modifier.fillMaxSize()) {
                when {
                    state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    state.error != null -> ErrorBox(state.error, { onSubmit(query) }, Modifier.align(Alignment.Center), onShowLog = onOpenLog)
                    state.tracks.isEmpty() -> EmptyState("Ничего не найдено. Попробуйте изменить запрос.")
                    else -> ResultsContent(tab, state, currentId, isPlaying, actions, onLoadMore, onPlay, onSubmit)
                }
            }
        }
    }
}

@Composable
private fun ResultsContent(
    tab: Int,
    state: SearchState,
    currentId: String?,
    isPlaying: Boolean,
    actions: TrackActions,
    onLoadMore: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onSubmit: (String) -> Unit,
) {
    val listState = rememberLazyListState()
    val nearEnd by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount > 0 && last >= info.totalItemsCount - 4
        }
    }
    LaunchedEffect(nearEnd, state.tracks.size, tab) { if (nearEnd && tab <= 1) onLoadMore() }

    val artists = remember(state.tracks) {
        state.tracks.flatMap { t -> t.artist.split(", ").filter { it.isNotBlank() }.map { it to t } }
            .groupBy({ it.first }, { it.second }).entries.sortedByDescending { it.value.size }
    }
    val albums = remember(state.tracks) {
        state.tracks.filter { it.album.isNotBlank() }.groupBy { it.album }.entries.toList()
    }

    LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp)) {
        when (tab) {
            0, 1 -> {
                itemsIndexed(state.tracks, key = { _, t -> t.id }) { i, t ->
                    TrackRow(t, t.id == currentId, isPlaying, actions, onClick = { onPlay(state.tracks, i) })
                }
                if (state.loadingMore) item {
                    Box(Modifier.fillMaxWidth().height(64.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(28.dp))
                    }
                }
            }

            2 -> if (artists.isEmpty()) item { EmptyHint("Исполнители не найдены") } else itemsIndexed(artists) { _, e ->
                SimpleRow(e.value.first().thumb, e.key, "Треков в выдаче: ${e.value.size}", round = true) { onSubmit(e.key) }
            }

            else -> if (albums.isEmpty()) item { EmptyHint("Альбомы не найдены") } else itemsIndexed(albums) { _, e ->
                SimpleRow(e.value.first().thumb, e.key, e.value.first().artist) { onSubmit(e.key + " " + e.value.first().artist) }
            }
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
}

@Composable
private fun SimpleRow(thumb: String, title: String, subtitle: String, round: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(thumb, Modifier.size(54.dp), corner = if (round) 27.dp else 12.dp)
        Column(Modifier.padding(start = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

/** Сетка категорий (2 колонки) + «Популярное сейчас» + «Рекомендуем послушать». */
@Composable
private fun BrowseContent(
    shelves: List<Shelf>,
    currentId: String?,
    isPlaying: Boolean,
    actions: TrackActions,
    onSubmit: (String) -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
) {
    val popular = shelves.firstOrNull()?.tracks.orEmpty().take(8)
    val recommended = shelves.drop(1).firstOrNull()?.tracks.orEmpty()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)) {
        items(categories.chunked(2)) { pair ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                pair.forEach { c ->
                    Box(
                        Modifier
                            .weight(1f)
                            .height(112.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(c.color)
                            .clickable { onSubmit(c.query) }
                            .padding(16.dp),
                    ) {
                        Text(c.title, style = MaterialTheme.typography.titleLarge, color = Color.White, modifier = Modifier.align(Alignment.TopStart))
                        Box(
                            Modifier
                                .align(Alignment.BottomEnd)
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.14f))
                        )
                    }
                }
            }
        }
        if (popular.isNotEmpty()) {
            item { SectionHeader("Популярное сейчас") }
            itemsIndexed(popular) { i, t ->
                TrackRow(t, t.id == currentId, isPlaying, actions, onClick = { onPlay(popular, i) })
            }
        }
        if (recommended.isNotEmpty()) {
            item {
                Column {
                    SectionHeader("Рекомендуем послушать")
                    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        itemsIndexed(recommended) { i, t ->
                            Column(Modifier.width(140.dp).clickable { onPlay(recommended, i) }) {
                                Artwork(t.thumb, Modifier.size(140.dp), corner = 16.dp)
                                Spacer(Modifier.height(8.dp))
                                Text(t.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    t.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
