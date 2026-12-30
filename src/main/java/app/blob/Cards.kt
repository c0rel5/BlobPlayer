package app.blob

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val Dark = Color(0xFF0A2F55)

/** Телефончик с текущей песней */
@Composable
fun PhoneMock(track: Track?, modifier: Modifier) {
    Column(modifier.width(124.dp).clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(Color.Black)
        .padding(start = 11.dp, end = 11.dp, top = 9.dp)) {
        val hour = remember { LocalTime.now().hour }
        Label(if (hour < 5) "Доброй ночи" else if (hour < 12) "Доброе утро" else if (hour < 18) "Добрый день" else "Добрый вечер",
            11, bold = true)
        Box(Modifier.padding(top = 8.dp, bottom = 6.dp).size(102.dp)) {
            Art(track?.uri, Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)))
            Box(Modifier.align(Alignment.BottomEnd).offset(6.dp, 6.dp).size(36.dp).clip(Blob(9, .08f)).background(Color.Black)
                .padding(3.dp).clip(Blob(9, .08f)).background(Accent), Alignment.Center) {
                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp), Dark)
            }
        }
        Label(track?.title ?: "Нет музыки", 10, bold = true)
        Label(track?.artist ?: "", 9, Color.LightGray)
    }
}

@Composable
fun AppearanceTile(track: Track?) {
    Box(Modifier.fillMaxSize()) {
        PhoneMock(track, Modifier.align(Alignment.TopEnd).padding(top = 19.dp, end = 54.dp).fillMaxHeight())
        Column(Modifier.align(Alignment.BottomStart).padding(start = 19.dp, bottom = 16.dp, end = 184.dp)) {
            Text("Внешний вид", color = Color(0xFFD3E4FF), fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text(if (Prefs.dynamic) "Тёмная, цвета обложек" else "Тёмная, синие цвета", color = Color(0xFFA9C4E8),
                fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2)
        }
        // чёрное кольцо «вырезает» кнопку из карточки
        Box(Modifier.align(Alignment.BottomEnd).offset(8.dp, 8.dp).size(74.dp).clip(RoundedCornerShape(50)).background(Color.Black)
            .padding(8.dp).pressable { Prefs.dynamic = !Prefs.dynamic }.clip(RoundedCornerShape(50)).background(Accent), Alignment.Center) {
            Icon(Icons.Rounded.LightMode, "Цвета из обложек", Modifier.size(24.dp), Dark)
        }
    }
}

/** Выбранные форматы, которые реально есть в телефоне */
fun activeFormats(tracks: List<Track>): Set<String> = Prefs.formats.filter { f -> tracks.any { it.ext == f } }.toSet()

@Composable
fun FormatChips(tracks: List<Track>) {
    val counts = remember(tracks) { tracks.filter { it.ext.isNotEmpty() }.groupingBy { it.ext }.eachCount().entries.sortedByDescending { it.value } }
    val selected = activeFormats(tracks)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
        Chip("Все ${tracks.size}", selected.isEmpty()) { Prefs.formats = emptySet() }
        counts.forEach { (ext, n) ->
            Chip(".$ext $n", ext in selected) { Prefs.formats = if (ext in selected) selected - ext else selected + ext }
        }
    }
}

@Composable
private fun Chip(name: String, on: Boolean, click: () -> Unit) {
    val color by animateColorAsState(if (on) Accent else Card, smooth(), label = "chip")
    val r by animateDpAsState(if (on) 24.dp else 12.dp, smooth(), label = "chipShape")
    Box(Modifier.pressable(click).clip(RoundedCornerShape(r)).background(color).padding(18.dp, 13.dp)) {
        Label(name, 14, if (on) Dark else Color.White, true)
    }
}

/** Строки из случайной твоей песни для карточки «Тексты песен» */
object Sample {
    var track by mutableStateOf<Track?>(null)
    var lines by mutableStateOf(emptyList<String>())
    var note by mutableStateOf("Ищу текст…")
    var seed by mutableIntStateOf(0)
    private var loaded: Any? = null

    suspend fun load(tracks: List<Track>) {
        val key = listOf(tracks.size, Prefs.formats, Prefs.lyrics, seed)
        if (key == loaded) return
        lines = emptyList(); track = null
        if (!Prefs.lyrics) { note = "Поиск текстов выключен"; loaded = key; return }
        note = "Ищу текст…"
        // сначала выбранные форматы, иначе .flac, иначе всё подряд
        val wanted = activeFormats(tracks).ifEmpty { setOf("flac") }
        val pool = tracks.filter { it.ext in wanted }.ifEmpty { tracks }
        for (t in pool.shuffled().take(8)) {
            val found = withContext(Dispatchers.IO) { fetchLyrics(t) }.map { it.text.trim() }.filter { it.isNotEmpty() && it != "♪" }
            if (found.size >= 3) { track = t; lines = found; loaded = key; return }
        }
        note = "Текст не найден"
    }
}

@Composable
fun LyricsSample(modifier: Modifier) {
    val lines = Sample.lines
    Column(modifier.padding(6.dp), Arrangement.Center) {
        if (lines.isEmpty()) { Text(Sample.note, color = Color.Gray, fontSize = 15.sp, fontWeight = FontWeight.Bold); return@Column }
        val n = lines.size
        val pos by rememberInfiniteTransition(label = "ly").animateFloat(0f, n.toFloat(),
            infiniteRepeatable(tween(n * 2400, easing = LinearEasing)), label = "pos")
        val now by remember(n) { derivedStateOf { pos.toInt().coerceIn(0, n - 1) } }
        Sample.track?.let { Label("${it.title} · .${it.ext}", 11, Accent, true, Modifier.padding(bottom = 4.dp)) }
        AnimatedContent(now, label = "line", transitionSpec = {
            slideInVertically(smooth()) { it / 3 } + appear() togetherWith slideOutVertically(smooth(220)) { -it / 3 } + vanish(150) using
                SizeTransform(clip = false) { _, _ -> smooth() }
        }) { i ->
            Column {
                val line = lines.getOrElse(i) { "" }
                val done = ((pos - i) * 1.25f).coerceIn(0f, 1f) * (line.length + 3)
                Text(buildAnnotatedString {
                    line.forEachIndexed { c, ch ->
                        withStyle(SpanStyle(Color.White.copy(.3f + .7f * ((done - c) / 3f).coerceIn(0f, 1f)))) { append(ch) }
                    }
                }, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                repeat(2) { k ->
                    Label(lines.getOrElse(i + k + 1) { "" }, 14, Color.White.copy(.28f - k * .1f), true, Modifier.padding(top = 3.dp))
                }
            }
        }
    }
}
