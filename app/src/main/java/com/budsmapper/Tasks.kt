package com.budsmapper

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** A user-created task: a name, an action type and one parameter (package, number or URL). */
data class Task(val id: String, val name: String, val type: String, val param: String)

object Types {
    // Built-in actions (no setup needed)
    const val PLAY_PAUSE = "play_pause"
    const val NEXT = "next"
    const val PREV = "prev"
    const val VOL_UP = "volume_up"
    const val VOL_DOWN = "volume_down"
    const val ASSISTANT = "assistant"
    const val GAME = "game_mode"
    const val MUTE = "mute"
    const val FLASH = "flashlight"
    const val NOTHING = "nothing"

    // Custom actions (need a parameter)
    const val APP = "open_app"
    const val CALL = "call"
    const val URL = "open_url"

    val builtinLabels = linkedMapOf(
        PLAY_PAUSE to "Play / Pause",
        NEXT to "Next track",
        PREV to "Previous track",
        VOL_UP to "Volume up",
        VOL_DOWN to "Volume down",
        ASSISTANT to "Voice assistant",
        GAME to "Game mode (Do Not Disturb)",
        MUTE to "Mute / unmute",
        FLASH to "Flashlight",
        NOTHING to "Do nothing"
    )

    val customLabels = linkedMapOf(
        APP to "Open an app",
        CALL to "Call a number",
        URL to "Open a link / website"
    )

    fun label(type: String): String = builtinLabels[type] ?: customLabels[type] ?: type
}

/** The commands the buds can send. Each gets its own action. */
object Triggers {
    val all = linkedMapOf(
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE to "Play / Pause",
        KeyEvent.KEYCODE_MEDIA_NEXT to "Next track",
        KeyEvent.KEYCODE_MEDIA_PREVIOUS to "Previous track",
        KeyEvent.KEYCODE_VOLUME_UP to "Volume up",
        KeyEvent.KEYCODE_VOLUME_DOWN to "Volume down"
    )

    /** Play, pause, stop and headset hook all count as the single "Play / Pause" button. */
    fun group(keyCode: Int): Int = when (keyCode) {
        KeyEvent.KEYCODE_MEDIA_PLAY,
        KeyEvent.KEYCODE_MEDIA_PAUSE,
        KeyEvent.KEYCODE_MEDIA_STOP,
        KeyEvent.KEYCODE_HEADSETHOOK -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        else -> keyCode
    }
}

object Store {
    private const val BUILTIN = "builtin:"

    private fun prefs(c: Context) = c.getSharedPreferences("buds", Context.MODE_PRIVATE)

    fun tasks(c: Context): List<Task> {
        val raw = prefs(c).getString("tasks", "[]") ?: "[]"
        val arr = JSONArray(raw)
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Task(o.getString("id"), o.getString("name"), o.getString("type"), o.optString("param"))
        }
    }

    private fun saveTasks(c: Context, list: List<Task>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("id", it.id).put("name", it.name).put("type", it.type).put("param", it.param))
        }
        prefs(c).edit().putString("tasks", arr.toString()).apply()
    }

    /** Returns the id of the new task. */
    fun addTask(c: Context, name: String, type: String, param: String): String {
        val id = UUID.randomUUID().toString()
        saveTasks(c, tasks(c) + Task(id, name, type, param))
        return id
    }

    fun deleteTask(c: Context, id: String) {
        saveTasks(c, tasks(c).filter { it.id != id })
        val p = prefs(c)
        val e = p.edit()
        Triggers.all.keys.forEach { k -> if (p.getString("map_$k", null) == id) e.remove("map_$k") }
        e.apply()
    }

    fun builtinId(type: String) = BUILTIN + type

    private fun resolve(c: Context, id: String): Task? {
        if (id.startsWith(BUILTIN)) {
            val type = id.removePrefix(BUILTIN)
            return Task(id, Types.builtinLabels[type] ?: type, type, "")
        }
        return tasks(c).firstOrNull { it.id == id }
    }

    /** The task assigned to a command, or null for the default (normal) behaviour. */
    fun mapping(c: Context, keyCode: Int): Task? {
        val id = prefs(c).getString("map_$keyCode", null) ?: return null
        return resolve(c, id)
    }

    fun setMapping(c: Context, keyCode: Int, id: String?) {
        val e = prefs(c).edit()
        if (id == null) e.remove("map_$keyCode") else e.putString("map_$keyCode", id)
        e.apply()
    }

    fun setLastAction(c: Context, text: String) = prefs(c).edit().putString("last_action", text).apply()
    fun lastAction(c: Context): String = prefs(c).getString("last_action", "") ?: ""

    fun setLastKey(c: Context, text: String) = prefs(c).edit().putString("last_key", text).apply()
    fun lastKey(c: Context): String = prefs(c).getString("last_key", "Nothing yet") ?: "Nothing yet"

    fun registerListener(c: Context, l: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs(c).registerOnSharedPreferenceChangeListener(l)

    fun unregisterListener(c: Context, l: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs(c).unregisterOnSharedPreferenceChangeListener(l)
}

object Runner {
    private var torchOn = false

    fun run(ctx: Context, t: Task) {
        try {
            when (t.type) {
                Types.PLAY_PAUSE -> ButtonService.relay(ctx, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                Types.NEXT -> ButtonService.relay(ctx, KeyEvent.KEYCODE_MEDIA_NEXT)
                Types.PREV -> ButtonService.relay(ctx, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                Types.VOL_UP -> volume(ctx, AudioManager.ADJUST_RAISE)
                Types.VOL_DOWN -> volume(ctx, AudioManager.ADJUST_LOWER)
                Types.MUTE -> volume(ctx, AudioManager.ADJUST_TOGGLE_MUTE)
                Types.ASSISTANT -> assistant(ctx)
                Types.GAME -> gameMode(ctx)
                Types.FLASH -> flashlight(ctx)
                Types.NOTHING -> {}
                Types.APP -> {
                    val i = ctx.packageManager.getLaunchIntentForPackage(t.param) ?: return
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    ctx.startActivity(i)
                }
                Types.CALL -> {
                    val granted = ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) ==
                        PackageManager.PERMISSION_GRANTED
                    val action = if (granted) Intent.ACTION_CALL else Intent.ACTION_DIAL
                    ctx.startActivity(
                        Intent(action, Uri.parse("tel:" + Uri.encode(t.param))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
                Types.URL -> {
                    val url = if (t.param.contains("://")) t.param else "https://" + t.param
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        } catch (e: Exception) {
            // A failed task should never crash the service.
        }
    }

    private fun volume(ctx: Context, direction: Int) {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
    }

    private fun assistant(ctx: Context) {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VOICE_COMMAND).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            ctx.startActivity(Intent(Intent.ACTION_ASSIST).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Phone-side game mode: toggles Do Not Disturb (priority only) so nothing interrupts you. */
    private fun gameMode(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) {
            ctx.startActivity(
                Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return
        }
        val on = nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
        nm.setInterruptionFilter(
            if (on) NotificationManager.INTERRUPTION_FILTER_ALL else NotificationManager.INTERRUPTION_FILTER_PRIORITY
        )
        Toast.makeText(ctx, if (on) "Game mode off" else "Game mode on", Toast.LENGTH_SHORT).show()
    }

    private fun flashlight(ctx: Context) {
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return
        torchOn = !torchOn
        cm.setTorchMode(id, torchOn)
    }
}
