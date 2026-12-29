package app.blob

import android.content.Context
import android.media.*
import android.net.Uri
import kotlin.math.*

data class Report(val grid: List<FloatArray>, val rms: Float, val peak: Float, val clipped: Int, val rate: Int, val bits: Int, val mime: String, val kbps: Int)

private const val N = 512
private fun fft(re: FloatArray, im: FloatArray) {
    var j = 0
    for (i in 1 until N) {
        var b = N shr 1
        while (j and b != 0) { j = j xor b; b = b shr 1 }
        j = j or b
        if (i < j) { re[i] = re[j].also { re[j] = re[i] } }
    }
    var len = 2
    while (len <= N) {
        for (s in 0 until N step len) for (k in 0 until len / 2) {
            val a = (-2 * PI * k / len).toFloat()
            val x = s + k; val y = x + len / 2
            val tr = re[y] * cos(a) - im[y] * sin(a); val ti = re[y] * sin(a) + im[y] * cos(a)
            re[y] = re[x] - tr; im[y] = im[x] - ti; re[x] += tr; im[x] += ti
        }
        len *= 2
    }
}

private fun flacBits(c: Context, u: Uri) = runCatching {
    c.contentResolver.openInputStream(u)!!.use { s ->
        val b = ByteArray(26); java.io.DataInputStream(s).readFully(b)
        if (String(b, 0, 4) == "fLaC") (((b[20].toInt() and 1) shl 4) or ((b[21].toInt() and 0xF0) shr 4)) + 1 else 0
    }
}.getOrDefault(0)

/** Декодирует весь файл: спектрограмма, уровни и клиппинг */
fun analyze(c: Context, u: Uri, alive: () -> Boolean): Report? = runCatching {
    val x = MediaExtractor(); x.setDataSource(c, u, null); x.selectTrack(0)
    val f = x.getTrackFormat(0)
    val mime = f.getString(MediaFormat.KEY_MIME)!!
    val rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
    val channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
    val dur = f.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(1)
    val bytes = c.contentResolver.openFileDescriptor(u, "r")!!.use { it.statSize }
    val codec = MediaCodec.createDecoderByType(mime)
    try {
        codec.configure(f, null, null, 0); codec.start()
        val grid = List(44) { FloatArray(22) }
        val info = MediaCodec.BufferInfo()
        var sum = 0.0; var count = 0L; var peak = 0; var clipped = 0; var eos = false
        while (alive()) {
            if (!eos) {
                val i = codec.dequeueInputBuffer(5000)
                if (i >= 0) {
                    val n = x.readSampleData(codec.getInputBuffer(i)!!, 0)
                    if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); eos = true }
                    else { codec.queueInputBuffer(i, 0, n, x.sampleTime, 0); x.advance() }
                }
            }
            val o = codec.dequeueOutputBuffer(info, 5000)
            if (o < 0) continue
            val pcm = codec.getOutputBuffer(o)!!.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer()
            val total = info.size / 2
            for (k in 0 until total) {
                val v = abs(pcm.get(k).toInt())
                sum += v.toDouble() * v; count++; peak = max(peak, v); if (v >= 32767) clipped++
            }
            if (total >= N * channels) {
                val re = FloatArray(N) { pcm.get(it * channels) / 32768f * (.5f - .5f * cos(2 * PI.toFloat() * it / N)) }
                val im = FloatArray(N); fft(re, im)
                val col = grid[(info.presentationTimeUs * 44 / dur).toInt().coerceIn(0, 43)]
                for (row in 0 until 22) {
                    var m = 0f
                    for (b in row * 256 / 22 until (row + 1) * 256 / 22) m = max(m, hypot(re[b], im[b]))
                    col[row] = max(col[row], ((20 * log10(m + 1e-6f) + 40) / 70).coerceIn(0f, 1f))
                }
            }
            codec.releaseOutputBuffer(o, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        }
        fun db(v: Double) = (20 * log10(v / 32768 + 1e-9)).toFloat()
        Report(grid, db(sqrt(sum / count.coerceAtLeast(1))), db(peak.toDouble()), clipped, rate, flacBits(c, u),
            mime.substringAfter('/').uppercase(), (bytes * 8000 / dur).toInt())
    } finally { codec.release(); x.release() }
}.getOrNull()
