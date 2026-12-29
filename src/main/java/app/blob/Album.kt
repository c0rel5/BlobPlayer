package app.blob

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

@Composable
fun AlbumPage(songs: List<Track>, modifier: Modifier, play: (Int, Boolean) -> Unit, close: () -> Unit) {
    BackHandler(onBack = close)
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val k by animateFloatAsState(if (shown) 1f else 0f, spring(.7f, 250f), label = "in")
    val card = Color(0xFF151517)
    Box(modifier.fillMaxSize().graphicsLayer { alpha = k.coerceIn(0f, 1f); translationY = (1 - k) * 300 }
        .background(Color.Black).pointerInput(Unit) { detectTapGestures { } }) {
        LazyColumn(contentPadding = PaddingValues(bottom = 220.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            item {
                Box {
                    Art(songs[0].uri, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(40.dp)))
                    Box(Modifier.align(Alignment.BottomEnd).offset(y = 24.dp).size(110.dp).clip(Blob()).background(Color.Black)
                        .padding(7.dp).bouncy { play(0, false) }.clip(Blob()).background(Color.White), Alignment.Center) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(36.dp), Color.Black)
                    }
                }
                Row(Modifier.padding(20.dp), verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        Label(songs[0].album, 34, bold = true); Label(songs[0].artist, 17, bold = true)
                        Label("Песен: ${songs.size} · ${songs.sumOf { it.duration } / 60000} мин", 14, Color.Gray)
                    }
                    Btn(Icons.Rounded.Shuffle, Modifier.size(62.dp, 54.dp)) { play(songs.indices.random(), true) }
                }
            }
            itemsIndexed(songs) { i, t ->
                val top = if (i == 0) 28.dp else 8.dp
                val bottom = if (i == songs.lastIndex) 28.dp else 8.dp
                Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().bouncy { play(i, false) }
                    .clip(RoundedCornerShape(top, top, bottom, bottom)).background(card).padding(18.dp, 14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Label("${i + 1}", 15, Color.Gray, modifier = Modifier.width(32.dp))
                    Label(t.title, 18, modifier = Modifier.weight(1f))
                    Label(time(t.duration), 13, Color.Gray, modifier = Modifier.padding(horizontal = 10.dp))
                    Btn(Icons.Rounded.PlayArrow, Modifier.size(46.dp), Color.White.copy(.2f)) { play(i, false) }
                }
            }
        }
        Btn(Icons.Rounded.ArrowBack, Modifier.statusBarsPadding().padding(12.dp).size(48.dp), Color(0xCC222224), onClick = close)
    }
}
