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
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.*

private fun tint(c: Context, u: Uri): Color = runCatching {
    val one = android.graphics.Bitmap.createScaledBitmap(c.contentResolver.loadThumbnail(u, Size(100, 100), null), 1, 1, true)
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(one.getPixel(0, 0), hsv)
    Color.hsv(hsv[0], if (hsv[1] < .08f) 0f else .35f, 1f)
}.getOrDefault(Accent)

private fun info(c: Context, u: Uri): List<Pair<String, String>> {
    val out = mutableListOf<Pair<String, String>>()
    runCatching {
        c.contentResolver.query(u, arrayOf(MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) {
                out += "Альбом" to (it.getString(0) ?: "—")
                out += "Размер файла" to "%.1f MB".format(it.getLong(1) / 1048576.0)
                out += "Длительность" to time(it.getLong(2))
                out += "Файл" to (it.getString(3) ?: "—")
            }
        }
    }
    val x = MediaExtractor()
    runCatching {
        x.setDataSource(c, u, null)
        val f = x.getTrackFormat(0)
        out += "Формат" to (f.getString(MediaFormat.KEY_MIME) ?: "").substringAfter('/').uppercase()
        out += "Частота" to "${f.getInteger(MediaFormat.KEY_SAMPLE_RATE) / 1000f} kHz"
    }
    x.release()
    return out
}

private fun lyrics(t: Track): String = runCatching {
    fun e(s: String) = URLEncoder.encode(s, "UTF-8")
    val con = URL("https://lrclib.net/api/get?artist_name=${e(t.artist)}&track_name=${e(t.title)}").openConnection() as HttpURLConnection
    con.connectTimeout = 6000; con.readTimeout = 6000
    JSONObject(con.inputStream.bufferedReader().use { it.readText() }).optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
}.getOrNull() ?: "Текст не найден"

@Composable
fun Detail(p: Player, list: List<Track>, start: Int, play: (Int) -> Unit, close: () -> Unit) {
    val c = LocalContext.current
    val pager = rememberPagerState(start) { list.size }
    val t = list[pager.currentPage.coerceIn(list.indices)]
    BackHandler(onBack = close)
    val raw by produceState(Accent, t, Prefs.dynamic) {
        value = if (Prefs.dynamic) withContext(Dispatchers.IO) { tint(c, t.uri) } else Accent
    }
    val color by animateColorAsState(raw, tween(500), label = "tint")
    val facts by produceState(emptyList<Pair<String, String>>(), t) { value = withContext(Dispatchers.IO) { info(c, t.uri) } }
    val text by produceState("Ищу…", t, Prefs.lyrics) {
        value = "Ищу…"
        value = if (Prefs.lyrics) withContext(Dispatchers.IO) { lyrics(t) } else "Поиск текстов выключен"
    }
    val scroll = rememberScrollState()
    val card = lerp(Card, color, .12f)
    val wave by rememberInfiniteTransition(label = "w").animateFloat(0f, 2 * PI.toFloat(),
        infiniteRepeatable(tween(3000, easing = LinearEasing)), label = "ph")

    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { } }) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Box {
                HorizontalPager(pager, Modifier.fillMaxWidth().aspectRatio(1f).graphicsLayer {
                    translationY = scroll.value * .5f; alpha = 1f - (scroll.value / size.height).coerceIn(0f, 1f)
                }) { i -> Art(list[i].uri, Modifier.fillMaxSize().clip(RoundedCornerShape(bottomStart = 36.dp, bottomEnd = 36.dp))) }
                Box(Modifier.align(Alignment.BottomEnd).offset(y = 24.dp).padding(end = 12.dp).size(100.dp)
                    .clip(Blob()).background(Color.Black).padding(8.dp).bouncy { play(pager.currentPage) }
                    .clip(Blob()).background(color), Alignment.Center) { Icon(Icons.Rounded.PlayArrow, null, tint = Color.Black) }
            }
            Column(Modifier.padding(16.dp).padding(bottom = 60.dp), Arrangement.spacedBy(8.dp)) {
                Label(t.title, 28, bold = true); Label(t.artist, 16, color)
                Btn(Icons.Rounded.PlaylistAdd, Modifier.size(56.dp, 46.dp), card) {
                    p.addMediaItem(MediaItem.Builder().setMediaId(t.uri.toString()).build())
                }
                Label("Звук", 18, bold = true)
                Canvas(Modifier.fillMaxWidth().height(90.dp).clip(RoundedCornerShape(24.dp)).background(card)) {
                    repeat(30) { i ->
                        drawCircle(color, 3.dp.toPx(), Offset(size.width * (i + .5f) / 30, size.height / 2 + sin(i * .35f + wave) * size.height * .25f))
                    }
                }
                Label("Текст песни", 18, bold = true)
                androidx.compose.material3.Text(text, Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(card).padding(18.dp),
                    Color.White, 18.sp, lineHeight = 28.sp)
                Label("О песне", 18, bold = true)
                facts.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { (k, v) ->
                            Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(card).padding(14.dp)) {
                                Label(v); Label(k, 12, Color.Gray)
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().background(Color.Black.copy((scroll.value / 700f).coerceIn(0f, .92f)))
            .statusBarsPadding().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Btn(Icons.Rounded.ArrowBack, Modifier.size(46.dp), onClick = close)
            if (scroll.value > 600) {
                Art(t.uri, Modifier.padding(start = 10.dp).size(40.dp).clip(Blob()))
                Label(t.title, bold = true, modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
                Btn(Icons.Rounded.PlayArrow, Modifier.size(46.dp), color, Color.Black) { play(pager.currentPage) }
            }
        }
    }
}
