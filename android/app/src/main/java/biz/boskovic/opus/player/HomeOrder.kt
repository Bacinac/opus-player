package biz.boskovic.opus.player

import android.content.Context
import androidx.core.content.edit

/** The order of the television's doors: arranged on the launcher, followed by
 *  the OPUS Home row. */
internal object HomeOrder {
    const val CAMERAS = "opus:cameras"
    const val XPLORE = "hr.a1.android.tv.xploretv"

    /** The deliberate launcher grid, visible to its contract test. */
    val PRIMARY = listOf(
        "biz.boskovic.opus.player",
        "com.uniqcast.uniqtv.eronet",
        XPLORE,
        "com.netflix.ninja",
        "com.google.android.youtube.tv",
        "com.aspiro.tidal",
        "com.spotify.tv.android",
    )

    private const val PREFS = "opus_home"
    private const val ORDER = "app_order"

    fun items(context: Context): List<String> {
        return ordered(prefs(context).getString(ORDER, "").orEmpty().split(','))
    }

    fun ordered(saved: List<String>): List<String> {
        val defaults = PRIMARY + CAMERAS
        val order = saved.filter { it in defaults }.distinct().toMutableList()
        defaults.forEachIndexed { index, key ->
            if (key !in order) order.add(index, key)
        }
        return order
    }

    fun move(context: Context, key: String, by: Int): Boolean {
        val order = items(context).toMutableList()
        val from = order.indexOf(key)
        val to = (from + by).coerceIn(0, order.lastIndex)
        if (from < 0 || from == to) return false
        order.add(to, order.removeAt(from))
        prefs(context).edit { putString(ORDER, order.joinToString(",")) }
        return true
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
