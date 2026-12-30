package app.blob

import android.net.Uri
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Место обложки на главной, куда она прилетит */
class Spot(val uri: Uri, val rect: Rect, val radius: Float)

object Landing {
    var active by mutableStateOf(false)
    val spots = mutableStateMapOf<String, Spot>()
}

/** Отмечает обложку на главной; пока летит копия, оригинал скрыт */
fun Modifier.landing(key: String, uri: Uri, radius: Dp) = composed {
    val r = with(LocalDensity.current) { radius.toPx() }
    // песня на этом месте могла смениться, а само место нет
    SideEffect {
        val old = Landing.spots[key]
        if (Landing.active && old != null && old.uri != uri) Landing.spots[key] = Spot(uri, old.rect, old.radius)
    }
    onGloballyPositioned {
        if (Landing.active) Landing.spots[key] =
            Spot(uri, Rect(it.positionInRoot(), Size(it.size.width.toFloat(), it.size.height.toFloat())), r)
    }.graphicsLayer { alpha = if (Landing.active) 0f else 1f }
}

/** Плавное превращение волнистой фигуры в скруглённый прямоугольник */
private class Morph(private val k: Float, private val radius: Float, private val waves: Int) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val p = Path()
        val hw = size.width / 2
        val hh = size.height / 2
        val r = radius.coerceAtMost(min(hw, hh))
        for (i in 0..240) {
            val a = i / 240f * 2 * PI.toFloat()
            val cx = cos(a)
            val cy = sin(a)
            // расстояние до края прямоугольника в этом направлении
            var lo = 0f
            var hi = hypot(hw, hh)
            repeat(14) {
                val m = (lo + hi) / 2
                val qx = abs(cx * m) - (hw - r)
                val qy = abs(cy * m) - (hh - r)
                val dist = hypot(max(qx, 0f), max(qy, 0f)) + min(max(qx, qy), 0f) - r
                if (dist > 0) hi = m else lo = m
            }
            val blob = min(hw, hh) * (.91f + .09f * cos(waves * a))
            val len = blob + (lo - blob) * k
            if (i == 0) p.moveTo(hw + cx * len, hh + cy * len) else p.lineTo(hw + cx * len, hh + cy * len)
        }
        p.close()
        return Outline.Generic(p)
    }
}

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

/** Заставка: логотип, вокруг разлетаются обложки и улетают на свои места на главной */
@Composable
fun Splash(done: () -> Unit) {
    val intro = remember { Animatable(0f) }
    val spread = remember { Animatable(0f) }
    val fly = remember { Animatable(0f) }
    val fade = remember { Animatable(1f) }
    val spin by rememberInfiniteTransition(label = "orbit").animateFloat(0f, 6.283f,
        infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "a")
    LaunchedEffect(Unit) {
        intro.animateTo(1f, smooth(550))
        // ждём, пока главная расставит обложки (или музыки нет)
        withTimeoutOrNull(4000) { snapshotFlow { Landing.spots.isNotEmpty() }.first { it } }
        delay(150)
        spread.animateTo(1f, smooth(650))
        delay(450)
        fly.animateTo(1f, tween(950, easing = CubicBezierEasing(.5f, 0f, .15f, 1f)))
        Landing.active = false
        fade.animateTo(0f, tween(250))
        done()
    }
    DisposableEffect(Unit) { onDispose { Landing.active = false } }

    BoxWithConstraints(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        Canvas(Modifier.fillMaxSize()) {
            val far = hypot(size.width, size.height) * .66f
            val hole = far * ((fly.value - .2f) / .8f).coerceIn(0f, 1f)
            val ring = far * (fly.value * 1.4f).coerceIn(0f, 1f)
            val back = Path().apply {
                fillType = PathFillType.EvenOdd
                addRect(Rect(Offset.Zero, size))
                if (hole > 0) addPath(blobPath(center.x, center.y, hole, 9, .09f, spin))
            }
            drawPath(back, Color(0xFF14243F), alpha = if (fly.value >= 1f) 0f else 1f)
            if (ring > hole && fly.value < 1f) drawPath(Path().apply {
                fillType = PathFillType.EvenOdd
                addPath(blobPath(center.x, center.y, ring, 9, .09f, spin))
                if (hole > 0) addPath(blobPath(center.x, center.y, hole, 9, .09f, spin))
            }, Color(0xFF3F5F8F))
        }
        val items = Landing.spots.entries.filter { it.value.rect.left < w && it.value.rect.top < h }.sortedBy { it.key }
        items.forEachIndexed { i, (name, spot) ->
            key(name) {
                Art(spot.uri, Modifier.layout { measurable, c ->
                    val s = spread.value
                    val f = fly.value
                    val a = i * 6.283f / items.size - 1.57f + spin
                    val orbit = (if (i % 2 == 0) 112 else 138).dp.toPx() * s
                    fun mix(from: Float, to: Float) = from + (to - from) * f
                    val start = 62.dp.toPx() * s
                    val width = mix(start, spot.rect.width)
                    val height = mix(start, spot.rect.height)
                    val x = mix(w / 2 + cos(a) * orbit, spot.rect.center.x)
                    val y = mix(h / 2 + sin(a) * orbit, spot.rect.center.y)
                    val placed = measurable.measure(Constraints.fixed(width.roundToInt().coerceAtLeast(0), height.roundToInt().coerceAtLeast(0)))
                    layout(c.maxWidth, c.maxHeight) { placed.place((x - width / 2).roundToInt(), (y - height / 2).roundToInt()) }
                }.graphicsLayer {
                    alpha = fade.value * spread.value.coerceIn(0f, 1f)
                    clip = true
                    shape = Morph(fly.value, spot.radius, 5 + i)
                })
            }
        }
        Canvas(Modifier.fillMaxSize().graphicsLayer {
            val leave = (fly.value * 2.5f).coerceIn(0f, 1f)
            val k = (.6f + .4f * intro.value) * (1 + leave * .4f)
            scaleX = k; scaleY = k; alpha = intro.value * (1 - leave)
        }) { logo(96.dp.toPx(), intro.value, spin) }
    }
}
