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
import androidx.media3.common.Player

object Prefs {
    var snow by mutableStateOf(true)
    var grid by mutableStateOf(false)
    var fullCover by mutableStateOf(false)
    var lyrics by mutableStateOf(true)
    var dynamic by mutableStateOf(true)
    var ui by mutableFloatStateOf(1f)
    var cover by mutableFloatStateOf(.88f)

    fun load(c: Context) = c.getSharedPreferences("p", 0).run {
        snow = getBoolean("snow", true); grid = getBoolean("grid", false); fullCover = getBoolean("full", false)
        lyrics = getBoolean("lyrics", true); dynamic = getBoolean("dyn", true)
        ui = getFloat("ui", 1f); cover = getFloat("cover", .88f)
    }

    fun save(c: Context) = c.getSharedPreferences("p", 0).edit().putBoolean("snow", snow).putBoolean("grid", grid)
        .putBoolean("full", fullCover).putBoolean("lyrics", lyrics).putBoolean("dyn", dynamic)
        .putFloat("ui", ui).putFloat("cover", cover).apply()
}

/** Эквалайзер живёт в том же процессе, что и сервис */
object Fx { var eq: Equalizer? = null }

private val pages = listOf("Внешний вид" to "Цвета обложек, снег", "Разметка" to "Размер, список или сетка",
    "Плеер" to "Вид обложки", "Воспроизведение" to "Скорость", "Sound" to "Эквалайзер", "Тексты песен" to "lrclib.net")

@Composable
fun Toggle(name: String, on: Boolean, set: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Card).padding(18.dp, 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Label(name, modifier = Modifier.weight(1f)); Switch(on, set)
    }

@Composable
fun Settings(p: Player, close: () -> Unit) {
    var page by remember { mutableIntStateOf(-1) }
    BackHandler { if (page >= 0) page = -1 else close() }
    Column(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { } }
        .systemBarsPadding().padding(16.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        Btn(Icons.Rounded.ArrowBack, Modifier.size(48.dp)) { if (page >= 0) page = -1 else close() }
        AnimatedContent(page, label = "page", transitionSpec = {
            (fadeIn() + scaleIn(spring(.75f, 300f), .85f)) togetherWith fadeOut()
        }) { n ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Label(if (n < 0) "Настройки" else pages[n].first, 30, bold = true, modifier = Modifier.padding(vertical = 12.dp))
                when (n) {
                    -1 -> listOf(listOf(0), listOf(1, 2), listOf(3), listOf(4, 5)).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { i ->
                                Column(Modifier.weight(1f).height(if (row.size == 1) 130.dp else 170.dp).bouncy { page = i }
                                    .clip(RoundedCornerShape(32.dp)).background(if (i == 0) Color(0xFF19477E) else Card)
                                    .padding(20.dp), Arrangement.Bottom) {
                                    Box(Modifier.size(44.dp).clip(Blob(6 + i)).background(if (i % 2 == 0) Accent else Plum))
                                    Spacer(Modifier.weight(1f))
                                    Label(pages[i].first, 18, bold = true); Label(pages[i].second, 13, Color.LightGray)
                                }
                            }
                        }
                    }
                    0 -> { Toggle("Цвета из обложки", Prefs.dynamic) { Prefs.dynamic = it }
                        Toggle("Праздничный снег", Prefs.snow) { Prefs.snow = it } }
                    1 -> { Toggle("Медиатека сеткой", Prefs.grid) { Prefs.grid = it }
                        Label("Размер интерфейса ${(Prefs.ui * 100).toInt()}%")
                        var v by remember { mutableFloatStateOf(Prefs.ui) }
                        Slider(v, { v = it }, valueRange = .8f..1.2f, onValueChangeFinished = { Prefs.ui = v }) }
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
