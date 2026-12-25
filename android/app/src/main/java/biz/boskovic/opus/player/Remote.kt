package biz.boskovic.opus.player

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.view.KeyEvent
import androidx.core.content.edit
import org.json.JSONObject

internal data class RemoteButton(val id: String, val label: String)
internal data class Destination(val path: String, val name: String = "")

internal object TclRemote {
    private val keys = mapOf(
        (227 to 4020) to ("TCL Channel" to Destination("app:" + HomeOrder.XPLORE, "Xplore TV")),
        (236 to 4057) to ("Media" to Destination("home")),
        (752 to 4099) to ("Prime Video" to Destination("player")),
    )

    fun match(scan: Int, code: Int): RemoteButton? =
        keys[scan to code]?.let { RemoteButton("tcl:$scan:$code", it.first) }

    fun migrate(context: Context, store: RemoteStore) {
        val service = ComponentName(context, TclShortcuts::class.java)
        if (!Build.MANUFACTURER.equals("TCL", true) ||
            context.packageManager.getComponentEnabledSetting(service) != PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        ) return
        keys.forEach { (pair, value) ->
            store.save(requireNotNull(match(pair.first, pair.second)), Press.TAP, value.second)
        }
    }
}

internal enum class Press(val title: Int) {
    TAP(R.string.remote_tap), HOLD(R.string.remote_hold), DOUBLE(R.string.remote_double)
}

internal fun eligible(code: Int, scan: Int): Boolean = when (code) {
    KeyEvent.KEYCODE_UNKNOWN -> scan > 0
    in KeyEvent.KEYCODE_SOFT_LEFT..KeyEvent.KEYCODE_ENDCALL,
    in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_POWER,
    in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z,
    in KeyEvent.KEYCODE_ALT_LEFT..KeyEvent.KEYCODE_AT,
    KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SEARCH, KeyEvent.KEYCODE_MUTE,
    KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_VOLUME_MUTE,
    KeyEvent.KEYCODE_SETTINGS, KeyEvent.KEYCODE_TV_POWER, KeyEvent.KEYCODE_STB_POWER,
    KeyEvent.KEYCODE_AVR_POWER, KeyEvent.KEYCODE_APP_SWITCH, KeyEvent.KEYCODE_ASSIST,
    KeyEvent.KEYCODE_VOICE_ASSIST, KeyEvent.KEYCODE_SLEEP, KeyEvent.KEYCODE_WAKEUP,
    KeyEvent.KEYCODE_PAIRING, KeyEvent.KEYCODE_SYSTEM_NAVIGATION_UP,
    KeyEvent.KEYCODE_SYSTEM_NAVIGATION_DOWN, KeyEvent.KEYCODE_SYSTEM_NAVIGATION_LEFT,
    KeyEvent.KEYCODE_SYSTEM_NAVIGATION_RIGHT, 4077 -> false
    else -> true
}

internal fun KeyEvent.remoteButton(): RemoteButton? {
    if (!eligible(keyCode, scanCode) || isPrintingKey || KeyEvent.isModifierKey(keyCode)) return null
    if (Build.MANUFACTURER.equals("TCL", true)) TclRemote.match(scanCode, keyCode)?.let { return it }
    val input = device ?: return null
    val label = if (keyCode == 0) "#$scanCode" else KeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_")
    return RemoteButton("${input.descriptor}:$keyCode:$scanCode", "${input.name} · $label")
}

internal class RemoteStore(context: Context) {
    private val prefs = context.getSharedPreferences("remote", Context.MODE_PRIVATE)
    private val data = JSONObject(prefs.getString("buttons", "{}") ?: "{}")

    init {
        if (!prefs.contains("buttons")) {
            TclRemote.migrate(context, this)
            persist()
        }
    }

    private fun persist() = prefs.edit { putString("buttons", data.toString()) }

    fun all() = data.keys().asSequence().map { RemoteButton(it, data.getJSONObject(it).getString("label")) }.toList()

    fun actions(button: RemoteButton): Map<Press, Destination> {
        val record = data.optJSONObject(button.id) ?: return emptyMap()
        return Press.entries.mapNotNull { press ->
            record.optJSONObject(press.name)?.let { press to Destination(it.getString("path"), it.optString("name")) }
        }.toMap()
    }

    fun save(button: RemoteButton, press: Press, action: Destination?) {
        val record = data.optJSONObject(button.id) ?: JSONObject().put("label", button.label)
        if (action == null) record.remove(press.name)
        else record.put(press.name, JSONObject().put("path", action.path).put("name", action.name))
        if (record.length() == 1) data.remove(button.id) else data.put(button.id, record)
        persist()
    }
}

internal class PressTracker(
    private val schedule: (Long, () -> Unit) -> Unit,
    private val launch: (Destination) -> Unit,
) {
    private class Stroke(val bindings: Map<Press, Destination>, var held: Boolean = false)
    private val down = mutableMapOf<String, Stroke>()
    private val pending = mutableMapOf<String, Stroke>()

    fun clear() {
        down.clear()
        pending.clear()
    }

    fun start(id: String, bindings: Map<Press, Destination>) {
        val stroke = Stroke(bindings)
        down[id] = stroke
        if (pending.remove(id) != null && Press.DOUBLE in bindings) {
            stroke.held = true
            launch(bindings.getValue(Press.DOUBLE))
        } else if (Press.HOLD in bindings) {
            schedule(500) {
                if (down[id] === stroke) {
                    stroke.held = true
                    launch(bindings.getValue(Press.HOLD))
                }
            }
        } else if (Press.DOUBLE !in bindings) {
            stroke.held = true
            bindings[Press.TAP]?.let(launch)
        }
    }

    fun release(id: String, cancelled: Boolean) {
        val stroke = down.remove(id) ?: return
        if (cancelled || stroke.held) return
        if (Press.DOUBLE !in stroke.bindings) stroke.bindings[Press.TAP]?.let(launch)
        else {
            pending[id] = stroke
            schedule(300) {
                if (pending[id] === stroke) {
                    pending.remove(id)
                    stroke.bindings[Press.TAP]?.let(launch)
                }
            }
        }
    }
}
