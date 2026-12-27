package biz.boskovic.opus.player.television

import android.content.Intent
import androidx.core.net.toUri
import java.net.URI

internal enum class Asset { CHANNEL, EVENT, VOD_ASSET }

internal data class Xplore(val type: Asset, val id: Long) {
    init {
        require(id in 1..9007199254740991L)
    }

    val link: String get() = "app://xploretv?id=$id&assetType=${type.name}"

    // Xplore resolves the URI, then reads both typed extras again, also on a warm start.
    fun intent(): Intent = Intent(Intent.ACTION_VIEW, link.toUri())
        .setPackage(PACKAGE)
        .putExtra("id", id)
        .putExtra("assetType", type.name)

    companion object {
        const val PACKAGE = "hr.a1.android.tv.xploretv"
        const val SECTION = "section"

        fun address(section: String?): String = Site.HOME + when (section) {
            "vod" -> "movies"
            "recordings" -> "library"
            else -> ""
        }

        fun film(url: String?): Xplore? {
            if (!Site.allowed(url)) return null
            val path = URI(url).rawPath
            val id = Regex("/movies/([1-9][0-9]{0,15})/?").matchEntire(path)
                ?.groupValues?.get(1)?.toLongOrNull() ?: return null
            return if (id <= 9007199254740991L) Xplore(Asset.VOD_ASSET, id) else null
        }
    }
}
