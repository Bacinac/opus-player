package biz.boskovic.opus.player.television

import android.os.Bundle
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.PlayerView
import biz.boskovic.opus.player.R
import okhttp3.OkHttpClient

@OptIn(UnstableApi::class)
class StreamActivity : ComponentActivity() {
    private lateinit var screen: PlayerView
    private var player: ExoPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        screen = PlayerView(this).apply {
            layoutParams = android.view.ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
            setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
        }
        setContentView(screen)
        WindowCompat.getInsetsController(window, screen).hide(WindowInsetsCompat.Type.systemBars())
        screen.requestFocus()
    }

    override fun onStart() {
        super.onStart()
        val address = TvList.url(intent.getStringExtra(SOURCE).orEmpty()) ?: return fail()
        val tracks = DefaultTrackSelector(this)
        tracks.setParameters(tracks.buildUponParameters().setTunnelingEnabled(true))
        // A provider playlist must never inherit the OPUS session or a file data source.
        val http = OkHttpClient.Builder().followSslRedirects(false).addInterceptor { chain ->
            if (TvList.secure(chain.request().url) == null) throw java.io.IOException("Unsupported media origin")
            chain.proceed(chain.request())
        }.build()
        val factory = DefaultMediaSourceFactory(OkHttpDataSource.Factory(http))
        player = ExoPlayer.Builder(this).setTrackSelector(tracks)
            .setMediaSourceFactory(factory).setAudioAttributes(AudioAttributes.DEFAULT, true).build().also {
                screen.player = it
                it.addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) = fail()
                })
                val media = MediaItem.Builder().setUri(address.toString())
                if (intent.getBooleanExtra(HLS, false)) media.setMimeType(MimeTypes.APPLICATION_M3U8)
                it.setMediaItem(media.build())
                it.prepare()
                it.playWhenReady = true
            }
    }

    private fun fail() {
        Toast.makeText(this, R.string.tv_playback_error, Toast.LENGTH_LONG).show()
        finish()
    }

    override fun onStop() {
        screen.player = null
        player?.release()
        player = null
        super.onStop()
    }

    internal companion object {
        const val SOURCE = "stream"
        const val HLS = "hls"
    }
}
