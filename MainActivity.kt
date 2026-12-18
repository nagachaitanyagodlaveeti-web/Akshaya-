package com.akshaya.akshaya

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telephony.SmsManager
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import java.util.Locale

class MainActivity : FlutterActivity() {

    private lateinit var channel: MethodChannel
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingPick: MethodChannel.Result? = null
    private val pickCode = 4242
    private val permCode = 4243

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        channel = MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "akshaya")
        channel.setMethodCallHandler { call, result ->
            try {
                handle(call, result)
            } catch (e: Exception) {
                result.error("failed", e.message ?: "Something went wrong", null)
            }
        }
        tts = TextToSpeech(this) { status -> ttsReady = status == TextToSpeech.SUCCESS }
    }

    private fun s(c: MethodCall, k: String) = c.argument<String>(k) ?: ""
    private fun i(c: MethodCall, k: String) = c.argument<Number>(k)?.toInt() ?: 0
    private fun d(c: MethodCall, k: String) = c.argument<Number>(k)?.toDouble() ?: 1.0

    private fun handle(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "permissionStatus" -> result.success(permissionStatus())
            "requestPermissions" -> { requestPerms(); result.success(true) }
            "openA11ySettings" -> { go(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); result.success(true) }
            "openWriteSettings" -> {
                go(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
                result.success(true)
            }
            "openApp" -> result.success(openApp(s(call, "name")))
            "setAlarm" -> result.success(setAlarm(i(call, "hour"), i(call, "minute")))
            "setTimer" -> result.success(setTimer(i(call, "seconds")))
            "call" -> result.success(callNumber(s(call, "target")))
            "sms" -> result.success(sendSms(s(call, "target"), s(call, "text")))
            "battery" -> result.success(battery())
            "flashlight" -> result.success(flashlight(call.argument<Boolean>("on") ?: true))
            "volume" -> result.success(volume(s(call, "mode"), call.argument<Number>("level")?.toInt()))
            "brightness" -> result.success(brightness(i(call, "percent")))
            "openSettings" -> result.success(openSettings(s(call, "kind")))
            "a11y" -> result.success(a11y(s(call, "action"), call.argument<String>("text")))
            "startListening" -> { startListening(s(call, "lang")); result.success(true) }
            "stopListening" -> { recognizer?.stopListening(); result.success(true) }
            "speak" -> { speak(s(call, "text"), s(call, "lang"), d(call, "rate"), d(call, "pitch")); result.success(true) }
            "stopSpeaking" -> { tts?.stop(); result.success(true) }
            "modelStatus" -> result.success(Brain.status(this))
            "pickModel" -> pickModel(result)
            "loadModel" -> Brain.load(this, result)
            "generate" -> Brain.generate(s(call, "prompt"), result)
            "deleteModel" -> result.success(Brain.delete(this))
            else -> result.notImplemented()
        }
    }

    // ---------- helpers ----------

    private fun has(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun go(intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }

    private fun permissionStatus(): Map<String, Boolean> = mapOf(
        "mic" to has(Manifest.permission.RECORD_AUDIO),
        "phone" to has(Manifest.permission.CALL_PHONE),
        "sms" to has(Manifest.permission.SEND_SMS),
        "contacts" to has(Manifest.permission.READ_CONTACTS),
        "accessibility" to (AkshayaAccessibilityService.instance != null),
        "writeSettings" to Settings.System.canWrite(this)
    )

    private fun requestPerms() {
        val list = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.SEND_SMS,
            Manifest.permission.READ_CONTACTS
        )
        if (Build.VERSION.SDK_INT >= 33) list.add(Manifest.permission.POST_NOTIFICATIONS)
        ActivityCompat.requestPermissions(this, list.toTypedArray(), permCode)
    }

    // ---------- phone actions ----------

    private fun openApp(name: String): String {
        val q = name.lowercase(Locale.ROOT).trim()
        val pm = packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(launcher, 0)
        val match = apps.firstOrNull { it.loadLabel(pm).toString().lowercase(Locale.ROOT) == q }
            ?: apps.firstOrNull { it.loadLabel(pm).toString().lowercase(Locale.ROOT).contains(q) }
            ?: return "I could not find an app called $name."
        val label = match.loadLabel(pm).toString()
        val intent = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
            ?: return "I could not open $label."
        go(intent)
        return "Opened $label."
    }

    private fun setAlarm(hour: Int, minute: Int): String {
        go(
            Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, hour)
                .putExtra(AlarmClock.EXTRA_MINUTES, minute)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        )
        return "Alarm set for %02d:%02d.".format(hour, minute)
    }

    private fun setTimer(seconds: Int): String {
        go(
            Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        )
        val label = if (seconds >= 60) "${seconds / 60} minutes" else "$seconds seconds"
        return "Timer set for $label."
    }

    private fun resolveNumber(target: String): String? {
        if (target.count { it.isDigit() } >= 5) return target.replace(Regex("[^0-9+]"), "")
        if (!has(Manifest.permission.READ_CONTACTS)) return null
        val cursor = contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
            arrayOf("%$target%"),
            null
        )
        cursor?.use { if (it.moveToFirst()) return it.getString(0) }
        return null
    }

    private fun callNumber(target: String): String {
        if (!has(Manifest.permission.CALL_PHONE)) return "I need the Phone permission. Open Settings in my app and tap Allow."
        val number = resolveNumber(target) ?: return "I could not find a number for $target."
        go(Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(number))))
        return "Calling $target."
    }

    @Suppress("DEPRECATION")
    private fun sendSms(target: String, text: String): String {
        if (!has(Manifest.permission.SEND_SMS)) return "I need the Messages permission. Open Settings in my app and tap Allow."
        val number = resolveNumber(target) ?: return "I could not find a number for $target."
        val sms: SmsManager = if (Build.VERSION.SDK_INT >= 31)
            getSystemService(SmsManager::class.java) else SmsManager.getDefault()
        sms.sendMultipartTextMessage(number, null, sms.divideMessage(text), null, null)
        return "Message sent to $target."
    }

    private fun battery(): String {
        val i = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val pct = if (level < 0) 0 else level * 100 / scale
        return "Battery is at $pct percent" + (if (charging) " and charging." else ".")
    }

    private fun flashlight(on: Boolean): String {
        val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return "This phone has no flashlight."
        cm.setTorchMode(id, on)
        return if (on) "Flashlight on." else "Flashlight off."
    }

    private fun volume(mode: String, level: Int?): String {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val stream = AudioManager.STREAM_MUSIC
        when (mode) {
            "up" -> am.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            "down" -> am.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            "mute" -> am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
            "unmute" -> am.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
            "set" -> {
                val max = am.getStreamMaxVolume(stream)
                am.setStreamVolume(stream, max * (level ?: 50) / 100, AudioManager.FLAG_SHOW_UI)
            }
        }
        return "Volume changed."
    }

    private fun brightness(percent: Int): String {
        if (!Settings.System.canWrite(this)) return "I need the Modify system settings permission. Open Settings in my app."
        Settings.System.putInt(
            contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        )
        Settings.System.putInt(
            contentResolver, Settings.System.SCREEN_BRIGHTNESS,
            percent.coerceIn(0, 100) * 255 / 100
        )
        return "Brightness set to $percent percent."
    }

    private fun openSettings(kind: String): String {
        val action = when (kind) {
            "wifi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "airplane" -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
            "location" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        go(Intent(action))
        return "Opened $kind settings."
    }

    private fun a11y(action: String, text: String?): String {
        val svc = AkshayaAccessibilityService.instance
            ?: return "Accessibility control is off. Open Settings in my app and turn it on."
        return svc.perform(action, text)
    }

    // ---------- voice ----------

    private fun startListening(lang: String) {
        if (!has(Manifest.permission.RECORD_AUDIO)) {
            channel.invokeMethod("onListenEnd", "no_permission")
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            channel.invokeMethod("onListenEnd", "unavailable")
            return
        }
        recognizer?.destroy()
        // On Android 13+ prefer the strictly on-device recognizer (audio never leaves the phone).
        val r = if (Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(this))
            SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
        else SpeechRecognizer.createSpeechRecognizer(this)

        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(t: Int, p: Bundle?) {}
            override fun onError(error: Int) {
                channel.invokeMethod("onListenEnd", "error_$error")
            }
            override fun onResults(res: Bundle?) {
                val t = res?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""
                channel.invokeMethod("onHeard", mapOf("text" to t, "final" to true))
            }
            override fun onPartialResults(p: Bundle?) {
                val t = p?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""
                channel.invokeMethod("onHeard", mapOf("text" to t, "final" to false))
            }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        r.startListening(intent)
        recognizer = r
    }

    private fun speak(text: String, lang: String, rate: Double, pitch: Double) {
        val t = tts
        if (t == null || !ttsReady) {
            channel.invokeMethod("onSpeakDone", null)
            return
        }
        t.language = Locale.forLanguageTag(lang)
        t.setSpeechRate(rate.toFloat())
        t.setPitch(pitch.toFloat())
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) {
                runOnUiThread { channel.invokeMethod("onSpeakDone", null) }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) {
                runOnUiThread { channel.invokeMethod("onSpeakDone", null) }
            }
            override fun onStop(id: String?, interrupted: Boolean) {
                runOnUiThread { channel.invokeMethod("onSpeakDone", null) }
            }
        })
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "akshaya")
    }

    // ---------- brain file picker ----------

    private fun pickModel(result: MethodChannel.Result) {
        pendingPick = result
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
        startActivityForResult(intent, pickCode)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != pickCode) return
        val res = pendingPick ?: return
        pendingPick = null
        val uri = data?.data
        if (resultCode != Activity.RESULT_OK || uri == null) {
            res.success("cancelled")
            return
        }
        Thread {
            val msg = try {
                Brain.import(this, uri)
            } catch (e: Exception) {
                "Import failed: ${e.message}"
            }
            runOnUiThread { res.success(msg) }
        }.start()
    }

    override fun onDestroy() {
        tts?.shutdown()
        recognizer?.destroy()
        Brain.close()
        super.onDestroy()
    }
}
