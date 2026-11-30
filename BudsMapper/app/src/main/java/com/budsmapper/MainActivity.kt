package com.budsmapper

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private val BG = 0xFF0E0F13.toInt()
    private val CARD = 0xFF1B1D23.toInt()
    private val LINE = 0xFF2A2D35.toInt()
    private val TEXT = 0xFFF2F2F2.toInt()
    private val SUB = 0xFF9AA0AA.toInt()
    private val ACCENT = 0xFFEB0028.toInt()

    private lateinit var root: LinearLayout
    private var lastView: TextView? = null

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "last_key") runOnUiThread { lastView?.text = Store.lastKey(this) }
        if (key == "last_action") runOnUiThread { lastActionView?.text = Store.lastAction(this) }
    }
    private var lastActionView: TextView? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG
        window.navigationBarColor = BG
        val scroll = ScrollView(this).apply { setBackgroundColor(BG) }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(28), dp(16), dp(32))
        }
        scroll.addView(root)
        setContentView(scroll)

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    override fun onResume() {
        super.onResume()
        Store.registerListener(this, prefListener)
        render()
    }

    override fun onPause() {
        super.onPause()
        Store.unregisterListener(this, prefListener)
    }

    // ---------- small UI helpers ----------

    private fun shape(color: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
    }

    private fun label(text: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun card(title: String?): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(CARD, 20)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        if (title != null) {
            c.addView(label(title, 12f, SUB, true).apply {
                letterSpacing = 0.08f
                setPadding(0, 0, 0, dp(6))
            })
        }
        root.addView(
            c,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(12) }
        )
        return c
    }

    private fun pill(text: String, filled: Boolean, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 13f
        setTextColor(if (filled) 0xFFFFFFFF.toInt() else ACCENT)
        background = shape(if (filled) ACCENT else 0x22EB0028, 20)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        gravity = Gravity.CENTER
        setOnClickListener { onClick() }
    }

    private fun divider() = View(this).apply {
        setBackgroundColor(LINE)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
    }

    private fun row(
        title: String,
        sub: String,
        trailing: View?,
        onClick: (() -> Unit)? = null,
        onLong: (() -> Unit)? = null
    ): View {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, dp(12))
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(label(title, 16f, TEXT))
        texts.addView(label(sub, 13f, SUB))
        r.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (trailing != null) r.addView(trailing)
        if (onClick != null) r.setOnClickListener { onClick() }
        if (onLong != null) r.setOnLongClickListener { onLong(); true }
        return r
    }

    private fun dialog() = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)

    // ---------- screen ----------

    private fun render() {
        root.removeAllViews()

        root.addView(label("Buds Mapper", 28f, TEXT, true))
        root.addView(label("Your earbud gestures, your actions", 14f, SUB).apply { setPadding(0, 0, 0, dp(16)) })

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val running = ButtonService.instance != null

        // ---- Status ----
        val status = card(null)
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val headTexts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val statusTitle = label(if (running) "Listening" else "Stopped", 22f, TEXT, true)
        headTexts.addView(statusTitle)
        headTexts.addView(label("Turn on to use the actions below", 13f, SUB))
        head.addView(headTexts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val power = Switch(this).apply {
            isChecked = running
            setOnCheckedChangeListener { _, on ->
                if (on) startForegroundService(Intent(this@MainActivity, ButtonService::class.java))
                else stopService(Intent(this@MainActivity, ButtonService::class.java))
                statusTitle.text = if (on) "Listening" else "Stopped"
            }
        }
        head.addView(power)
        status.addView(head)

        // ---- Last command ----
        val last = card("LAST COMMAND FROM YOUR BUDS")
        val lastText = label(Store.lastKey(this), 20f, TEXT, true)
        lastView = lastText
        last.addView(lastText)
        val actionText = label(Store.lastAction(this), 13f, ACCENT)
        lastActionView = actionText
        last.addView(actionText)
        last.addView(label("Tap a gesture on your buds to see which command it sends.", 13f, SUB).apply {
            setPadding(0, dp(4), 0, 0)
        })

        // ---- Button actions ----
        val actions = card("BUTTON ACTIONS")
        var first = true
        Triggers.all.forEach { (code, name) ->
            if (!first) actions.addView(divider())
            first = false
            val assigned = Store.mapping(this, code)
            val sub = assigned?.name ?: "Default (normal behavior)"
            actions.addView(
                row(name, sub, label("›", 24f, SUB), { chooseAction(code, name) }, {
                    if (assigned != null) {
                        Toast.makeText(this, "Testing: ${assigned.name}", Toast.LENGTH_SHORT).show()
                        Runner.run(this, assigned)
                    }
                })
            )
        }
        actions.addView(label(
            "First set each gesture on your buds to a different action in Bluetooth settings. Long-press a row to test it.",
            12f, SUB
        ).apply { setPadding(0, dp(8), 0, 0) })

        // ---- Game mode ----
        val game = card("GAME MODE")
        val gameOn = nm.isNotificationPolicyAccessGranted &&
            nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
        val gameSwitch = Switch(this).apply {
            isChecked = gameOn
            setOnCheckedChangeListener { _, _ ->
                Runner.run(this@MainActivity, Task(Store.builtinId(Types.GAME), "Game mode", Types.GAME, ""))
                window.decorView.postDelayed({ render() }, 300)
            }
        }
        game.addView(row("Do Not Disturb while gaming", "Blocks interruptions. Does not change the buds' own latency.", gameSwitch))

        // ---- Setup / permissions ----
        val setup = card("SETUP")
        val mediaOk = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?.contains(packageName) == true
        setup.addView(row(
            "Media control access",
            if (mediaOk) "Allowed" else "Needed so play/pause, next and previous reach your music app reliably",
            if (mediaOk) null else pill("Allow", true) {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        ))
        setup.addView(divider())
        val overlayOk = Settings.canDrawOverlays(this)
        setup.addView(row(
            "Display over other apps",
            if (overlayOk) "Allowed" else "Needed to open apps, links and the assistant",
            if (overlayOk) null else pill("Allow", true) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
        ))
        setup.addView(divider())
        setup.addView(row(
            "Battery: Unrestricted",
            "Keeps the app running in the background",
            pill("Open", false) { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        ))
        setup.addView(divider())
        val dndOk = nm.isNotificationPolicyAccessGranted
        setup.addView(row(
            "Do Not Disturb access",
            if (dndOk) "Allowed" else "Needed for game mode",
            if (dndOk) null else pill("Allow", true) {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            }
        ))
        setup.addView(divider())
        val callOk = checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        setup.addView(row(
            "Phone calls",
            if (callOk) "Allowed" else "Only needed for call tasks",
            if (callOk) null else pill("Allow", true) {
                requestPermissions(arrayOf(Manifest.permission.CALL_PHONE), 2)
            }
        ))

        // ---- Custom tasks ----
        val mine = card("MY CUSTOM TASKS")
        val tasks = Store.tasks(this)
        if (tasks.isEmpty()) {
            mine.addView(label("No custom tasks yet. Open an app, call someone or open a link.", 13f, SUB).apply {
                setPadding(0, 0, 0, dp(10))
            })
        }
        tasks.forEachIndexed { i, t ->
            if (i > 0) mine.addView(divider())
            val detail = Types.label(t.type) + if (t.param.isNotBlank()) ": ${t.param}" else ""
            mine.addView(row(t.name, detail, pill("Delete", false) {
                Store.deleteTask(this, t.id)
                render()
            }))
        }
        mine.addView(pill("+ Add custom task", true) { addTaskDialog(null) }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        })

        // ---- About ----
        val about = card("GOOD TO KNOW")
        about.addView(label(
            "This app reacts to the standard media commands your buds send. Settings stored inside the buds, such as noise control, equalizer, low-latency mode, firmware updates and per-bud battery, need the official HeyMelody app.",
            13f, SUB
        ))
    }

    // ---------- dialogs ----------

    private fun chooseAction(code: Int, name: String) {
        val ids = mutableListOf<String?>(null)
        val names = mutableListOf("Default (normal behavior)")
        Types.builtinLabels.forEach { (type, l) ->
            ids.add(Store.builtinId(type))
            names.add(l)
        }
        Store.tasks(this).forEach {
            ids.add(it.id)
            names.add("★ " + it.name)
        }
        ids.add("new")
        names.add("+ New custom task…")

        dialog()
            .setTitle("Action for: $name")
            .setItems(names.toTypedArray()) { _, which ->
                val id = ids[which]
                if (id == "new") {
                    addTaskDialog { newId ->
                        Store.setMapping(this, code, newId)
                        render()
                    }
                } else {
                    Store.setMapping(this, code, id)
                    render()
                }
            }
            .show()
    }

    private fun addTaskDialog(onCreated: ((String) -> Unit)?) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val name = EditText(this).apply { hint = "Task name (e.g. Message Mom)" }
        val typeIds = Types.customLabels.keys.toList()
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                Types.customLabels.values.toList()
            )
        }
        val param = EditText(this)
        fun updateParam() {
            when (typeIds[spinner.selectedItemPosition]) {
                Types.CALL -> {
                    param.visibility = View.VISIBLE
                    param.hint = "Phone number"
                    param.inputType = InputType.TYPE_CLASS_PHONE
                }
                Types.URL -> {
                    param.visibility = View.VISIBLE
                    param.hint = "Link, e.g. https://wa.me/91XXXXXXXXXX?text=Hi"
                    param.inputType = InputType.TYPE_TEXT_VARIATION_URI
                }
                else -> param.visibility = View.GONE
            }
        }
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) = updateParam()
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        box.addView(name)
        box.addView(spinner)
        box.addView(param)
        updateParam()

        fun done(id: String) {
            if (onCreated != null) onCreated(id) else render()
        }

        dialog()
            .setTitle("New custom task")
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Add") { _, _ ->
                val type = typeIds[spinner.selectedItemPosition]
                val taskName = name.text.toString().trim().ifEmpty { Types.label(type) }
                val value = param.text.toString().trim()
                if (type == Types.APP) {
                    pickApp { pkg -> done(Store.addTask(this, taskName, type, pkg)) }
                } else if (value.isNotEmpty()) {
                    done(Store.addTask(this, taskName, type, value))
                }
            }
            .show()
    }

    private fun pickApp(onPicked: (String) -> Unit) {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcher, 0)
            .map { it.loadLabel(packageManager).toString() to it.activityInfo.packageName }
            .sortedBy { it.first.lowercase() }
        dialog()
            .setTitle("Choose an app")
            .setItems(apps.map { it.first }.toTypedArray()) { _, which -> onPicked(apps[which].second) }
            .show()
    }
}
