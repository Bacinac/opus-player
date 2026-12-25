package biz.boskovic.opus.player

import android.app.AlertDialog
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

class RemoteSettingsActivity : ComponentActivity() {
    private val store by lazy { TclShortcuts.bindings(this) }
    private val handler = Handler(Looper.getMainLooper())
    private var dialog: AlertDialog? = null
    private var learning = false
    private var chosen: Pair<RemoteButton, Press>? = null
    private val picker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        val selection = chosen
        chosen = null
        if (data != null && selection != null) {
            confirm(selection.first, selection.second, Destination(
                requireNotNull(data.getStringExtra("path")), requireNotNull(data.getStringExtra("name")),
            ))
        } else main()
    }

    override fun onResume() {
        super.onResume()
        if (dialog?.isShowing != true && chosen == null) main()
    }

    private fun stopLearning() {
        if (!learning) return
        learning = false
        TclShortcuts.learn = null
        handler.removeCallbacksAndMessages(null)
    }

    override fun onPause() {
        stopLearning()
        dialog?.dismiss()
        super.onPause()
    }

    private fun menu(title: String, items: List<String>, back: () -> Unit = ::main, pick: (Int) -> Unit) {
        dialog?.dismiss()
        dialog = AlertDialog.Builder(this).setTitle(title)
            .setItems(items.toTypedArray()) { _, index -> pick(index) }
            .setNegativeButton(android.R.string.cancel) { _, _ -> back() }
            .setOnCancelListener { back() }.show()
    }

    private fun main() {
        val buttons = store.all()
        val add = if (TclShortcuts.connected) R.string.remote_add else R.string.remote_enable
        menu(getString(R.string.remote_control), listOf(getString(add)) + buttons.map { it.label }, { finish() }) {
            when {
                it > 0 -> gestures(buttons[it - 1])
                TclShortcuts.connected -> learn()
                else -> accessibility()
            }
        }
    }

    private fun accessibility() {
        for (action in listOf("android.settings.ACCESSIBILITY_TV_OEM_LINK", Settings.ACTION_ACCESSIBILITY_SETTINGS, Settings.ACTION_SETTINGS)) {
            if (runCatching { startActivity(Intent(action)) }.isSuccess) return
        }
        Toast.makeText(this, R.string.remote_failed, Toast.LENGTH_SHORT).show()
        main()
    }

    private fun learn() {
        learning = true
        menu(getString(R.string.remote_learn), emptyList(), { stopLearning(); main() }) {}
        TclShortcuts.learn = { button ->
            if (learning) {
                stopLearning()
                gestures(button)
            }
        }
        handler.postDelayed({
            stopLearning()
            Toast.makeText(this, R.string.remote_timeout, Toast.LENGTH_SHORT).show()
            main()
        }, 12000)
    }

    private fun gestures(button: RemoteButton) {
        val actions = store.actions(button)
        menu(button.label, Press.entries.map { press ->
            listOfNotNull(getString(press.title), actions[press]?.let { label(it) }).joinToString(" · ")
        }) { index -> destinations(button, Press.entries[index]) }
    }

    private val titles = mapOf(
        "apps" to R.string.remote_apps, "movies" to R.string.remote_movies, "series" to R.string.remote_series,
        "music" to R.string.remote_music, "radio" to R.string.remote_radio, "station" to R.string.remote_station,
        "photos" to R.string.remote_photos, "wall" to R.string.home_cameras, "camera" to R.string.remote_camera,
        "sensors" to R.string.remote_sensors, "remove" to R.string.remote_remove,
    )

    private fun label(action: Destination) = when (action.path) {
        "player" -> "OPUS Player"
        "home" -> "OPUS Home"
        else -> titles[action.path]?.let { getString(it) } ?: action.name
    }

    private fun destinations(button: RemoteButton, press: Press) {
        val options = (listOf("player", "home") + titles.keys).filter {
            it != "remove" || press in store.actions(button)
        }
        menu(getString(press.title), options.map { label(Destination(it)) }, { gestures(button) }) { index ->
            when (val path = options[index]) {
                "apps" -> {
                    val apps = HomeApps(packageManager).installed().filter { it.component.packageName != packageName }
                    menu(getString(R.string.remote_apps), apps.map { it.label }, { destinations(button, press) }) {
                        val app = apps[it]
                        confirm(button, press, Destination("app:" + app.component.packageName, app.label))
                    }
                }
                "station", "camera" -> {
                    chosen = button to press
                    picker.launch(Intent(this, RemotePickerActivity::class.java).putExtra("kind", path))
                }
                else -> confirm(button, press, Destination(path))
            }
        }
    }

    private fun confirm(button: RemoteButton, press: Press, action: Destination) {
        val remove = action.path == "remove"
        val title = listOf(button.label, getString(press.title), label(action)).joinToString(" · ")
        menu(title, listOf(getString(if (remove) R.string.remote_remove else R.string.remote_save)), { gestures(button) }) {
            store.save(button, press, action.takeUnless { remove })
            main()
        }
    }
}
