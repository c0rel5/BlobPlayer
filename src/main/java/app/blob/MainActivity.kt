@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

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
import androidx.compose.ui.text.font.FontWeight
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

data class Track(val uri: Uri, val title: String, val artist: String)

fun loadTracks(c: Context): List<Track> {
    val base = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val cols = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST)
    return c.contentResolver.query(base, cols, "${MediaStore.Audio.Media.IS_MUSIC}!=0", null,
        "${MediaStore.Audio.Media.DATE_ADDED} DESC")?.use { q ->
        buildList {
            while (q.moveToNext()) add(Track(ContentUris.withAppendedId(base, q.getLong(0)),
                q.getString(1) ?: "Без названия", q.getString(2) ?: "Неизвестен"))
        }
    } ?: emptyList()
}

/** Волнистая «шестерёнка», как на референсе */
class Blob(private val waves: Int = 9, private val depth: Float = .07f, private val turn: Float = 0f) : Shape {
    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val p = Path()
        val r = size.minDimension / 2
        for (i in 0..180) {
            val a = i / 180f * 2 * PI.toFloat()
            val k = r * (1 - depth + depth * cos(waves * a))
            val x = size.width / 2 + k * cos(a + turn)
            val y = size.height / 2 + k * sin(a + turn)
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
        return Outline.Generic(p)
    }
}

fun Modifier.bouncy(onClick: () -> Unit) = composed {
    var down by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (down) .92f else 1f, spring(.45f, 500f), label = "press")
    val click by rememberUpdatedState(onClick)
    scale(s).pointerInput(Unit) {
        detectTapGestures(onPress = { down = true; tryAwaitRelease(); down = false }, onTap = { click() })
    }
}

@Composable
fun Art(uri: Uri?, modifier: Modifier) {
    val c = LocalContext.current
    val img by produceState<ImageBitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching { c.contentResolver.loadThumbnail(uri!!, Size(600, 600), null).asImageBitmap() }.getOrNull()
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
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)

@Composable
fun Btn(icon: ImageVector, modifier: Modifier, bg: Color = Card, fg: Color = Color.White, onClick: () -> Unit) =
    Box(modifier.bouncy(onClick).clip(RoundedCornerShape(50)).background(bg), Alignment.Center) { Icon(icon, null, tint = fg) }

@Composable
fun Snow() {
    val dots = remember { List(45) { Triple(Random.nextFloat(), Random.nextFloat(), Random.nextFloat()) } }
    val t by rememberInfiniteTransition(label = "snow").animateFloat(0f, 1f,
        infiniteRepeatable(tween(18000, easing = LinearEasing)), label = "t")
    Canvas(Modifier.fillMaxSize()) {
        dots.forEach { (x, y, z) ->
            val speed = if (z > .5f) 2 else 1
            drawCircle(Color.White.copy(.25f + z * .5f), 1.5f + z * 3f,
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
        val future = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlayerService::class.java))).buildAsync()
        future.addListener({ player = future.get() }, ContextCompat.getMainExecutor(this))
        setContent {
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
                    CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides Density(d.density * Prefs.ui, d.fontScale)) {
                        player?.let { App(it, tracks.orEmpty()) }
                    }
                    if (Prefs.snow) Snow()
                }
            }
        }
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
        val shown = if (tab == 2) tracks.filter { "${it.title} ${it.artist}".contains(query, true) } else tracks
        LazyColumn(
            Modifier.fillMaxSize().hazeSource(haze).background(Color.Black),
            contentPadding = PaddingValues(16.dp, 110.dp, 16.dp, 210.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (tab == 0 && tracks.isNotEmpty()) item {
                val hero = current ?: tracks[0]
                Box(Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(32.dp))) {
                    Art(hero.uri, Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))))
                    Column(Modifier.align(Alignment.BottomStart).padding(20.dp).padding(end = 80.dp)) {
                        Label(hero.title, 24, bold = true); Label(hero.artist, 14, Color.LightGray)
                    }
                    val spin by rememberInfiniteTransition(label = "spin").animateFloat(0f, 2 * PI.toFloat(),
                        infiniteRepeatable(tween(12000, easing = LinearEasing)), label = "a")
                    Box(Modifier.align(Alignment.BottomEnd).padding(16.dp).size(68.dp)
                        .bouncy { if (current == null) play(tracks, 0) else toggle() }
                        .clip(Blob(turn = spin)).background(Accent), Alignment.Center) {
                        Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = Color(0xFF12325C))
                    }
                }
            }
            if (tab == 0 && tracks.isNotEmpty()) item {
                Box(Modifier.padding(vertical = 8.dp).bouncy { play(tracks.shuffled(), 0) }
                    .clip(RoundedCornerShape(50)).background(Plum).padding(20.dp, 12.dp)) { Label("Перемешать медиатеку") }
            }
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
                        Column(Modifier.weight(1f).bouncy { detail = shown to i }) {
                            Art(shown[i].uri, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(24.dp)))
                            Label(shown[i].title, bold = true); Label(shown[i].artist, 12, Color.Gray)
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            } else itemsIndexed(shown) { i, t ->
                TrackRow(t, t == current, Modifier.animateItem(), { detail = shown to i }) { play(shown, i) }
            }
        }

        // прогрессивное размытие шапки
        Box(Modifier.fillMaxWidth().height(110.dp).hazeEffect(haze, glass) {
            progressive = HazeProgressive.verticalGradient(startIntensity = 1f, endIntensity = 0f)
        })
        Label(listOf("Главная", "Медиатека", "Поиск")[tab], 28, bold = true,
            modifier = Modifier.statusBarsPadding().padding(20.dp, 10.dp))
        Btn(Icons.Rounded.Settings, Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp, 6.dp).size(48.dp)) { settings = true }
        AnimatedVisibility(detail != null, enter = fadeIn() + scaleIn(spring(.75f, 300f), .8f), exit = fadeOut() + scaleOut(targetScale = .9f)) {
            var last by remember { mutableStateOf(detail) }
            if (detail != null) last = detail
            last?.let { (list, i) -> Detail(p, list, i, { play(list, it) }) { detail = null } }
        }

        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            AnimatedVisibility(current != null, enter = slideInVertically { it } + fadeIn()) {
                Row(Modifier.fillMaxWidth().bouncy { full = true }.clip(RoundedCornerShape(28.dp))
                    .hazeEffect(haze, glass).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Art(current?.uri, Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Label(current?.title.orEmpty(), bold = true); Label(current?.artist.orEmpty(), 12, Color.LightGray)
                    }
                    Btn(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, Modifier.size(56.dp, 44.dp),
                        Color.White, Color.Black) { toggle() }
                    Spacer(Modifier.width(6.dp))
                    Btn(Icons.Rounded.SkipNext, Modifier.size(44.dp)) { p.seekToNext() }
                }
            }
            Row(Modifier.clip(RoundedCornerShape(50)).hazeEffect(haze, glass).padding(6.dp)) {
                listOf(Icons.Rounded.Home to "Главная", Icons.Rounded.LibraryMusic to "Медиатека",
                    Icons.Rounded.Search to "Поиск").forEachIndexed { i, (icon, name) ->
                    val bg by animateColorAsState(if (tab == i) Color(0xFF2F4670) else Color.Transparent, label = "tab")
                    Row(Modifier.bouncy { tab = i }.clip(RoundedCornerShape(50)).background(bg)
                        .animateContentSize(spring(.6f, 400f)).padding(20.dp, 12.dp)) {
                        Icon(icon, name, tint = Color.White)
                        if (tab == i) Label(name, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        }

        AnimatedVisibility(full && current != null,
            enter = slideInVertically(spring(.8f, 300f)) { it }, exit = slideOutVertically { it }) {
            current?.let { FullPlayer(p, it, tracks, playing, version, ::toggle) { full = false } }
        }
        if (settings) Settings(p) { settings = false }
    }
}

@Composable
fun TrackRow(t: Track, active: Boolean, modifier: Modifier, onArt: (() -> Unit)? = null, onClick: () -> Unit) {
    Row(modifier.fillMaxWidth().bouncy(onClick).clip(RoundedCornerShape(20.dp))
        .background(if (active) Color(0xFFD6D6DA) else Card).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Art(t.uri, Modifier.size(52.dp).then(if (onArt != null) Modifier.bouncy(onArt) else Modifier).clip(if (active) Blob() else RoundedCornerShape(14.dp)))
        Column(Modifier.padding(start = 14.dp)) {
            Label(t.title, color = if (active) Color.Black else Color.White, bold = true)
            Label(t.artist, 13, Color.Gray)
        }
    }
}

@Composable
fun Seek(value: Float, onSeek: (Float) -> Unit) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val seek by rememberUpdatedState(onSeek)
    Canvas(Modifier.fillMaxWidth().height(32.dp)
        .pointerInput(Unit) { detectTapGestures { seek(it.x / size.width) } }
        .pointerInput(Unit) {
            detectHorizontalDragGestures(
                onDragEnd = { drag?.let { seek(it) }; drag = null }, onDragCancel = { drag = null }
            ) { change, _ -> drag = (change.position.x / size.width).coerceIn(0f, 1f) }
        }) {
        val x = size.width * (drag ?: value).coerceIn(0f, 1f)
        val y = size.height / 2
        drawLine(Color.White.copy(.3f), Offset(x, y), Offset(size.width, y), 5.dp.toPx(), StrokeCap.Round)
        drawLine(Color.White, Offset(0f, y), Offset(x, y), 5.dp.toPx(), StrokeCap.Round)
        drawLine(Color.White, Offset(x, 4f), Offset(x, size.height - 4f), 4.dp.toPx(), StrokeCap.Round)
    }
}

fun time(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

@Composable
fun FullPlayer(p: Player, t: Track, tracks: List<Track>, playing: Boolean, version: Int, toggle: () -> Unit, close: () -> Unit) {
    var queue by remember { mutableStateOf(false) }
    var pos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(t, version) { while (true) { pos = p.currentPosition; delay(250) } }
    BackHandler { if (queue) queue = false else close() }
    val dur = p.duration.coerceAtLeast(1)

    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { } }) {
        // размытая обложка на фоне (Android 12+)
        if (Build.VERSION.SDK_INT >= 31) Art(t.uri, Modifier.fillMaxSize().blur(90.dp).alpha(.4f))
        SharedTransitionLayout(Modifier.fillMaxSize().systemBarsPadding().padding(20.dp)) {
            AnimatedContent(queue, label = "queue") { q ->
                val cover = Modifier.sharedElement(rememberSharedContentState("cover"), this@AnimatedContent)
                if (q) Column {
                    Row(Modifier.fillMaxWidth().bouncy { queue = false }.clip(RoundedCornerShape(36.dp))
                        .background(Color(0xFFD6D6DA)).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Art(t.uri, cover.size(72.dp).clip(Blob(8, .05f)))
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Label(t.title, 18, Color.Black, true); Label(t.artist, 13, Color.DarkGray)
                        }
                        Btn(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, Modifier.size(52.dp), Color.White, Color.Black, toggle)
                    }
                    Label("Далее", 24, bold = true, modifier = Modifier.padding(vertical = 16.dp))
                    val next = (p.currentMediaItemIndex + 1 until p.mediaItemCount).toList()
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        itemsIndexed(next) { _, i ->
                            val n = tracks.find { it.uri.toString() == p.getMediaItemAt(i).mediaId }
                            if (n != null) TrackRow(n, false, Modifier) { p.seekTo(i, 0) }
                        }
                    }
                } else Column(Modifier.fillMaxSize(), Arrangement.SpaceEvenly, Alignment.CenterHorizontally) {
                    Btn(Icons.Rounded.KeyboardArrowDown, Modifier.align(Alignment.Start).size(44.dp), onClick = close)
                    val s by animateFloatAsState(if (playing) 1f else .86f, spring(.45f, 250f), label = "cover")
                    Art(t.uri, cover.fillMaxWidth(if (Prefs.fullCover) 1f else Prefs.cover).aspectRatio(if (Prefs.fullCover) .85f else 1f).scale(s).clip(RoundedCornerShape(if (Prefs.fullCover) 8.dp else 36.dp)))
                    Column(Modifier.fillMaxWidth()) { Label(t.title, 26, bold = true); Label(t.artist, 16, Color.LightGray) }
                    Column {
                        Seek(pos.toFloat() / dur) { p.seekTo((it * dur).toLong()); pos = p.currentPosition }
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                            Label(time(pos), 12, Color.Gray); Label(time(dur.takeIf { it > 1 } ?: 0), 12, Color.Gray)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        Btn(Icons.Rounded.SkipPrevious, Modifier.weight(1f).height(68.dp)) { p.seekToPrevious() }
                        val w by animateFloatAsState(if (playing) 1.3f else 1.7f, spring(.5f, 300f), label = "w")
                        val r by animateDpAsState(if (playing) 22.dp else 40.dp, label = "r")
                        Box(Modifier.weight(w).height(68.dp).bouncy(toggle).clip(RoundedCornerShape(r)).background(Color.White), Alignment.Center) {
                            Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, Modifier.size(34.dp), Color.Black)
                        }
                        Btn(Icons.Rounded.SkipNext, Modifier.weight(1f).height(68.dp)) { p.seekToNext() }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val sh = p.shuffleModeEnabled
                        val rep = p.repeatMode != Player.REPEAT_MODE_OFF
                        Btn(Icons.Rounded.Shuffle, Modifier.size(56.dp, 46.dp), if (sh) Accent else Card, if (sh) Color.Black else Color.White) { p.shuffleModeEnabled = !sh }
                        Btn(Icons.Rounded.Repeat, Modifier.size(56.dp, 46.dp), if (rep) Accent else Card, if (rep) Color.Black else Color.White) {
                            p.repeatMode = if (rep) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ALL
                        }
                        Btn(Icons.Rounded.QueueMusic, Modifier.size(56.dp, 46.dp)) { queue = true }
                    }
                }
            }
        }
    }
}
