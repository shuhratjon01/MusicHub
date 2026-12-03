package com.nativebeat.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.nativebeat.app.data.NativeBridge
import com.nativebeat.app.data.bigThumb
import com.nativebeat.app.data.formatTime
import com.nativebeat.app.player.PlayerUiState
import com.nativebeat.app.vm.PlayerViewModel
import kotlinx.coroutines.delay

@Composable
fun PlayerScreen(
    ui: PlayerUiState,
    vm: PlayerViewModel,
    actions: TrackActions,
    onClose: () -> Unit,
    onOpenLog: () -> Unit,
) {
    val track = ui.current
    var showQueue by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF2A2547), MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.background)))
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "Свернуть", Modifier.size(32.dp)) }
            Text(
                "Сейчас играет", style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            IconButton(onClick = { showQueue = true }) { Icon(Icons.Rounded.QueueMusic, "Очередь") }
        }

        if (track == null) {
            Spacer(Modifier.height(200.dp))
            Text("Ничего не играет", color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }

        Spacer(Modifier.height(12.dp))
        // Плавная смена обложки при переключении трека
        AnimatedContent(
            targetState = track.bigThumb() to track.id,
            transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(300)) },
            label = "cover",
        ) { (url, _) ->
            Artwork(url, Modifier.fillMaxWidth().aspectRatio(1f), corner = 24.dp)
        }
        Spacer(Modifier.height(24.dp))

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(track.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    track.artist, style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            val fav = track.id in actions.favoriteIds
            IconButton(onClick = { actions.onToggleFavorite(track) }) {
                Icon(
                    if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Избранное",
                    tint = if (fav) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DownloadButton(track, actions)
        }

        Spacer(Modifier.height(8.dp))
        SeekBar(ui, vm)

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = vm::toggleShuffle) {
                Icon(
                    Icons.Rounded.Shuffle, "Перемешать",
                    tint = if (ui.shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = vm::previous, modifier = Modifier.size(56.dp)) { Icon(Icons.Rounded.SkipPrevious, "Предыдущий", Modifier.size(36.dp)) }
            Box(
                Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).clickable(onClick = vm::togglePlayPause),
                contentAlignment = Alignment.Center,
            ) {
                if (ui.isBuffering && !ui.isPlaying) {
                    CircularProgressIndicator(Modifier.size(32.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 3.dp)
                } else {
                    Icon(
                        if (ui.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (ui.isPlaying) "Пауза" else "Играть", Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
            IconButton(onClick = vm::next, modifier = Modifier.size(56.dp)) { Icon(Icons.Rounded.SkipNext, "Следующий", Modifier.size(36.dp)) }
            IconButton(onClick = vm::cycleRepeat) {
                Icon(
                    if (ui.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, "Повтор",
                    tint = if (ui.repeatMode == Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                )
            }
        }

        Spacer(Modifier.height(20.dp))
        Spectrum(active = ui.isPlaying, modifier = Modifier.fillMaxWidth().height(64.dp))
        Spacer(Modifier.height(8.dp))
        Text(
            "Усиление баса: " + if (ui.bassDb < 0.5f) "выкл." else "+%d дБ".format(ui.bassDb.toInt()),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
        Slider(
            value = ui.bassDb, onValueChange = { vm.setBass(it.toInt().toFloat()) }, valueRange = 0f..12f, steps = 11,
            colors = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.secondary, activeTrackColor = MaterialTheme.colorScheme.secondary),
        )

        if (ui.error != null) {
            Text(
                ui.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth().clickable(onClick = vm::dismissError).padding(top = 8.dp),
            )
            TextButton(onClick = onOpenLog) { Text("Открыть журнал") }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (showQueue) QueueSheet(ui, vm, actions) { showQueue = false }
}

@Composable
private fun SeekBar(ui: PlayerUiState, vm: PlayerViewModel) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val duration = ui.durationMs.coerceAtLeast(1L)
    val progress = (ui.positionMs.toFloat() / duration).coerceIn(0f, 1f)
    val shown = dragging ?: progress
    Column(Modifier.fillMaxWidth()) {
        Slider(
            value = shown, onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { vm.seekTo((it * duration).toLong()) }
                dragging = null
            },
            colors = SliderDefaults.colors(
                thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant,
            ),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatTime((shown * duration).toLong() / 1000), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(formatTime(ui.durationMs / 1000), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 12-полосный спектр: значения считает C++ (Гёрцель) прямо на выходном PCM. */
@Composable
fun Spectrum(active: Boolean, modifier: Modifier = Modifier) {
    val bands = remember { FloatArray(12) }
    var frame by remember { mutableIntStateOf(0) }
    LaunchedEffect(active) {
        if (active) {
            while (true) {
                NativeBridge.nativeFxBands(bands)
                frame++
                delay(33)
            }
        } else {
            repeat(12) {
                for (i in bands.indices) bands[i] *= 0.7f
                frame++
                delay(33)
            }
            bands.fill(0f)
            frame++
        }
    }
    val brush = Brush.verticalGradient(listOf(NbColors.Accent2, NbColors.Accent))
    Canvas(modifier) {
        @Suppress("UNUSED_EXPRESSION") frame
        val n = bands.size
        val gap = 6.dp.toPx()
        val barW = (size.width - gap * (n - 1)) / n
        for (i in 0 until n) {
            val h = (size.height * bands[i]).coerceAtLeast(4.dp.toPx())
            drawRoundRect(
                brush = brush, topLeft = Offset(i * (barW + gap), size.height - h), size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2, barW / 2),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueSheet(ui: PlayerUiState, vm: PlayerViewModel, actions: TrackActions, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Text("Очередь", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        LazyColumn {
            itemsIndexed(ui.queue) { index, t ->
                TrackRow(t, index == ui.currentIndex, ui.isPlaying, actions, onClick = { vm.skipTo(index) })
            }
        }
    }
}
