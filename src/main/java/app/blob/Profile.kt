package app.blob

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.vector.ImageVector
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
private fun Title(t: String) = androidx.compose.material3.Text(t, Modifier.padding(start = 6.dp, top = 24.dp, bottom = 12.dp),
    Color.White, 22.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp)

/** Блоки профиля выезжают по очереди */
private fun Modifier.enter(order: Int) = composed {
    val k = remember { Animatable(0f) }
    LaunchedEffect(Unit) { k.animateTo(1f, smooth(500, order * 70)) }
    graphicsLayer { alpha = k.value; translationY = (1 - k.value) * 40.dp.toPx() }
}

@Composable
private fun Stat(icon: ImageVector, value: String, name: String, m: Modifier) =
    Column(m.clip(RoundedCornerShape(26.dp)).background(Card).padding(16.dp)) {
        Icon(icon, null, Modifier.size(22.dp), Accent)
        Label(value, 24, bold = true, modifier = Modifier.padding(top = 10.dp))
        Label(name, 12, Color.Gray)
    }

@Composable
fun ProfilePage(tracks: List<Track>, play: (List<Track>) -> Unit, close: () -> Unit) {
    BackHandler(onBack = close)
    val c = LocalContext.current
    var editing by remember { mutableStateOf(false) }
    val pick = rememberAvatarPicker()
    // сохраняем при выходе только если имя действительно редактировали
    DisposableEffect(Unit) { onDispose { if (editing) Me.rename(c, Me.name) } }
    val edit by animateFloatAsState(if (editing) 1f else 0f, smooth(420), label = "edit")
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
            val bg by animateColorAsState(if (editing) Accent else Card, smooth(), label = "editBg")
            val corner by animateDpAsState(if (editing) 16.dp else 25.dp, smooth(), label = "editShape")
            Box(Modifier.size(50.dp).pressable { editing = !editing; if (!editing) Me.rename(c, Me.name) }
                .clip(RoundedCornerShape(corner)).background(bg), Alignment.Center) {
                Icon(Icons.Rounded.Edit, "Изменить", Modifier.graphicsLayer {
                    alpha = 1f - edit; rotationZ = edit * 90f; scaleX = 1f - edit * .5f; scaleY = scaleX
                }, Color.White)
                Icon(Icons.Rounded.Check, "Сохранить", Modifier.graphicsLayer {
                    alpha = edit; rotationZ = (edit - 1f) * 90f; scaleX = .5f + edit * .5f; scaleY = scaleX
                }, Color(0xFF0A2F55))
            }
        }
        val status = remember(tracks) { status(log, tracks) }
        Column(Modifier.enter(0).padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(36.dp)).background(Color(0xFF19477E))
            .padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val turn by rememberInfiniteTransition(label = "ring").animateFloat(0f, 6.283f,
                infiniteRepeatable(tween(24000, easing = LinearEasing)), label = "a")
            Box(Modifier.size(172.dp).graphicsLayer { scaleX = 1f + edit * .08f; scaleY = scaleX }, Alignment.Center) {
                Box(Modifier.fillMaxSize().graphicsLayer { scaleX = 1f + edit * .06f; scaleY = scaleX }
                    .clip(Blob(10, .06f + edit * .03f, turn)).background(Accent.copy(.35f + edit * .35f)))
                Avatar(140, Modifier.clip(CircleShape).pressable(pick), CircleShape)
                // в режиме правки аватарка затемняется и предлагает сменить фото
                Box(Modifier.size(140.dp).graphicsLayer { alpha = edit * .45f }.clip(CircleShape).background(Color.Black))
                Icon(Icons.Rounded.AddPhotoAlternate, null, Modifier.size(40.dp).graphicsLayer {
                    alpha = edit; scaleX = .6f + edit * .4f; scaleY = scaleX
                }, Color.White)
                if (editing) Box(Modifier.size(140.dp).clip(CircleShape).pressable(pick))
                Box(Modifier.align(Alignment.BottomEnd).size(44.dp).pressable(pick).clip(CircleShape).background(Plum), Alignment.Center) {
                    Icon(Icons.Rounded.PhotoCamera, "Выбрать из галереи", Modifier.size(20.dp), Color.White)
                }
            }
            AnimatedContent(editing, Modifier.padding(top = 18.dp).fillMaxWidth(), label = "name", contentAlignment = Alignment.Center,
                transitionSpec = {
                    slideInVertically(smooth()) { it / 2 } + appear() togetherWith slideOutVertically(smooth(220)) { -it / 2 } + vanish(150) using
                        SizeTransform(clip = false) { _, _ -> smooth() }
                }) { on ->
                Box(Modifier.fillMaxWidth(), Alignment.Center) {
                    if (on) {
                        val focus = remember { FocusRequester() }
                        LaunchedEffect(Unit) { focus.requestFocus() }
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color.Black.copy(.3f))
                            .padding(16.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            BasicTextField(Me.name, { Me.name = it.take(24) }, Modifier.weight(1f).focusRequester(focus),
                                singleLine = true, cursorBrush = SolidColor(Accent),
                                textStyle = TextStyle(Color.White, 28.sp, FontWeight.Bold, textAlign = TextAlign.Center))
                            Icon(Icons.Rounded.Close, "Очистить", Modifier.size(24.dp).pressable { Me.name = "" }, Color.LightGray)
                        }
                    } else Reveal(Me.name, 32, Color.White, true)
                }
            }
            AnimatedVisibility(editing, enter = expandVertically(smooth()) + appear(), exit = shrinkVertically(smooth(260)) + vanish()) {
                Label("Нажми на аватарку, чтобы сменить фото", 13, Color.White.copy(.7f), modifier = Modifier.padding(top = 10.dp))
            }
            Box(Modifier.padding(top = 8.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(.3f)).padding(16.dp, 7.dp)) {
                Reveal(status.title, 15, Accent, true)
            }
            androidx.compose.material3.Text(status.reason, Modifier.padding(top = 10.dp), Color.White.copy(.75f), 13.sp,
                textAlign = TextAlign.Center)
            if (total < 30 * 60000L) Box(Modifier.padding(top = 12.dp).fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
                .background(Color.Black.copy(.3f))) {
                Box(Modifier.fillMaxWidth((total / (30 * 60000f)).coerceIn(.02f, 1f)).fillMaxHeight().background(Accent))
            }
        }

        Column(Modifier.enter(1).graphicsLayer { alpha = 1f - edit * .65f }.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Card).padding(20.dp)) {
            Label("Неделя", 18, bold = true)
            Label(if (total < 60000) "Включи музыку, и столбики оживут"
                else "Чаще всего: ${days[best]}, ${week[best] * 100 / total} % прослушивания", 13, Color.Gray)
            val grow = remember { Animatable(0f) }
            LaunchedEffect(Unit) { grow.animateTo(1f, smooth(800, 200)) }
            Row(Modifier.padding(top = 16.dp).fillMaxWidth().height(116.dp), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
                listOf("пн", "вт", "ср", "чт", "пт", "сб", "вс").forEachIndexed { i, d ->
                    val part = week[i].toFloat() / week[best].coerceAtLeast(1)
                    Column(Modifier.weight(1f).fillMaxHeight(), Arrangement.Bottom, Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().height((12 + 80 * part * grow.value).dp).clip(RoundedCornerShape(50))
                            .background(if (i == best && total >= 60000) Accent else Color(0xFF323A48)))
                        Label(d, 12, Color.Gray, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
        }

        Column(Modifier.enter(2).graphicsLayer { alpha = 1f - edit * .65f }) {
            Title("За всё время")
            val songs = log.filter { it.plays > 0 }.map { it.uri }.distinct().size
            val cells = listOf(
                Triple(Icons.Rounded.Schedule, if (total < 3600000) "${total / 60000} мин" else "%.1f ч".format(total / 3600000f), "Время"),
                Triple(Icons.Rounded.MusicNote, "$songs", "Песни"),
                Triple(Icons.Rounded.Person, "${artists.size}", "Артисты"),
                Triple(Icons.Rounded.CalendarToday, "${dates.size}", "Дни"),
                Triple(Icons.Rounded.Bolt, "$current", "Серия"),
                Triple(Icons.Rounded.EmojiEvents, "$longest", "Рекорд"))
            cells.chunked(3).forEach { row ->
                Row(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
                    row.forEach { (icon, value, label) -> Stat(icon, value, label, Modifier.weight(1f)) }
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
