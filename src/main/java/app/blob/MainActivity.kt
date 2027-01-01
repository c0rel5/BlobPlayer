@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class, androidx.compose.ui.text.ExperimentalTextApi::class)

package app.blob

import android.Manifest
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat
import androidx.media3.common.*
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import dev.chrisbanes.haze.*
import kotlinx.coroutines.*
import kotlin.math.*
import kotlin.random.Random

val Accent = Color(0xFFA8C7FF)
val Card = Color(0xFF151517)
val Plum = Color(0xFF563E5C)

data class Track(val uri: Uri, val title: String, val artist: String, val album: String, val duration: Long, val mime: String, val ext: String)

fun loadTracks(c: Context): List<Track> {
    val base = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val cols = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.MIME_TYPE,
        MediaStore.Audio.Media.DISPLAY_NAME)
    return c.contentResolver.query(base, cols, "${MediaStore.Audio.Media.IS_MUSIC}!=0", null,
        "${MediaStore.Audio.Media.DATE_ADDED} DESC")?.use { q ->
        buildList {
            while (q.moveToNext()) add(Track(ContentUris.withAppendedId(base, q.getLong(0)),
                q.getString(1) ?: "Без названия", q.getString(2) ?: "Неизвестен", q.getString(3) ?: "", q.getLong(4), q.getString(5) ?: "", (q.getString(6) ?: "").substringAfterLast('.', "").lowercase()))
        }
    } ?: emptyList()
}

/** Волнистая «шестерёнка», как на референсе */
class Blob(private val waves: Int = 9, private val depth: Float = .07f, private val turn: Float = 0f) : Shape {
    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val p = blobPath(size.width / 2, size.height / 2, size.minDimension / 2, waves, depth, turn)
        return Outline.Generic(p)
    }
}

fun blobPath(cx: Float, cy: Float, r: Float, waves: Int, depth: Float, turn: Float): Path {
    val p = Path()
    for (i in 0..180) {
        val a = i / 180f * 2 * PI.toFloat()
        val k = r * (1 - depth + depth * cos(waves * a))
        val x = cx + k * cos(a + turn)
        val y = cy + k * sin(a + turn)
        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    p.close()
    return p
}

fun Modifier.pressable(onClick: () -> Unit) = composed {
    var down by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (down) .96f else 1f, smooth(if (down) 120 else 260), label = "press")
    val click by rememberUpdatedState(onClick)
    scale(s).pointerInput(Unit) {
        detectTapGestures(onPress = { down = true; tryAwaitRelease(); down = false }, onTap = { click() })
    }
}

private val covers = object : android.util.LruCache<Uri, ImageBitmap>(32 * 1024) {
    override fun sizeOf(key: Uri, value: ImageBitmap) = value.width * value.height * 4 / 1024
}

@Composable
fun Art(uri: Uri?, modifier: Modifier, px: Int = 600) {
    val c = LocalContext.current
    // крупные копии лежат в кэше отдельно от обычных
    val key = if (px == 600) uri else uri?.buildUpon()?.fragment("$px")?.build()
    val img by produceState<ImageBitmap?>(key?.let { covers.get(it) } ?: uri?.let { covers.get(it) }, key) {
        value = key?.let { covers.get(it) } ?: withContext(Dispatchers.IO) {
            runCatching { c.contentResolver.loadThumbnail(uri!!, Size(px, px), null).asImageBitmap() }.getOrNull()
                ?.also { covers.put(key!!, it) }
        }
    }
    Box(modifier.background(Color(0xFF28303F)), Alignment.Center) {
        val b = img
        if (b != null) Image(b, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Box(Modifier.fillMaxSize(.7f).clip(Blob()).background(Accent))
    }
}

@Composable
fun Label(t: String, size: Int = 15, color: Color = Color.White, bold: Boolean = false, modifier: Modifier = Modifier) =
    Text(t, modifier, color, size.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        lineHeight = if (size <= 12) (size * 1.3f).sp else TextUnit.Unspecified,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)

@Composable
fun Btn(icon: ImageVector, modifier: Modifier, bg: Color = Card, fg: Color = Color.White, onClick: () -> Unit) =
    Box(modifier.pressable(onClick).clip(RoundedCornerShape(50)).background(bg), Alignment.Center) { Icon(icon, null, tint = fg) }

@Composable
fun Snow() {
    val dots = remember { List(45) { Triple(Random.nextFloat(), Random.nextFloat(), Random.nextFloat()) } }
    val t by rememberInfiniteTransition(label = "snow").animateFloat(0f, 1f,
        infiniteRepeatable(tween(18000, easing = LinearEasing)), label = "t")
    Canvas(Modifier.fillMaxSize()) {
        dots.forEach { (x, y, z) ->
            val speed = if (z > .5f) 2 else 1
            drawCircle(Color.White.copy(.15f + z * .3f), 1.5f + z * 3f,
                Offset((x + .02f * sin((t * 6 + z) * 2 * PI.toFloat())) * size.width, (y + t * speed) % 1f * size.height))
        }
    }
}

class MainActivity : ComponentActivity() {
    private var player by mutableStateOf<MediaController?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Prefs.load(this)
        Me.load(this)
        Landing.spots.clear()
        Landing.active = savedInstanceState == null
        if (savedInstanceState == null) Updater.launched()
        val future = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlayerService::class.java))).buildAsync()
        future.addListener({ player = future.get() }, ContextCompat.getMainExecutor(this))
        setContent {
            LaunchedEffect(Prefs.hideBar) {
                val bars = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
                bars.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                val top = androidx.core.view.WindowInsetsCompat.Type.statusBars()
                if (Prefs.hideBar) bars.hide(top) else bars.show(top)
            }
            MaterialTheme(darkColorScheme(primary = Accent, background = Color.Black)) {
                var tracks by remember { mutableStateOf<List<Track>?>(null) }
                val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
                    tracks = if (ok) loadTracks(this) else emptyList()
                }
                LaunchedEffect(Unit) {
                    ask.launch(if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
                    else Manifest.permission.READ_EXTERNAL_STORAGE)
                }
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    val d = androidx.compose.ui.platform.LocalDensity.current
                    val font = remember {
                        if (assets.list("")?.contains("font.ttf") == true) FontFamily(listOf(400, 700).map {
                            Font("font.ttf", assets, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
                        }) else FontFamily.Default
                    }
                    CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides Density(d.density * Prefs.ui, d.fontScale)) {
                        CompositionLocalProvider(LocalTextStyle provides LocalTextStyle.current.copy(fontFamily = font)) { player?.let { App(it, tracks.orEmpty()) }; UpdateSheet() }
                    }
                    if (Prefs.snow) Snow()
                    var splash by remember { mutableStateOf(savedInstanceState == null) }
                    if (splash) Splash { splash = false }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        Updater.check(this, false) // и при запуске, и когда возвращаются в приложение
    }

    override fun onStop() {
        Prefs.save(this)
        super.onStop()
    }

    override fun onDestroy() {
        player?.release()
        super.onDestroy()
    }
}

@Composable
fun App(p: Player, tracks: List<Track>) {
    var version by remember { mutableIntStateOf(0) }
    DisposableEffect(p) {
        val l = object : Player.Listener { override fun onEvents(player: Player, events: Player.Events) { version++ } }
        p.addListener(l)
        onDispose { p.removeListener(l) }
    }
    val current = remember(version, tracks) { tracks.find { it.uri.toString() == p.currentMediaItem?.mediaId } }
    val playing = remember(version) { p.isPlaying }
    var full by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }
    var settings by remember { mutableStateOf(false) }
    var profile by remember { mutableStateOf(false) }
    var album by remember { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf<Pair<List<Track>, Int>?>(null) }
    var query by remember { mutableStateOf("") }
    val haze = remember { HazeState() }
    val glass = HazeStyle(backgroundColor = Color.Black, tint = HazeTint(Color.Black.copy(.45f)), blurRadius = 28.dp)

    fun play(list: List<Track>, i: Int) {
        p.setMediaItems(list.map {
            MediaItem.Builder().setMediaId(it.uri.toString()).setMediaMetadata(
                MediaMetadata.Builder().setTitle(it.title).setArtist(it.artist).build()).build()
        }, i, 0)
        p.prepare(); p.play()
    }
    fun toggle() { if (p.isPlaying) p.pause() else p.play() }

    Box(Modifier.fillMaxSize()) {
        val formats = activeFormats(tracks)
        val shown = when {
            tab == 2 -> tracks.filter { "${it.title} ${it.artist}".contains(query, true) }
            tab != 2 && formats.isNotEmpty() -> tracks.filter { it.ext in formats }
            else -> tracks
        }
        // цвет большой кнопки считаем здесь, чтобы он не сбрасывался, пока карточка уезжает за экран
        val hero = current?.takeIf { it in shown } ?: shown.firstOrNull()
        val context = androidx.compose.ui.platform.LocalContext.current
        val heroCover by produceState(Accent, hero?.uri, Prefs.tintButtons) {
            val uri = hero?.uri
            value = if (Prefs.tintButtons && uri != null) withContext(Dispatchers.IO) { coverColor(context, uri) } else Accent
        }
        val heroColor by animateColorAsState(heroCover, smooth(600), label = "hero")
        val heroIcon = if (Prefs.tintButtons) lerp(heroColor, Color.Black, .78f) else Color(0xFF12325C)
        LazyColumn(
            Modifier.fillMaxSize().hazeSource(haze).background(Color.Black),
            contentPadding = PaddingValues(16.dp, 110.dp, 16.dp, 210.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (tab == 0 && hero != null) item {
                Box(Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(32.dp))) {
                    Art(hero.uri, Modifier.fillMaxSize().landing("hero", hero.uri, 32.dp))
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))))
                    Column(Modifier.align(Alignment.BottomStart).padding(20.dp).padding(end = 80.dp)) {
                        Label(hero.title, 24, bold = true); Label(hero.artist, 14, Color.LightGray)
                    }
                    val spin by rememberInfiniteTransition(label = "spin").animateFloat(0f, 2 * PI.toFloat(),
                        infiniteRepeatable(tween(12000, easing = LinearEasing)), label = "a")
                    Box(Modifier.align(Alignment.BottomEnd).padding(16.dp).size(68.dp)
                        .pressable { if (current == hero) toggle() else play(shown, 0) }
                        .clip(Blob(turn = spin)).background(heroColor), Alignment.Center) {
                        Icon(if (playing && current == hero) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = heroIcon)
                    }
                }
            }
            if (tab == 0 && shown.isNotEmpty()) item {
                Box(Modifier.padding(vertical = 8.dp).pressable { play(shown.shuffled(), 0) }
                    .clip(RoundedCornerShape(50)).background(Plum).padding(20.dp, 12.dp)) { Label("Перемешать медиатеку") }
            }
            if (tab == 0) item {
                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val albums = shown.filter { it.album.isNotBlank() }.distinctBy { it.album }
                    itemsIndexed(albums) { n, t ->
                        Column(Modifier.width(150.dp).pressable { album = t.album }) {
                            Art(t.uri, Modifier.size(150.dp).then(if (n < 3) Modifier.landing("album$n", t.uri, 24.dp) else Modifier)
                                .clip(RoundedCornerShape(24.dp)))
                            Label(t.album, bold = true); Label(t.artist, 12, Color.Gray)
                        }
                    }
                }
            }
            if (tab == 1) item { FormatChips(tracks) }
            if (tab == 2) item {
                BasicTextField(query, { query = it }, singleLine = true, textStyle = TextStyle(Color.White, 18.sp),
                    cursorBrush = SolidColor(Accent),
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Card).padding(20.dp),
                    decorationBox = { field -> if (query.isEmpty()) Label("Поиск песен", 18, Color.Gray); field() })
            }
            if (tracks.isEmpty()) item { Label("Нет песен или нет доступа к музыке", color = Color.Gray) }
            if (tab == 1 && Prefs.grid) items(shown.indices.chunked(2)) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { i ->
                        Column(Modifier.weight(1f).pressable { detail = shown to i }) {
                            Art(shown[i].uri, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(24.dp)))
                            Label(shown[i].title, bold = true); Label(shown[i].artist, 12, Color.Gray)
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            } else itemsIndexed(shown) { i, t ->
                TrackRow(t, t == current, Modifier.animateItem(smooth(), smooth(), smooth(200)), { detail = shown to i },
                    if (tab == 0 && i < 3) "row$i" else null) { play(shown, i) }
            }
        }

        // прогрессивное размытие шапки
        Box(Modifier.fillMaxWidth().height(110.dp).hazeEffect(haze, glass) {
            progressive = HazeProgressive.verticalGradient(startIntensity = 1f, endIntensity = 0f)
        })
        Label(listOf("Главная", "Медиатека", "Поиск")[tab], 28, bold = true,
            modifier = Modifier.statusBarsPadding().padding(20.dp, 10.dp))
        Btn(Icons.Rounded.Settings, Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp, 6.dp).size(48.dp)) { settings = true }
        Avatar(48, Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 6.dp, end = 68.dp).pressable { profile = true },
            RoundedCornerShape(50))
        album?.let { name ->
            val songs = tracks.filter { it.album == name }
            if (songs.isNotEmpty()) AlbumPage(songs, Modifier.hazeSource(haze), { i, mix -> p.shuffleModeEnabled = mix; play(songs, i) }) { album = null }
        }
        AnimatedVisibility(detail != null, enter = appear() + scaleIn(smooth(), .94f), exit = vanish() + scaleOut(smooth(200), .96f)) {
            var last by remember { mutableStateOf(detail) }
            if (detail != null) last = detail
            last?.let { (list, i) -> Detail(p, list, i, Modifier.hazeSource(haze), { play(list, it) }) { detail = null } }
        }

        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            NavPill(tab, Modifier.clip(RoundedCornerShape(50)).hazeEffect(haze, glass)) { tab = it }
        }

        current?.let { NowPlaying(p, it, tracks, playing, version, full, Modifier.hazeEffect(haze, glass)) { o -> full = o } }
        AnimatedVisibility(settings, enter = slideInVertically(smooth()) { it / 8 } + appear(), exit = slideOutVertically(smooth(220)) { it / 10 } + vanish()) {
            Settings(p, tracks, current, { profile = true }) { settings = false }
        }
        AnimatedVisibility(profile, enter = slideInVertically(smooth()) { it / 8 } + appear(), exit = slideOutVertically(smooth(220)) { it / 10 } + vanish()) {
            ProfilePage(tracks, { play(it, 0) }) { profile = false }
        }
    }
}

@Composable
fun TrackRow(t: Track, active: Boolean, modifier: Modifier, onArt: (() -> Unit)? = null, land: String? = null, onClick: () -> Unit) {
    Row(modifier.fillMaxWidth().pressable(onClick).clip(RoundedCornerShape(20.dp))
        .background(if (active) Color(0xFFD6D6DA) else Card).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Art(t.uri, Modifier.size(52.dp).then(if (onArt != null) Modifier.pressable(onArt) else Modifier)
            .then(if (land != null) Modifier.landing(land, t.uri, 14.dp) else Modifier).clip(if (active) Blob() else RoundedCornerShape(14.dp)))
        Column(Modifier.padding(start = 14.dp)) {
            Label(t.title, color = if (active) Color.Black else Color.White, bold = true)
            Label(t.artist, 13, Color.Gray)
        }
    }
}

@Composable
fun Seek(value: Float, wavy: Boolean, color: Color = Accent, onSeek: ((Float) -> Unit)?) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val seek by rememberUpdatedState(onSeek)
    val phase by rememberInfiniteTransition(label = "wv").animateFloat(0f, 2 * PI.toFloat(),
        infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "p")
    val amp by animateFloatAsState(if (wavy) 1f else 0f, smooth(), label = "amp")
    // без onSeek это просто индикатор: на касания не отвечает (так показана загрузка обновления)
    val touch = if (onSeek == null) Modifier else Modifier
        .pointerInput(Unit) { detectTapGestures { seek?.invoke(it.x / size.width) } }
        .pointerInput(Unit) {
            detectHorizontalDragGestures(
                onDragEnd = { drag?.let { seek?.invoke(it) }; drag = null }, onDragCancel = { drag = null }
            ) { change, _ -> drag = (change.position.x / size.width).coerceIn(0f, 1f) }
        }
    Canvas(Modifier.fillMaxWidth().height(36.dp).then(touch)) {
        val x = size.width * (drag ?: value).coerceIn(0f, 1f)
        val y = size.height / 2
        val gap = 10.dp.toPx()
        if (x + gap < size.width) drawLine(Color(0xFF3D4656), Offset(x + gap, y), Offset(size.width, y), 5.dp.toPx(), StrokeCap.Round)
        val path = Path()
        var px = 0f
        while (px <= (x - gap).coerceAtLeast(0f)) {
            val py = y + sin(px / 9.dp.toPx() - phase) * 3.dp.toPx() * amp
            if (px == 0f) path.moveTo(px, py) else path.lineTo(px, py)
            px += 3f
        }
        drawPath(path, color, style = androidx.compose.ui.graphics.drawscope.Stroke(5.dp.toPx(), cap = StrokeCap.Round))
        drawLine(color, Offset(x, 4f), Offset(x, size.height - 4f), 4.dp.toPx(), StrokeCap.Round)
    }
}

fun time(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

