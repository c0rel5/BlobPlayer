package app.blob

import android.content.Context
import android.net.Uri
import android.util.Size
import androidx.compose.ui.graphics.Color

/** Самый заметный цвет обложки, высветленный так, чтобы на нём читались тёмные значки */
fun coverColor(c: Context, u: Uri): Color = runCatching {
    val small = android.graphics.Bitmap.createScaledBitmap(c.contentResolver.loadThumbnail(u, Size(128, 128), null), 32, 32, true)
    val weight = FloatArray(24)
    val hue = FloatArray(24)
    val sat = FloatArray(24)
    val hsv = FloatArray(3)
    for (x in 0 until 32) for (y in 0 until 32) {
        android.graphics.Color.colorToHSV(small.getPixel(x, y), hsv)
        if (hsv[1] < .2f || hsv[2] < .2f) continue
        val i = (hsv[0] / 15f).toInt().coerceIn(0, 23)
        val w = hsv[1] * hsv[2]
        weight[i] += w; hue[i] += hsv[0] * w; sat[i] += hsv[1] * w
    }
    // почти чёрно-белая обложка: кнопки светло-серые
    if (weight.sum() < 20f) return@runCatching Color(0xFFE3E3E8)
    var best = 0
    for (i in 1 until 24) if (weight[i] > weight[best]) best = i
    Color.hsv((hue[best] / weight[best]).coerceIn(0f, 359f), (sat[best] / weight[best]).coerceIn(.3f, .55f), 1f)
}.getOrDefault(Accent)
