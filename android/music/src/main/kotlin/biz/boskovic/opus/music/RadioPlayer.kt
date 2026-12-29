package biz.boskovic.opus.music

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
internal class RadioPlayer(delegate: Player) : ForwardingSimpleBasePlayer(delegate) {
    private var broadcast: MediaMetadata? = null

    init {
        delegate.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                broadcast = null
                invalidateState()
            }

            override fun onMetadata(metadata: Metadata) {
                if (delegate.currentMediaItem?.mediaMetadata?.mediaType != MediaMetadata.MEDIA_TYPE_RADIO_STATION) return
                val icy = metadata.getFirstEntryOfType(IcyInfo::class.java)
                val tags = MediaMetadata.Builder().populateFromMetadata(metadata).build()
                if (icy == null && tags.title == null && tags.artist == null) return
                broadcast = if (icy == null) tags else tags.buildUpon().setTitle(icy.title).build()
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
            .setAlbumTitle(tags?.albumTitle ?: name)
            .build()
        return state.buildUpon().setPlaylist(state.timeline, state.currentTracks, shown).build()
    }
}
