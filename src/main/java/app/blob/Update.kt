package app.blob

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.SystemClock
import android.provider.Settings as SystemSettings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.layout
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// сюда blob-push.sh выкладывает готовые APK
private const val LATEST = "https://api.github.com/repos/c0rel5/BlobPlayer/releases/latest"
private const val APK = "application/vnd.android.package-archive"

class Release(val version: String, val notes: List<String>, val url: String, val size: Long)

enum class Step { Offer, Loading, Ready }

object Updater {
    var release by mutableStateOf<Release?>(null)
    var step by mutableStateOf(Step.Offer)
    var visible by mutableStateOf(false)
    var done by mutableLongStateOf(0L)
    var total by mutableLongStateOf(0L)
    var left by mutableIntStateOf(-1) // секунд до конца
    var status by mutableStateOf("") // подпись в настройках
    var error by mutableStateOf("")

    private val scope = MainScope()
    private var job: Job? = null
    private var checking = false
    private var shown = "" // версия, окно которой уже показывали с этого запуска

    /** приложение открыли заново: о новой версии можно напомнить ещё раз */
    fun launched() { shown = "" }

    private fun prefs(c: Context) = c.getSharedPreferences("update", Context.MODE_PRIVATE)
    private fun manager(c: Context) = c.getSystemService(DownloadManager::class.java)
    fun current(c: Context) = c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: ""

    /** manual — по кнопке в настройках: показывает и пропущенную версию */
    fun check(context: Context, manual: Boolean) {
        val c = context.applicationContext
        if (step == Step.Loading && release != null) { if (manual) visible = true; return }
        if (checking) return
        checking = true
        status = "Проверяю…"
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { fetch() } }
            checking = false
            val found = result.getOrNull()
            if (found == null) {
                status = if (result.isSuccess) "Обновлений пока нет" else "Не получилось проверить, нужен интернет"
                return@launch
            }
            if (!newer(found.version, current(c))) { status = "У вас последняя версия"; forget(c); return@launch }
            status = "Есть версия ${found.version}"
            if (!manual && (prefs(c).getString("skip", "") == found.version || shown == found.version)) return@launch
            release = found
            error = ""
            // загрузка могла начаться ещё до перезапуска приложения
            val id = prefs(c).getLong("id", -1L)
            val state = if (prefs(c).getString("version", "") == found.version) query(c, id) else null
            when (state?.first) {
                DownloadManager.STATUS_SUCCESSFUL -> step = Step.Ready
                null, DownloadManager.STATUS_FAILED -> step = Step.Offer
                else -> { step = Step.Loading; watch(c, id) }
            }
            shown = found.version
            visible = true
        }
    }

    private fun fetch(): Release? {
        val http = URL(LATEST).openConnection() as HttpURLConnection
        try {
            http.connectTimeout = 8000; http.readTimeout = 8000
            http.setRequestProperty("Accept", "application/vnd.github+json")
            http.setRequestProperty("User-Agent", "BlobPlayer")
            if (http.responseCode == 404) return null // релизов ещё не было
            val json = JSONObject(http.inputStream.bufferedReader().use { it.readText() })
            val assets = json.getJSONArray("assets")
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.getString("name").endsWith(".apk") } ?: return null
            val notes = json.optString("body").lines().map { it.trim().removePrefix("-").removePrefix("*").trim() }
                .filter { it.isNotEmpty() && it != "null" }
            return Release(json.getString("tag_name").removePrefix("v"), notes, apk.getString("browser_download_url"), apk.getLong("size"))
        } finally { http.disconnect() }
    }

    private fun newer(a: String, b: String): Boolean {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    /** статус, скачано, всего; null — такой загрузки нет */
    private fun query(c: Context, id: Long): Triple<Int, Long, Long>? {
        if (id < 0) return null
        return manager(c).query(DownloadManager.Query().setFilterById(id))?.use {
            if (!it.moveToFirst()) null else Triple(
                it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
                it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)))
        }
    }

    fun download(context: Context) {
        val c = context.applicationContext
        val r = release ?: return
        forget(c)
        error = ""
        runCatching {
            val id = manager(c).enqueue(DownloadManager.Request(Uri.parse(r.url))
                .setTitle("Blob Player ${r.version}")
                .setMimeType(APK)
                .setDestinationInExternalFilesDir(c, Environment.DIRECTORY_DOWNLOADS, "BlobPlayer-${r.version}.apk"))
            prefs(c).edit().putLong("id", id).putString("version", r.version).apply()
            step = Step.Loading
            watch(c, id)
        }.onFailure { error = "Не получилось начать загрузку" }
    }

    private fun watch(c: Context, id: Long) {
        job?.cancel()
        done = 0; total = release?.size ?: 0; left = -1
        job = scope.launch {
            var from = -1L
            var since = 0L
            while (true) {
                val q = withContext(Dispatchers.IO) { query(c, id) }
                if (q == null) { step = Step.Offer; break } // отменили из шторки уведомлений
                val (state, got, size) = q
                done = got.coerceAtLeast(0)
                if (size > 0) total = size
                if (from < 0 && got > 0) { from = got; since = SystemClock.elapsedRealtime() }
                val ms = SystemClock.elapsedRealtime() - since
                if (from >= 0 && ms > 1500 && got > from) left = ((total - got) * ms / (got - from) / 1000).toInt()
                if (state == DownloadManager.STATUS_SUCCESSFUL) { step = Step.Ready; visible = true; break }
                if (state == DownloadManager.STATUS_FAILED) {
                    forget(c); step = Step.Offer; error = "Загрузка оборвалась, попробуйте ещё раз"; visible = true; break
                }
                delay(400)
            }
        }
    }

    /** убирает загрузку вместе с файлом */
    private fun forget(c: Context) {
        val id = prefs(c).getLong("id", -1L)
        if (id >= 0) manager(c).remove(id)
        prefs(c).edit().remove("id").remove("version").apply()
    }

    fun cancel(c: Context) { job?.cancel(); forget(c.applicationContext); step = Step.Offer }

    fun skip(c: Context) { prefs(c).edit().putString("skip", release?.version).apply(); visible = false }

    fun install(c: Context) {
        runCatching {
            if (!c.packageManager.canRequestPackageInstalls()) {
                // один раз нужно разрешить установку из этого приложения
                c.startActivity(Intent(SystemSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}")))
                return
            }
            val uri = manager(c).getUriForDownloadedFile(prefs(c).getLong("id", -1L))
            if (uri == null) { step = Step.Offer; return }
            c.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, APK)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { error = "Не получилось открыть установщик" }
    }
}

private val Night = Color(0xFF0B0E16)
private val Panel = Color(0xFF171B26)
private val Ink = Color(0xFF12325C)
private val Tile = Color(0xFF101828)
private val Pink = Color(0xFFFF8FA8)

@Composable
fun UpdateSheet() {
    val c = LocalContext.current
    AnimatedVisibility(Updater.visible, enter = slideInVertically(smooth(560)) { it } + appear(300),
        exit = slideOutVertically(smooth(340)) { it } + vanish(340)) {
        BackHandler { Updater.visible = false }
        val r = Updater.release ?: return@AnimatedVisibility
        Screen(c, r)
    }
}

/** Весь экран обновления: значок в кольце, крупная версия, изменения и одна кнопка, которая меняется по ходу дела */
@Composable
private fun Screen(c: Context, r: Release) {
    val step = Updater.step
    val fill = if (Updater.total > 0) (Updater.done.toFloat() / Updater.total).coerceIn(0f, 1f) else 0f
    var opened by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { opened = true }
    // одно значение на всё: кольцо рисует себя при открытии, потом показывает загрузку
    val level by animateFloatAsState(if (!opened) 0f else if (step == Step.Loading) fill else 1f,
        smooth(if (step == Step.Loading) 500 else 1300), label = "level")

    Box(Modifier.fillMaxSize().background(Night).pointerInput(Unit) { detectTapGestures { } }) {
        Aurora()
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().padding(12.dp, 6.dp), Alignment.CenterEnd) {
                Btn(Icons.Rounded.Close, Modifier.size(44.dp), Color.White.copy(.08f)) { Updater.visible = false }
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Hero(step, level)
                AnimatedContent(step, label = "word", contentAlignment = Alignment.Center,
                    transitionSpec = { slideInVertically(smooth(380)) { it } + appear() togetherWith slideOutVertically(smooth(240)) { -it } + vanish() }) {
                    Text(when (it) { Step.Offer -> "Новая версия"; Step.Loading -> "Загружается"; Step.Ready -> "Готово к установке" },
                        color = Accent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
                Rolling(if (step == Step.Loading) "${(fill * 100).toInt()}%" else r.version)
                AnimatedContent(step, label = "details",
                    transitionSpec = { appear(350) togetherWith vanish(160) using SizeTransform(clip = false) { _, _ -> smooth() } }) {
                    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Details(c, r, it)
                    }
                }
            }
            if (Updater.error.isNotEmpty()) Text(Updater.error, Modifier.padding(22.dp, 4.dp), Color(0xFFFF8A80), 14.sp)
            Action(c, step, level, opened)
            AnimatedContent(step, label = "links", contentAlignment = Alignment.Center,
                transitionSpec = { appear(300) togetherWith vanish(160) using SizeTransform(clip = false) { _, _ -> smooth() } }) {
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), Arrangement.Center) {
                    when (it) {
                        Step.Offer -> { Link("Позже") { Updater.visible = false }; Link("Пропустить версию") { Updater.skip(c) } }
                        Step.Loading -> Link("Отмена") { Updater.cancel(c) }
                        Step.Ready -> Link("Позже") { Updater.visible = false }
                    }
                }
            }
        }
    }
}

/** Мягкие цветные пятна, которые медленно плавают по фону */
@Composable
private fun Aurora() {
    val t by rememberInfiniteTransition(label = "sky").animateFloat(0f, 2 * PI.toFloat(),
        infiniteRepeatable(tween(14000, easing = LinearEasing)), label = "t")
    Canvas(Modifier.fillMaxSize()) {
        fun spot(color: Color, x: Float, y: Float, radius: Float) {
            val at = Offset(size.width * x, size.height * y)
            drawCircle(Brush.radialGradient(listOf(color, Color.Transparent), at, size.width * radius), size.width * radius, at)
        }
        spot(Accent.copy(.30f), .25f + .18f * cos(t), .16f + .05f * sin(t), .85f)
        spot(Plum.copy(.75f), .85f + .12f * sin(t), .34f + .08f * cos(t), .75f)
        spot(Pink.copy(.14f), .45f + .30f * sin(t + 2f), .82f + .06f * cos(t + 1f), .8f)
    }
}

/** Значок приложения внутри волнистого кольца */
@Composable
private fun Hero(step: Step, level: Float) {
    val loop = rememberInfiniteTransition(label = "hero")
    val turn by loop.animateFloat(0f, 360f, infiniteRepeatable(tween(24000, easing = LinearEasing)), label = "a")
    val beat by loop.animateFloat(0f, 2 * PI.toFloat(), infiniteRepeatable(tween(3200, easing = LinearEasing)), label = "b")
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, smooth(1000, 180)) }
    val done = remember { Animatable(0f) }
    LaunchedEffect(step) { if (step == Step.Ready) done.animateTo(1f, smooth(900)) else done.snapTo(0f) }

    Box(Modifier.size(250.dp), Alignment.Center) {
        Box(Modifier.size(210.dp).graphicsLayer {
            rotationZ = -turn; val k = (.6f + .4f * enter.value) * (1f + .03f * sin(beat)); scaleX = k; scaleY = k; alpha = enter.value
        }.clip(Blob()).background(Color.White.copy(.06f)))
        Canvas(Modifier.size(236.dp).graphicsLayer { rotationZ = turn }) {
            val full = blobPath(size.width / 2, size.height / 2, size.minDimension / 2 - 6.dp.toPx(), 9, .07f, -PI.toFloat() / 2)
            val line = Stroke(8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawPath(full, Color.White.copy(.09f), style = line)
            val measure = PathMeasure().apply { setPath(full, false) }
            val part = Path()
            measure.getSegment(0f, measure.length * level.coerceIn(0f, 1f), part, true)
            drawPath(part, Brush.sweepGradient(listOf(Accent, Pink, Accent)), style = line)
        }
        Canvas(Modifier.size(1.dp)) {
            val e = done.value
            if (e > 0f) for (i in 0 until 18) {
                val a = i / 18f * 2 * PI.toFloat()
                val far = (100 + (if (i % 2 == 0) 75 else 45) * e).dp.toPx()
                drawCircle(if (i % 2 == 0) Accent else Pink, 6.dp.toPx() * (1f - e), Offset(center.x + cos(a) * far, center.y + sin(a) * far))
            }
        }
        AppTile(Modifier.graphicsLayer {
            val e = enter.value
            val k = (.4f + .6f * e) * (1f + .08f * sin(done.value * PI.toFloat()))
            scaleX = k; scaleY = k; alpha = e
            rotationZ = -90f * (1f - e) + 360f * done.value
            translationY = sin(beat) * 4.dp.toPx()
        }, if (step == Step.Loading) level else 1f)
        Box(Modifier.align(Alignment.BottomEnd).padding(22.dp).size(48.dp).graphicsLayer {
            scaleX = done.value; scaleY = done.value; alpha = done.value
        }.clip(RoundedCornerShape(50)).background(Accent), Alignment.Center) { Icon(Icons.Rounded.Check, null, tint = Ink) }
    }
}

/** Значок; fill — какая часть снизу уже цветная */
@Composable
private fun AppTile(modifier: Modifier, fill: Float) {
    val wave by rememberInfiniteTransition(label = "wave").animateFloat(0f, 2 * PI.toFloat(),
        infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "w")
    Box(modifier.size(124.dp).clip(RoundedCornerShape(36.dp))) {
        if (fill < 1f) Face(Color(0xFF242426), ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }), Modifier.alpha(.75f))
        Face(Tile, null, if (fill >= 1f) Modifier else Modifier.drawWithContent {
            val top = size.height * (1f - fill)
            val high = 6.dp.toPx() * minOf(1f, 6f * fill * (1f - fill))
            val path = Path()
            path.moveTo(0f, size.height)
            for (i in 0..40) path.lineTo(size.width * i / 40f, top + high * sin(wave + i / 40f * 2 * PI.toFloat()))
            path.lineTo(size.width, size.height)
            path.close()
            clipPath(path) { this@drawWithContent.drawContent() }
        })
    }
}

@Composable
private fun Face(bg: Color, filter: ColorFilter?, modifier: Modifier) =
    Box(modifier.fillMaxSize().background(bg), Alignment.Center) {
        androidx.compose.foundation.Image(painterResource(R.drawable.ic_fg), null, Modifier.fillMaxSize().scale(1.3f), colorFilter = filter)
    }

/** Крупные знаки: выезжают по одному и перелистываются при смене */
@Composable
private fun Rolling(text: String) = Row(Modifier.padding(top = 2.dp, bottom = 8.dp)) {
    text.forEachIndexed { i, ch ->
        key(text.length - i) {
            Rise(i, 0) {
                AnimatedContent(ch, label = "char",
                    transitionSpec = { slideInVertically(smooth(260)) { it } + appear(260) togetherWith slideOutVertically(smooth(260)) { -it } + vanish(160) }) {
                    Text(it.toString(), color = Color.White, fontSize = 68.sp, lineHeight = 76.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.Details(c: Context, r: Release, step: Step) {
    when (step) {
        Step.Offer -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill(Updater.current(c), Color.White.copy(.08f), Color.LightGray)
                Icon(Icons.Rounded.ArrowForward, null, Modifier.padding(horizontal = 8.dp).size(18.dp), Color.Gray)
                Pill(r.version, Accent, Ink)
                Pill("${mb(r.size)} МБ", Color.White.copy(.08f), Color.LightGray, Modifier.padding(start = 10.dp))
            }
            var all by remember { mutableStateOf(false) }
            Column(Modifier.padding(top = 20.dp).fillMaxWidth().animateContentSize(smooth()), Arrangement.spacedBy(8.dp)) {
                (if (all) r.notes else r.notes.take(3)).forEachIndexed { i, note -> Rise(i, 450) { Change(i, note) } }
                if (r.notes.size > 3) Box(Modifier.align(Alignment.CenterHorizontally)) {
                    Link(if (all) "Свернуть" else "Все изменения: ${r.notes.size}") { all = !all }
                }
            }
        }
        Step.Loading -> {
            val left = Updater.left
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("${mb(Updater.done)} из ${mb(Updater.total)} МБ", Color.White.copy(.08f), Color.LightGray)
                if (left >= 0) Pill(if (left < 60) "ещё $left с" else "ещё ${left / 60} мин", Color.White.copy(.08f), Color.LightGray)
            }
        }
        Step.Ready -> Text("Дальше Android попросит подтвердить установку. Музыка и настройки сохранятся.",
            Modifier.padding(horizontal = 12.dp), Color.LightGray, 16.sp, lineHeight = 22.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Pill(text: String, bg: Color, fg: Color, modifier: Modifier = Modifier) =
    Box(modifier.clip(RoundedCornerShape(50)).background(bg).padding(14.dp, 7.dp)) { Label(text, 14, fg, true) }

/** Главная кнопка: разворачивается из кружка, при загрузке заливается, в конце переливается */
@Composable
private fun Action(c: Context, step: Step, level: Float, opened: Boolean) {
    val wide by animateFloatAsState(if (opened) 1f else 0f, smooth(700, 350), label = "wide")
    val bg by animateColorAsState(if (step == Step.Loading) Panel else Accent, smooth(450), label = "bg")
    val shine by rememberInfiniteTransition(label = "shine").animateFloat(-.4f, 1.8f,
        infiniteRepeatable(tween(2200, easing = LinearEasing)), label = "s")
    Box(Modifier.fillMaxWidth().padding(horizontal = 22.dp).height(64.dp), Alignment.Center) {
        Box(Modifier.layout { measurable, limits ->
            val small = 64.dp.roundToPx()
            val width = (small + (limits.maxWidth - small) * wide).roundToInt()
            val placed = measurable.measure(Constraints.fixed(width, small))
            layout(width, small) { placed.place(0, 0) }
        }.pressable {
            when (step) {
                Step.Offer -> Updater.download(c)
                Step.Loading -> Updater.visible = false
                Step.Ready -> Updater.install(c)
            }
        }.clip(RoundedCornerShape(50)).background(bg).drawBehind {
            if (step == Step.Loading) drawRect(Color(0xFF3F5F9A), size = Size(size.width * level, size.height))
            if (step == Step.Ready) {
                val x = size.width * shine
                drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(.55f), Color.Transparent),
                    Offset(x - 120f, 0f), Offset(x + 120f, size.height)))
            }
        }, Alignment.Center) {
            AnimatedContent(step, label = "button", contentAlignment = Alignment.Center,
                transitionSpec = { slideInVertically(smooth(320)) { it } + appear() togetherWith slideOutVertically(smooth(220)) { -it } + vanish() }) {
                Label(when (it) { Step.Offer -> "Скачать"; Step.Loading -> "Продолжить в фоне"; Step.Ready -> "Установить" },
                    18, if (it == Step.Loading) Color.White else Ink, true, Modifier.graphicsLayer { alpha = wide })
            }
        }
    }
}

private fun mb(bytes: Long) = "%.1f".format(bytes / 1048576f)

/** Строка выезжает сбоку чуть позже предыдущей */
@Composable
private fun Rise(index: Int, after: Int, content: @Composable () -> Unit) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { a.animateTo(1f, smooth(520, after + index.coerceAtMost(6) * 90)) }
    Box(Modifier.graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 26.dp.toPx(); rotationZ = (1f - a.value) * 4f }) { content() }
}

/** Строка «Заголовок — подробности»; подробности раскрываются по нажатию */
@Composable
private fun Change(index: Int, line: String) {
    val name = line.substringBefore(" — ")
    val more = line.substringAfter(" — ", "")
    var open by remember(line) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color.White.copy(.07f))
        .clickable(enabled = more.isNotEmpty()) { open = !open }.animateContentSize(smooth()).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).clip(Blob(8, .1f)).background(if (index % 2 == 0) Accent else Pink), Alignment.Center) {
                Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp), Ink)
            }
            Text(name, Modifier.weight(1f).padding(horizontal = 14.dp), Color.White, 16.sp, fontWeight = FontWeight.Bold)
            if (more.isNotEmpty()) Icon(Icons.Rounded.ExpandMore, null, Modifier.rotate(if (open) 180f else 0f), Color.LightGray)
        }
        if (open) Text(more, Modifier.padding(start = 48.dp, top = 8.dp), Color.LightGray, 14.sp, lineHeight = 20.sp)
    }
}

@Composable
private fun Link(text: String, click: () -> Unit) =
    Box(Modifier.pressable(click).padding(18.dp, 14.dp)) { Label(text, 16, Accent, true) }
