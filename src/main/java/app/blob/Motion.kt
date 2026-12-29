package app.blob

import androidx.compose.animation.*
import androidx.compose.animation.core.*

/** Все переходы приложения: плавная кривая без отскока */
private val Ease = CubicBezierEasing(.2f, 0f, 0f, 1f)

fun <T> smooth(ms: Int = 380, delay: Int = 0): TweenSpec<T> = tween(ms, delay, Ease)

fun appear(ms: Int = 300) = fadeIn(smooth(ms))
fun vanish(ms: Int = 200) = fadeOut(smooth(ms))
