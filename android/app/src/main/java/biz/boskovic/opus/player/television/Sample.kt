package biz.boskovic.opus.player.television

import java.util.Locale

internal data class Sample(
    val width: Int,
    val height: Int,
    val time: Double,
    val total: Long,
    val dropped: Long,
) {
    fun report(first: Sample?): String? {
        if (first == null || width != first.width || height != first.height) return null
        val dt = time - first.time
        val frames = total - first.total
        val lost = dropped - first.dropped
        if (width <= 0 || height <= 0 || !dt.isFinite() || dt !in 3.5..6.5 ||
            frames !in 1L..1000L || lost !in 0L..frames || frames / dt > 160
        ) return null
        return String.format(
            Locale.ROOT, "%dx%d fps=%.2f frames=%d dropped=%d seconds=%.2f",
            width, height, frames / dt, frames, lost, dt,
        )
    }
}
