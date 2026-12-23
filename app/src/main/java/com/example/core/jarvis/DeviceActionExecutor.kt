package com.example.core.jarvis

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import com.example.domain.model.BatterySnapshot
import java.util.Locale

/**
 * Executes real Android device actions deterministically without requiring the LLM.
 * - Torch uses CameraManager.setTorchMode (no CAMERA runtime permission needed on API 23+).
 * - Alarm/Timer use system AlarmClock intents (SET_ALARM normal permission).
 * - Phone/SMS/Calendar/Share open system confirmation UIs (zero silent calls or SMS).
 * - Open App resolves installed launcher apps safely via <queries> (no QUERY_ALL_PACKAGES).
 */
class DeviceActionExecutor(private val context: Context) {

    @Volatile
    private var torchEnabledState: Boolean = false

    fun readBattery(): BatterySnapshot {
        return runCatching {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (intent == null) return BatterySnapshot()
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val pct = if (level >= 0) (level * 100) / scale else -1
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
            val voltage = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
            BatterySnapshot(
                percent = pct,
                isCharging = charging,
                temperatureC = tempTenths / 10f,
                voltageMv = voltage,
            )
        }.getOrDefault(BatterySnapshot())
    }

    fun readBatteryHealth(): String = runCatching {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return "Battery telemetry unavailable on this device."
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val pct = if (level >= 0) (level * 100) / scale else -1
        val tempC = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
        val voltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
        val tech = intent.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY).orEmpty().ifBlank { "unknown" }
        val health = when (intent.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "GOOD"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "OVERHEAT"
            BatteryManager.BATTERY_HEALTH_DEAD -> "DEAD"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "OVER_VOLTAGE"
            BatteryManager.BATTERY_HEALTH_COLD -> "COLD"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "FAILURE"
            else -> "UNKNOWN"
        }
        val plugged = when (intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)) {
            BatteryManager.BATTERY_PLUGGED_AC -> "AC"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
            else -> "Unplugged"
        }
        buildString {
            appendLine("Battery Health: $health")
            appendLine("Level: ${if (pct >= 0) "$pct%" else "unknown"} ($plugged)")
            appendLine("Temp: ${String.format(Locale.US, "%.1f", tempC)}°C · Voltage: ${voltageMv} mV")
            append("Tech: $tech")
        }
    }.getOrElse { "Battery health read failed: ${it.message}" }

    fun readSensorsSummary(): String = runCatching {
        val sm = context.getSystemService(SensorManager::class.java)
            ?: return "SensorManager unavailable."
        val checks = listOf(
            "Accelerometer" to Sensor.TYPE_ACCELEROMETER,
            "Gyroscope" to Sensor.TYPE_GYROSCOPE,
            "Magnetometer (Compass)" to Sensor.TYPE_MAGNETIC_FIELD,
            "Light Sensor" to Sensor.TYPE_LIGHT,
            "Proximity" to Sensor.TYPE_PROXIMITY,
            "Barometer" to Sensor.TYPE_PRESSURE,
        )
        buildString {
            appendLine("Device Sensors (hardware availability):")
            checks.forEach { (label, type) ->
                val s = sm.getDefaultSensor(type)
                if (s != null) {
                    appendLine("• $label: ${s.name} (vendor: ${s.vendor})")
                } else {
                    appendLine("• $label: not present")
                }
            }
        }.trim()
    }.getOrElse { "Sensor readout failed: ${it.message}" }

    fun setTorch(mode: String): Result<String> = runCatching {
        val cm = context.getSystemService(CameraManager::class.java)
            ?: error("CameraManager unavailable on this device.")
        val camId = cm.cameraIdList.firstOrNull { id ->
            val chars = cm.getCameraCharacteristics(id)
            val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            val lensBack = chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            hasFlash && lensBack
        } ?: cm.cameraIdList.firstOrNull { id ->
            cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: error("No hardware flash unit detected.")

        val normalized = mode.lowercase(Locale.US)
        if (normalized == "sos") {
            triggerTorchSos(cm, camId)
            return@runCatching "Torch SOS pulse sequence started (3 short · 3 long · 3 short, auto-off)."
        }

        val target = when (normalized) {
            "on" -> true
            "off" -> false
            else -> !torchEnabledState
        }
        cm.setTorchMode(camId, target)
        torchEnabledState = target
        if (target) "Flashlight turned ON (cameraId=$camId)." else "Flashlight turned OFF (cameraId=$camId)."
    }

    private fun triggerTorchSos(cm: CameraManager, camId: String) {
        Thread {
            val patternMs = longArrayOf(180, 180, 180, 450, 450, 450, 180, 180, 180)
            runCatching {
                for (dur in patternMs) {
                    cm.setTorchMode(camId, true)
                    torchEnabledState = true
                    Thread.sleep(dur)
                    cm.setTorchMode(camId, false)
                    torchEnabledState = false
                    Thread.sleep(160)
                }
            }.onFailure {
                runCatching {
                    cm.setTorchMode(camId, false)
                    torchEnabledState = false
                }
            }
        }.apply { isDaemon = true }.start()
    }

    fun openAppByName(query: String): Result<String> = runCatching {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(mainIntent, 0)
        val q = query.trim().lowercase(Locale.US)
        val match = apps.firstOrNull { ri ->
            val label = ri.loadLabel(pm).toString().lowercase(Locale.US)
            label == q
        } ?: apps.firstOrNull { ri ->
            val label = ri.loadLabel(pm).toString().lowercase(Locale.US)
            label.contains(q) || ri.activityInfo.packageName.lowercase(Locale.US).contains(q)
        } ?: error("No installed launcher app matched '$query'.")

        val pkg = match.activityInfo.packageName
        val label = match.loadLabel(pm).toString()
        val launch = pm.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: error("App '$label' ($pkg) has no launch intent.")
        context.startActivity(launch)
        "Launched $label ($pkg)."
    }

    fun setAlarm(hhmm: String, label: String = "GHOST//WORKER"): Result<String> = runCatching {
        val parts = hhmm.split(":")
        val hour = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: error("Invalid hour in '$hhmm'.")
        val min = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: error("Invalid minute in '$hhmm'.")
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, min)
            putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "GHOST//WORKER" })
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        "Opened Clock alarm screen for ${String.format(Locale.US, "%02d:%02d", hour, min)} (confirm in Clock)."
    }

    fun setTimer(seconds: Int, label: String = "GHOST//WORKER"): Result<String> = runCatching {
        val safeSecs = seconds.coerceIn(1, 86400)
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, safeSecs)
            putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "GHOST//WORKER" })
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        val mins = safeSecs / 60
        val rem = safeSecs % 60
        val human = if (mins > 0 && rem == 0) "${mins}m" else if (mins > 0) "${mins}m ${rem}s" else "${rem}s"
        "Opened Clock timer for $human (confirm in Clock)."
    }

    fun openDialerIntent(number: String): Result<String> = runCatching {
        val cleaned = number.replace(Regex("[^+0-9*#]"), "")
        require(cleaned.length >= 3) { "Invalid phone number '$number'." }
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$cleaned"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        "Opened Phone dialer with $cleaned (no silent call placed — confirm before calling)."
    }

    fun openSmsIntent(number: String, body: String): Result<String> = runCatching {
        val cleaned = number.replace(Regex("[^+0-9]"), "")
        require(cleaned.length >= 3) { "Invalid SMS number '$number'." }
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$cleaned")).apply {
            putExtra("sms_body", body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        "Opened Messages draft to $cleaned (no silent SMS sent — review & send manually)."
    }

    fun openCalendarEventIntent(title: String): Result<String> = runCatching {
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title.ifBlank { "GHOST//WORKER Event" })
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        "Opened Calendar event screen for '$title' (confirm & save in Calendar)."
    }

    fun shareTextIntent(text: String): Result<String> = runCatching {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(send, "Share via")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
        "Opened Android Share sheet (choose destination app to send)."
    }

    fun openBrowserUrl(url: String): Result<String> = runCatching {
        val trimmed = url.trim()
        require(trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true)) {
            "Blocked non-HTTP URL."
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(trimmed))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        "Opened $trimmed in browser."
    }

    fun playAudioUri(uri: String): Result<String> = runCatching {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(uri), "audio/*")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
        "Opened audio track in system player."
    }

    fun handleVolumeOrBrightness(mode: String): Result<String> = runCatching {
        val am = context.getSystemService(AudioManager::class.java)
            ?: error("AudioManager unavailable.")
        when (mode) {
            "brightness" -> {
                val intent = Intent(Settings.ACTION_DISPLAY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                "Opened Display settings so you can adjust brightness safely (no WRITE_SETTINGS permission required)."
            }
            "volume_up" -> {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                "Media volume raised to $cur/$max."
            }
            "volume_down" -> {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                "Media volume lowered to $cur/$max."
            }
            "volume_mute" -> {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                "Media stream muted."
            }
            else -> {
                val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val ring = am.getStreamVolume(AudioManager.STREAM_RING)
                val ringMax = am.getStreamMaxVolume(AudioManager.STREAM_RING)
                "Media volume: $cur/$max · Ring volume: $ring/$ringMax."
            }
        }
    }

    fun isTermuxInstalled(): Boolean = runCatching {
        context.packageManager.getPackageInfo("com.termux", 0)
        true
    }.getOrDefault(false)
}
