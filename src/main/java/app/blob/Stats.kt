package app.blob

import android.content.Context
import java.time.LocalDate

data class Entry(val day: LocalDate, val uri: String, val ms: Long, val plays: Int)

object Stats {
    private fun prefs(c: Context) = c.getSharedPreferences("stats", 0)
    fun add(c: Context, uri: String, ms: Long, plays: Int) {
        val key = "${LocalDate.now().toEpochDay()}|$uri"
        val old = prefs(c).getString(key, "0,0")!!.split(",")
        prefs(c).edit().putString(key, "${old[0].toLong() + ms},${old[1].toInt() + plays}").apply()
    }
    fun all(c: Context) = prefs(c).all.map { (k, v) ->
        val (day, uri) = k.split("|", limit = 2); val (ms, n) = (v as String).split(",")
        Entry(LocalDate.ofEpochDay(day.toLong()), uri, ms.toLong(), n.toInt())
    }
}

data class Status(val title: String, val reason: String)

private val losslessTypes = listOf("flac", "wav", "aiff", "alac", "ape")

/** Статус по тому, что и как реально слушали */
fun status(log: List<Entry>, tracks: List<Track>): Status {
    val total = log.sumOf { it.ms }
    if (total < 30 * 60000L) return Status("Новичок", "Послушай ещё ${30 - total / 60000} мин, и статус обновится")
    val byUri = tracks.associateBy { it.uri.toString() }
    // доли считаем только по песням, которые всё ещё есть в медиатеке
    val known = log.filter { it.uri in byUri }
    val heard = known.sumOf { it.ms }.coerceAtLeast(1)
    val lossless = known.filter { e -> losslessTypes.any { byUri.getValue(e.uri).mime.contains(it, true) } }.sumOf { it.ms } * 100 / heard
    if (lossless >= 70) return Status("Lossless-пурист", "$lossless % прослушивания без потерь")
    val artists = known.groupBy { byUri.getValue(it.uri).artist }.mapValues { (_, l) -> l.sumOf { it.ms } }
    val top = artists.maxByOrNull { it.value }
    if (top != null && artists.size > 1 && top.value * 100 / heard >= 50)
        return Status("Преданный фанат", "${top.key}: ${top.value * 100 / heard} % прослушивания")
    val plays = known.groupBy { it.uri }.mapValues { (_, l) -> l.sumOf { it.plays } }
    val all = plays.values.sum()
    val repeat = plays.maxByOrNull { it.value }
    if (repeat != null && repeat.value >= 10 && repeat.value * 100 / all >= 30)
        return Status("На репите", "${byUri.getValue(repeat.key).title}: ${repeat.value} раз")
    var run = 0; var longest = 0; var last: LocalDate? = null
    log.map { it.day }.toSortedSet().forEach { run = if (last?.plusDays(1) == it) run + 1 else 1; last = it; longest = maxOf(longest, run) }
    if (run >= 7 && last != null && !last!!.isBefore(LocalDate.now().minusDays(1))) return Status("Ни дня без музыки", "Дней подряд: $run")
    if (artists.size >= 20) return Status("Исследователь", "Разных исполнителей: ${artists.size}")
    val weekend = log.filter { it.day.dayOfWeek.value >= 6 }.sumOf { it.ms } * 100 / total
    if (weekend >= 55) return Status("Меломан выходного дня", "$weekend % музыки в субботу и воскресенье")
    if (total >= 50 * 3600000L) return Status("Меломан", "Часов с музыкой: ${total / 3600000}")
    return Status("Слушатель", "Часов с музыкой: %.1f".format(total / 3600000f))
}
