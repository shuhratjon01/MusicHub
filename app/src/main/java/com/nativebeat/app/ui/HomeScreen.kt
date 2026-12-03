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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nativebeat.app.data.HistoryEntry
import com.nativebeat.app.data.Track
import com.nativebeat.app.vm.HomeState
import java.util.Calendar

private fun greeting(): String {
    val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    return when (h) {
        in 5..11 -> "Доброе утро!"
        in 12..17 -> "Добрый день!"
        in 18..22 -> "Добрый вечер!"
        else -> "Доброй ночи!"
    }
}

@Composable
fun HomeScreen(
    state: HomeState,
    history: List<HistoryEntry>,
    online: Boolean,
    currentId: String?,
    isPlaying: Boolean,
    actions: TrackActions,
    contentPadding: PaddingValues,
    onPlay: (List<Track>, Int) -> Unit,
    onRetry: () -> Unit,
    onOpenLog: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenHistory: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        // ---- верхняя панель ----
        item {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("MusicHub", style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(10.dp))
                    Text(greeting(), style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Что будем слушать сегодня?",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onOpenLog) {
                    Icon(Icons.Rounded.BugReport, "Журнал", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Box(
                    Modifier
                        .padding(end = 12.dp)
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                    contentAlignment = Alignment.Center,
                ) { Text("M", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary) }
            }
        }

        if (!online) item {
            Row(
                Modifier
                    .padding(horizontal = 20.dp, vertical = 16.dp)
                    .fillMaxWidth()
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.CloudOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text("Нет подключения", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Доступна скачанная музыка",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(onClick = onOpenDownloads) { Text("Открыть") }
            }
        }

        // ---- 1. Послушайте ещё раз ----
        val recent = history.map { it.track }.take(12)
        if (recent.isNotEmpty()) {
            item {
                Column {
                    SectionHeader("Послушайте ещё раз", action = "Все", onAction = onOpenHistory)
                    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        itemsIndexed(recent) { i, t -> CompactCard(t, t.id == currentId) { onPlay(recent, i) } }
                    }
                }
            }
        }

        // ---- 2. Самые прослушиваемые (личный топ) ----
        val top = history.sortedByDescending { it.plays }.filter { it.plays > 1 }.map { it.track }.take(5)
        if (top.isNotEmpty()) {
            item { SectionHeader("Самые прослушиваемые") }
            itemsIndexed(top) { i, t ->
                TrackRow(t, t.id == currentId, isPlaying, actions, onClick = { onPlay(top, i) }, index = i + 1)
            }
        }

        // ---- рекомендации с сервера ----
        when {
            state.loading -> item {
                Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }

            state.error != null && online -> item { ErrorBox(state.error, onRetry, onShowLog = onOpenLog) }

            state.shelves.isEmpty() && online -> item {
                Text(
                    "Рекомендации пока недоступны. Найдите музыку в каталоге.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp),
                )
            }

            else -> {
                // 3. «Для вас» — крупные карточки; 4. «Новое в музыке» и далее — динамические подборки
                state.shelves.forEachIndexed { si, shelf ->
                    val title = when (si) {
                        0 -> "Для вас"
                        1 -> "Новое в музыке"
                        else -> shelf.title.ifBlank { "Подборка" }
                    }
                    item(key = "shelf_$si") {
                        Column {
                            SectionHeader(title)
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                itemsIndexed(shelf.tracks) { i, t ->
                                    if (si == 0) BigCard(t, t.id == currentId) { onPlay(shelf.tracks, i) }
                                    else CompactCard(t, t.id == currentId) { onPlay(shelf.tracks, i) }
                                }
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

/** Карточка 124 dp: обложка, название, исполнитель, кнопка play. */
@Composable
private fun CompactCard(track: Track, current: Boolean, onClick: () -> Unit) {
    Column(Modifier.width(124.dp).clickable(onClick = onClick)) {
        Box {
            Artwork(track.thumb, Modifier.size(124.dp), corner = 16.dp)
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.PlayArrow, "Играть", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onPrimary) }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            track.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        Text(
            track.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Крупная карточка 176 dp для раздела «Для вас». */
@Composable
private fun BigCard(track: Track, current: Boolean, onClick: () -> Unit) {
    Column(Modifier.width(176.dp).clickable(onClick = onClick)) {
        Artwork(track.thumb, Modifier.size(176.dp), corner = 20.dp)
        Spacer(Modifier.height(10.dp))
        Text(
            track.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        Text(
            track.artist, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
