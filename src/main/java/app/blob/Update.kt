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
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import org.json.JSONObject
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
            if (!manual && prefs(c).getString("skip", "") == found.version) return@launch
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

private val Sheet = Color(0xFF111113)
private val Row2 = Color(0xFF1C1C1E)
private val Deep = Color(0xFF1B3357)
private val Ink = Color(0xFF12325C)
private val Tile = Color(0xFF101828)

@Composable
fun UpdateSheet() {
    val c = LocalContext.current
    LaunchedEffect(Unit) { Updater.check(c, false) }
    AnimatedVisibility(Updater.visible, enter = appear(), exit = vanish(280)) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(.6f))
            .pointerInput(Unit) { detectTapGestures { Updater.visible = false } })
    }
    AnimatedVisibility(Updater.visible, enter = slideInVertically(smooth(420)) { it }, exit = slideOutVertically(smooth(280)) { it }) {
        BackHandler { Updater.visible = false }
        val r = Updater.release ?: return@AnimatedVisibility
        Box(Modifier.fillMaxSize().statusBarsPadding().padding(top = 24.dp), Alignment.BottomCenter) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)).background(Sheet)
                .pointerInput(Unit) { detectTapGestures { } }) {
                Header(c, r)
                AnimatedContent(Updater.step, label = "update",
                    modifier = Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding(),
                    transitionSpec = { appear(300) togetherWith vanish(150) using SizeTransform(clip = false) { _, _ -> smooth() } }) { step ->
                    Column(Modifier.fillMaxWidth().padding(22.dp), Arrangement.spacedBy(4.dp)) { Body(c, r, step) }
                }
            }
        }
    }
}

/** Синяя шапка: старая и новая версия, заполняющаяся волной загрузка или галочка */
@Composable
private fun Header(c: Context, r: Release) {
    val turn by rememberInfiniteTransition(label = "turn").animateFloat(0f, 360f,
        infiniteRepeatable(tween(30000, easing = LinearEasing)), label = "a")
    var pulled by remember { mutableFloatStateOf(0f) }
    Box(Modifier.fillMaxWidth().height(230.dp).background(Deep).clipToBounds().pointerInput(Unit) {
        detectVerticalDragGestures(onDragStart = { pulled = 0f }, onDragEnd = { if (pulled > 80) Updater.visible = false }) { _, d -> pulled += d }
    }, Alignment.Center) {
        Box(Modifier.requiredSize(280.dp).graphicsLayer { rotationZ = turn }.clip(Blob()).background(Color.White.copy(.06f)))
        Box(Modifier.align(Alignment.TopCenter).padding(top = 12.dp).size(44.dp, 4.dp).clip(RoundedCornerShape(2.dp))
            .background(Color.White.copy(.35f)))
        AnimatedContent(Updater.step, label = "art", contentAlignment = Alignment.Center,
            transitionSpec = { appear(300) + scaleIn(smooth(), .9f) togetherWith vanish(180) }) { step ->
            if (step == Step.Offer) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AppTile(96, Modifier.graphicsLayer { rotationZ = -8f; alpha = .5f }, Updater.current(c), 0f)
                AppTile(132, Modifier.graphicsLayer { rotationZ = 4f }, r.version, 0f)
            } else {
                val fill = if (Updater.total > 0) (Updater.done.toFloat() / Updater.total).coerceIn(0f, 1f) else 0f
                if (step == Step.Loading) {
                    val level by animateFloatAsState(fill, smooth(450), label = "fill")
                    AppTile(140, Modifier, "${(fill * 100).toInt()}%", level)
                } else AppTile(140, Modifier, "✓", 0f)
            }
        }
    }
}

@Composable
private fun AppTile(size: Int, modifier: Modifier, badge: String, level: Float) {
    val wave by rememberInfiniteTransition(label = "wave").animateFloat(0f, 2 * PI.toFloat(),
        infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "w")
    Box(modifier.size(size.dp, (size + 14).dp)) {
        Box(Modifier.size(size.dp).clip(RoundedCornerShape((size * .28f).dp)).background(Tile), Alignment.Center) {
            if (level > 0f) Canvas(Modifier.fillMaxSize()) {
                val top = this.size.height * (1f - level)
                val high = 5.dp.toPx() * (1f - level)
                val path = Path()
                path.moveTo(0f, this.size.height)
                for (i in 0..40) path.lineTo(this.size.width * i / 40f, top + high * sin(wave + i / 40f * 2 * PI.toFloat()))
                path.lineTo(this.size.width, this.size.height)
                path.close()
                drawPath(path, Plum)
            }
            androidx.compose.foundation.Image(painterResource(R.drawable.ic_fg), null, Modifier.fillMaxSize().scale(1.3f))
        }
        Box(Modifier.align(Alignment.BottomCenter).clip(RoundedCornerShape(50)).background(Color(0xFFD6E3FF)).padding(16.dp, 5.dp)) {
            Label(badge, 15, Ink, true)
        }
    }
}

@Composable
private fun ColumnScope.Body(c: Context, r: Release, step: Step) {
    when (step) {
        Step.Offer -> {
            Heading("Вышла Blob Player ${r.version}")
            Note("У вас ${Updater.current(c)}. Размер загрузки: ${mb(r.size)} МБ.")
            var all by remember { mutableStateOf(false) }
            Column(Modifier.clip(RoundedCornerShape(24.dp)).animateContentSize(smooth()), Arrangement.spacedBy(3.dp)) {
                (if (all) r.notes else r.notes.take(3)).forEach { Change(it) }
                if (r.notes.size > 3) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Row2)
                    .clickable { all = !all }.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (all) "Свернуть" else "Все изменения: ${r.notes.size}", Modifier.weight(1f), Accent, 16.sp, fontWeight = FontWeight.Bold)
                    Icon(if (all) Icons.Rounded.ExpandLess else Icons.Rounded.ArrowForward, null, tint = Accent)
                }
            }
            Failure()
            Big("Скачать", Accent, Ink) { Updater.download(c) }
            Link("Позже") { Updater.visible = false }
            Link("Пропустить эту версию") { Updater.skip(c) }
        }
        Step.Loading -> {
            Heading("Загружается ${r.version}")
            val left = Updater.left
            Note("${mb(Updater.done)} из ${mb(Updater.total)} МБ" + if (left >= 0) ", осталось около " + if (left < 60) "$left с" else "${left / 60} мин" else "")
            Big("Продолжить в фоне", Color(0xFF3A4256), Color.White) { Updater.visible = false }
            Link("Отмена") { Updater.cancel(c) }
        }
        Step.Ready -> {
            Heading("Готово к установке")
            Note("Дальше Android попросит подтвердить установку. Музыка и настройки сохранятся.")
            Failure()
            Big("Установить", Accent, Ink) { Updater.install(c) }
            Link("Позже") { Updater.visible = false }
        }
    }
}

private fun mb(bytes: Long) = "%.1f".format(bytes / 1048576f)

@Composable
private fun Heading(text: String) = Text(text, color = Color.White, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)

@Composable
private fun Note(text: String) = Text(text, Modifier.padding(top = 4.dp, bottom = 14.dp), Color.LightGray, 16.sp, lineHeight = 22.sp)

@Composable
private fun Failure() { if (Updater.error.isNotEmpty()) Text(Updater.error, Modifier.padding(top = 8.dp), Color(0xFFFF8A80), 14.sp) }

/** Строка «Заголовок — подробности»; подробности раскрываются по нажатию */
@Composable
private fun Change(line: String) {
    val name = line.substringBefore(" — ")
    val more = line.substringAfter(" — ", "")
    var open by remember(line) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Row2)
        .clickable(enabled = more.isNotEmpty()) { open = !open }.animateContentSize(smooth()).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(20.dp).clip(Blob(8, .1f)).background(Color(0xFF6A7D9B)))
            Text(name, Modifier.weight(1f).padding(horizontal = 14.dp), Color.White, 16.sp, fontWeight = FontWeight.Bold)
            if (more.isNotEmpty()) Icon(Icons.Rounded.ExpandMore, null, Modifier.rotate(if (open) 180f else 0f), Color.LightGray)
        }
        if (open) Text(more, Modifier.padding(start = 34.dp, top = 8.dp), Color.LightGray, 14.sp, lineHeight = 20.sp)
    }
}

@Composable
private fun Big(text: String, bg: Color, fg: Color, click: () -> Unit) =
    Box(Modifier.padding(top = 18.dp).fillMaxWidth().height(60.dp).pressable(click).clip(RoundedCornerShape(50)).background(bg),
        Alignment.Center) { Label(text, 17, fg, true) }

@Composable
private fun ColumnScope.Link(text: String, click: () -> Unit) =
    Box(Modifier.align(Alignment.CenterHorizontally).pressable(click).padding(20.dp, 14.dp)) { Label(text, 16, Accent, true) }
