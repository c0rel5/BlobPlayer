package app.blob

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.*

private const val TOTAL = 2600f
private val Ease = CubicBezierEasing(.3f, 0f, .15f, 1f)

/** Логотип из иконки приложения, нарисован в координатах 108×108 */
fun DrawScope.logo(side: Float, draw: Float = 1f, turn: Float = 0f) {
    val k = side / 62f
    translate(center.x - 54 * k, center.y - 54 * k) {
        scale(k, k, Offset.Zero) {
            drawPath(blobPath(54f, 54f, 31f, 9, .08f, turn), Accent)
            drawCircle(Plum, 11f * draw, Offset(41f, 68f))
            val play = Path().apply {
                moveTo(47f, 40f); quadraticTo(47f, 36f, 51f, 38f); lineTo(69f, 50f)
                quadraticTo(74f, 54f, 69f, 58f); lineTo(51f, 70f); quadraticTo(47f, 72f, 47f, 68f); close()
            }
            scale(draw, draw, Offset(56f, 54f)) { drawPath(play, Color(0xFF12325C)) }
        }
    }
}

/** Заставка: логотип, вокруг разлетаются обложки, собираются обратно, и волна открывает приложение */
@Composable
fun Splash(tracks: List<Track>, done: () -> Unit) {
    val time = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        time.animateTo(TOTAL, tween(TOTAL.toInt(), easing = LinearEasing))
        done()
    }
    fun part(from: Float, to: Float) = Ease.transform(((time.value - from) / (to - from)).coerceIn(0f, 1f))
    val covers = remember(tracks) { tracks.distinctBy { it.album }.take(6) }

    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }, Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val max = hypot(size.width, size.height) * .66f
            val hole = max * part(1900f, TOTAL)
            val ring = max * part(1720f, 2380f)
            val turn = time.value / 2600f
            val back = Path().apply {
                fillType = PathFillType.EvenOdd
                addRect(androidx.compose.ui.geometry.Rect(Offset.Zero, size))
                if (hole > 0) addPath(blobPath(center.x, center.y, hole, 9, .09f, turn))
            }
            drawPath(back, Color(0xFF14243F))
            if (ring > hole) drawPath(Path().apply {
                fillType = PathFillType.EvenOdd
                addPath(blobPath(center.x, center.y, ring, 9, .09f, turn))
                if (hole > 0) addPath(blobPath(center.x, center.y, hole, 9, .09f, turn))
            }, Color(0xFF3F5F8F))
        }
        repeat(6) { i ->
            val cover = Modifier.graphicsLayer {
                val out = part(350f + i * 60f, 950f + i * 60f)
                val back = part(1500f + i * 25f, 1900f + i * 25f)
                val spread = out * (1 - back)
                val a = i * 2 * PI.toFloat() / 6 - 1.9f + time.value / 2400f
                val r = (112 + (i % 2) * 22).dp.toPx() * spread
                translationX = cos(a) * r; translationY = sin(a) * r
                scaleX = spread; scaleY = spread; alpha = spread.coerceIn(0f, 1f)
                rotationZ = (1 - out) * -90f + sin(time.value / 300f + i) * 8f
            }.size((54 + i % 3 * 8).dp).clip(Blob(5 + i, .09f))
            Art(covers.getOrNull(i % covers.size.coerceAtLeast(1))?.uri, cover)
        }
        Canvas(Modifier.size(120.dp).graphicsLayer {
            val come = part(0f, 450f)
            val leave = part(1850f, 2200f)
            val k = (.6f + .4f * come) * (1 + leave * .5f)
            scaleX = k; scaleY = k; alpha = come * (1 - leave)
        }) { logo(size.minDimension * .8f, part(150f, 700f), time.value / 1400f) }
    }
}
