package app.blob

import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Имя и аватарка: общие для настроек и профиля */
object Me {
    private const val GUEST = "Гость"
    var name by mutableStateOf(GUEST)
    var avatar by mutableStateOf<ImageBitmap?>(null)

    private fun prefs(c: Context) = c.getSharedPreferences("me", 0)

    fun load(c: Context) {
        // прошлые версии сами записывали "Corei5", даже если имя не меняли
        val stored = prefs(c).getString("name", null)
        name = if (stored == null || (stored == "Corei5" && !prefs(c).getBoolean("named", false))) GUEST else stored
        val saved = prefs(c).getString("avatar", null) ?: return
        avatar = runCatching {
            // content:// остался от прошлой версии, новые аватарки лежат файлом
            val source = if (saved.startsWith("content:")) ImageDecoder.createSource(c.contentResolver, Uri.parse(saved))
            else ImageDecoder.createSource(File(saved))
            decode(source).asImageBitmap()
        }.getOrNull()
    }

    fun rename(c: Context, value: String) {
        name = value.trim().ifEmpty { GUEST }
        prefs(c).edit().putString("name", name).putBoolean("named", name != GUEST).apply()
    }

    /** ImageDecoder сам учитывает поворот фото из EXIF */
    private fun decode(source: ImageDecoder.Source) = ImageDecoder.decodeBitmap(source) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val k = 512f / minOf(info.size.width, info.size.height)
        if (k < 1f) d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
    }

    /** Копируем картинку к себе, чтобы она не пропала, если удалить фото из галереи */
    suspend fun setAvatar(c: Context, u: Uri) {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val bitmap = decode(ImageDecoder.createSource(c.contentResolver, u))
                val file = File(c.filesDir, "avatar.png")
                file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                prefs(c).edit().putString("avatar", file.absolutePath).apply()
                bitmap.asImageBitmap()
            }.getOrNull()
        }
        if (result != null) avatar = result
    }
}

/** Открывает системную галерею */
@Composable
fun rememberAvatarPicker(): () -> Unit {
    val c = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u ->
        if (u != null) scope.launch { Me.setAvatar(c, u) }
    }
    return { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

@Composable
fun Avatar(size: Int, modifier: Modifier, shape: Shape) {
    Box(modifier.size(size.dp).clip(shape).background(Accent), Alignment.Center) {
        val image = Me.avatar
        if (image != null) Image(image, "Аватарка", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else {
            val n = Me.name.trim()
            val initials = (n.take(1) + n.drop(1).takeLast(1).filter { it.isDigit() }).uppercase()
            Label(initials, size / 3, Color.Black, true)
        }
    }
}

/** Буквы мягко проявляются слева направо; разметка при этом не прыгает */
@Composable
fun Reveal(text: String, size: Int, color: Color, bold: Boolean = false, modifier: Modifier = Modifier) {
    val progress = remember(text) { Animatable(0f) }
    LaunchedEffect(text) { progress.animateTo(1f, tween(450 + text.length * 25, easing = LinearEasing)) }
    val tail = 6f
    Text(buildAnnotatedString {
        text.forEachIndexed { i, ch ->
            val a = ((progress.value * (text.length + tail) - i) / tail).coerceIn(0f, 1f)
            withStyle(SpanStyle(color.copy(alpha = color.alpha * a))) { append(ch) }
        }
    }, modifier, fontSize = size.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}
