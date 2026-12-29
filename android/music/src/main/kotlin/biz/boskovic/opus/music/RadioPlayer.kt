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

internal data class RadioLines(val title: String, val detail: String?)

internal fun radioLines(station: String, title: String?, artist: String?, fallback: String?): RadioLines {
    val text = title?.trim().orEmpty()
    val performer = artist?.trim().orEmpty()
    if (text.isEmpty() || text.equals(station, ignoreCase = true)) {
        return RadioLines(station, performer.ifEmpty { fallback })
    }
    val parts = text.split(" - ", " – ", " — ", limit = 2).map { it.trim() }
    val split = parts.size == 2 && parts.all { it.isNotEmpty() } &&
        (performer.isEmpty() || performer.equals(parts[0], ignoreCase = true))
    val by = if (split) parts[0] else performer
    val detail = if (by.isEmpty() || by.equals(station, ignoreCase = true)) station else "$by · $station"
    return RadioLines(if (split) parts[1] else text, detail)
}

// The queue must keep the station identity, even when the session displays a song.
@OptIn(UnstableApi::class)
internal class RadioPlayer(
    delegate: Player, private val context: Context, private val scope: CoroutineScope
) : ForwardingSimpleBasePlayer(delegate) {
    private var broadcast: MediaMetadata? = null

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

    private suspend fun lookup(id: String, artist: String, title: String): ByteArray? {
        val path = "/api/radio/stations/$id/artwork?artist=${Uri.encode(artist)}&title=${Uri.encode(title)}"
        val url = JSONObject(OpusHttp.get(Car.client(context), path)).optString("cover_url")
        if (!url.matches(Regex("/api/pictures/[0-9]+"))) return null
        return image(Opus.url("$url?w=480").toUri())
    }

    private fun load(block: suspend () -> Unit) = scope.launch {
        try {
            block()
            invalidateState()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("RadioPlayer", "Cannot load radio artwork", error)
        }
    }

    init {
        delegate.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                logoJob?.cancel()
                coverJob?.cancel()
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
                val tags = MediaMetadata.Builder().populateFromMetadata(metadata).build()
                if (icy == null && tags.title == null && tags.artist == null && tags.artworkData == null) return
                val next = if (icy == null) tags else tags.buildUpon().setTitle(icy.title).build()
                if (next == broadcast) return
                coverJob?.cancel()
                broadcast = next
                cover = next.artworkData
                val name = item.mediaMetadata.title.toString()
                val lines = radioLines(name, next.title?.toString(), next.artist?.toString(), null)
                val artist = lines.detail?.takeIf { it.endsWith(" · $name") }?.removeSuffix(" · $name")
                if (cover == null && artist != null && lines.title != name) {
                    coverJob = load { cover = lookup(item.mediaId.removePrefix("station:"), artist, lines.title) }
                }
                invalidateState()
            }
        })
    }

    override fun getState(): State {
        val state = super.getState()
        val station = player.currentMediaItem?.mediaMetadata ?: return state
        if (station.mediaType != MediaMetadata.MEDIA_TYPE_RADIO_STATION) return state
        val name = station.title?.toString() ?: return state
        val tags = broadcast
        val base = state.currentMetadata
        val lines = radioLines(name, tags?.title?.toString(), tags?.artist?.toString(),
            base.genre?.toString() ?: station.subtitle?.toString())
        val shown = base.buildUpon().setStation(name)
            .setTitle(lines.title).setDisplayTitle(lines.title)
            .setArtist(lines.detail).setSubtitle(lines.detail)
            .setArtworkUri(if (cover == null && logo == null) station.artworkUri else null)
            .setArtworkData(cover ?: logo, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
            .setAlbumTitle(tags?.albumTitle ?: name)
            .build()
        return state.buildUpon().setPlaylist(state.timeline, state.currentTracks, shown).build()
    }
}
