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
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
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
private val Tile = Color(0xFF101828)

// экран собран из тех же частей, что и настройки: чёрный фон, карточки группами, круглые кнопки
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

@Composable
private fun Screen(c: Context, r: Release) {
    val step = Updater.step
    val fill = if (Updater.total > 0) (Updater.done.toFloat() / Updater.total).coerceIn(0f, 1f) else 0f
    Column(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { } }
        .statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.padding(16.dp, 10.dp, 16.dp, 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Btn(Icons.Rounded.ArrowBack, Modifier.size(48.dp)) { Updater.visible = false }
            Label("Обновление", 26, bold = true, modifier = Modifier.padding(horizontal = 14.dp))
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 16.dp),
            Arrangement.spacedBy(8.dp)) {
            Cover(c, r, step, fill)
            Label("Что нового", 14, Accent, true, Modifier.padding(start = 16.dp, top = 10.dp))
            var all by remember { mutableStateOf(false) }
            Column(Modifier.clip(RoundedCornerShape(28.dp)).animateContentSize(smooth()), Arrangement.spacedBy(3.dp)) {
                (if (all) r.notes else r.notes.take(4)).forEach { Change(it) }
                if (r.notes.size > 4) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Card)
                    .clickable { all = !all }.padding(20.dp, 16.dp)) {
                    Label(if (all) "Свернуть" else "Все изменения: ${r.notes.size}", 16, Accent, true)
                }
            }
            if (step == Step.Ready) Text("Дальше Android попросит подтвердить установку. Музыка и настройки сохранятся.",
                Modifier.padding(16.dp, 6.dp), Color.Gray, 13.sp, lineHeight = 18.sp)
        }
        Column(Modifier.padding(16.dp, 0.dp, 16.dp, 12.dp), Arrangement.spacedBy(8.dp)) {
            if (Updater.error.isNotEmpty()) Text(Updater.error, Modifier.padding(horizontal = 16.dp), Color(0xFFFF8A80), 14.sp)
            AnimatedContent(step, label = "buttons",
                transitionSpec = { appear(260) togetherWith vanish(140) using SizeTransform(clip = false) { _, _ -> smooth() } }) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (it) {
                        Step.Offer -> {
                            Pill("Скачать", Accent, Ink, Modifier.fillMaxWidth()) { Updater.download(c) }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Pill("Позже", Card, Color.White, Modifier.weight(1f)) { Updater.visible = false }
                                Pill("Пропустить", Card, Color.White, Modifier.weight(1f)) { Updater.skip(c) }
                            }
                        }
                        Step.Loading -> {
                            Pill("Продолжить в фоне", Accent, Ink, Modifier.fillMaxWidth()) { Updater.visible = false }
                            Pill("Отмена", Card, Color.White, Modifier.fillMaxWidth()) { Updater.cancel() }
                        }
                        Step.Ready -> {
                            Pill("Установить", Accent, Ink, Modifier.fillMaxWidth()) { Updater.install(c) }
                            Pill("Позже", Card, Color.White, Modifier.fillMaxWidth()) { Updater.visible = false }
                        }
                    }
                }
            }
        }
    }
}

/** Большая карточка, как в разделах настроек; при загрузке заливается слева направо */
@Composable
private fun Cover(c: Context, r: Release, step: Step, fill: Float) {
    val spin by rememberInfiniteTransition(label = "spin").animateFloat(0f, 360f,
        infiniteRepeatable(tween(12000, easing = LinearEasing)), label = "a")
    val level by animateFloatAsState(if (step == Step.Loading) fill else if (step == Step.Ready) 1f else 0f, smooth(450), label = "level")
    Box(Modifier.fillMaxWidth().height(232.dp).clip(RoundedCornerShape(32.dp)).background(Plum).drawBehind {
        if (step == Step.Loading) drawRect(Color.White.copy(.10f), size = Size(size.width * level, size.height))
    }.padding(22.dp)) {
        Box(Modifier.align(Alignment.TopEnd).size(132.dp), Alignment.Center) {
            Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = spin }.clip(Blob()).background(Color.White.copy(.12f)))
            AppTile(if (step == Step.Loading) level else 1f)
        }
        Column(Modifier.align(Alignment.BottomStart)) {
            AnimatedContent(step, label = "state", transitionSpec = { appear(260) togetherWith vanish(140) }) {
                Label(when (it) { Step.Offer -> "Новая версия"; Step.Loading -> "Загружается"; Step.Ready -> "Готово к установке" },
                    14, Accent, true)
            }
            Text(if (step == Step.Loading) "${(level * 100).toInt()}%" else r.version,
                color = Color.White, fontSize = 48.sp, lineHeight = 56.sp, fontWeight = FontWeight.Bold)
            val left = Updater.left
            Label(if (step != Step.Loading) "У вас ${Updater.current(c)} · ${mb(r.size)} МБ"
                else "${mb(Updater.done)} из ${mb(Updater.total)} МБ" +
                    if (left < 0) "" else if (left < 60) " · ещё $left с" else " · ещё ${left / 60} мин", 14, Color.LightGray)
        }
    }
}

/** Значок; fill — какая часть снизу уже цветная */
@Composable
private fun AppTile(fill: Float) {
    val wave by rememberInfiniteTransition(label = "wave").animateFloat(0f, 2 * PI.toFloat(),
        infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "w")
    Box(Modifier.size(84.dp).clip(RoundedCornerShape(26.dp))) {
        if (fill < 1f) Face(Color(0xFF242426), ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }), Modifier.alpha(.75f))
        Face(Tile, null, if (fill >= 1f) Modifier else Modifier.drawWithContent {
            val top = size.height * (1f - fill)
            val high = 4.dp.toPx() * minOf(1f, 6f * fill * (1f - fill))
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

private fun mb(bytes: Long) = "%.1f".format(bytes / 1048576f)

/** Строка изменения в том же виде, что и строки настроек */
@Composable
private fun Change(line: String) {
    val name = line.substringBefore(" — ")
    val more = line.substringAfter(" — ", "")
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Card).padding(20.dp, 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.AutoAwesome, null, tint = Color.LightGray)
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Text(name, color = Color.White, fontSize = 16.sp)
            if (more.isNotEmpty()) Text(more, color = Color.Gray, fontSize = 13.sp, lineHeight = 17.sp)
        }
    }
}

@Composable
private fun Pill(text: String, bg: Color, fg: Color, modifier: Modifier, click: () -> Unit) =
    Box(modifier.height(58.dp).pressable(click).clip(RoundedCornerShape(50)).background(bg), Alignment.Center) { Label(text, 17, fg, true) }
