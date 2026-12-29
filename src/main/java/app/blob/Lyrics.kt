package app.blob

import android.os.Build
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.*
import androidx.media3.common.Player
import kotlinx.coroutines.*
import org.json.JSONArray
import java.net.URL
import java.net.URLEncoder

data class Line(val at: Long, val text: String)

private val cyr = Regex("[а-яА-ЯёЁ]")

/** Синхронный текст; для русских песен берём кириллицу, а не транслит */
fun fetchLyrics(t: Track): List<Line> = runCatching {
    fun e(s: String) = URLEncoder.encode(s, "UTF-8")
    val con = URL("https://lrclib.net/api/search?track_name=${e(t.title)}&artist_name=${e(t.artist)}").openConnection()
    con.connectTimeout = 6000; con.readTimeout = 6000
    val a = JSONArray(con.getInputStream().bufferedReader().use { it.readText() })
    val russian = cyr.containsMatchIn(t.title + t.artist)
    val best = (0 until a.length()).map { a.getJSONObject(it) }.maxByOrNull {
        val s = if (it.isNull("syncedLyrics")) "" else it.getString("syncedLyrics")
        (if (russian && cyr.containsMatchIn(s + it.optString("plainLyrics"))) 2 else 0) + (if (s.isNotBlank()) 1 else 0)
    } ?: return emptyList()
    val tag = Regex("""\[(\d+):(\d+(?:\.\d+)?)]\s*(.*)""")
    if (!best.isNull("syncedLyrics")) best.getString("syncedLyrics").lines().mapNotNull { l ->
        tag.find(l)?.destructured?.let { (m, s, text) -> Line(m.toLong() * 60000 + (s.toFloat() * 1000).toLong(), text.ifBlank { "♪" }) }
    } else if (!best.isNull("plainLyrics")) best.getString("plainLyrics").lines().map { Line(-1, it) }
    else emptyList()
}.getOrDefault(emptyList())

@Composable
fun LyricsView(p: Player, t: Track, modifier: Modifier) {
    val lines by produceState<List<Line>?>(null, t) {
        value = null
        value = if (Prefs.lyrics) withContext(Dispatchers.IO) { fetchLyrics(t) } else emptyList()
    }
    var pos by remember { mutableLongStateOf(0) }
    LaunchedEffect(t) { while (true) { withFrameMillis { }; pos = p.currentPosition } }
    val list = lines
    if (list.isNullOrEmpty()) { Box(modifier) { Label(if (list == null) "Ищу текст…" else "Текст не найден", 24, Color.Gray) }; return }
    val synced = list[0].at >= 0
    val now = if (synced) list.indexOfLast { it.at <= pos }.coerceAtLeast(0) else -1
    val state = rememberLazyListState()
    LaunchedEffect(now) {
        if (now < 0) return@LaunchedEffect
        val item = state.layoutInfo.visibleItemsInfo.find { it.index == now }
        if (item != null) state.animateScrollBy(item.offset - 160f, smooth(500)) else state.scrollToItem(now, -160)
    }
    LazyColumn(modifier, state, PaddingValues(vertical = 40.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        itemsIndexed(list) { i, line ->
            val active = i == now || !synced
            val scale by animateFloatAsState(if (active) 1f else .92f, smooth(), label = "s")
            val soft by animateDpAsState(if (active) 0.dp else (kotlin.math.abs(i - now).coerceAtMost(4)).dp, smooth(), label = "b")
            val end = list.getOrNull(i + 1)?.at ?: (line.at + 4000)
            val done = if (!synced) line.text.length else if (i != now) 0
            else (line.text.length * ((pos - line.at) / ((end - line.at) * .9f))).toInt().coerceIn(0, line.text.length)
            Text(buildAnnotatedString {
                withStyle(SpanStyle(Color.White)) { append(line.text.take(done)) }
                withStyle(SpanStyle(Color.White.copy(.3f))) { append(line.text.drop(done)) }
            }, Modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale; transformOrigin = TransformOrigin(0f, .5f) }
                .then(if (Build.VERSION.SDK_INT >= 31 && soft > 0.dp) Modifier.blur(soft, androidx.compose.ui.draw.BlurredEdgeTreatment.Unbounded) else Modifier)
                .pressable { if (synced) p.seekTo(line.at) },
                fontSize = 30.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold)
        }
    }
}
