package app.blob

import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures

class PlayerService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        val id = (getSystemService(AUDIO_SERVICE) as android.media.AudioManager).generateAudioSessionId()
        player.audioSessionId = id
        Fx.eq = runCatching { android.media.audiofx.Equalizer(0, id).apply { enabled = true } }.getOrNull()
        player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                commit(player.isPlaying); trackId = item?.mediaId; heard = 0; counted = false
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) = commit(isPlaying)
        })
        setMediaNotificationProvider(androidx.media3.session.DefaultMediaNotificationProvider(this)
            .apply { setSmallIcon(R.drawable.ic_stat) })
        val openApp = android.app.PendingIntent.getActivity(this, 0, android.content.Intent(this, MainActivity::class.java),
            android.app.PendingIntent.FLAG_IMMUTABLE)
        session = MediaSession.Builder(this, player).setSessionActivity(openApp).setCallback(object : MediaSession.Callback {
            override fun onAddMediaItems(
                s: MediaSession, c: MediaSession.ControllerInfo, items: MutableList<MediaItem>
            ) = Futures.immediateFuture(items.map { it.buildUpon().setUri(it.mediaId).build() }.toMutableList())
        }).build()
    }

    private var trackId: String? = null
    private var since = 0L
    private var heard = 0L
    private var counted = false

    private fun commit(playing: Boolean) {
        val now = android.os.SystemClock.elapsedRealtime()
        val track = trackId
        if (track != null && since > 0) {
            val ms = now - since
            heard += ms
            val play = !counted && heard >= 20000
            if (play) counted = true
            Stats.add(this, track, ms, if (play) 1 else 0)
        }
        since = if (playing) now else 0
    }

    override fun onGetSession(info: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        commit(false)
        Fx.eq?.release(); Fx.eq = null
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }
}
