package biz.boskovic.opus.player

import android.accessibilityservice.AccessibilityService
import android.app.UiModeManager
import android.content.Intent
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

class RemoteHomeActivity : HomeActivity()

// Android stores the granted service by component name, including on upgrades.
class TclShortcuts : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private val tracker = PressTracker({ delay, run -> handler.postDelayed(run, delay) }, ::open)
    private var captured: String? = null

    internal companion object {
        var connected = false
        var learn: ((RemoteButton) -> Unit)? = null
        private var store: RemoteStore? = null
        fun bindings(context: android.content.Context) =
            store ?: RemoteStore(context.applicationContext).also { store = it }
    }

    override fun onServiceConnected() {
        connected = getSystemService(UiModeManager::class.java).currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        if (connected) bindings(this) else disableSelf()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        connected = false
        handler.removeCallbacksAndMessages(null)
        tracker.clear()
        captured = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!connected) return false
        val button = event.remoteButton() ?: return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            learn?.let { receive ->
                tracker.clear()
                captured = button.id
                learn = null
                handler.post { receive(button) }
                return true
            }
            if (captured == button.id) captured = null
        }
        if (captured == button.id) {
            if (event.action == KeyEvent.ACTION_UP) captured = null
            return true
        }
        val actions = bindings(this).actions(button)
        if (actions.isEmpty()) return false
        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) tracker.start(button.id, actions)
            KeyEvent.ACTION_UP -> tracker.release(button.id, event.isCanceled)
        }
        return true
    }

    private fun open(action: Destination) {
        val path = action.path
        runCatching {
            val intent = when (path.substringBefore(':')) {
                "app" -> Intent(Intent.ACTION_MAIN).setComponent(
                    requireNotNull(HomeApps(packageManager).named(path.substringAfter(':'))).component,
                )
                "home" -> Intent(this, RemoteHomeActivity::class.java)
                "camera", "wall" -> Intent(this, CameraActivity::class.java).putExtra("camera", path.substringAfter(':', ""))
                "sensors" -> Intent(this, RemotePickerActivity::class.java).putExtra("kind", path)
                else -> Intent(this, PlayerActivity::class.java).putExtra("remote", path)
            }
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            Toast.makeText(this, R.string.remote_failed, Toast.LENGTH_SHORT).show()
        }
    }
}
