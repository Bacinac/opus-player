package biz.boskovic.opus.player.television

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.graphics.Color
import android.os.SystemClock
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.PermissionRequest
import android.webkit.WebResourceError
import android.widget.Toast
import biz.boskovic.opus.player.R
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewFeature
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import org.json.JSONArray

class XploreActivity : ComponentActivity() {
    private lateinit var screen: FrameLayout
    private lateinit var web: WebView
    private var fullscreen: View? = null
    private var completion: WebChromeClient.CustomViewCallback? = null
    private var last: Sample? = null
    private var active = false
    private val section by lazy { intent.getStringExtra(Xplore.SECTION) }
    private var selectedAt: Long? = null
    private var afterLogin = false
    private val arrows by lazy { assets.open("xplore-focus.js").bufferedReader().use { it.readText() } }
    private var clearing = false
    private var rendererGone = false
    private val metrics by lazy { assets.open("quality.js").bufferedReader().use { it.readText() } }

    private fun read(raw: String?): Sample? {
        if (raw == null || raw == "null" || raw.length > 180) return null
        return runCatching {
            val a = JSONArray(raw)
            check(a.length() == 5)
            Sample(a.getInt(0), a.getInt(1), a.getDouble(2), a.getLong(3), a.getLong(4))
        }.getOrNull()
    }

    private val measure = object : Runnable {
        override fun run() {
            if (!active || rendererGone || clearing) return
            val page = web.url
            if (Site.allowed(page) && !Site.login(page)) {
                web.evaluateJavascript(metrics) { raw ->
                    if (active && !rendererGone && web.url == page) {
                        val sample = read(raw)
                        sample?.report(last)?.let {
                            setResult(PLAYING)
                            Log.i(TAG, it)
                        }
                        last = sample
                    }
                }
            } else {
                if (Site.login(page)) setResult(SIGN_IN)
                last = null
            }
            screen.postDelayed(this, 5000)
        }
    }

    private val chrome = object : WebChromeClient() {
        override fun onPermissionRequest(request: PermissionRequest) {
            val media = PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
            if (!rendererGone && Site.protectedMedia(
                    web.url, request.origin.toString(), request.resources.contentEquals(arrayOf(media)),
                )
            ) {
                request.grant(arrayOf(media))
            } else {
                request.deny()
            }
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            if (fullscreen != null || !Site.allowed(web.url)) {
                callback.onCustomViewHidden()
                return
            }
            fullscreen = view
            completion = callback
            screen.addView(view, MATCH_PARENT, MATCH_PARENT)
            view.requestFocus()
        }

        override fun onHideCustomView() = closeFullscreen()
    }

    private fun closeFullscreen() {
        val view = fullscreen ?: return
        val callback = completion
        fullscreen = null
        completion = null
        screen.removeView(view)
        callback?.onCustomViewHidden()
        if (!rendererGone) web.requestFocus()
    }

    private val client = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val blocked = request.isForMainFrame && !Site.allowed(request.url.toString())
            if (blocked) Log.w(TAG, "Top-level navigation outside A1 was blocked")
            return blocked
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            if (section == null || !Site.allowed(url)) return
            if (Site.login(url)) {
                afterLogin = true
                return
            }
            if (afterLogin) {
                afterLogin = false
                val destination = Xplore.address(section)
                if (url != destination) {
                    view.post { if (!rendererGone && !isFinishing && view.url == url) view.loadUrl(destination) }
                }
                return
            }
            val chosen = selectedAt ?: return
            if (isReload || section != "vod" || SystemClock.elapsedRealtime() - chosen > 4000) return
            val movie = Xplore.film(url) ?: return
            selectedAt = null
            try {
                startActivity(movie.intent())
                if (view.canGoBack()) view.goBack()
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this@XploreActivity, R.string.tv_xplore_missing, Toast.LENGTH_LONG).show()
            } catch (_: SecurityException) {
                Toast.makeText(this@XploreActivity, R.string.tv_operator_error, Toast.LENGTH_LONG).show()
            }
        }

        override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
            last = null
            if (Site.login(url)) setResult(SIGN_IN)
            if (!Site.allowed(url)) {
                view.stopLoading()
                Log.e(TAG, "Unexpected top-level origin")
                failure()
            }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) failure()
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            rendererGone = true
            screen.removeView(view)
            view.destroy()
            failure()
            return true
        }
    }

    private fun failure() {
        Toast.makeText(this, R.string.tv_operator_error, Toast.LENGTH_LONG).show()
        setResult(FAILED)
        finish()
    }

    @SuppressLint("SetJavaScriptEnabled", "MissingOnRenderProcessGone")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        screen = FrameLayout(this)
        screen.setBackgroundColor(Color.BLACK)
        setContentView(screen)
        WindowCompat.getInsetsController(window, screen).hide(WindowInsetsCompat.Type.systemBars())
        WebView.setWebContentsDebuggingEnabled(false)
        web = object : WebView(this) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (!rendererGone && fullscreen == null &&
                    (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN || event.keyCode == KeyEvent.KEYCODE_DPAD_UP) &&
                    Site.login(url)
                ) {
                    val modifier = if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP) KeyEvent.META_SHIFT_ON else 0
                    return super.dispatchKeyEvent(
                        KeyEvent(event.downTime, event.eventTime, event.action, KeyEvent.KEYCODE_TAB, event.repeatCount, modifier),
                    )
                }
                if (section != null && !rendererGone && fullscreen == null && Site.allowed(url) && !Site.login(url)) {
                    when (event.keyCode) {
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                            selectedAt = SystemClock.elapsedRealtime()
                        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (event.action == KeyEvent.ACTION_DOWN) {
                                evaluateJavascript("($arrows)(${event.keyCode})", null)
                            }
                            return true
                        }
                    }
                }
                return super.dispatchKeyEvent(event)
            }
        }
        web.webViewClient = client
        web.webChromeClient = chrome
        web.settings.apply {
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            domStorageEnabled = true
            javaScriptEnabled = true
            mediaPlaybackRequiresUserGesture = false
            userAgentString = Site.desktop(userAgentString)
        }
        screen.addView(web, MATCH_PARENT, MATCH_PARENT)
        web.requestFocus()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    clearing -> return
                    rendererGone -> finish()
                    fullscreen != null -> closeFullscreen()
                    web.canGoBack() && !Site.login(web.url) && web.url != Site.HOME -> web.goBack()
                    else -> finish()
                }
            }
        })
        clearing = intent.getBooleanExtra(CLEAR, false)
        if (clearing) {
            web.clearCache(true)
            val storage = WebStorage.getInstance()
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) {
                WebStorageCompat.deleteBrowsingData(storage) { cleared() }
            } else {
                storage.deleteAllData()
                CookieManager.getInstance().removeAllCookies { cleared() }
            }
        } else {
            web.loadUrl(Xplore.address(section))
        }
    }

    private fun cleared() {
        CookieManager.getInstance().flush()
        setResult(CLEARED)
        finish()
    }

    override fun onResume() {
        super.onResume()
        if (!rendererGone) {
            web.onResume()
            active = true
            screen.post(measure)
        }
    }

    override fun onPause() {
        active = false
        last = null
        screen.removeCallbacks(measure)
        if (!rendererGone) {
            if (!clearing && Site.login(web.url) && !rendererGone && !isFinishing) setResult(SIGN_IN)
            web.onPause()
        }
        super.onPause()
    }

    override fun onDestroy() {
        closeFullscreen()
        if (!rendererGone) {
            screen.removeView(web)
            web.destroy()
        }
        super.onDestroy()
    }

    internal companion object {
        const val CLEAR = "clear"
        const val PLAYING = 1
        const val SIGN_IN = 2
        const val CLEARED = 3
        const val FAILED = 4
        private const val TAG = "OpusWebVideo"
    }
}
