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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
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
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Card).pressable { set(!on) }.padding(22.dp, 14.dp),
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

@Composable
fun Settings(p: Player, tracks: List<Track>, openProfile: () -> Unit, close: () -> Unit) {
    var page by remember { mutableIntStateOf(-1) }
    val mainScroll = rememberScrollState()
    BackHandler { if (page >= 0) page = -1 else close() }
    Column(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { } }.systemBarsPadding()) {
        Row(Modifier.padding(16.dp, 12.dp, 16.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Btn(Icons.Rounded.ArrowBack, Modifier.size(52.dp)) { if (page >= 0) page = -1 else close() }
            AnimatedContent(page, Modifier.weight(1f).padding(start = 14.dp), label = "header", transitionSpec = {
                slideInVertically(smooth()) { it / 2 } + appear() togetherWith slideOutVertically(smooth(200)) { -it / 2 } + vanish(150) using
                    SizeTransform(clip = false) { _, _ -> smooth() }
            }) { Label(if (it < 0) "Настройки" else pages[it].first, 28, bold = true) }
        }
        AnimatedContent(page, Modifier.weight(1f).fillMaxWidth(), label = "page", transitionSpec = {
            val dir = if (targetState > initialState) 1 else -1
            slideInHorizontally(smooth()) { dir * it / 8 } + appear(300) togetherWith
                slideOutHorizontally(smooth(220)) { -dir * it / 8 } + vanish(150) using SizeTransform(clip = false) { _, _ -> smooth() }
        }) { n ->
            // у каждой страницы своя прокрутка, главная помнит позицию
            val scroll = if (n < 0) mainScroll else rememberScrollState()
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp, 8.dp, 16.dp, 24.dp), Arrangement.spacedBy(8.dp)) {
                if (n >= 0) Tile(n, true, Modifier.fillMaxWidth())
                when (n) {
                    -1 -> {
                        ProfileCard(tracks, openProfile)
                        listOf(listOf(0), listOf(1, 2), listOf(3), listOf(4, 5)).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { i -> Tile(i, row.size == 1, Modifier.weight(1f).pressable { page = i }) }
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
                                val r by animateDpAsState(if (on) 40.dp else 12.dp, smooth(), label = "seg")
                                Box(Modifier.weight(1f).height(60.dp).pressable { Prefs.grid = g }.clip(RoundedCornerShape(r))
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

@Composable
private fun ProfileCard(tracks: List<Track>, open: () -> Unit) {
    val c = LocalContext.current
    val status = remember(tracks) { status(Stats.all(c), tracks) }
    val pick = rememberAvatarPicker()
    Row(Modifier.fillMaxWidth().pressable(open).clip(RoundedCornerShape(32.dp)).background(Card).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.pressable(pick)) {
            Avatar(68, Modifier, Blob())
            Box(Modifier.align(Alignment.BottomEnd).size(24.dp).clip(RoundedCornerShape(50)).background(Plum), Alignment.Center) {
                Icon(Icons.Rounded.PhotoCamera, "Выбрать из галереи", Modifier.size(14.dp), Color.White)
            }
        }
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Reveal(Me.name, 22, Color.White, true)
            Reveal(status.title, 15, Accent, true)
            Text(status.reason, color = Color.Gray, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Карточка раздела: превью и подписи занимают свои места и не накладываются */
@Composable
private fun Tile(i: Int, wide: Boolean, modifier: Modifier) {
    val shape = modifier.clip(RoundedCornerShape(28.dp)).background(if (i == 0) Color(0xFF19477E) else Card)
    @Composable fun texts(m: Modifier) = Column(m) {
        Text(pages[i].first, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        Text(pages[i].second, color = Color.White.copy(.7f), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2,
            minLines = if (wide) 1 else 2, overflow = TextOverflow.Ellipsis)
    }
    if (wide) Row(shape.height(148.dp).padding(14.dp), verticalAlignment = Alignment.Bottom) {
        texts(Modifier.weight(1f).padding(start = 6.dp, bottom = 4.dp, end = 8.dp))
        Preview(i, Modifier.width(128.dp).fillMaxHeight())
    } else Column(shape.height(212.dp).padding(14.dp)) {
        Preview(i, Modifier.weight(1f).fillMaxWidth())
        texts(Modifier.padding(start = 4.dp, top = 12.dp))
    }
}

/** Живые превью внутри плиток; все циклы замкнуты без рывков */
@Composable
private fun Preview(i: Int, modifier: Modifier) {
    val t by rememberInfiniteTransition(label = "pv").animateFloat(0f, 6.283f,
        infiniteRepeatable(tween(5000, easing = LinearEasing)), label = "t")
    val panel = modifier.clip(RoundedCornerShape(18.dp)).background(if (i == 2) Color(0xFF10233F) else Color.Black).padding(10.dp)
    when (i) {
        0, 2 -> Column(panel, horizontalAlignment = Alignment.CenterHorizontally) {
            if (i == 0) Label("Добрый вечер", 11, bold = true, modifier = Modifier.padding(bottom = 6.dp))
            Box(Modifier.weight(1f).aspectRatio(1f, true).clip(RoundedCornerShape(14.dp)).background(Color(0xFF28303F)), Alignment.Center) {
                Box(Modifier.fillMaxSize(.72f).clip(Blob(9, .07f, t / 9)).background(Accent))
                Box(Modifier.align(Alignment.BottomStart).padding(6.dp).size(20.dp).clip(RoundedCornerShape(50)).background(Plum))
            }
            if (i == 2) Box(Modifier.padding(top = 8.dp).size(56.dp, 6.dp).clip(RoundedCornerShape(3.dp)).background(Accent))
        }
        1 -> Column(panel, Arrangement.SpaceEvenly) {
            listOf(Plum, Accent, Color(0xFF28303F)).forEach { c ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).background(c))
                    Box(Modifier.padding(start = 10.dp).weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color.Gray))
                }
            }
        }
        3, 4 -> Canvas(panel) {
            val n = 11
            val head = .5f - .5f * kotlin.math.cos(t)
            repeat(n) { k ->
                val x = size.width * (k + .5f) / n
                val h = size.height * (.25f + .65f * kotlin.math.abs(kotlin.math.sin(k * 1.7f + t)))
                drawLine(if (i == 3 && x > size.width * head) Color(0xFFDBBDE2) else Accent, Offset(x, (size.height - h) / 2),
                    Offset(x, (size.height + h) / 2), 6.dp.toPx(), StrokeCap.Round)
            }
            if (i == 3) drawLine(Color.White, Offset(size.width * head, 0f), Offset(size.width * head, size.height), 3.dp.toPx(), StrokeCap.Round)
        }
        else -> Column(panel, Arrangement.SpaceEvenly) {
            listOf("Свет в окне", "гаснет не спеша", "а музыка играет").forEachIndexed { k, s ->
                val glow = (kotlin.math.cos(t - k * 2.094f) * .5f + .5f)
                Label(s, 15, Color.White.copy(.25f + .75f * glow * glow), true)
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
