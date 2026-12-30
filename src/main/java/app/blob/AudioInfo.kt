package app.blob

import java.io.DataInputStream
import java.io.InputStream

/** Настоящие параметры файла из его заголовка */
data class AudioInfo(val name: String, val rate: Int, val bits: Int)

private fun DataInputStream.bytes(n: Int) = ByteArray(n).also { readFully(it) }
private fun DataInputStream.tag() = String(bytes(4), Charsets.ISO_8859_1)
private fun DataInputStream.drop(n: Int) {
    var left = n
    while (left > 0) {
        val k = skipBytes(left)
        if (k > 0) left -= k else { readByte(); left-- }
    }
}
private fun ByteArray.u(i: Int) = this[i].toInt() and 0xFF
private fun ByteArray.le(i: Int, n: Int) = (0 until n).fold(0) { a, k -> a or (u(i + k) shl (8 * k)) }

/** FLAC и WAV; для остального null */
fun readHeader(input: InputStream): AudioInfo? = runCatching {
    val s = DataInputStream(input.buffered())
    var magic = s.tag()
    // перед FLAC иногда приклеен тег ID3 с обложкой
    if (magic.startsWith("ID3")) {
        val h = s.bytes(6)
        val size = (2..5).fold(0) { a, k -> (a shl 7) or (h.u(k) and 0x7F) }
        s.drop(size + if (h.u(1) and 0x10 != 0) 10 else 0)
        magic = s.tag()
    }
    when (magic) {
        "fLaC" -> {
            s.drop(4)
            val b = s.bytes(18)
            val rate = (b.u(10) shl 12) or (b.u(11) shl 4) or (b.u(12) shr 4)
            AudioInfo("FLAC", rate, (((b.u(12) and 1) shl 4) or (b.u(13) shr 4)) + 1)
        }
        "RIFF" -> {
            s.drop(4)
            if (s.tag() != "WAVE") return@runCatching null
            while (true) {
                val id = s.tag()
                val size = Integer.reverseBytes(s.readInt())
                if (id == "fmt ") {
                    val b = s.bytes(16)
                    return@runCatching AudioInfo("WAV", b.le(4, 4), b.le(14, 2))
                }
                if (size < 0) break
                s.drop(size + (size and 1))
            }
            null
        }
        else -> null
    }
}.getOrNull()
