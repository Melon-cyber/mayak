package app.efir.listen.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.efir.listen.data.Episode
import app.efir.listen.data.Progress
import app.efir.listen.data.formatDuration
import app.efir.listen.data.fraction
import coil.compose.SubcomposeAsyncImage
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Cover art with a calm placeholder while it loads or when there is none. */
@Composable fun Art(url: String?, size: Dp, modifier: Modifier = Modifier, corner: Dp = 12.dp, icon: ImageVector = Icons.Rounded.Podcasts) {
    val shape = RoundedCornerShape(corner)
    val placeholder = @Composable {
        Box(Modifier.size(size).clip(shape).background(Elevated), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Accent.copy(alpha = .7f), modifier = Modifier.size(size * .42f))
        }
    }
    if (url.isNullOrBlank()) Box(modifier) { placeholder() }
    else SubcomposeAsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop,
        modifier = modifier.size(size).clip(shape), loading = { placeholder() }, error = { placeholder() })
}

@Composable fun SectionTitle(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 22.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        action?.invoke()
    }
}

private val ru = Locale.forLanguageTag("ru")

fun formatDate(ms: Long): String {
    if (ms <= 0) return ""
    val zone = ZoneId.systemDefault()
    val date = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    val today = LocalDate.now(zone)
    return when (ChronoUnit.DAYS.between(date, today)) {
        0L -> "сегодня"
        1L -> "вчера"
        in 2..6 -> "${ChronoUnit.DAYS.between(date, today)} дн. назад"
        else -> date.format(DateTimeFormatter.ofPattern(if (date.year == today.year) "d MMMM" else "d MMMM yyyy", ru))
    }
}

/** "осталось 12 мин" for a started episode, the full length otherwise. */
fun episodeLength(episode: Episode, progress: Progress?): String {
    if (progress?.finished == true) return "прослушано"
    val total = progress?.durationMs?.takeIf { it > 0 } ?: episode.durationMs
    val position = progress?.positionMs ?: 0
    return if (position > 15_000 && total > 0) "осталось ${formatDuration(total - position)}" else formatDuration(total)
}

enum class DownloadState { NONE, RUNNING, DONE, FAILED }

@Composable fun EpisodeRow(
    episode: Episode,
    progress: Progress?,
    download: DownloadState,
    downloadShare: Float,
    current: Boolean,
    playing: Boolean,
    podcastTitle: String? = null,
    artwork: String? = null,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onPlayed: (Boolean) -> Unit,
    onOpenPodcast: (() -> Unit)? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val finished = progress?.finished == true
    Column(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = 20.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            if (artwork != null) { Art(artwork, 52.dp, corner = 10.dp); Spacer(Modifier.width(12.dp)) }
            Column(Modifier.weight(1f)) {
                val meta = listOfNotNull(podcastTitle, formatDate(episode.published).takeIf { it.isNotEmpty() }).joinToString(" · ")
                if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.labelMedium, color = if (current) Accent else Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = if (onOpenPodcast != null) Modifier.clickable(onClick = onOpenPodcast) else Modifier)
                Text(episode.title, style = MaterialTheme.typography.titleMedium, color = if (finished && !current) Muted else SoftWhite,
                    maxLines = if (expanded) 6 else 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (expanded && episode.description.isNotBlank()) {
            Text(episode.description, style = MaterialTheme.typography.bodyMedium, color = Muted, maxLines = 14, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        }
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val label = if (current && playing) "играет" else if (current) "на паузе" else "слушать"
            Box(Modifier.size(36.dp).clip(CircleShape).background(if (current) Accent else Elevated).clickable(onClick = onPlay).semantics { contentDescription = label },
                contentAlignment = Alignment.Center) {
                Icon(if (current && playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = if (current) Ink else SoftWhite, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(episodeLength(episode, progress), style = MaterialTheme.typography.labelMedium, color = Muted)
                val share = progress.fraction(episode.durationMs)
                if (share > 0f && !finished) LinearProgressIndicator(progress = { share }, color = Accent, trackColor = Line,
                    modifier = Modifier.padding(top = 5.dp).width(110.dp).height(3.dp).clip(CircleShape), drawStopIndicator = {})
            }
            if (finished) Icon(Icons.Rounded.CheckCircle, "Прослушано", tint = Muted, modifier = Modifier.padding(end = 4.dp).size(18.dp))
            when (download) {
                DownloadState.DONE -> Icon(Icons.Rounded.DownloadDone, "Скачано", tint = Accent, modifier = Modifier.padding(horizontal = 12.dp).size(20.dp))
                DownloadState.RUNNING -> IconButton(onClick = onCancel) {
                    if (downloadShare >= 0f) CircularProgressIndicator(progress = { downloadShare }, strokeWidth = 2.5.dp, color = Accent, trackColor = Line, modifier = Modifier.size(20.dp))
                    else CircularProgressIndicator(strokeWidth = 2.5.dp, color = Accent, modifier = Modifier.size(20.dp))
                }
                DownloadState.FAILED -> IconButton(onClick = onDownload) { Icon(Icons.Rounded.ErrorOutline, "Ошибка загрузки, повторить", tint = Coral) }
                DownloadState.NONE -> IconButton(onClick = onDownload) { Icon(Icons.Rounded.Download, "Скачать", tint = Muted) }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Ещё", tint = Muted) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text(if (finished) "Отметить непрослушанным" else "Отметить прослушанным") }, onClick = { menu = false; onPlayed(!finished) })
                    if (download == DownloadState.DONE) DropdownMenuItem(text = { Text("Удалить загрузку") }, onClick = { menu = false; onDelete() })
                    if (download == DownloadState.RUNNING) DropdownMenuItem(text = { Text("Остановить загрузку") }, onClick = { menu = false; onCancel() })
                    if (onOpenPodcast != null) DropdownMenuItem(text = { Text("Открыть подкаст") }, onClick = { menu = false; onOpenPodcast() })
                }
            }
        }
    }
}

@Composable fun EmptyNote(title: String, text: String, icon: ImageVector, action: (@Composable () -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp).clip(RoundedCornerShape(20.dp)).background(Panel).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, tint = Accent, modifier = Modifier.size(30.dp))
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Muted)
        action?.let { Spacer(Modifier.height(4.dp)); it() }
    }
}

fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f ГБ".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "${bytes shr 20} МБ"
    else -> "${(bytes shr 10).coerceAtLeast(0)} КБ"
}
