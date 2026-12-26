package biz.boskovic.opus.player.television

import java.net.URI

internal object Site {
    const val HOME = "https://go.a1xploretv.hr/"
    private val chrome = Regex("""\bChrome/(\d+)\.""")

    fun allowed(url: String?): Boolean {
        val uri = runCatching { URI(url ?: return false) }.getOrNull() ?: return false
        return uri.scheme == "https" && uri.rawAuthority in setOf("go.a1xploretv.hr", "go.a1xploretv.hr:443")
    }

    fun login(url: String?): Boolean =
        allowed(url) && URI(url).rawPath.trimEnd('/') == "/login"

    fun desktop(original: String): String {
        val major = requireNotNull(chrome.find(original)).groupValues[1]
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/$major.0.0.0 Safari/537.36 OPUSPlayer/tv"
    }

    fun protectedMedia(top: String?, requester: String?, onlyMedia: Boolean): Boolean =
        onlyMedia && allowed(top) && allowed(requester)
}
