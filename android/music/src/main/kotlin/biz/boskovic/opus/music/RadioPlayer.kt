package biz.boskovic.opus.music

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.util.Log
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.core.net.toUri
import androidx.media3.datasource.DataSourceBitmapLoader
import biz.boskovic.opus.core.Opus
import biz.boskovic.opus.core.OpusHttp
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.icy.IcyInfo

internal data class Broadcast(val title: String, val artist: String, val station: String, val cover: String?) {
    val detail: String?
        get() = listOf(artist, station.takeUnless { it == title }.orEmpty()).filter { it.isNotBlank() }
            .joinToString(" · ").ifEmpty { null }
}

// The queue must keep the station identity, even when the session displays a song.
@OptIn(UnstableApi::class)
internal class RadioPlayer(
    delegate: Player, private val context: Context, private val scope: CoroutineScope
) : ForwardingSimpleBasePlayer(delegate) {
    private var tags: MediaMetadata? = null
    private var broadcast: Broadcast? = null

    private val bitmaps = DataSourceBitmapLoader.Builder(context).build()
    private var logo: ByteArray? = null
    private var cover: ByteArray? = null
    private var logoJob: Job? = null
    private var coverJob: Job? = null

    private suspend fun image(uri: Uri, stationLogo: Boolean = false): ByteArray {
        val bitmap = bitmaps.loadBitmap(uri).await()
        return withContext(Dispatchers.Default) {
            val out = ByteArrayOutputStream()
            // The host rounds playback art itself. JPEG would turn the list icon's transparent corners black.
            val artwork = if (stationLogo && bitmap.hasAlpha()) {
                createBitmap(bitmap.width, bitmap.height).also { target ->
                    val canvas = Canvas(target)
                    canvas.drawColor(bitmap[bitmap.width / 2, 0])
                    canvas.drawBitmap(bitmap, 0f, 0f, null)
                }
            } else bitmap
            check(artwork.compress(Bitmap.CompressFormat.JPEG, 92, out))
            out.toByteArray()
        }
    }

    private suspend fun lookup(id: String, tags: MediaMetadata): Broadcast {
        val title = Uri.encode(tags.title?.toString().orEmpty())
        val artist = Uri.encode(tags.artist?.toString().orEmpty())
        val path = "/api/radio/stations/$id/artwork?title=$title&artist=$artist"
        val data = JSONObject(OpusHttp.get(Car.client(context), path))
        return Broadcast(data.getString("title"), data.getString("artist"), data.getString("album"),
            data.optString("cover_url").takeIf { it.matches(Regex("/api/pictures/[0-9]+")) })
    }

    private fun load(block: suspend () -> Unit) = scope.launch {
        try {
            block()
            invalidateState()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("RadioPlayer", "Cannot load radio metadata or artwork", error)
        }
    }

    init {
        delegate.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                logoJob?.cancel()
                coverJob?.cancel()
                tags = null
                broadcast = null
                logo = null
                cover = null
                val station = mediaItem?.mediaMetadata
                if (station?.mediaType == MediaMetadata.MEDIA_TYPE_RADIO_STATION) {
                    station.artworkUri?.let { uri -> logoJob = load { logo = image(uri, stationLogo = true) } }
                }
                invalidateState()
            }

            override fun onMetadata(metadata: Metadata) {
                val item = delegate.currentMediaItem ?: return
                if (item.mediaMetadata.mediaType != MediaMetadata.MEDIA_TYPE_RADIO_STATION) return
                val icy = metadata.getFirstEntryOfType(IcyInfo::class.java)
                val fields = MediaMetadata.Builder().populateFromMetadata(metadata).build()
                if (icy == null && fields.title == null && fields.artist == null) return
                val next = if (icy == null) fields else fields.buildUpon().setTitle(icy.title).build()
                if (next == tags) return
                coverJob?.cancel()
                tags = next
                broadcast = null
                cover = null
                invalidateState()
                coverJob = load {
                    val now = lookup(item.mediaId.removePrefix("station:"), next)
                    broadcast = now
                    invalidateState()
                    now.cover?.let { cover = image(Opus.url("$it?w=480").toUri()) }
                }
            }
        })
    }

    override fun getState(): State {
        val state = super.getState()
        val station = player.currentMediaItem?.mediaMetadata ?: return state
        if (station.mediaType != MediaMetadata.MEDIA_TYPE_RADIO_STATION) return state
        val name = station.title?.toString() ?: return state
        val base = state.currentMetadata
        val title = broadcast?.title ?: name
        val detail = broadcast?.detail ?: base.genre ?: station.subtitle
        val shown = base.buildUpon().setStation(name)
            .setTitle(title).setDisplayTitle(title)
            .setArtist(detail).setSubtitle(detail)
            .setArtworkUri(if (cover == null && logo == null) station.artworkUri else null)
            .setArtworkData(cover ?: logo, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
            .setAlbumTitle(name)
            .build()
        return state.buildUpon().setPlaylist(state.timeline, state.currentTracks, shown).build()
    }
}
