package com.nativebeat.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nativebeat.app.data.DownloadedTrack
import com.nativebeat.app.data.HistoryEntry
import com.nativebeat.app.data.MusicRepository
import com.nativebeat.app.data.Track
import com.nativebeat.app.data.formatSize
import com.nativebeat.app.vm.LibraryViewModel
import kotlinx.coroutines.launch

@Composable
fun LibraryScreen(
    downloads: List<DownloadedTrack>,
    local: List<Track>,
    favorites: List<Track>,
    history: List<HistoryEntry>,
    contentPadding: PaddingValues,
    onOpen: (String) -> Unit,
    onTripMusic: () -> Unit,
    onOpenLog: () -> Unit,
) {
    var settings by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Моя библиотека", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = onOpenLog) { Icon(Icons.Rounded.BugReport, "Журнал", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                IconButton(onClick = { settings = true }) { Icon(Icons.Rounded.Settings, "Настройки", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Row(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(56.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                    contentAlignment = Alignment.Center,
                ) { Text("M", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary) }
                Column(Modifier.padding(start = 16.dp)) {
                    Text("Слушатель", style = MaterialTheme.typography.titleMedium)
                    Text("Ваша музыкальная коллекция", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Tile(Modifier.weight(1f), Icons.Rounded.Route, "Музыка для пути", "Подборки для поездок", Color(0xFF3A4E7A), onTripMusic)
                    Tile(
                        Modifier.weight(1f), Icons.Rounded.Download, "Скачанные",
                        "${downloads.size} · ${formatSize(downloads.sumOf { it.sizeBytes })}", Color(0xFF4A3F7A),
                    ) { onOpen("library/downloads") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Tile(Modifier.weight(1f), Icons.Rounded.FolderOpen, "Мои треки", "Локальных файлов: ${local.size}", Color(0xFF2F5E6B)) { onOpen("library/mytracks") }
                    Tile(Modifier.weight(1f), Icons.Rounded.Favorite, "Избранное", "Треков: ${favorites.size}", Color(0xFF6B3A5E)) { onOpen("library/favorites") }
                }
            }
        }
        item { SectionHeader("Ещё") }
        item {
            LibraryRow(Icons.Rounded.History, "История прослушивания", "Треков: ${history.size}") { onOpen("library/history") }
        }
    }
    if (settings) SettingsDialog { settings = false }
}

@Composable
private fun Tile(modifier: Modifier, icon: ImageVector, title: String, subtitle: String, color: Color, onClick: () -> Unit) {
    Column(
        modifier
            .height(116.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(color)
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Icon(icon, null, tint = Color.White)
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Color.White)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.75f))
        }
    }
}

@Composable
private fun LibraryRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainer),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) }
        Column(Modifier.padding(start = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Общий экран-список треков библиотеки (скачанные, избранное, история). */
@Composable
fun TrackListScreen(
    title: String,
    subtitle: String?,
    tracks: List<Track>,
    emptyText: String,
    currentId: String?,
    isPlaying: Boolean,
    actions: TrackActions,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onExport: ((List<Track>) -> Unit)? = null,
    busy: Boolean = false,
) {
    Column(Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding())) {
        ListHeader(title, subtitle, onBack) {
            if (onExport != null && tracks.isNotEmpty()) {
                OutlinedButton(onClick = { onExport(tracks) }, enabled = !busy) {
                    Icon(Icons.Rounded.Upload, null, Modifier.size(18.dp))
                    Text("  Экспорт", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        if (tracks.isEmpty()) EmptyState(emptyText) else LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(tracks, key = { _, t -> t.id }) { i, t ->
                TrackRow(
                    t, t.id == currentId, isPlaying, actions, onClick = { onPlay(tracks, i) },
                    extraMenu = if (onExport != null) listOf("Экспортировать" to { onExport(listOf(t)) }) else emptyList(),
                )
            }
        }
    }
}

@Composable
private fun ListHeader(title: String, subtitle: String?, onBack: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Назад") }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing()
    }
}

/** «Мои треки»: импорт файлов/папки через SAF, экспорт в «Загрузки», фильтр. */
@Composable
fun MyTracksScreen(
    tracks: List<Track>,
    libVm: LibraryViewModel,
    currentId: String?,
    isPlaying: Boolean,
    actions: TrackActions,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
) {
    val busy by libVm.busy.collectAsStateWithLifecycle()
    var filter by remember { mutableStateOf("") }
    val shown = remember(tracks, filter) {
        val q = filter.trim().lowercase()
        if (q.isEmpty()) tracks else tracks.filter { q in it.title.lowercase() || q in it.artist.lowercase() || q in it.album.lowercase() }
    }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { libVm.importFiles(it) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { libVm.scanFolder(it) }

    Column(Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding())) {
        ListHeader("Мои треки", "Локальных файлов: ${tracks.size}", onBack)
        Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val pad = PaddingValues(horizontal = 6.dp, vertical = 10.dp)
            OutlinedButton(onClick = { pickFiles.launch(arrayOf("audio/*")) }, enabled = !busy, contentPadding = pad, modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.LibraryMusic, null, Modifier.size(16.dp))
                Text(" Файлы", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
            }
            OutlinedButton(onClick = { pickFolder.launch(null) }, enabled = !busy, contentPadding = pad, modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.FolderOpen, null, Modifier.size(16.dp))
                Text(" Папка", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
            }
            OutlinedButton(
                onClick = { libVm.export(shown) }, enabled = !busy && shown.isNotEmpty(), contentPadding = pad, modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Rounded.Upload, null, Modifier.size(16.dp))
                Text(" Экспорт", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
            }
        }
        if (busy) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 20.dp))
        TextField(
            value = filter, onValueChange = { filter = it }, singleLine = true,
            placeholder = { Text("Поиск по своим трекам", maxLines = 1) },
            shape = RoundedCornerShape(14.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        )
        if (shown.isEmpty()) {
            EmptyState(if (tracks.isEmpty()) "Добавьте музыку с устройства: выберите файлы или папку (mp3, flac, m4a)." else "Ничего не найдено")
        } else LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(shown, key = { _, t -> t.id }) { i, t ->
                TrackRow(
                    t, t.id == currentId, isPlaying, actions, onClick = { onPlay(shown, i) },
                    extraMenu = listOf(
                        "Экспортировать" to { libVm.export(listOf(t)) },
                        "Удалить из библиотеки" to { libVm.removeLocal(t.id) },
                    ),
                )
            }
        }
    }
}

@Composable
fun SettingsDialog(onDismiss: () -> Unit) {
    var sizeBytes by remember { mutableLongStateOf(-1L) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { sizeBytes = MusicRepository.cacheSizeBytes() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Кэш аудио") },
        text = {
            Text(
                if (sizeBytes < 0) "Считаю размер…"
                else "Занято: ${formatSize(sizeBytes)}. Кэш ускоряет воспроизведение; скачанные треки он не затрагивает."
            )
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } },
        dismissButton = {
            TextButton(onClick = {
                scope.launch {
                    MusicRepository.clearCache()
                    sizeBytes = MusicRepository.cacheSizeBytes()
                }
            }) { Text("Очистить кэш") }
        },
    )
}
