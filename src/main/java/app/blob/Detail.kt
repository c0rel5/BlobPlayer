package app.blob

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.MediaStore
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import kotlinx.coroutines.isActive
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.*

private fun meta(c: Context, u: Uri): String = runCatching {
    c.contentResolver.query(u, arrayOf(MediaStore.Audio.Media.ALBUM), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
}.getOrNull() ?: ""

@Composable
private fun Fact(value: String, name: String, bg: Color, m: Modifier) =
    Column(m.clip(RoundedCornerShape(12.dp)).background(bg).padding(18.dp)) { Label(value, 18, bold = true); Label(name, 13, Color.Gray) }

@Composable
fun Detail(p: Player, list: List<Track>, start: Int, modifier: Modifier, play: (Int) -> Unit, close: () -> Unit) {
    val c = LocalContext.current
    val pager = rememberPagerState(start) { list.size }
    val t = list[pager.currentPage.coerceIn(list.indices)]
    BackHandler(onBack = close)
    val raw by produceState(Accent, t, Prefs.dynamic) {
        value = if (Prefs.dynamic) withContext(Dispatchers.IO) { coverColor(c, t.uri) } else Accent
    }
    val color by animateColorAsState(raw, tween(500), label = "tint")
    val album by produceState("", t) { value = withContext(Dispatchers.IO) { meta(c, t.uri) } }
    var busy by remember { mutableStateOf(true) }
    val report by produceState<Report?>(null, t) {
        value = null; busy = true
        value = withContext(Dispatchers.IO) { analyze(c, t.uri) { isActive } }; busy = false
    }
    val text by produceState("Ищу…", t, Prefs.lyrics) {
        value = "Ищу…"
        value = if (Prefs.lyrics) withContext(Dispatchers.IO) { fetchLyrics(t).joinToString("\n") { it.text }.ifBlank { "Текст не найден" } } else "Поиск текстов выключен"
    }
    val scroll = rememberScrollState()
    val card = lerp(Color(0xFF1C1C1E), color, .1f)
    val top = WindowInsets.statusBars.getTop(LocalDensity.current)

    BoxWithConstraints(modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { } }) {
        val d = LocalDensity.current
        val w = constraints.maxWidth.toFloat()
        val range = w - top - with(d) { 70.dp.toPx() }
        fun f() = (scroll.value / range).coerceIn(0f, 1f)
        // кнопка проворачивается вместе с пальцем: и при прокрутке, и при листании песен
        val step = with(d) { 160.dp.toPx() }
        fun turn() = scroll.value / step + (pager.currentPage + pager.currentPageOffsetFraction) * (PI.toFloat() / 2)
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Box(Modifier.zIndex(1f).fillMaxWidth().aspectRatio(1f)) {
                Box(Modifier.fillMaxWidth().height(with(d) { (top + 70.dp.toPx()).toDp() })
                    .graphicsLayer { translationY = scroll.value.toFloat(); alpha = if (f() > .9f) 1f else 0f }.background(Color.Black))
                HorizontalPager(pager, flingBehavior = PagerDefaults.flingBehavior(pager, snapAnimationSpec = smooth(320)), modifier = Modifier.fillMaxSize().graphicsLayer {
                    val k = 1f - f() * (1f - 46.dp.toPx() / w)
                    transformOrigin = TransformOrigin(0f, 0f); scaleX = k; scaleY = k
                    translationX = f() * 68.dp.toPx(); translationY = scroll.value + f() * (top + 12.dp.toPx())
                    clip = true
                    shape = if (f() > .7f) Blob() else RoundedCornerShape(bottomStart = 40.dp, bottomEnd = 40.dp, topStart = (f() * 120).dp, topEnd = (f() * 120).dp)
                }) { i -> Art(list[i].uri, Modifier.fillMaxSize()) }
                Box(Modifier.size(108.dp).graphicsLayer {
                    val k = 1f - f() * .48f
                    transformOrigin = TransformOrigin(0f, 0f); scaleX = k; scaleY = k
                    translationX = w - 120.dp.toPx() + f() * 52.dp.toPx()
                    val from = w - 72.dp.toPx()
                    translationY = scroll.value + from * (1 - f()) - scroll.value * 0f + f() * (top + 8.dp.toPx())
                }.graphicsLayer { shape = Blob(turn = turn()); clip = true }.background(Color.Black).padding(8.dp)
                    .pressable { play(pager.currentPage) }.graphicsLayer { shape = Blob(turn = turn()); clip = true }.background(color),
                    Alignment.Center) { Icon(Icons.Rounded.PlayArrow, null, Modifier.size(34.dp), Color(0xFF2A1F38)) }
            }
            Column(Modifier.padding(12.dp).padding(top = 28.dp, bottom = 220.dp), Arrangement.spacedBy(4.dp)) {
                Label(t.title, 34, bold = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Label(t.artist, 18, bold = true); Label(album, 15, Color.Gray) }
                    Btn(Icons.Rounded.PlaylistAdd, Modifier.size(62.dp, 54.dp), card) {
                        p.addMediaItem(MediaItem.Builder().setMediaId(t.uri.toString()).setMediaMetadata(
                            androidx.media3.common.MediaMetadata.Builder().setTitle(t.title).setArtist(t.artist).build()).build())
                    }
                }
                Label("Звук", 22, bold = true, modifier = Modifier.padding(top = 24.dp, bottom = 8.dp))
                val r = report
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp, bottomStart = 12.dp, bottomEnd = 12.dp)).background(card).padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Label(if (r == null) "Анализ" else (if (r.bits > 0) "${r.bits}-bit, " else "") + "${r.rate / 1000f} kHz", 26, bold = true)
                            Label(if (r == null) "" else "${r.mime}, ${r.kbps} kbps", 14, Color.LightGray)
                        }
                        Box(Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(.08f)).padding(18.dp, 12.dp)) {
                            Label(if (busy) "Проверка…" else if (r == null) "Ошибка" else "Проверено", 14)
                        }
                    }
                    val grow by animateFloatAsState(if (r == null) 0f else 1f, tween(900), label = "g")
                    Canvas(Modifier.padding(top = 20.dp).fillMaxWidth().height(160.dp)) {
                        val sx = size.width / 44; val sy = size.height / 22
                        repeat(44) { x -> repeat(22) { y ->
                            val v = (r?.grid?.get(x)?.get(y) ?: 0f) * grow
                            drawCircle(lerp(color, Color.White, v * .6f).copy(.15f + v * .85f), sx * (.12f + v * .34f),
                                Offset(sx * (x + .5f), size.height - sy * (y + .5f)))
                        } }
                    }
                }
                if (r != null) {
                    Fact(if (r.clipped == 0) "Клиппинг не найден" else "Клиппинг: ${r.clipped} сэмплов", "Проверка пиков", card, Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Fact("%.1f dBFS".format(r.rms), "Средний уровень", card, Modifier.weight(1f))
                        Fact("%.1f dB".format(r.peak - r.rms), "Крест-фактор", card, Modifier.weight(1f))
                    }
                }
                Label("Текст песни", 22, bold = true, modifier = Modifier.padding(top = 24.dp, bottom = 8.dp))
                androidx.compose.material3.Text(text, Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(card).padding(22.dp),
                    Color.White, 21.sp, lineHeight = 31.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            }
        }
        Btn(Icons.Rounded.ArrowBack, Modifier.statusBarsPadding().padding(12.dp).size(48.dp), Color(0xCC222224), onClick = close)
    }
}
