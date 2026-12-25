package biz.boskovic.opus.player

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.webkit.CookieManager
import biz.boskovic.opus.core.CrashReporter
import biz.boskovic.opus.core.Opus
import biz.boskovic.opus.core.OpusHttp
import okhttp3.OkHttpClient

class PlayerApp : Application() {
    /** Whatever the page signed in with: the box's own cookie on a television,
     *  the person's on a phone. */
    val http: OkHttpClient by lazy {
        OpusHttp.client(Opus.userAgent(this)) { cookie()?.let { "Cookie" to it } }
    }

    override fun onCreate() {
        super.onCreate()
        CrashReporter.install(this)
        if (Build.MANUFACTURER.equals("TCL", ignoreCase = true) &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        ) {
            val service = ComponentName(this, TclShortcuts::class.java)
            if (packageManager.getComponentEnabledSetting(service) == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) {
                packageManager.setComponentEnabledSetting(
                    service, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP,
                )
            }
        }
    }

    companion object {
        fun cookie(): String? = CookieManager.getInstance().getCookie(Opus.origin.toString())

        fun http(context: Context): OkHttpClient = (context.applicationContext as PlayerApp).http
    }
}
