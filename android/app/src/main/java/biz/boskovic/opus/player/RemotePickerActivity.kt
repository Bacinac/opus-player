package biz.boskovic.opus.player

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import biz.boskovic.opus.core.OpusHttp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

// Only the main process owns the paired WebView cookie.
class RemotePickerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val kind = intent.getStringExtra("kind")
        val path = when (kind) {
            "station" -> "/api/radio/stations"
            "camera" -> "/api/launcher/cameras"
            else -> "/api/launcher/glance"
        }
        lifecycleScope.launch {
            try {
                val data = JSONObject(OpusHttp.get(PlayerApp.http(this@RemotePickerActivity), path))
                val dialog = AlertDialog.Builder(this@RemotePickerActivity).setOnCancelListener { finish() }
                if (kind == "sensors") {
                    val readings = mapOf("outside" to R.string.home_outside, "living" to R.string.home_living)
                        .mapNotNull { (key, title) ->
                            val sensor = data.optJSONObject(key) ?: return@mapNotNull null
                            if (sensor.isNull("temperature_c")) return@mapNotNull null
                            listOfNotNull(
                                getString(title), getString(R.string.home_temperature, sensor.getString("temperature_c")),
                                if (sensor.isNull("humidity_pct")) null
                                else getString(R.string.home_humidity_value, sensor.getString("humidity_pct")),
                            ).joinToString(" · ")
                        }
                    check(readings.isNotEmpty())
                    dialog.setTitle(R.string.remote_sensors).setMessage(readings.joinToString("\n"))
                        .setPositiveButton(android.R.string.ok) { _, _ -> finish() }
                } else {
                    val stations = kind == "station"
                    val entries = data.getJSONArray(if (stations) "stations" else "cameras")
                    val choices = (0 until entries.length()).map {
                        val row = entries.getJSONObject(it)
                        Destination("$kind:" + row.getString("id"), row.getString(if (stations) "title" else "name"))
                    }
                    check(choices.isNotEmpty())
                    dialog.setTitle(if (stations) R.string.remote_station else R.string.remote_camera)
                        .setItems(choices.map { it.name }.toTypedArray()) { _, index ->
                            val item = choices[index]
                            setResult(RESULT_OK, Intent().putExtra("path", item.path).putExtra("name", item.name))
                            finish()
                        }.setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
                }
                if (!isFinishing) dialog.show()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(this@RemotePickerActivity, R.string.remote_failed, Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }
}
