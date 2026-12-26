package biz.boskovic.opus.player.television

import java.io.StringReader
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import javax.xml.parsers.SAXParserFactory
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

internal data class Programme(val title: String, val start: Long, val end: Long)

internal data class Channel(
    val key: String,
    val name: String,
    val guide: String,
    val kind: String,
    val address: HttpUrl,
    val replay: String? = null,
    val days: Int = 0,
    val hls: Boolean = false,
) {
    fun archive(show: Programme, now: Long): HttpUrl? {
        val template = replay ?: return null
        if (days <= 0 || show.start > now || now - show.start > days * 86400L || show.end <= show.start) return null
        val expanded = template.replace("\${start}", show.start.toString())
            .replace("\${end}", show.end.toString())
            .replace("{utc}", show.start.toString()).replace("{start}", show.start.toString())
            .replace("{utcend}", show.end.toString()).replace("{end}", show.end.toString())
            .replace("{duration}", (show.end - show.start).toString())
            .replace("{offset}", (now - show.start).toString())
        if (expanded == template || '{' in expanded || '}' in expanded) return null
        return TvList.secure(address.resolve(expanded))
    }
}

internal object TvList {
    private val field = Regex("""([A-Za-z0-9_-]+)="([^"]*)"""")
    private val date = DateTimeFormatter.ofPattern("uuuuMMddHHmmss").withResolverStyle(ResolverStyle.STRICT)

    fun secure(url: HttpUrl?): HttpUrl? =
        url?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() }

    fun url(value: String): HttpUrl? = secure(value.trim().toHttpUrlOrNull())

    fun parse(base: HttpUrl, text: String, label: String): List<Channel> {
        val lines = text.removePrefix("\uFEFF").lineSequence().map { it.trim() }.filter { it.isNotEmpty() }
        require(lines.firstOrNull()?.startsWith("#EXTM3U") == true)
        if (lines.any { it.startsWith("#EXT-X-TARGETDURATION:") || it.startsWith("#EXT-X-STREAM-INF:") }) {
            return listOf(Channel(label, label, "", "live", base, hls = true))
        }
        val channels = linkedMapOf<String, Channel>()
        var info = ""
        for (line in lines) {
            if (line.startsWith("#EXTINF:", true)) info = line.substringAfter(':')
            if (line.startsWith('#')) continue
            val meta = info
            info = ""
            val link = secure(base.resolve(line)) ?: continue
            val fields = field.findAll(meta).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
            val title = meta.replace(field, "").substringAfter(',', "").trim().ifEmpty {
                fields["tvg-name"].orEmpty().trim()
            }.take(160)
            if (title.isBlank()) continue
            val id = fields["tvg-id"].orEmpty().take(180)
            val group = fields["group-title"].orEmpty().lowercase()
            val type = fields["tvg-type"]?.lowercase()
            val duration = meta.substringBefore(' ').substringBefore(',').toDoubleOrNull() ?: -1.0
            val kind = when {
                type == "recording" || group in setOf("recordings", "snimke") -> "recordings"
                type in setOf("movie", "vod", "series") || group == "vod" || duration > 0 -> "vod"
                else -> "live"
            }
            val key = listOf(kind, id, group.take(80), title).joinToString("|")
            val template = fields["catchup-source"]?.let {
                when (fields["catchup"]) {
                    "append" -> link.toString() + it
                    "default", null -> it
                    else -> null
                }
            }
            val days = fields["catchup-days"]?.toIntOrNull()?.coerceIn(0, 31) ?: 0
            channels[key] = Channel(key, title, id, kind, link, template, days)
            require(channels.size <= 10000)
        }
        require(channels.isNotEmpty())
        return channels.values.toList()
    }

    private fun time(value: String?): Long? = runCatching {
        val part = value!!.trim().split(Regex("""\s+"""))
        val zone = ZoneOffset.of(part.getOrElse(1) { "Z" })
        LocalDateTime.parse(part.first().padEnd(14, '0'), date).toEpochSecond(zone)
    }.getOrNull()

    fun guide(text: String, channels: List<Channel>, now: Long = Instant.now().epochSecond): Map<String, List<Programme>> {
        require("<!ENTITY" !in text && !Regex("""<!DOCTYPE[^>]*\[""").containsMatchIn(text))
        val keep = channels.filter { it.guide.isNotBlank() }.groupBy { it.guide }
            .mapValues { (_, entries) -> entries.maxOf { it.days } * 86400L }
        val shows = mutableMapOf<String, MutableList<Programme>>()
        var channel = ""
        var start = 0L
        var end = 0L
        var title = StringBuilder()
        var reading = false
        var count = 0
        var tv = false
        val handler = object : DefaultHandler() {
            override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))

            override fun startElement(uri: String?, local: String?, name: String, attrs: Attributes) {
                when (name) {
                    "tv" -> tv = true
                    "programme" -> {
                        channel = attrs.getValue("channel").orEmpty()
                        start = time(attrs.getValue("start")) ?: 0
                        end = time(attrs.getValue("stop")) ?: 0
                        title = StringBuilder()
                    }
                    "title" -> reading = channel in keep && title.isEmpty()
                }
            }

            override fun characters(chars: CharArray, offset: Int, length: Int) {
                if (reading) title.append(chars, offset, minOf(length, 256 - title.length))
            }

            override fun endElement(uri: String?, local: String?, name: String) {
                if (name == "title") reading = false
                if (name != "programme") return
                val history = keep[channel] ?: return
                if (title.isNotBlank() && start > 0 && end > start && (end > now || start >= now - history) && start <= now + 7 * 86400) {
                    require(++count <= 200000)
                    shows.getOrPut(channel) { mutableListOf() }.add(Programme(title.toString().trim(), start, end))
                }
            }
        }
        SAXParserFactory.newInstance().newSAXParser().parse(InputSource(StringReader(text)), handler)
        require(tv)
        return shows.mapValues { (_, list) -> list.distinctBy { it.start }.sortedBy { it.start } }
    }
}
