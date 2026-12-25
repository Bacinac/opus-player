package biz.boskovic.opus.player

import android.accessibilityservice.AccessibilityService
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

internal enum class TclButton(val scan: Int, val code: Int) {
    CHANNEL(227, 4020),
    MEDIA(236, 4057),
    PRIME(752, 4099);

    companion object {
        fun match(scan: Int, code: Int): TclButton? =
            entries.firstOrNull { it.scan == scan && it.code == code }
    }
}

class TclShortcuts : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!Build.MANUFACTURER.equals("TCL", ignoreCase = true)) return false
        val button = TclButton.match(event.scanCode, event.keyCode) ?: return false
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0) return true
        val target = when (button) {
            TclButton.CHANNEL -> packageManager.getLeanbackLaunchIntentForPackage(HomeOrder.XPLORE)
            TclButton.MEDIA -> Intent(this, HomeActivity::class.java)
            TclButton.PRIME -> Intent(this, PlayerActivity::class.java)
        }
        if (target == null) {
            Log.e("TclShortcuts", "Xplore TV is unavailable")
            return true
        }
        try {
            startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Log.e("TclShortcuts", "Shortcut destination unavailable", e)
        } catch (e: SecurityException) {
            Log.e("TclShortcuts", "Shortcut launch denied", e)
        }
        return true
    }
}
