package app.blob

import android.content.Context
import android.media.audiofx.Equalizer
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.*
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.media3.common.Player

object Prefs {
    var snow by mutableStateOf(true)
    var hideBar by mutableStateOf(false)
    var grid by mutableStateOf(false)
    var fullCover by mutableStateOf(false)
    var lyrics by mutableStateOf(true)
    var dynamic by mutableStateOf(true)
    var ui by mutableFloatStateOf(1f)
    var cover by mutableFloatStateOf(.88f)

    fun load(c: Context) = c.getSharedPreferences("p", 0).run {
        snow = getBoolean("snow", true); hideBar = getBoolean("bar", false); grid = getBoolean("grid", false); fullCover = getBoolean("full", false)
        lyrics = getBoolean("lyrics", true); dynamic = getBoolean("dyn", true)
        ui = getFloat("ui", 1f); cover = getFloat("cover", .88f)
    }

    fun save(c: Context) = c.getSharedPreferences("p", 0).edit().putBoolean("snow", snow).putBoolean("bar", hideBar).putBoolean("grid", grid)
        .putBoolean("full", fullCover).putBoolean("lyrics", lyrics).putBoolean("dyn", dynamic)
        .putFloat("ui", ui).putFloat("cover", cover).apply()
}

/** Эквалайзер живёт в том же процессе, что и сервис */
object Fx { var eq: Equalizer? = null }

private val pages = listOf("Внешний вид" to "Цвета обложек, снег", "Разметка" to "Размер, список или сетка",
    "Плеер" to "Вид обложки", "Воспроизведение" to "Скорость", "Sound" to "Эквалайзер", "Тексты песен" to "lrclib.net")

@Composable
fun Toggle(name: String, on: Boolean, hint: String = "", set: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Card).bouncy { set(!on) }.padding(22.dp, 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Label(name, 17)
            if (hint.isNotEmpty()) Text(hint, color = Color.Gray, fontSize = 13.sp)
        }
        Switch(on, set, thumbContent = { if (on) Icon(Icons.Rounded.Check, null, Modifier.size(16.dp), Accent) },
            colors = SwitchDefaults.colors(checkedThumbColor = Color(0xFF0A2F55), checkedTrackColor = Accent))
    }

@Composable
private fun Section(name: String) = Label(name, 16, Accent, true, Modifier.padding(start = 20.dp, top = 20.dp, bottom = 4.dp))

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Settings(p: Player, close: () -> Unit) {
    var page by remember { mutableIntStateOf(-1) }
    BackHandler { if (page >= 0) page = -1 else close() }
    SharedTransitionLayout { Column(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { } }
        .systemBarsPadding().padding(16.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Btn(Icons.Rounded.ArrowBack, Modifier.size(52.dp)) { if (page >= 0) page = -1 else close() }
            Label(if (page < 0) "Настройки" else pages[page].first, 28, bold = true, modifier = Modifier.padding(start = 14.dp))
        }
        AnimatedContent(page, label = "page", transitionSpec = { fadeIn(tween(350)) togetherWith fadeOut(tween(200)) }) { n ->
            @Composable fun tile(i: Int, m: Modifier) = Box(m.sharedBounds(rememberSharedContentState(i), this@AnimatedContent,
                boundsTransform = BoundsTransform { _, _ -> spring(.75f, 260f) })
                .clip(RoundedCornerShape(36.dp)).background(if (i == 0) Color(0xFF19477E) else Card)) {
                Preview(i)
                Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
                    Label(pages[i].first, 19, bold = true); Label(pages[i].second, 13, Color.LightGray)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (n >= 0) tile(n, Modifier.fillMaxWidth().height(260.dp))
                when (n) {
                    -1 -> {
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(60.dp)).background(Card).padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(56.dp).clip(Blob()).background(Accent), Alignment.Center) { Label("C5", 18, Color.Black, true) }
                            Column(Modifier.padding(start = 16.dp)) { Label("Corei5", 22, bold = true); Label("Lossless purist", 14, Color.LightGray) }
                        }
                        listOf(listOf(0), listOf(1, 2), listOf(3), listOf(4, 5)).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { i -> tile(i, Modifier.weight(1f).height(if (row.size == 1) 170.dp else 210.dp).bouncy { page = i }) }
                            }
                        }
                    }
                    0 -> { Section("Цвет")
                        Toggle("Динамический цвет", Prefs.dynamic, "Брать цвета из обложки") { Prefs.dynamic = it } }
                    1 -> { var v by remember { mutableFloatStateOf(Prefs.ui) }
                        Column(Modifier.clip(RoundedCornerShape(28.dp)).background(Card).padding(22.dp)) {
                            Row { Label("Размер интерфейса", 17, modifier = Modifier.weight(1f)); Label("${(v * 100).toInt()} %", 17, Accent) }
                            Slider(v, { v = it }, valueRange = .8f..1.2f, steps = 7, onValueChangeFinished = { Prefs.ui = v })
                        }
                        Toggle("Скрыть статус-бар", Prefs.hideBar, "Свайп сверху покажет его ненадолго") { Prefs.hideBar = it }
                        Toggle("Праздничный снег", Prefs.snow, "Лёгкий снегопад поверх приложения") { Prefs.snow = it }
                        Section("Медиатека")
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf("Список" to false, "Сетка" to true).forEach { (name, g) ->
                                val on = Prefs.grid == g
                                val r by animateDpAsState(if (on) 40.dp else 12.dp, label = "seg")
                                Box(Modifier.weight(1f).height(60.dp).bouncy { Prefs.grid = g }.clip(RoundedCornerShape(r))
                                    .background(if (on) Accent else Card), Alignment.Center) { Label(name, 16, if (on) Color(0xFF0A2F55) else Color.White) }
                            }
                        } }
                    2 -> { Toggle("Обложка на весь верх", Prefs.fullCover) { Prefs.fullCover = it }
                        Label("Размер карточки"); Slider(Prefs.cover, { Prefs.cover = it }, valueRange = .6f..1f) }
                    3 -> { var s by remember { mutableFloatStateOf(p.playbackParameters.speed) }
                        Label("Скорость %.2fx".format(s))
                        Slider(s, { s = it; p.setPlaybackSpeed(it) }, valueRange = .5f..2f)
                        Label("Треки идут без пауз", 13, Color.Gray) }
                    4 -> Eq()
                    5 -> { Toggle("Искать тексты в интернете", Prefs.lyrics) { Prefs.lyrics = it }
                        Label("Отправляются название и артист", 13, Color.Gray) }
                }
            }
        }
    }
    }
}

/** Живые превью внутри плиток */
@Composable
private fun BoxScope.Preview(i: Int) {
    val t by rememberInfiniteTransition(label = "pv").animateFloat(0f, 6.283f,
        infiniteRepeatable(tween(4000, easing = LinearEasing)), label = "t")
    when (i) {
        0, 2 -> Column(Modifier.align(Alignment.TopEnd).padding(top = 16.dp, end = 18.dp).width(if (i == 0) 120.dp else 100.dp)
            .height(150.dp).clip(RoundedCornerShape(22.dp)).background(if (i == 0) Color.Black else Color(0xFF10233F)).padding(10.dp)) {
            if (i == 0) Label("Добрый вечер", 11, bold = true)
            Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(90.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFF28303F)), Alignment.Center) {
                Box(Modifier.size(70.dp).clip(Blob(9, .07f, t / 4)).background(Accent))
                Box(Modifier.align(Alignment.BottomStart).padding(8.dp).size(30.dp).clip(RoundedCornerShape(50)).background(Plum))
            }
        }
        1 -> Column(Modifier.align(Alignment.TopCenter).padding(14.dp).clip(RoundedCornerShape(18.dp)).background(Color.Black)
            .padding(10.dp), Arrangement.spacedBy(6.dp)) {
            listOf(Plum, Accent, Color(0xFF28303F)).forEach { c ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(24.dp).clip(RoundedCornerShape(7.dp)).background(c))
                    Box(Modifier.padding(start = 8.dp).size(64.dp, 6.dp).clip(RoundedCornerShape(3.dp)).background(Color.Gray))
                }
            }
        }
        3, 4 -> Canvas(Modifier.align(Alignment.TopEnd).padding(16.dp).fillMaxWidth(if (i == 3) .5f else 1f).height(if (i == 3) 130.dp else 110.dp)) {
            val n = 13
            repeat(n) { k ->
                val x = size.width * (k + .5f) / n
                val h = size.height * (.3f + .6f * kotlin.math.abs(kotlin.math.sin(k * 1.7f + t)))
                drawLine(if (i == 3 && k > 6) Color(0xFFDBBDE2) else Accent, Offset(x, (size.height - h) / 2),
                    Offset(x, (size.height + h) / 2), 8.dp.toPx(), StrokeCap.Round)
            }
            if (i == 3) {
                val x = size.width * (t / 6.283f)
                drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 3.dp.toPx(), StrokeCap.Round)
                drawCircle(Color.White, 6.dp.toPx(), Offset(x, 0f))
            }
        }
        else -> Column(Modifier.padding(18.dp), Arrangement.spacedBy(8.dp)) {
            listOf("Свет в окне", "гаснет не спеша", "а музыка играет").forEachIndexed { k, s ->
                Label(s, 17, Color.White.copy(if ((t / 2.1f).toInt() == k) 1f else .3f), true)
            }
        }
    }
}

@Composable
private fun Eq() {
    val eq = Fx.eq
    if (eq == null) { Label("Эквалайзер недоступен на этом устройстве", color = Color.Gray); return }
    val range = eq.bandLevelRange
    repeat(eq.numberOfBands.toInt()) { i ->
        val band = i.toShort()
        var v by remember { mutableFloatStateOf(eq.getBandLevel(band).toFloat()) }
        Label("${eq.getCenterFreq(band) / 1000} Гц: ${(v / 100).toInt()} дБ", 13)
        Slider(v, { v = it; eq.setBandLevel(band, it.toInt().toShort()) },
            valueRange = range[0].toFloat()..range[1].toFloat())
    }
}
