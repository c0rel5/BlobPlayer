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
