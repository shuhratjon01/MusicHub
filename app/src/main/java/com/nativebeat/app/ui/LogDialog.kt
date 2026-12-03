package com.nativebeat.app.ui

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nativebeat.app.data.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Экран «Журнал»: что делало приложение и где возникла ошибка (ошибки красным, предупреждения жёлтым). */
@Composable
fun LogDialog(onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    val scroll = rememberScrollState()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(refresh) {
        text = withContext(Dispatchers.IO) { AppLog.dump() }
        delay(60)
        scroll.scrollTo(scroll.maxValue)   // показываем самые свежие записи
    }

    val styled: AnnotatedString = remember(text) {
        buildAnnotatedString {
            text.lines().forEach { line ->
                val color = when {
                    line.contains("[E]") -> NbColors.Danger
                    line.contains("[W]") -> Color(0xFFFFC857)
                    line.startsWith("    ") -> NbColors.TextSecondary
                    else -> NbColors.TextPrimary
                }
                withStyle(SpanStyle(color = color)) { append(line) }
                append("\n")
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .systemBarsPadding()
        ) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Журнал", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "Закрыть") }
            }
            Text(
                "Здесь видно, что делало приложение: запросы, ответы сервера, выбор потока и ошибки.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            SelectionContainer(Modifier.weight(1f)) {
                Text(
                    if (text.isBlank()) AnnotatedString("Журнал пуст.") else styled,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scroll)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = { refresh++ }, modifier = Modifier.weight(1f)) { Text("Обновить") }
                OutlinedButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(text))
                        Toast.makeText(context, "Скопировано", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Копировать") }
                OutlinedButton(
                    onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, text)
                        }
                        context.startActivity(Intent.createChooser(send, "Отправить журнал"))
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Отправить") }
                OutlinedButton(
                    onClick = {
                        AppLog.clear()
                        refresh++
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Очистить") }
            }
        }
    }
}
