@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package app.blob

import android.os.Build
import android.content.Context
import android.media.*
import android.net.Uri
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import kotlinx.coroutines.*
import kotlin.math.abs

private val morph = BoundsTransform { _, _ -> smooth(420) }

@Composable
fun NowPlaying(p: Player, t: Track, tracks: List<Track>, playing: Boolean, version: Int, open: Boolean,
               glass: Modifier, setOpen: (Boolean) -> Unit) {
    var page by remember { mutableIntStateOf(0) } // 0 плеер, 1 очередь, 2 текст
    var pos by remember { mutableLongStateOf(0) }
    LaunchedEffect(t, version) { while (true) { pos = p.currentPosition; delay(200) } }
    val dur = p.duration.coerceAtLeast(1)
    val scope = rememberCoroutineScope()
    val dx = remember { Animatable(0f) }
    val dy = remember { Animatable(0f) }
    // смахивание обложки влево и вправо переключает песни
    val swipe = Modifier.pointerInput(t) {
        detectHorizontalDragGestures(onDragEnd = {
            scope.launch {
                val dir = if (dx.value < 0) -1f else 1f
                if (abs(dx.value) > size.width * .22f) {
                    dx.animateTo(dir * size.width * 1.3f, tween(180))
                    if (dir < 0) p.seekToNext() else p.seekToPreviousMediaItem()
                    dx.snapTo(-dir * size.width * 1.3f)
                }
                dx.animateTo(0f, smooth(320))
            }
        }) { _, d -> scope.launch { dx.snapTo(dx.value + d) } }
    }
    fun toggle() { if (p.isPlaying) p.pause() else p.play() }
    val context = LocalContext.current
    val cover by produceState(Accent, t.uri, Prefs.tintButtons) {
        value = if (Prefs.tintButtons) withContext(Dispatchers.IO) { coverColor(context, t.uri) } else Accent
    }
    val accent by animateColorAsState(cover, smooth(600), label = "accent")
    // значки на цветной кнопке: тот же оттенок, но тёмный
    val onAccent = lerp(accent, Color.Black, .78f)
    // боковые кнопки слегка подкрашиваются вместе с главной
    val side = if (Prefs.tintButtons) accent.copy(alpha = .2f) else Color.White.copy(.12f)
    BackHandler(open) { if (page != 0) page = 0 else setOpen(false) }

    SharedTransitionLayout(Modifier.fillMaxSize()) {
        AnimatedContent(if (open) page else -1, label = "player",
            transitionSpec = { appear(350) togetherWith vanish(250) using SizeTransform(clip = false) { _, _ -> smooth(420) } }) { s ->
            @Composable fun key(k: String) = Modifier.sharedBounds(rememberSharedContentState(k), this@AnimatedContent,
                boundsTransform = morph, resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds)
            @Composable fun play(m: Modifier) = Box(key("play").then(m).pressable { toggle() }
                .clip(RoundedCornerShape(if (playing) 24.dp else 40.dp)).background(accent), Alignment.Center) {
                AnimatedContent(playing, label = "icon", transitionSpec = { scaleIn(smooth(220), .6f) + appear(220) togetherWith scaleOut(smooth(160), .6f) + vanish(160) using SizeTransform(clip = false) { _, _ -> smooth(220) } }) {
                    Icon(if (it) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = onAccent)
                }
            }
            if (s < 0) Box(Modifier.fillMaxSize().navigationBarsPadding().padding(10.dp, 0.dp, 10.dp, 86.dp), Alignment.BottomCenter) {
                Row(key("box").fillMaxWidth().pressable { setOpen(true) }.clip(RoundedCornerShape(30.dp)).then(glass).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Art(t.uri, key("art").size(50.dp).clip(RoundedCornerShape(16.dp)))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Label(t.title, bold = true); Label(t.artist, 12, Color.LightGray)
                    }
                    play(Modifier.size(58.dp, 46.dp))
                    Btn(Icons.Rounded.SkipNext, Modifier.padding(start = 6.dp).size(46.dp)) { p.seekToNext() }
                }
            } else Box(key("box").fillMaxSize().graphicsLayer {
                translationY = dy.value; val k = 1f - dy.value / 6000f; scaleX = k; scaleY = k
            }.clip(RoundedCornerShape(if (Prefs.fullCover && s == 0) 0.dp else 36.dp)).background(Color.Black).pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragEnd = { if (dy.value > 260) setOpen(false); scope.launch { dy.animateTo(0f, smooth(320)) } }
                ) { _, d -> scope.launch { dy.snapTo((dy.value + d).coerceAtLeast(0f)) } }
            }) {
                if (Prefs.blur && Build.VERSION.SDK_INT >= 31) Crossfade(t.uri, animationSpec = tween(800), label = "bg") {
                    Art(it, Modifier.fillMaxSize().scale(1.4f).blur(100.dp).alpha(.5f))
                }
                val full = Prefs.fullCover && s == 0
                // обложка от края до края, снизу растворяется в фоне
                if (full) Art(t.uri, key("art").align(Alignment.TopCenter).fillMaxWidth().aspectRatio(.94f)
                    .graphicsLayer { translationX = dx.value; compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        // лёгкая тень сверху, чтобы часы и стрелка читались на светлой обложке
                        drawRect(Brush.verticalGradient(0f to Color.Black.copy(.3f), .2f to Color.Transparent))
                        drawRect(Brush.verticalGradient(0f to Color.Black, .68f to Color.Black, 1f to Color.Transparent),
                            blendMode = BlendMode.DstIn)
                    }.then(swipe), px = 1440)
                Column(Modifier.fillMaxSize().systemBarsPadding().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (s == 0) {
                        // полноэкранная обложка нарисована позади, здесь только место под неё
                        if (Prefs.fullCover) Spacer(Modifier.weight(1f))
                        else Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                            val breathe by animateFloatAsState(if (playing) 1f else .86f, smooth(450), label = "c")
                            Art(t.uri, key("art").fillMaxWidth(Prefs.cover).aspectRatio(1f)
                                .graphicsLayer {
                                    translationX = dx.value; rotationZ = dx.value / 60f
                                    scaleX = breathe; scaleY = breathe
                                    shadowElevation = 60f; shape = RoundedCornerShape(36.dp); clip = true
                                }.then(swipe))
                        }
                        AnimatedContent(t, label = "title", modifier = Modifier.fillMaxWidth(),
                            transitionSpec = { slideInHorizontally(smooth()) { it / 6 } + appear(300) togetherWith slideOutHorizontally(smooth(220)) { -it / 6 } + vanish(160) using SizeTransform(clip = false) { _, _ -> smooth() } }) {
                            Column(Modifier.fillMaxWidth()) { Label(it.title, 28, bold = true); Label(it.artist, 17, Color.White.copy(.6f)) }
                        }
                    } else {
                        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Art(t.uri, key("art").size(68.dp).clip(Blob(8, .05f)))
                            Column(Modifier.padding(start = 14.dp)) { Label(t.title, 20, bold = true); Label(t.artist, 14, Color.LightGray) }
                        }
                        if (s == 2) LyricsView(p, t, Modifier.weight(1f).fillMaxWidth())
                        else LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(p.mediaItemCount) { i ->
                                val n = tracks.find { it.uri.toString() == p.getMediaItemAt(i).mediaId }
                                if (n != null) TrackRow(n, i == p.currentMediaItemIndex, Modifier) { p.seekTo(i, 0) }
                            }
                        }
                    }
                    Seek(pos.toFloat() / dur, playing, accent) { p.seekTo((it * dur).toLong()); pos = p.currentPosition }
                    val c = LocalContext.current
                    val format by produceState("", t) { value = ""; value = withContext(Dispatchers.IO) { format(c, t.uri) } }
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        // равные боковые части держат плашку ровно по центру, пока идёт время
                        Label(time(pos), 13, Color.Gray, modifier = Modifier.weight(1f))
                        Row(Modifier.graphicsLayer { alpha = if (format.isEmpty()) 0f else 1f }.clip(RoundedCornerShape(50))
                            .background(Color.White.copy(.08f)).padding(14.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.GraphicEq, null, Modifier.padding(end = 8.dp).size(16.dp), Color.LightGray)
                            Label(format, 13, Color.LightGray)
                        }
                        Box(Modifier.weight(1f), Alignment.CenterEnd) { Label(time(if (dur > 1) dur else 0), 13, Color.Gray) }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
                        Btn(Icons.Rounded.SkipPrevious, Modifier.weight(1f).height(72.dp), side) { p.seekToPrevious() }
                        play(Modifier.weight(1.5f).height(72.dp))
                        Btn(Icons.Rounded.SkipNext, Modifier.weight(1f).height(72.dp), side) { p.seekToNext() }
                    }
                    Volume(accent)
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        val off = side
                        @Composable fun key(icon: ImageVector, on: Boolean, click: () -> Unit) =
                            Btn(icon, Modifier.size(58.dp, 50.dp), if (on) accent else off, if (on) onAccent else Color.White, click)
                        key(Icons.Rounded.FormatQuote, s == 2) { page = if (s == 2) 0 else 2 }
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            key(Icons.Rounded.Shuffle, p.shuffleModeEnabled) { p.shuffleModeEnabled = !p.shuffleModeEnabled }
                            key(Icons.Rounded.Repeat, p.repeatMode != Player.REPEAT_MODE_OFF) {
                                p.repeatMode = if (p.repeatMode == Player.REPEAT_MODE_OFF) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
                            }
                        }
                        key(Icons.Rounded.QueueMusic, s == 1) { page = if (s == 1) 0 else 1 }
                    }
                }
                if (full) Box(Modifier.align(Alignment.TopStart).statusBarsPadding().padding(8.dp).size(48.dp)
                    .pressable { setOpen(false) }, Alignment.Center) {
                    Icon(Icons.Rounded.KeyboardArrowDown, "Свернуть", Modifier.size(32.dp), Color.White)
                }
            }
        }
    }
}

/** «FLAC · 16-bit · 44.1 kHz»; у сжатых форматов разрядности нет, поэтому без неё */
private fun format(c: Context, u: Uri): String = runCatching {
    var info = c.contentResolver.openInputStream(u)?.use { readHeader(it) }
    if (info == null) {
        val x = MediaExtractor()
        try {
            x.setDataSource(c, u, null); val f = x.getTrackFormat(0)
            var rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var bits = 0
            val name = when (val sub = f.getString(MediaFormat.KEY_MIME)!!.substringAfter('/').lowercase()) {
                "mpeg" -> "MP3"
                "mp4a-latm" -> "AAC"
                else -> sub.uppercase()
            }
            // у ALAC разрядность и частота лежат в настройках декодера
            val cfg = if (name == "ALAC") f.getByteBuffer("csd-0") else null
            if (cfg != null && cfg.remaining() >= 24) {
                val start = cfg.position() + if (cfg.remaining() >= 28) 4 else 0
                bits = cfg.get(start + 5).toInt()
                rate = cfg.getInt(start + 20)
            }
            info = AudioInfo(name, rate, bits)
        } finally { x.release() }
    }
    val (name, rate, bits) = info!!
    val khz = if (rate % 1000 == 0) "${rate / 1000}" else "${rate / 1000f}"
    listOfNotNull(name, if (bits > 0) "$bits-bit" else null, "$khz kHz").joinToString("  ·  ")
}.getOrDefault("")

@Composable
private fun Volume(color: Color) {
    val am = LocalContext.current.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat()
    var v by remember { mutableFloatStateOf(am.getStreamVolume(AudioManager.STREAM_MUSIC) / max) }
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.VolumeDown, null, tint = Color.Gray)
        Box(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Seek(v, false, color) { v = it.coerceIn(0f, 1f); am.setStreamVolume(AudioManager.STREAM_MUSIC, (v * max).toInt(), 0) }
        }
        Icon(Icons.Rounded.VolumeUp, null, tint = Color.Gray)
    }
}
