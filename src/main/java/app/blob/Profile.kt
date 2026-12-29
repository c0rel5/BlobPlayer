package app.blob

import android.content.Intent
import android.net.Uri
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import java.time.LocalDate
import kotlin.math.*

private val days = listOf("понедельник", "вторник", "среда", "четверг", "пятница", "суббота", "воскресенье")

@Composable
private fun Liquid(value: String, name: String, level: Float, color: Color, waves: Int, m: Modifier) {
    val phase by rememberInfiniteTransition(label = "l").animateFloat(0f, 6.283f,
        infiniteRepeatable(tween(3000, easing = LinearEasing)), label = "p")
    val fill by animateFloatAsState(level.coerceIn(.15f, .85f), tween(1200), label = "f")
    Column(m, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(Blob(waves, .09f)).background(Color(0xFF1F1F21)), Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val y = size.height * (1 - fill)
                val path = Path().apply {
                    moveTo(0f, size.height)
                    for (i in 0..30) lineTo(size.width * i / 30, y + sin(i / 5f + phase) * 4.dp.toPx())
                    lineTo(size.width, size.height); close()
                }
                drawPath(path, color)
            }
            Label(value, 26, bold = true)
        }
        Label(name, 13, Color.LightGray, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun Title(t: String) = androidx.compose.material3.Text(t, Modifier.padding(top = 28.dp, bottom = 12.dp),
    Color.White, 26.sp, fontWeight = FontWeight.Bold, lineHeight = 32.sp)

@Composable
fun ProfilePage(tracks: List<Track>, play: (List<Track>) -> Unit, close: () -> Unit) {
    BackHandler(onBack = close)
    val c = LocalContext.current
    val prefs = remember { c.getSharedPreferences("me", 0) }
    var name by remember { mutableStateOf(prefs.getString("name", "Corei5")!!) }
    var avatar by remember { mutableStateOf(prefs.getString("avatar", null)) }
    var editing by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) {
            c.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            avatar = u.toString(); prefs.edit().putString("avatar", avatar).apply()
        }
    }
    val image = remember(avatar) {
        runCatching {
            c.contentResolver.openInputStream(Uri.parse(avatar))!!.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 4 })!!.asImageBitmap()
            }
        }.getOrNull()
    }
    val log = remember { Stats.all(c) }
    val byUri = remember(tracks) { tracks.associateBy { it.uri.toString() } }
    val total = log.sumOf { it.ms }
    val week = (1..7).map { d -> log.filter { it.day.dayOfWeek.value == d }.sumOf { it.ms } }
    val best = week.indices.maxByOrNull { week[it] }!!
    val dates = log.map { it.day }.toSortedSet()
    var run = 0; var longest = 0; var last: LocalDate? = null
    dates.forEach { run = if (last?.plusDays(1) == it) run + 1 else 1; last = it; longest = max(longest, run) }
    val current = if (last != null && !last!!.isBefore(LocalDate.now().minusDays(1))) run else 0
    val artists = log.groupBy { byUri[it.uri]?.artist }.filterKeys { it != null }
        .map { (a, l) -> Triple(a!!, l.sumOf { it.ms }, byUri.getValue(l[0].uri)) }.sortedByDescending { it.second }
    var half = 0L
    val top = artists.takeWhile { val take = half * 2 < total; half += it.second; take }
    val repeats = log.groupBy { it.uri }.mapNotNull { (u, l) -> byUri[u]?.let { it to l.sumOf { e -> e.plays } } }
        .filter { it.second > 0 }.sortedByDescending { it.second }.take(5)
    val year = LocalDate.now().year

    Column(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { } }
        .systemBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row {
            Btn(Icons.Rounded.ArrowBack, Modifier.size(50.dp), onClick = close)
            Spacer(Modifier.weight(1f))
            Btn(if (editing) Icons.Rounded.Check else Icons.Rounded.Edit, Modifier.size(50.dp)) {
                editing = !editing; prefs.edit().putString("name", name).apply()
            }
        }
        val spin by rememberInfiniteTransition(label = "o").animateFloat(0f, 6.283f,
            infiniteRepeatable(tween(60000, easing = LinearEasing)), label = "a")
        Box(Modifier.align(Alignment.CenterHorizontally).size(300.dp), Alignment.Center) {
            Box(Modifier.size(160.dp).clip(CircleShape).background(Plum).bouncy { pick.launch(arrayOf("image/*")) }, Alignment.Center) {
                if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Label(name.take(1).uppercase(), 64, bold = true)
            }
            days.forEachIndexed { i, d ->
                val a = i * 6.283f / 7 - 1.57f + spin
                val s = 30 + 34 * (week[i].toFloat() / week[best].coerceAtLeast(1))
                Box(Modifier.offset((cos(a) * 122).dp, (sin(a) * 122).dp).size(s.dp).clip(CircleShape)
                    .background(if (i == best && total > 0) Accent else Color(0xFF475569)), Alignment.Center) {
                    Label(d.take(1).uppercase(), 13, if (i == best && total > 0) Color.Black else Color.White, true)
                }
            }
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (editing) BasicTextField(name, { name = it }, singleLine = true, cursorBrush = SolidColor(Accent),
                textStyle = TextStyle(Color.White, 36.sp, FontWeight.Bold, textAlign = TextAlign.Center))
            else Label(name, 40, bold = true)
            if (total > 0) {
                Label("Ваш день: ${days[best]}", 20, Accent, true)
                Label("${week[best] / 60000} мин, ${week[best] * 100 / total} % прослушивания", 14, Color.Gray)
            } else Label("Включи музыку, и тут появится статистика", 14, Color.Gray)
        }
        Title("За всё время")
        val cells = listOf(
            Triple("%.1f ч".format(total / 3600000f), "Время", total / 36000000f),
            Triple("${log.filter { it.plays > 0 }.map { it.uri }.distinct().size}", "Песни", repeats.size / 5f),
            Triple("${artists.size}", "Исполнители", artists.size / 25f),
            Triple("${dates.size}", "Дни", dates.size / 30f),
            Triple("$current", "Серия", current / 7f), Triple("$longest", "Лучшая серия", longest / 14f))
        cells.chunked(3).forEachIndexed { r, row ->
            Row(Modifier.padding(bottom = 14.dp), Arrangement.spacedBy(10.dp)) {
                row.forEachIndexed { i, (v, n, level) ->
                    Liquid(v, n, level, listOf(Color(0xFF19477E), Plum, Color(0xFF3D4656))[(i + r) % 3], 8 - (i + r * 2) % 4, Modifier.weight(1f))
                }
            }
        }
        if (top.isNotEmpty()) {
            Title("Половина прослушиваний: исполнителей ${top.size}")
            top.take(6).chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
                    row.forEachIndexed { i, a -> Art(a.third.uri, Modifier.size((150 - i * 24).dp).clip(Blob(6 + i * 2, .1f))) }
                }
            }
            Label(top[0].first, 20, bold = true)
            Label("${top[0].second / 60000} мин, ${top[0].second * 100 / total.coerceAtLeast(1)} %", 14, Color.Gray)
        }
        if (repeats.isNotEmpty()) {
            Title("Песни, к которым ты возвращаешься")
            Btn(Icons.Rounded.PlayArrow, Modifier.size(56.dp), Accent, Color.Black) { play(repeats.map { it.first }) }
            Column(Modifier.padding(top = 8.dp).clip(RoundedCornerShape(30.dp)), Arrangement.spacedBy(3.dp)) {
                repeats.forEach { (t, n) ->
                    val part by animateFloatAsState(n.toFloat() / repeats[0].second * .76f, tween(900), label = "bar")
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Card).drawBehind {
                        drawRoundRect(Color(0xFF323A48), size = Size(size.width * part, size.height),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(26.dp.toPx()))
                    }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Art(t.uri, Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)))
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { Label(t.title, 16, bold = true); Label(t.artist, 13, Color.Gray) }
                        Label("$n раз", 14, Color.LightGray)
                    }
                }
            }
        }
        Column(Modifier.padding(top = 24.dp).fillMaxWidth().clip(RoundedCornerShape(36.dp)).background(Card).padding(20.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                tracks.distinctBy { it.album }.take(10).forEach { Art(it.uri, Modifier.size(70.dp).clip(RoundedCornerShape(18.dp))) }
            }
            Label("Ваша медиатека", 20, bold = true, modifier = Modifier.padding(top = 14.dp))
            Label("Песен: ${tracks.size}, альбомов: ${tracks.map { it.album }.distinct().size}", 14, Color.Gray)
        }
        Row(Modifier.padding(top = 8.dp, bottom = 40.dp), Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f).height(180.dp).clip(RoundedCornerShape(36.dp)).background(Card).padding(18.dp)) {
                val months = (11 downTo 0).map { val m = LocalDate.now().minusMonths(it.toLong())
                    log.filter { e -> e.day.year == m.year && e.day.month == m.month }.sumOf { e -> e.ms } }
                Canvas(Modifier.weight(1f).fillMaxWidth()) {
                    months.forEachIndexed { i, v ->
                        val x = size.width * (i + .5f) / 12
                        val h = size.height * .9f * v / months.max().coerceAtLeast(1)
                        drawLine(if (i == 11) Accent else Color(0xFF475569), Offset(x, size.height - 8), Offset(x, size.height - 8 - h),
                            7.dp.toPx(), StrokeCap.Round)
                    }
                }
                Label("Статистика", 15, bold = true); Label("За 12 месяцев", 13, Color.Gray)
            }
            Column(Modifier.weight(1f).height(180.dp).clip(RoundedCornerShape(36.dp)).background(Plum).padding(18.dp), Arrangement.SpaceBetween) {
                Label("$year", 52, Accent, true)
                Column {
                    Label("Rewind", 20, bold = true)
                    Label("${log.filter { it.day.year == year }.sumOf { it.ms } / 60000} мин за год", 13, Color.LightGray)
                }
            }
        }
    }
}
