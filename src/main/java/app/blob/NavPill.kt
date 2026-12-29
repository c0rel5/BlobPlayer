package app.blob

import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val tabs = listOf(Icons.Rounded.Home to "Главная", Icons.Rounded.LibraryMusic to "Медиатека", Icons.Rounded.Search to "Поиск")

/** Таблетка вкладок: подсветка перетекает, передний край бежит быстрее заднего */
@Composable
fun NavPill(selected: Int, modifier: Modifier, select: (Int) -> Unit) {
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current.copy(fontSize = 15.sp, color = Color.White)
    val density = LocalDensity.current
    val labels = tabs.map { with(density) { measurer.measure(it.second, style, maxLines = 1).size.width.toDp() } + 8.dp }
    val base = 58.dp
    val move = updateTransition(selected, label = "nav")
    val left by move.animateDp({ if (targetState > initialState) smooth(440, 70) else smooth(300) }, "left") { base * it }
    val right by move.animateDp({ if (targetState > initialState) smooth(300) else smooth(440, 70) }, "right") { base * it + base + labels[it] }

    Row(modifier.padding(6.dp).drawBehind {
        drawRoundRect(Color(0xFF2F4670), Offset(left.toPx(), 0f), Size((right - left).toPx(), size.height),
            CornerRadius(size.height / 2))
    }) {
        tabs.forEachIndexed { i, (icon, name) ->
            val open by animateFloatAsState(if (selected == i) 1f else 0f, smooth(400), label = "open")
            Row(Modifier.pressable { select(i) }.clip(RoundedCornerShape(50)).height(48.dp).padding(horizontal = 17.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, name, Modifier.size(24.dp), Color.White)
                Box(Modifier.width(labels[i] * open).clipToBounds()) {
                    Text(name, Modifier.wrapContentWidth(Alignment.Start, unbounded = true).padding(start = 8.dp),
                        style = style.copy(color = Color.White.copy(open)), maxLines = 1, softWrap = false)
                }
            }
        }
    }
}
