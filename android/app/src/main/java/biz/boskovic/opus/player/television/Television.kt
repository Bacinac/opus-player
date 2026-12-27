package biz.boskovic.opus.player.television

import android.content.ActivityNotFoundException
import android.content.Intent
import android.util.AtomicFile
import android.widget.Toast
import androidx.activity.ComponentActivity
import biz.boskovic.opus.player.R
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/** Device-local credentials, never passed back to the OPUS page or its server. */
internal class Television(private val host: ComponentActivity, private val open: (Intent) -> Unit) {
    private val file = AtomicFile(File(host.noBackupFilesDir, "television.json"))
    private val state = if (file.baseFile.exists()) {
        JSONObject(file.readFully().toString(Charsets.UTF_8))
    } else {
        JSONObject().put("sources", JSONObject())
    }
    private val sources = state.getJSONObject("sources")
    private val executor = Executors.newSingleThreadExecutor()
    private val http = OkHttpClient.Builder().followSslRedirects(false).callTimeout(25, TimeUnit.SECONDS).build()
    private var current = ""
    private var channels = emptyList<Channel>()
    private var guide = emptyMap<String, List<Programme>>()
    private var error = ""
    private var loading = false
    private var revision = 0
    private var closed = false

    @Synchronized
    fun close() {
        closed = true
        http.dispatcher.cancelAll()
        executor.shutdownNow()
    }

    private fun save() {
        if (!sources.has(state.optString("default"))) {
            state.put("default", sources.keys().asSequence().firstOrNull().orEmpty())
        }
        val stream = file.startWrite()
        try {
            stream.write(state.toString().toByteArray())
            file.finishWrite(stream)
        } catch (e: IOException) {
            file.failWrite(stream)
            throw e
        }
    }

    private fun launch(intent: Intent) {
        host.runOnUiThread {
            if (!host.isFinishing && !host.isDestroyed) open(intent)
        }
    }

    private fun watch(target: Xplore) {
        host.runOnUiThread {
            if (host.isFinishing || host.isDestroyed) return@runOnUiThread
            try {
                host.startActivity(target.intent())
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(host, R.string.tv_xplore_missing, Toast.LENGTH_LONG).show()
            } catch (_: SecurityException) {
                Toast.makeText(host, R.string.tv_operator_error, Toast.LENGTH_LONG).show()
            }
        }
    }

    @Synchronized
    fun webResult(result: Int) {
        val operator = sources.optJSONObject(A1) ?: return
        when (result) {
            XploreActivity.CLEARED -> sources.remove(A1)
            XploreActivity.PLAYING -> operator.put("status", "connected")
            XploreActivity.SIGN_IN -> operator.put("status", "login")
            XploreActivity.FAILED -> operator.put("status", "failed")
            else -> return
        }
        save()
    }

    private fun fetch(url: HttpUrl, limit: Int): Pair<HttpUrl, String> {
        val request = Request.Builder().url(url).build()
        return http.newCall(request).execute().use { response ->
            require(response.isSuccessful)
            val body = response.body
            require(body.contentLength() <= limit)
            val input = body.byteStream().buffered()
            input.mark(2)
            val compressed = input.read() == 31 && input.read() == 139
            input.reset()
            val source = if (compressed) GZIPInputStream(input) else input
            val result = StringBuilder()
            val buffer = CharArray(8192)
            source.reader(Charsets.UTF_8).use { reader ->
                while (true) {
                    val n = reader.read(buffer)
                    if (n == -1) break
                    require(result.length + n <= limit)
                    result.append(buffer, 0, n)
                }
            }
            response.request.url to result.toString()
        }
    }

    private fun load(id: String, config: JSONObject) {
        val list = requireNotNull(TvList.url(config.getString("url")))
        val xml = config.optString("guide").takeIf { it.isNotBlank() }?.let { requireNotNull(TvList.url(it)) }
        val name = config.getString("name")
        require(name.isNotBlank() && name.length <= 64 && !name.equals("A1 Xplore TV", true))
        loading = true
        error = ""
        executor.execute {
            var issue = "playlist"
            try {
                val (base, text) = fetch(list, 4_000_000)
                val entries = TvList.parse(base, text, name)
                issue = "guide"
                val shows = if (xml == null) emptyMap() else TvList.guide(fetch(xml, 24_000_000).second, entries)
                synchronized(this) {
                    if (!closed) {
                        sources.put(id, config.put("status", "connected"))
                        current = id
                        channels = entries
                        guide = shows
                        revision++
                        issue = "failed"
                        save()
                        if (xml != null && shows.isEmpty()) error = "noGuide"
                    }
                }
            } catch (_: Exception) {
                synchronized(this) {
                    error = issue
                    if (!closed && sources.has(id)) {
                        sources.getJSONObject(id).put("status", "failed")
                        if (id == current) clearList()
                        if (issue != "failed") {
                            try {
                                save()
                            } catch (_: IOException) {
                                error = "failed"
                            }
                        }
                    }
                }
            } finally {
                synchronized(this) { loading = false }
            }
        }
    }

    private fun clearList() {
        current = ""
        channels = emptyList()
        guide = emptyMap()
        revision++
    }

    private fun summary(): JSONObject {
        val items = JSONArray()
        for (id in sources.keys()) {
            val source = sources.getJSONObject(id)
            items.put(JSONObject().put("id", id).put("name", source.getString("name"))
                .put("status", source.optString("status", "login"))
                .put("guide", source.optString("guide").isNotBlank()))
        }
        val stars = sources.optJSONObject(A1)?.optJSONObject("stars")
        val favorites = JSONArray()
        stars?.keys()?.forEach { favorites.put(it.toLong()) }
        return JSONObject().put("xplore", true).put("a1Stars", favorites).put("sources", items).put("defaultId", state.optString("default"))
            .put("current", current).put("revision", revision).put("loading", loading).put("error", error)
    }

    private fun shows(channel: Channel) = guide[channel.guide].orEmpty()

    private fun list(config: JSONObject): JSONArray {
        val now = Instant.now().epochSecond
        val stars = config.optJSONObject("stars")
        val result = JSONArray()
        for ((index, channel) in channels.withIndex()) {
            val slots = shows(channel)
            result.put(JSONObject().put("index", index).put("name", channel.name)
                .put("kind", channel.kind).put("starred", stars?.has(channel.key) == true)
                .put("now", slots.firstOrNull { now >= it.start && now < it.end }?.title.orEmpty())
                .put("guide", slots.any { it.end > now })
                .put("replay", slots.any { channel.archive(it, now) != null }))
        }
        return result
    }

    private fun schedule(channel: Channel): JSONArray {
        val now = Instant.now().epochSecond
        val result = JSONArray()
        for (show in shows(channel)) {
            val replay = channel.archive(show, now) != null
            if (show.end > now || replay) {
                result.put(JSONObject().put("name", show.title).put("start", show.start)
                    .put("end", show.end).put("replay", replay))
            }
        }
        return result
    }

    private fun toggle(config: JSONObject, key: String) {
        val stars = config.optJSONObject("stars") ?: JSONObject()
        if (stars.has(key)) stars.remove(key) else stars.put(key, true)
        config.put("stars", stars)
        save()
    }

    private fun dispatch(request: JSONObject): JSONObject {
        val action = request.getString("action")
        if (action == "state" || loading) return summary()
        if (action !in setOf("list", "schedule")) error = ""
        val id = request.optString("id")
        when (action) {
            "add" -> {
                val address = request.getString("url").trim()
                val guideUrl = request.optString("guide").trim()
                require(address.length <= 4096 && guideUrl.length <= 4096)
                val name = request.getString("name").trim()
                require(sources.length() < 24 && sources.keys().asSequence().none {
                    val previous = sources.getJSONObject(it)
                    previous.getString("name").equals(name, true) || previous.optString("url") == address
                })
                load(UUID.randomUUID().toString(), JSONObject().put("name", name).put("url", address).put("guide", guideUrl))
            }
            "a1" -> {
                if (!sources.has(A1)) {
                    sources.put(A1, JSONObject().put("name", "A1 Xplore TV").put("status", "login"))
                    save()
                } else {
                    launch(Intent(host, XploreActivity::class.java))
                }
            }
            "a1Section" -> {
                require(sources.has(A1))
                val section = request.getString("section")
                require(section == "vod" || section == "recordings")
                launch(Intent(host, XploreActivity::class.java).putExtra(Xplore.SECTION, section))
            }
            "a1Star", "a1Play" -> {
                val config = sources.getJSONObject(A1)
                val asset = request.get("asset")
                require(asset is Int || asset is Long)
                val target = Xplore(Asset.valueOf(request.getString("type")), request.getLong("asset"))
                require(target.type != Asset.VOD_ASSET)
                if (action == "a1Star") {
                    require(target.type == Asset.CHANNEL)
                    toggle(config, target.id.toString())
                } else {
                    watch(target)
                }
            }
            "default" -> {
                require(sources.has(id))
                state.put("default", id)
                save()
            }
            "disconnect" -> {
                require(sources.has(id))
                if (id == A1) {
                    launch(Intent(host, XploreActivity::class.java).putExtra(XploreActivity.CLEAR, true))
                } else {
                    sources.remove(id)
                    if (current == id) clearList()
                    save()
                }
            }
            "load" -> load(id, sources.getJSONObject(id))
            else -> {
                require(id.isNotEmpty() && id == current && request.getInt("revision") == revision)
                val config = sources.getJSONObject(id)
                if (action == "list") return summary().put("channels", list(config))
                val channel = channels[request.getInt("index")]
                when (action) {
                    "star" -> toggle(config, channel.key)
                    "schedule" -> return summary().put("schedule", schedule(channel))
                    "play" -> {
                        val url = if (request.has("start")) {
                            val show = shows(channel).first { it.start == request.getLong("start") }
                            requireNotNull(channel.archive(show, Instant.now().epochSecond))
                        } else channel.address
                        launch(Intent(host, StreamActivity::class.java)
                            .putExtra(StreamActivity.SOURCE, url.toString())
                            .putExtra(StreamActivity.HLS, channel.hls))
                    }
                    else -> error = "invalid"
                }
            }
        }
        return summary()
    }

    @Synchronized
    fun handle(raw: String): String = try {
        require(raw.length <= 12000 && !closed)
        dispatch(JSONObject(raw)).toString()
    } catch (_: Exception) {
        summary().put("error", "invalid").toString()
    }

    private companion object {
        const val A1 = "a1"
    }
}
