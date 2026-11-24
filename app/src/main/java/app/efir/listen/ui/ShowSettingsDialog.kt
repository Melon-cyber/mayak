package app.efir.listen.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.efir.listen.data.Podcast
import app.efir.listen.data.ShowSettings

private fun seconds(s: Int) = if (s == 0) "нет" else if (s < 60) "$s с" else "${s / 60}:${"%02d".format(s % 60)}"

/** One podcast's own settings: auto-download and skipping the intro and the ending. */
@Composable fun ShowSettingsDialog(podcast: Podcast, start: ShowSettings, close: () -> Unit, save: (ShowSettings) -> Unit) {
    var s by remember { mutableStateOf(start) }
    AlertDialog(onDismissRequest = close, title = { Text(podcast.title, maxLines = 2) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { s = s.copy(autoDownload = !s.autoDownload) }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Скачивать новые выпуски")
                        Text("Два самых свежих выпуска будут на телефоне заранее", style = MaterialTheme.typography.bodySmall, color = Muted)
                    }
                    Switch(s.autoDownload, { s = s.copy(autoDownload = it) })
                }
                Stepper("Пропускать начало", "Заставка, реклама в начале", s.skipStart) { s = s.copy(skipStart = it) }
                Stepper("Пропускать конец", "Титры и анонсы в конце", s.skipEnd) { s = s.copy(skipEnd = it) }
            }
        },
        confirmButton = { TextButton(onClick = { save(s) }) { Text("Сохранить") } },
        dismissButton = { TextButton(onClick = close) { Text("Отмена") } })
}

@Composable private fun Stepper(title: String, hint: String, value: Int, change: (Int) -> Unit) {
    val step = if (value < 60) 5 else 15
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Elevated).padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 2.dp)) {
        Text(title)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(hint, style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.weight(1f))
            IconButton(onClick = { change((value - step).coerceAtLeast(0)) }) { Icon(Icons.Rounded.Remove, "Меньше") }
            Text(seconds(value), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, modifier = Modifier.width(44.dp))
            IconButton(onClick = { change((value + step).coerceAtMost(600)) }) { Icon(Icons.Rounded.Add, "Больше") }
        }
    }
}
