package app.blob

import android.content.Context
import android.media.audiofx.Equalizer
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import dev.chrisbanes.haze.*
import java.time.LocalTime
import kotlin.math.*
import kotlinx.coroutines.launch

object Prefs {
    var snow by mutableStateOf(true)
    var hideBar by mutableStateOf(false)
    var grid by mutableStateOf(false)
    var fullCover by mutableStateOf(false)
    var lyrics by mutableStateOf(true)
    var dynamic by mutableStateOf(true)
    var blur by mutableStateOf(true)
    var tintButtons by mutableStateOf(true)
    var ui by mutableFloatStateOf(1f)
    var cover by mutableFloatStateOf(.88f)
    /** выбранные расширения в медиатеке, пусто = все */
    var formats by mutableStateOf(emptySet<String>())

    fun load(c: Context) = c.getSharedPreferences("p", 0).run {
        snow = getBoolean("snow", true); hideBar = getBoolean("bar", false); grid = getBoolean("grid", false); fullCover = getBoolean("full", false)
        lyrics = getBoolean("lyrics", true); dynamic = getBoolean("dyn", true)
        blur = getBoolean("blur", true); tintButtons = getBoolean("tintBtn", true)
        ui = getFloat("ui", 1f); cover = getFloat("cover", .88f)
        formats = getStringSet("formats", emptySet())!!.toSet()
    }

    fun save(c: Context) = c.getSharedPreferences("p", 0).edit().putBoolean("snow", snow).putBoolean("bar", hideBar).putBoolean("grid", grid)
        .putBoolean("full", fullCover).putBoolean("lyrics", lyrics).putBoolean("dyn", dynamic)
        .putBoolean("blur", blur).putBoolean("tintBtn", tintButtons)
        .putFloat("ui", ui).putFloat("cover", cover).putStringSet("formats", formats).apply()
}

/** Эквалайзер живёт в том же процессе, что и сервис */
object Fx { var eq: Equalizer? = null }

private class Page(val name: String, val sub: String, val words: String, val wide: Boolean, val height: Int)

private val pages = listOf(
    Page("Внешний вид", "Цвета обложек, снег", "динамический цвет снег", true, 188),
    Page("Разметка", "Размер, список или сетка", "интерфейс статус-бар", false, 212),
    Page("Плеер", "Вид обложки", "карточка полноэкранный размер", false, 212),
    Page("Воспроизведение", "Скорость", "темп без пауз", true, 140),
    Page("Sound", "Эквалайзер", "звук частоты", false, 200),
    Page("Тексты песен", "lrclib.net", "lyrics караоке", false, 200),
    Page("Медиатека", "Что у тебя есть", "песни альбомы артисты", true, 140),
    Page("О программе", "Blob Player", "версия", true, 112))

private val rows = listOf(listOf(0), listOf(1, 2), listOf(3), listOf(4, 5), listOf(6), listOf(7))
private val Blue = Color(0xFF19477E)
private val Dark = Color(0xFF0A2F55)

private fun back(i: Int) = when (i) { 0 -> Blue; 7 -> Color(0xFF3A2942); else -> Card }

@Composable
fun Settings(p: Player, tracks: List<Track>, current: Track?, openProfile: () -> Unit, close: () -> Unit) {
    var open by remember { mutableIntStateOf(-1) }
    var from by remember { mutableStateOf(Rect.Zero) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var query by remember { mutableStateOf<String?>(null) }
    val bounds = remember { HashMap<Int, Rect>() }
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    val haze = remember { HazeState() }
    val glass = HazeStyle(backgroundColor = Color.Black, tint = HazeTint(Color.Black.copy(.55f)), blurRadius = 24.dp)
    val track = current ?: tracks.firstOrNull()

    fun show(i: Int) {
        from = bounds[i] ?: return
        open = i
        scope.launch { progress.snapTo(0f); progress.animateTo(1f, smooth(480)) }
    }
    fun leave() {
        if (open < 0) close() else scope.launch { progress.animateTo(0f, smooth(380)); open = -1 }
    }
    BackHandler { if (open < 0 && query != null) query = null else leave() }
    LaunchedEffect(tracks, Prefs.formats, Prefs.lyrics, Sample.seed) { Sample.load(tracks) }

    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { } }
        .onGloballyPositioned { origin = it.positionInRoot() }) {
        Column(Modifier.fillMaxSize().hazeSource(haze).background(Color.Black).graphicsLayer {
            alpha = 1f - progress.value; val k = 1f - progress.value * .05f; scaleX = k; scaleY = k
        }.verticalScroll(scroll).statusBarsPadding().navigationBarsPadding().padding(16.dp, 76.dp, 16.dp, 32.dp),
            Arrangement.spacedBy(8.dp)) {
            @Composable fun tile(i: Int, m: Modifier) = Box(m.height(pages[i].height.dp)
                .onGloballyPositioned { bounds[i] = Rect(it.positionInRoot() - origin, Size(it.size.width.toFloat(), it.size.height.toFloat())) }
                .graphicsLayer { alpha = if (open == i) 0f else 1f }
                .pressable { show(i) }.clip(RoundedCornerShape(32.dp)).background(back(i))) {
                TileBody(i, pages[i].wide, tracks, track)
            }
            val q = query
            if (q != null) BasicTextField(q, { query = it }, singleLine = true, textStyle = TextStyle(Color.White, 18.sp),
                cursorBrush = SolidColor(Accent),
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Card).padding(20.dp, 16.dp),
                decorationBox = { field -> if (q.isEmpty()) Label("Что настроить?", 18, Color.Gray); field() })
            if (q.isNullOrBlank()) {
                ProfileCard(tracks, openProfile)
                rows.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { row.forEach { tile(it, Modifier.weight(1f)) } }
                }
            } else {
                val found = pages.indices.filter { "${pages[it].name} ${pages[it].sub} ${pages[it].words}".contains(q.trim(), true) }
                found.forEach { i ->
                    Row(Modifier.fillMaxWidth()
                        .onGloballyPositioned { bounds[i] = Rect(it.positionInRoot() - origin, Size(it.size.width.toFloat(), it.size.height.toFloat())) }
                        .pressable { show(i) }.clip(RoundedCornerShape(24.dp)).background(back(i)).padding(22.dp, 16.dp)) {
                        Column { Label(pages[i].name, 18, bold = true); Label(pages[i].sub, 13, Color.LightGray) }
                    }
                }
                if (found.isEmpty()) Label("Ничего не нашлось", 15, Color.Gray, modifier = Modifier.padding(12.dp))
            }
        }

        if (open >= 0) SubPage(open, from, { progress.value }, p, tracks, track)

        Box(Modifier.fillMaxWidth()) {
            if (open < 0) Box(Modifier.matchParentSize().hazeEffect(haze, glass) {
                progressive = HazeProgressive.verticalGradient(startIntensity = 1f, endIntensity = 0f)
            })
            Row(Modifier.statusBarsPadding().padding(16.dp, 10.dp, 16.dp, 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Btn(Icons.Rounded.ArrowBack, Modifier.size(48.dp)) { leave() }
                AnimatedContent(open, Modifier.weight(1f).padding(horizontal = 14.dp), label = "title", transitionSpec = {
                    slideInVertically(smooth()) { it / 2 } + appear() togetherWith slideOutVertically(smooth(220)) { -it / 2 } + vanish(150) using
                        SizeTransform(clip = false) { _, _ -> smooth() }
                }) { Label(if (it < 0) "Настройки" else pages[it].name, 26, bold = true) }
                if (open < 0) Btn(if (query == null) Icons.Rounded.Search else Icons.Rounded.Close, Modifier.size(48.dp)) {
                    query = if (query == null) "" else null
                    scope.launch { scroll.animateScrollTo(0, smooth()) }
                }
            }
        }
    }
}

/** Раздел: нажатая карточка вырастает в шапку, шапка сжимается при прокрутке */
@Composable
private fun SubPage(i: Int, from: Rect, progress: () -> Float, p: Player, tracks: List<Track>, track: Track?) {
    val scroll = rememberScrollState()
    val d = LocalDensity.current
    val status = WindowInsets.statusBars.getTop(d)
    val top = status + with(d) { 74.dp.roundToPx() }
    val full = 232.dp
    val small = 156.dp
    // невидимую плитку убираем, чтобы её кнопки не ловили нажатия
    val early by remember { derivedStateOf { progress() < .5f } }

    Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black.copy(progress())) }.pointerInput(Unit) { detectTapGestures { } }) {
        Column(Modifier.fillMaxSize().padding(top = with(d) { top.toDp() }).graphicsLayer {
            val k = ((progress() - .3f) / .7f).coerceIn(0f, 1f)
            alpha = k; translationY = (1 - k) * 60.dp.toPx()
        }.verticalScroll(scroll).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = full + 14.dp, bottom = 120.dp),
            Arrangement.spacedBy(10.dp)) { Content(i, p, tracks) }

        Box(Modifier.layout { measurable, c ->
            val k = progress()
            val side = 16.dp.roundToPx()
            val height = max(small.roundToPx(), full.roundToPx() - scroll.value)
            fun mix(a: Float, b: Int) = (a + (b - a) * k).roundToInt()
            val placed = measurable.measure(Constraints.fixed(mix(from.width, c.maxWidth - side * 2).coerceAtLeast(0),
                mix(from.height, height).coerceAtLeast(0)))
            layout(c.maxWidth, c.maxHeight) { placed.place(mix(from.left, side), mix(from.top, top)) }
        }.clip(RoundedCornerShape(32.dp)).background(back(i))) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = (1 - progress() * 2).coerceIn(0f, 1f) }) {
                if (early) TileBody(i, pages[i].wide, tracks, track)
            }
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = (progress() * 2 - 1).coerceIn(0f, 1f) }.padding(14.dp), Alignment.Center) {
                Preview(i, Modifier.fillMaxHeight().width(if (i == 0) 124.dp else if (i == 1 || i == 2) 184.dp else 300.dp), tracks, track)
            }
        }
    }
}

@Composable
private fun TileBody(i: Int, wide: Boolean, tracks: List<Track>, track: Track?) {
    @Composable fun texts(m: Modifier) = Column(m) {
        Text(pages[i].name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        Text(pages[i].sub, color = Color.White.copy(.7f), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2,
            overflow = TextOverflow.Ellipsis)
    }
    if (i == 0) AppearanceTile(track)
    else if (wide) Row(Modifier.fillMaxSize().padding(14.dp), verticalAlignment = Alignment.Bottom) {
        texts(Modifier.weight(1f).padding(start = 8.dp, bottom = 6.dp, end = 8.dp))
        Preview(i, Modifier.width(140.dp).fillMaxHeight(), tracks, track)
    } else Column(Modifier.fillMaxSize().padding(14.dp)) {
        Preview(i, Modifier.weight(1f).fillMaxWidth(), tracks, track)
        texts(Modifier.padding(start = 6.dp, top = 12.dp).height(56.dp))
    }
}

/** Живые превью из твоей музыки */
@Composable
private fun Preview(i: Int, modifier: Modifier, tracks: List<Track>, track: Track?) {
    val t by rememberInfiniteTransition(label = "pv").animateFloat(0f, 6.283f,
        infiniteRepeatable(tween(6000, easing = LinearEasing)), label = "t")
    val phone = modifier.clip(RoundedCornerShape(22.dp))
    when (i) {
        0 -> PhoneMock(track, modifier)
        1 -> Column(phone.background(Color.Black).padding(10.dp), Arrangement.SpaceEvenly) {
            repeat(4) { k ->
                val s = tracks.getOrNull(k)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Art(s?.uri, Modifier.size(22.dp).clip(RoundedCornerShape(7.dp)))
                    Column(Modifier.padding(start = 8.dp)) { Label(s?.title ?: "Песня", 9, bold = true); Label(s?.artist ?: "Артист", 8, Color.Gray) }
                }
            }
        }
        2 -> PlayerMock(track, phone, t)
        3, 4 -> Canvas(modifier) {
            val n = if (size.width > 200.dp.toPx()) 23 else 13
            val head = size.width * (.5f - .45f * cos(t))
            repeat(n) { k ->
                val x = size.width * (k + .5f) / n
                val h = size.height * (.2f + .6f * abs(sin(k * 1.7f + t) * cos(k * .6f - t)))
                drawLine(if (i == 3 && x > head) Color(0xFFDBBDE2) else Accent, Offset(x, (size.height - h) / 2),
                    Offset(x, (size.height + h) / 2), 6.dp.toPx(), StrokeCap.Round)
            }
            if (i == 3) {
                drawLine(Color.White, Offset(head, 8.dp.toPx()), Offset(head, size.height - 4.dp.toPx()), 3.dp.toPx(), StrokeCap.Round)
                drawCircle(Color.White, 5.dp.toPx(), Offset(head, 8.dp.toPx()))
            }
        }
        5 -> LyricsSample(modifier)
        6 -> Column(modifier, Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            val covers = remember(tracks) { tracks.distinctBy { it.album }.take(6) }
            repeat(2) { r ->
                Row(Modifier.weight(1f, false), Arrangement.spacedBy(6.dp)) {
                    repeat(3) { c ->
                        val k = r * 3 + c
                        Art(covers.getOrNull(k)?.uri, Modifier.weight(1f).aspectRatio(1f)
                            .clip(if (k % 2 == 0) Blob(5 + k, .08f, t / (5 + k)) else RoundedCornerShape(14.dp)))
                    }
                }
            }
        }
        else -> Canvas(modifier) { logo(size.minDimension * .9f, 1f, t / 9) }
    }
}

/** Мини-плеер в карточке: обложка плавно разворачивается в полноэкранную и обратно */
@Composable
private fun PlayerMock(track: Track?, modifier: Modifier, t: Float) {
    val k by animateFloatAsState(if (Prefs.fullCover) 1f else 0f, smooth(550), label = "full")
    val f = k.coerceIn(0f, 1f)
    BoxWithConstraints(modifier.background(lerp(Color(0xFF10233F), Color.Black, f))) {
        fun mix(a: Dp, b: Dp) = a + (b - a) * f
        // высота названия, полоски и кнопок
        val controls = 46.dp
        val room = minOf(maxHeight - 16.dp - controls, (maxWidth - 16.dp) * .72f).coerceAtLeast(24.dp)
        val art by animateDpAsState(room * Prefs.cover, smooth(), label = "art")
        val top = (maxHeight - room - controls) / 2
        val wide = mix(maxOf(art, 96.dp).coerceAtMost(maxWidth), maxWidth - 20.dp)
        Art(track?.uri, Modifier.align(Alignment.TopCenter).offset(y = mix(top + (room - art) / 2, 0.dp))
            .size(mix(art, maxWidth), mix(art, maxHeight * .72f))
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
                shape = RoundedCornerShape(12.dp.toPx() * (1 - f)); clip = true
            }.drawWithContent {
                drawContent()
                drawRect(Brush.verticalGradient(.5f to Color.Black, 1f to Color.Black.copy(1 - f)), blendMode = BlendMode.DstIn)
            })
        Column(Modifier.align(Alignment.TopCenter).offset(y = mix(top + room, maxHeight - controls - 4.dp)).width(wide),
            horizontalAlignment = Alignment.CenterHorizontally) {
            // название переезжает из центра к левому краю, как в плеере
            Box(Modifier.fillMaxWidth().padding(top = 3.dp), BiasAlignment(-f, 0f)) { MockTitle(track, Modifier) }
            MockBar(Modifier.width(mix(maxOf(art, 72.dp).coerceAtMost(wide), wide)), t)
            MockButtons()
        }
    }
}

@Composable
private fun MockTitle(track: Track?, modifier: Modifier) = Text(track?.title ?: "Нет музыки", modifier, Color.White,
    10.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)

@Composable
private fun MockBar(modifier: Modifier, t: Float) =
    Box(Modifier.padding(vertical = 4.dp).then(modifier).height(3.dp).clip(RoundedCornerShape(2.dp))
        .background(Color.White.copy(.2f))) {
        Box(Modifier.fillMaxWidth(.5f - .4f * cos(t)).fillMaxHeight().background(Accent))
    }

@Composable
private fun MockButtons() = Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(Icons.Rounded.SkipPrevious, null, Modifier.size(16.dp), Color.White)
    Box(Modifier.size(22.dp, 18.dp).clip(RoundedCornerShape(7.dp)).background(Accent), Alignment.Center) {
        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(13.dp), Dark)
    }
    Icon(Icons.Rounded.SkipNext, null, Modifier.size(16.dp), Color.White)
}

@Composable
private fun Content(i: Int, p: Player, tracks: List<Track>) {
    when (i) {
        0 -> {
            Section("Плеер")
            Group {
                Toggle(Icons.Rounded.BlurOn, "Размытый фон", "Обложка песни позади плеера", Prefs.blur) { Prefs.blur = it }
                Toggle(Icons.Rounded.ColorLens, "Кнопки под цвет обложки", "Пауза, перемотка и переключатели", Prefs.tintButtons) { Prefs.tintButtons = it }
            }
            Section("Цвет")
            Group {
                Toggle(Icons.Rounded.Palette, "Динамический цвет", "Брать цвета из обложки", Prefs.dynamic) { Prefs.dynamic = it }
                Toggle(Icons.Rounded.AcUnit, "Праздничный снег", "Лёгкий снегопад поверх приложения", Prefs.snow) { Prefs.snow = it }
            }
        }
        1 -> {
            Section("Интерфейс")
            var v by remember { mutableFloatStateOf(Prefs.ui) }
            Group {
                SliderRow("Размер интерфейса", "${(v * 100).roundToInt()} %") {
                    Slider(v, { v = it }, valueRange = .8f..1.2f, steps = 7, onValueChangeFinished = { Prefs.ui = v })
                }
                Toggle(Icons.Rounded.Fullscreen, "Скрыть статус-бар", "Свайп сверху покажет его ненадолго", Prefs.hideBar) { Prefs.hideBar = it }
            }
            Section("Медиатека")
            Segments(listOf("Список", "Сетка"), if (Prefs.grid) 1 else 0) { Prefs.grid = it == 1 }
        }
        2 -> {
            Section("Обложка")
            Group {
                Choice(Icons.Rounded.CropSquare, "Карточка", "Обложка над кнопками управления", !Prefs.fullCover) { Prefs.fullCover = false }
                Choice(Icons.Rounded.Fullscreen, "Полноэкранный", "Обложка на всю ширину", Prefs.fullCover) { Prefs.fullCover = true }
                SliderRow("Размер обложки", "${((if (Prefs.fullCover) 1f else Prefs.cover) * 100).roundToInt()} %") {
                    Slider(Prefs.cover, { Prefs.cover = it }, enabled = !Prefs.fullCover, valueRange = .6f..1f)
                }
            }
        }
        3 -> {
            var s by remember { mutableFloatStateOf(p.playbackParameters.speed) }
            fun set(x: Float) { s = x; p.setPlaybackSpeed(x) }
            Section("Скорость")
            Group { SliderRow("Темп", "%.2fx".format(s)) { Slider(s, { set(it) }, valueRange = .5f..2f) } }
            val presets = listOf(.75f, 1f, 1.25f, 1.5f)
            Segments(presets.map { "${it}x" }, presets.indexOfFirst { abs(it - s) < .01f }) { set(presets[it]) }
            Label("Треки идут без пауз", 13, Color.Gray, modifier = Modifier.padding(start = 16.dp))
        }
        4 -> { Section("Эквалайзер"); Eq() }
        5 -> {
            Section("Поиск")
            Group {
                Toggle(Icons.Rounded.FormatQuote, "Искать тексты в интернете", "Отправляются название и артист", Prefs.lyrics) { Prefs.lyrics = it }
                SettingRow(Icons.Rounded.Shuffle, "Другая песня для превью", Sample.track?.let { "${it.title} · .${it.ext}" } ?: "",
                    { Sample.seed++ }) {}
            }
        }
        6 -> {
            Section("Показывать форматы")
            FormatChips(tracks)
            Section("В телефоне")
            Group {
                Info(Icons.Rounded.MusicNote, "Песни", "${tracks.size}")
                Info(Icons.Rounded.Album, "Альбомы", "${tracks.map { it.album }.distinct().size}")
                Info(Icons.Rounded.Person, "Исполнители", "${tracks.map { it.artist }.distinct().size}")
                Info(Icons.Rounded.Schedule, "Общая длительность", "%.1f ч".format(tracks.sumOf { it.duration } / 3600000f))
            }
        }
        else -> {
            val c = LocalContext.current
            val version = remember { c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: "" }
            Group {
                Info(Icons.Rounded.Info, "Версия", version)
                SettingRow(Icons.Rounded.SystemUpdate, "Проверить обновления", Updater.status, { Updater.check(c, true) }) {}
            }
            Section("Автор")
            Author()
            Section("Соцсети")
            Socials()
            Section("Благодарность")
            Thanks()
        }
    }
}

/** Автор приложения, по нажатию открывается GitHub */
@Composable
private fun Author() {
    val links = LocalUriHandler.current
    Row(Modifier.fillMaxWidth().pressable { runCatching { links.openUri("https://github.com/c0rel5") } }
        .clip(RoundedCornerShape(28.dp)).background(Card).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.author), null, Modifier.size(60.dp).clip(RoundedCornerShape(50)),
            contentScale = ContentScale.Crop)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Label("Corei5", 20, bold = true)
            Label("github.com/c0rel5", 14, Accent)
        }
        Icon(Icons.Rounded.ChevronRight, "Открыть GitHub", Modifier.padding(end = 8.dp), Color.Gray)
    }
}

/** Соцсети автора */
@Composable
private fun Socials() {
    val links = LocalUriHandler.current
    Group {
        SettingRow(Icons.Rounded.Send, "Telegram", "@c0rei5", { runCatching { links.openUri("https://t.me/c0rei5") } }) {
            Icon(Icons.Rounded.ChevronRight, "Открыть Telegram", tint = Color.Gray)
        }
    }
}

/** Благодарность другу, рядом с ником <3 */
@Composable
private fun Thanks() {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Card).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.myavv), null, Modifier.size(60.dp).clip(RoundedCornerShape(50)),
            contentScale = ContentScale.Crop)
        Column(Modifier.padding(horizontal = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("Myavv", 20, bold = true)
                Label("<3", 20, Color.White, true, Modifier.padding(start = 8.dp))
            }
            Label("aka Simon", 14, Color.Gray)
        }
    }
}

@Composable
private fun ProfileCard(tracks: List<Track>, open: () -> Unit) {
    val c = LocalContext.current
    val status = remember(tracks) { status(Stats.all(c), tracks) }
    val pick = rememberAvatarPicker()
    Row(Modifier.fillMaxWidth().pressable(open).clip(RoundedCornerShape(50)).background(Card).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Avatar(60, Modifier.pressable(pick).clip(RoundedCornerShape(50)), RoundedCornerShape(50))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Reveal(Me.name, 20, Color.White, true)
            Reveal(status.title, 14, Accent)
        }
        Icon(Icons.Rounded.ChevronRight, "Профиль", Modifier.padding(end = 8.dp), Color.Gray)
    }
}

@Composable
private fun Section(name: String) = Label(name, 14, Accent, true, Modifier.padding(start = 16.dp, top = 10.dp))

/** Строки одной группы: крупные углы снаружи, мелкие внутри */
@Composable
private fun Group(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.clip(RoundedCornerShape(28.dp)), Arrangement.spacedBy(3.dp), content = content)

@Composable
private fun SettingRow(icon: ImageVector, name: String, hint: String, click: (() -> Unit)?, end: @Composable () -> Unit) {
    val base = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Card)
    Row((if (click != null) base.clickable(onClick = click) else base).padding(20.dp, 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Color.LightGray)
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(name, color = Color.White, fontSize = 16.sp)
            if (hint.isNotEmpty()) Text(hint, color = Color.Gray, fontSize = 13.sp, lineHeight = 17.sp)
        }
        end()
    }
}

@Composable
private fun Toggle(icon: ImageVector, name: String, hint: String, on: Boolean, set: (Boolean) -> Unit) =
    SettingRow(icon, name, hint, { set(!on) }) {
        Switch(on, set, thumbContent = { if (on) Icon(Icons.Rounded.Check, null, Modifier.size(16.dp), Accent) },
            colors = SwitchDefaults.colors(checkedThumbColor = Dark, checkedTrackColor = Accent))
    }

@Composable
private fun Choice(icon: ImageVector, name: String, hint: String, on: Boolean, click: () -> Unit) =
    SettingRow(icon, name, hint, click) {
        val k by animateFloatAsState(if (on) 1f else 0f, smooth(), label = "check")
        Icon(Icons.Rounded.CheckCircle, null, Modifier.graphicsLayer { alpha = k; scaleX = .6f + .4f * k; scaleY = .6f + .4f * k }, Accent)
    }

@Composable
private fun Info(icon: ImageVector, name: String, value: String) = SettingRow(icon, name, "", null) { Label(value, 15, Accent, true) }

@Composable
private fun SliderRow(name: String, value: String, slider: @Composable () -> Unit) =
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Card).padding(20.dp, 14.dp)) {
        Row { Label(name, 16, modifier = Modifier.weight(1f)); Label(value, 15, Accent, true) }
        slider()
    }

@Composable
private fun Segments(names: List<String>, selected: Int, select: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        names.forEachIndexed { i, name ->
            val on = selected == i
            val r by animateDpAsState(if (on) 28.dp else 10.dp, smooth(), label = "shape")
            val color by animateColorAsState(if (on) Accent else Card, smooth(), label = "color")
            Box(Modifier.weight(1f).height(56.dp).pressable { select(i) }.clip(RoundedCornerShape(r)).background(color),
                Alignment.Center) { Label(name, 15, if (on) Dark else Color.White, on) }
        }
    }
}

@Composable
private fun Eq() {
    val eq = Fx.eq
    if (eq == null) { Label("Эквалайзер недоступен на этом устройстве", color = Color.Gray); return }
    val range = eq.bandLevelRange
    Group {
        repeat(eq.numberOfBands.toInt()) { i ->
            val band = i.toShort()
            var v by remember { mutableFloatStateOf(eq.getBandLevel(band).toFloat()) }
            SliderRow("${eq.getCenterFreq(band) / 1000} Гц", "${(v / 100).toInt()} дБ") {
                Slider(v, { v = it; eq.setBandLevel(band, it.toInt().toShort()) },
                    valueRange = range[0].toFloat()..range[1].toFloat())
            }
        }
    }
}
