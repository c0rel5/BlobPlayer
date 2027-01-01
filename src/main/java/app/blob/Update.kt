package app.blob

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings as SystemSettings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.GenericShape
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
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import dev.chrisbanes.haze.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.*

// сюда blob-push.sh выкладывает готовые APK
private const val LATEST = "https://api.github.com/repos/c0rel5/BlobPlayer/releases/latest"
private const val APK = "application/vnd.android.package-archive"

/** date — когда вышла, уже по-русски («1 января»), пусто если GitHub не сказал */
class Release(val version: String, val notes: List<String>, val url: String, val size: Long, val date: String)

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
            if (!newer(found.version, current(c))) { status = "У вас последняя версия"; forget(File(c.cacheDir, "update")); return@launch }
            status = "Есть версия ${found.version}"
            if (!manual && (prefs(c).getString("skip", "") == found.version || shown == found.version)) return@launch
            release = found
            error = ""
            // уже скачанное второй раз не качаем
            step = if (file(c, found.version).length() == found.size) Step.Ready else Step.Offer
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
            val date = runCatching {
                Instant.parse(json.getString("published_at")).atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("ru"))).replace(' ', '\u00A0')
            }.getOrDefault("")
            return Release(json.getString("tag_name").removePrefix("v"), notes, apk.getString("browser_download_url"), apk.getLong("size"), date)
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

    // качаем сами, а не системным «Диспетчером загрузок»: тот может идти мимо VPN и висеть на нуле
    private fun file(c: Context, version: String) = File(File(c.cacheDir, "update"), "BlobPlayer-$version.apk")

    fun download(context: Context) {
        val c = context.applicationContext
        val r = release ?: return
        job?.cancel()
        error = ""; done = 0; total = r.size; left = -1
        step = Step.Loading
        job = scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { save(r, file(c, r.version)) } }
            ensureActive() // отменили — ничего не показываем
            if (result.isSuccess) step = Step.Ready
            else { step = Step.Offer; error = "Загрузка оборвалась, попробуйте ещё раз" }
            visible = true
        }
    }

    private suspend fun save(r: Release, target: File) = coroutineScope {
        forget(target.parentFile!!)
        target.parentFile!!.mkdirs()
        val part = File(target.path + ".part")
        val http = URL(r.url).openConnection() as HttpURLConnection
        try {
            http.connectTimeout = 15000; http.readTimeout = 30000
            http.setRequestProperty("User-Agent", "BlobPlayer")
            check(http.responseCode == 200)
            val since = SystemClock.elapsedRealtime()
            var got = 0L
            var told = 0L
            http.inputStream.use { input ->
                part.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        got += n
                        val ms = SystemClock.elapsedRealtime() - since
                        if (ms - told >= 200) {
                            told = ms
                            done = got
                            if (ms > 1500) left = ((total - got) * ms / got / 1000).toInt()
                        }
                    }
                }
            }
            check(got == r.size && part.renameTo(target))
            done = got
        } finally {
            http.disconnect()
            part.delete()
        }
    }

    private fun forget(folder: File) { folder.listFiles()?.forEach { it.delete() } }

    fun cancel() { job?.cancel(); step = Step.Offer }

    fun skip(c: Context) { prefs(c).edit().putString("skip", release?.version).apply(); visible = false }

    fun install(c: Context) {
        runCatching {
            if (!c.packageManager.canRequestPackageInstalls()) {
                // один раз нужно разрешить установку из этого приложения
                c.startActivity(Intent(SystemSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}")))
                return
            }
            val apk = release?.let { file(c, it.version) }
            if (apk == null || !apk.exists()) { step = Step.Offer; return }
            val uri = FileProvider.getUriForFile(c, "${c.packageName}.update", apk)
            c.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, APK)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { error = "Не получилось открыть установщик" }
    }
}

private val Ink = Color(0xFF12325C)
private val Blue = Color(0xFF19477E)

@Composable
fun UpdateSheet() {
    val c = LocalContext.current
    AnimatedVisibility(Updater.visible, enter = slideInVertically(smooth()) { it / 8 } + appear(),
        exit = slideOutVertically(smooth(220)) { it / 10 } + vanish()) {
        BackHandler { Updater.visible = false }
        val r = Updater.release ?: return@AnimatedVisibility
        Screen(c, r)
    }
}

// экран собран из частей самого приложения: карточка как в профиле,
// шапка и строки как в настройках, полоса и кнопки как в плеере
@Composable
private fun Screen(c: Context, r: Release) {
    val step = Updater.step
    val part = if (Updater.total > 0) (Updater.done.toFloat() / Updater.total).coerceIn(0f, 1f) else 0f
    val level by animateFloatAsState(when (step) { Step.Offer -> 0f; Step.Loading -> part; Step.Ready -> 1f },
        smooth(450), label = "level")
    val haze = remember { HazeState() }
    val glass = HazeStyle(backgroundColor = Color.Black, tint = HazeTint(Color.Black.copy(.55f)), blurRadius = 24.dp)

    Column(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { } }) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxSize().hazeSource(haze).background(Color.Black).verticalScroll(rememberScrollState())
                .statusBarsPadding().padding(16.dp, 76.dp, 16.dp, 24.dp), Arrangement.spacedBy(8.dp)) {
                Hero(c, r, step, level)
                Changes(r.notes)
            }
            Box(Modifier.fillMaxWidth()) {
                Box(Modifier.matchParentSize().hazeEffect(haze, glass) {
                    progressive = HazeProgressive.verticalGradient(startIntensity = 1f, endIntensity = 0f)
                })
                Row(Modifier.statusBarsPadding().padding(16.dp, 10.dp, 16.dp, 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Btn(Icons.Rounded.ArrowBack, Modifier.size(48.dp)) { Updater.visible = false }
                    Label("Обновление", 26, bold = true, modifier = Modifier.padding(horizontal = 14.dp))
                }
            }
            // список уходит под кнопки мягко, а не обрывается ровной линией
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(28.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black))))
        }
        Controls(c, r, step, level)
    }
}

/** Большая карточка, как в профиле: значок приложения во вращающемся кольце */
@Composable
private fun Hero(c: Context, r: Release, step: Step, level: Float) {
    // кольцо медленно крутится, а пока идёт загрузка — заметно быстрее (градусы в секунду)
    val speed = animateFloatAsState(if (step == Step.Loading) 90f else 15f, smooth(900), label = "speed")
    var angle by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var last = withFrameMillis { it }
        while (true) withFrameMillis { now ->
            angle = (angle + (now - last) * speed.value / 1000f) % 360f
            last = now
        }
    }
    val current = remember { Updater.current(c) }

    Column(Modifier.enter(0).fillMaxWidth().clip(RoundedCornerShape(36.dp)).background(Blue).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(136.dp), Alignment.Center) {
            Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = angle }.clip(Blob(10, .06f)).background(Accent.copy(.35f)))
            Canvas(Modifier.size(110.dp)) { logo(size.minDimension, turn = -angle * PI.toFloat() / 180f) }
        }
        AnimatedContent(step == Step.Loading, Modifier.padding(top = 12.dp).fillMaxWidth(), label = "title",
            contentAlignment = Alignment.Center, transitionSpec = {
                slideInVertically(smooth()) { it / 2 } + appear() togetherWith slideOutVertically(smooth(220)) { -it / 2 } + vanish(150) using
                    SizeTransform(clip = false) { _, _ -> smooth() }
            }) { loading ->
            Text(if (loading) "${(level * 100).toInt()} %" else "Версия ${r.version}", Modifier.fillMaxWidth(), Color.White,
                30.sp, fontWeight = FontWeight.Bold, lineHeight = 38.sp, textAlign = TextAlign.Center)
        }
        Box(Modifier.padding(top = 8.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(.3f)).padding(16.dp, 5.dp)) {
            AnimatedContent(step, label = "state", transitionSpec = {
                appear(260) togetherWith vanish(140) using SizeTransform(clip = false) { _, _ -> smooth() }
            }) {
                Label(when (it) { Step.Offer -> "Доступно обновление"; Step.Loading -> "Загружаю обновление"; Step.Ready -> "Готово к установке" },
                    15, Accent, true)
            }
        }
        Text(when (step) {
            Step.Offer -> "Сейчас у вас $current" + if (r.date.isEmpty()) "" else "\u00A0· вышла\u00A0${r.date}"
            Step.Loading -> "Можно вернуться к музыке: когда всё скачается, экран откроется сам"
            Step.Ready -> "Android попросит подтвердить установку. Музыка и настройки сохранятся"
        }, Modifier.padding(top = 10.dp).animateContentSize(smooth()), Color.White.copy(.85f), 14.sp,
            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, lineHeight = 19.sp)
    }
}

/** Что нового: строки как в настройках, слева фигура в духе Material 3 */
@Composable
private fun Changes(notes: List<String>) {
    if (notes.isEmpty()) return
    var all by remember { mutableStateOf(false) }
    Row(Modifier.enter(1).padding(start = 6.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Что нового", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp)
        Box(Modifier.padding(start = 10.dp).clip(RoundedCornerShape(50)).background(Card).padding(11.dp, 2.dp)) {
            Label("${notes.size}", 13, Accent, true)
        }
    }
    Column(Modifier.enter(2).clip(RoundedCornerShape(28.dp)).animateContentSize(smooth()), Arrangement.spacedBy(3.dp)) {
        val long = notes.size > 5
        (if (long && !all) notes.take(4) else notes).forEachIndexed { i, line -> Change(i, line) }
        if (long) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Card)
            .clickable { all = !all }.padding(20.dp, 16.dp)) {
            Label(if (all) "Свернуть" else "Все изменения: ${notes.size}", 16, Accent, true)
        }
    }
}

/** Печенье, клевер, солнце, пятиугольник, квадрат и цветок: радиус задан по углу */
private val Shapes = listOf<(Float) -> Float>(
    { 1f + .07f * cos(9 * it) },
    { 1f + .2f * cos(4 * it) },
    { 1f + .12f * cos(8 * it) },
    { 1f + .06f * cos(5 * it + PI.toFloat() / 2) },
    { (abs(cos(it)).pow(4) + abs(sin(it)).pow(4)).pow(-.25f) },
    { .8f + .2f * sqrt(abs(cos(3 * it))) },
).map { radius ->
    GenericShape { size, _ ->
        val points = (0 until 360).map { i ->
            val a = i * PI.toFloat() / 180f
            val r = radius(a)
            Offset(r * cos(a), r * sin(a))
        }
        // вписываем ровно в квадрат значка
        val k = size.minDimension / 2 / points.maxOf { maxOf(abs(it.x), abs(it.y)) }
        points.forEachIndexed { i, o ->
            val x = size.width / 2 + o.x * k
            val y = size.height / 2 + o.y * k
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
}

@Composable
private fun Change(i: Int, line: String) {
    val name = line.substringBefore(" — ")
    val more = line.substringAfter(" — ", "")
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Card).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(Shapes[i % Shapes.size]).background(Accent))
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, lineHeight = 21.sp)
            if (more.isNotEmpty()) Text(more, Modifier.padding(top = 2.dp), Color.LightGray, 14.sp, fontWeight = FontWeight.Medium, lineHeight = 18.sp)
        }
    }
}

/** Низ экрана повторяет плеер: волнистая полоса, подписи по краям и крупные кнопки */
@Composable
private fun Controls(c: Context, r: Release, step: Step, level: Float) {
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp, 4.dp, 16.dp, 12.dp)) {
        // текст запоминаем, чтобы карточка не пустела, пока сворачивается
        var error by remember { mutableStateOf("") }
        if (Updater.error.isNotEmpty()) error = Updater.error
        AnimatedVisibility(Updater.error.isNotEmpty(), enter = expandVertically(smooth()) + appear(),
            exit = shrinkVertically(smooth(220)) + vanish()) {
            Row(Modifier.padding(bottom = 8.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xFF3A1E24))
                .padding(18.dp, 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.ErrorOutline, null, tint = Color(0xFFFF8A80))
                Text(error, Modifier.weight(1f).padding(start = 14.dp), Color.White, 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 19.sp)
            }
        }
        AnimatedVisibility(step == Step.Loading, enter = expandVertically(smooth()) + appear(),
            exit = shrinkVertically(smooth(260)) + vanish()) {
            Column(Modifier.padding(bottom = 12.dp)) {
                Seek(level, true, Accent, null)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Label(mb(Updater.done), 13, Color.Gray, true, modifier = Modifier.weight(1f))
                    Box(Modifier.clip(RoundedCornerShape(50)).background(Card).padding(14.dp, 8.dp)) {
                        Label(eta(Updater.left), 13, Color.LightGray, true)
                    }
                    Box(Modifier.weight(1f), Alignment.CenterEnd) { Label(mb(Updater.total), 13, Color.Gray, true) }
                }
            }
        }
        // «Пропустить» нужна только до загрузки; потом уезжает, а главная кнопка растягивается
        val extra by animateFloatAsState(if (step == Step.Offer) 1f else 0f, smooth(), label = "extra")
        Row(Modifier.fillMaxWidth()) {
            val loading = step == Step.Loading
            SideButton(if (loading) Icons.Rounded.Close else Icons.Rounded.Schedule, if (loading) "Отмена" else "Позже",
                Modifier.weight(1f).padding(end = 8.dp)) { if (loading) Updater.cancel() else Updater.visible = false }
            MainButton(c, r, step, Modifier.weight(1.6f))
            if (extra > .01f) SideButton(Icons.Rounded.SkipNext, "Пропустить",
                Modifier.weight(extra).padding(start = 8.dp * extra).graphicsLayer { alpha = extra }) { Updater.skip(c) }
        }
    }
}

/** Боковая кнопка той же высоты и формы, что перемотка в плеере */
@Composable
private fun SideButton(icon: ImageVector, name: String, modifier: Modifier, click: () -> Unit) =
    Column(modifier.height(72.dp).pressable(click).clip(RoundedCornerShape(50)).background(Card),
        Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(icon, null, tint = Color.White)
        Label(name, 12, Color.LightGray, true)
    }

/** Главная кнопка ведёт себя как «пауза» в плеере: меняет форму и значок */
@Composable
private fun MainButton(c: Context, r: Release, step: Step, modifier: Modifier) {
    val corner by animateDpAsState(if (step == Step.Loading) 24.dp else 36.dp, smooth(), label = "corner")
    Box(modifier.height(72.dp).pressable {
        when (step) {
            Step.Offer -> Updater.download(c)
            Step.Loading -> Updater.visible = false
            Step.Ready -> Updater.install(c)
        }
    }.clip(RoundedCornerShape(corner)).background(Accent), Alignment.Center) {
        AnimatedContent(step, label = "action", transitionSpec = {
            scaleIn(smooth(220), .8f) + appear(220) togetherWith scaleOut(smooth(160), .8f) + vanish(160) using
                SizeTransform(clip = false) { _, _ -> smooth(220) }
        }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(when (it) {
                    Step.Offer -> Icons.Rounded.Download
                    Step.Loading -> Icons.Rounded.KeyboardArrowDown
                    Step.Ready -> Icons.Rounded.SystemUpdate
                }, null, tint = Ink)
                Column(Modifier.padding(start = 8.dp)) {
                    Label(when (it) { Step.Offer -> "Скачать"; Step.Loading -> "Свернуть"; Step.Ready -> "Установить" }, 17, Ink, true)
                    if (it == Step.Offer) Label(mb(r.size), 12, Ink.copy(.8f), true)
                }
            }
        }
    }
}

private fun mb(bytes: Long) = "%.1f МБ".format(bytes / 1048576f)

private fun eta(left: Int) = when {
    left < 0 -> "считаю время…"
    left < 1 -> "почти готово"
    left < 60 -> "ещё $left с"
    else -> "ещё ${left / 60} мин"
}
