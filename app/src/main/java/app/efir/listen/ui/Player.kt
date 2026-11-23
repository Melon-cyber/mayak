package app.efir.listen.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.efir.listen.AppViewModel
import app.efir.listen.EfirApp
import app.efir.listen.data.formatClock
import app.efir.listen.data.formatDuration

private val speeds = listOf(0.8f, 1f, 1.1f, 1.2f, 1.3f, 1.5f, 1.75f, 2f, 2.5f)

fun speedLabel(value: Float): String =
    (if (value % 1f == 0f) "%.1f".format(java.util.Locale.US, value) else value.toString().trimEnd('0')).replace('.', ',') + "×"

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun FullPlayer(model: AppViewModel, close: () -> Unit) {
    val now by model.now.collectAsStateWithLifecycle()
    val settings by model.settings.collectAsStateWithLifecycle()
    val sleep by model.sleepUntil.collectAsStateWithLifecycle()
    val books by model.books.collectAsStateWithLifecycle()
    var dragging by remember { mutableStateOf<Float?>(null) }
    var speedMenu by remember { mutableStateOf(false) }
    var sleepMenu by remember { mutableStateOf(false) }
    var chaptersOpen by remember { mutableStateOf(false) }
    val book = if (now.isBook) books.firstOrNull { now.mediaId.startsWith(it.key + "#") } else null

    Column(Modifier.fillMaxSize().background(Ink).pointerInput(Unit) { detectTapGestures { } }.statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = close) { Icon(Icons.Rounded.KeyboardArrowDown, "Свернуть", modifier = Modifier.size(30.dp)) }
            Text(if (now.isBook) "Книга" else "Подкаст", style = MaterialTheme.typography.labelLarge, color = Muted, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            if (book != null) IconButton(onClick = { chaptersOpen = true }) { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, "Главы") } else Spacer(Modifier.size(48.dp))
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val side = minOf(maxWidth, maxHeight)
            Art(now.artwork, side, corner = 24.dp, icon = if (now.isBook) Icons.AutoMirrored.Rounded.MenuBook else androidx.compose.material.icons.Icons.Rounded.PlayArrow)
        }
        Text(now.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 20.dp))
        Text(buildString {
            append(now.subtitle)
            if (now.chapters > 0) append(" · глава ${now.chapter + 1} из ${now.chapters}")
        }, style = MaterialTheme.typography.bodyMedium, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        now.error?.let { Text(it, color = Coral, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }

        val duration = now.duration.coerceAtLeast(1)
        val shown = dragging ?: (now.position.toFloat() / duration).coerceIn(0f, 1f)
        Slider(value = shown, onValueChange = { dragging = it }, onValueChangeFinished = { dragging?.let { model.seekTo((it * duration).toLong()) }; dragging = null },
            enabled = now.duration > 0, colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent, inactiveTrackColor = Line),
            modifier = Modifier.padding(top = 12.dp))
        Row(Modifier.fillMaxWidth()) {
            val at = (shown * duration).toLong()
            Text(formatClock(at), style = MaterialTheme.typography.labelMedium, color = Muted)
            Spacer(Modifier.weight(1f))
            Text(if (now.duration > 0) "−" + formatClock(now.duration - at) else "", style = MaterialTheme.typography.labelMedium, color = Muted)
        }

        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            if (now.isBook) IconButton(onClick = model::previousChapter) { Icon(Icons.Rounded.SkipPrevious, "Предыдущая глава", modifier = Modifier.size(30.dp)) }
            IconButton(onClick = model::back) { Icon(Icons.Rounded.Replay10, "Назад на 10 секунд", modifier = Modifier.size(34.dp)) }
            Box(Modifier.size(76.dp).clip(CircleShape).background(Accent).clickable(onClick = model::togglePlay), contentAlignment = Alignment.Center) {
                if (now.buffering) CircularProgressIndicator(color = Ink, strokeWidth = 3.dp, modifier = Modifier.size(30.dp))
                else Icon(if (now.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (now.playing) "Пауза" else "Слушать", tint = Ink, modifier = Modifier.size(42.dp))
            }
            IconButton(onClick = model::forward) { Icon(Icons.Rounded.Forward30, "Вперёд на 30 секунд", modifier = Modifier.size(34.dp)) }
            if (now.isBook) IconButton(onClick = model::nextChapter) { Icon(Icons.Rounded.SkipNext, "Следующая глава", modifier = Modifier.size(30.dp)) }
        }

        Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            Box {
                FilterChip(settings.speed != 1f, { speedMenu = true }, label = { Text(speedLabel(settings.speed)) }, leadingIcon = { Icon(Icons.Rounded.Speed, null, Modifier.size(18.dp)) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Accent, selectedLabelColor = Ink, selectedLeadingIconColor = Ink))
                DropdownMenu(speedMenu, { speedMenu = false }) {
                    speeds.forEach { value ->
                        DropdownMenuItem(text = { Text(speedLabel(value) + if (value == 1f) "  обычная" else "", fontWeight = if (value == settings.speed) FontWeight.Bold else FontWeight.Normal) },
                            onClick = { speedMenu = false; model.speed(value) })
                    }
                }
            }
            FilterChip(settings.skipSilence, { model.skipSilence(!settings.skipSilence) }, label = { Text("Без пауз") },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Accent, selectedLabelColor = Ink))
            Box {
                val left = if (sleep > 0) sleep - System.currentTimeMillis() else 0
                FilterChip(sleep != 0L, { sleepMenu = true },
                    label = { Text(when { sleep == EfirApp.SLEEP_END_OF_ITEM -> "В конце"; sleep > 0 -> formatClock(left.coerceAtLeast(0)); else -> "Сон" }) },
                    leadingIcon = { Icon(Icons.Rounded.Bedtime, null, Modifier.size(18.dp)) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Accent, selectedLabelColor = Ink, selectedLeadingIconColor = Ink))
                DropdownMenu(sleepMenu, { sleepMenu = false }) {
                    listOf(15, 30, 45, 60, 90).forEach { m -> DropdownMenuItem(text = { Text(formatDuration(m * 60_000L)) }, onClick = { sleepMenu = false; model.sleep(m) }) }
                    DropdownMenuItem(text = { Text(if (now.isBook) "В конце главы" else "В конце выпуска") }, onClick = { sleepMenu = false; model.sleep(-1) })
                    if (sleep != 0L) DropdownMenuItem(text = { Text("Выключить таймер") }, onClick = { sleepMenu = false; model.sleep(0) })
                }
            }
        }
    }

    if (chaptersOpen && book != null) ModalBottomSheet(onDismissRequest = { chaptersOpen = false }, containerColor = Panel) {
        Text("Главы", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        LazyColumn(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            itemsIndexed(book.chapters) { index, chapter ->
                val current = index == now.chapter
                Row(Modifier.fillMaxWidth().clickable { chaptersOpen = false; model.chapter(index) }.padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Text("${index + 1}", color = if (current) Accent else Muted, modifier = Modifier.size(width = 36.dp, height = 20.dp))
                    Text(chapter.title, color = if (current) Accent else SoftWhite, fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(formatDuration(chapter.durationMs), color = Muted, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
