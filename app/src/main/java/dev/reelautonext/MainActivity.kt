package dev.reelautonext

import android.app.Activity
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    // Held as a field: SharedPreferences keeps listeners only weakly. Also picks up tile changes while open.
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> refresh() }

    private lateinit var masterSwitch: Switch
    private lateinit var autoSkipSwitch: Switch
    private lateinit var overlaySwitch: Switch
    private lateinit var a11yRow: View
    private lateinit var batteryRow: View
    private lateinit var tileRow: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        // Rounded surfaces clip their rows' ripples.
        for (id in intArrayOf(R.id.hero, R.id.options, R.id.setup)) findViewById<View>(id).clipToOutline = true

        masterSwitch = switchRow(R.id.hero, R.id.masterSwitch, KEY_ENABLED, false, haptic = true)
        autoSkipSwitch = switchRow(R.id.rowAutoSkip, R.id.autoSkipSwitch, KEY_AUTO_SKIP, AUTO_SKIP_DEFAULT)
        overlaySwitch = switchRow(R.id.rowOverlay, R.id.overlaySwitch, KEY_OVERLAY, OVERLAY_DEFAULT)

        findViewById<View>(R.id.setUpButton).setOnClickListener {
            val scroll = findViewById<ScrollView>(R.id.scroll)
            scroll.smoothScrollTo(0, findViewById<View>(R.id.setupLabel).top)
        }
        findViewById<View>(R.id.appInfoButton).setOnClickListener { openAppInfo() }

        a11yRow = setupRow(R.id.rowA11y, R.string.a11y_title) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        batteryRow = setupRow(R.id.rowBattery, R.string.battery_title) { openAppInfo() }
        tileRow = setupRow(R.id.rowTile, R.string.tile_title) {
            if (Build.VERSION.SDK_INT >= 33) {
                getSystemService(StatusBarManager::class.java).requestAddTileService(
                    ComponentName(this, ToggleTileService::class.java),
                    getString(R.string.tile_label),
                    Icon.createWithResource(this, R.drawable.ic_tile),
                    mainExecutor,
                ) { }
            } else {
                findViewById<View>(R.id.tileHint).visibility = View.VISIBLE
            }
        }
        setRow(tileRow, getString(R.string.tile_add), done = false, neutral = true)

        val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        findViewById<TextView>(R.id.about).text = listOf(
            getString(R.string.about_made_by, version),
            getString(R.string.about_tagline),
            getString(R.string.about_privacy),
        ).joinToString("\n")
    }

    override fun onResume() {
        super.onResume()
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
        refresh()
    }

    override fun onPause() {
        prefs.unregisterOnSharedPreferenceChangeListener(prefListener)
        super.onPause()
    }

    private fun openAppInfo() =
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

    /** Switch bound to a boolean pref; tapping anywhere on [rowId] toggles it too. */
    private fun switchRow(rowId: Int, switchId: Int, key: String, default: Boolean, haptic: Boolean = false): Switch {
        val sw = findViewById<Switch>(switchId)
        sw.setOnCheckedChangeListener { v, checked ->
            if (checked == prefs.getBoolean(key, default)) return@setOnCheckedChangeListener // refresh() syncing
            if (haptic) v.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            prefs.edit().putBoolean(key, checked).apply() // prefListener refreshes the screen
        }
        findViewById<View>(rowId).setOnClickListener { sw.toggle() }
        return sw
    }

    private fun setupRow(id: Int, title: Int, onClick: () -> Unit): View = findViewById<View>(id).apply {
        findViewById<TextView>(R.id.rowTitle).setText(title)
        setOnClickListener { onClick() }
    }

    /** Value text plus status dot: accent = done, amber = needed, [neutral] = optional (secondary grey). */
    private fun setRow(row: View, value: CharSequence, done: Boolean, neutral: Boolean = false) {
        row.findViewById<TextView>(R.id.rowValue).text = value
        val color = when {
            neutral -> R.color.text2
            done -> R.color.accent
            else -> R.color.amber
        }
        row.findViewById<View>(R.id.rowDot).backgroundTintList = ColorStateList.valueOf(getColor(color))
    }

    private fun serviceEnabled(): Boolean {
        val me = ComponentName(this, ReelScrollService::class.java)
        val list = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?: return false
        return list.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    private fun refresh() {
        val master = prefs.getBoolean(KEY_ENABLED, false)
        val autoSkip = prefs.getBoolean(KEY_AUTO_SKIP, AUTO_SKIP_DEFAULT)
        val overlay = prefs.getBoolean(KEY_OVERLAY, OVERLAY_DEFAULT)
        sync(masterSwitch, master)
        sync(autoSkipSwitch, autoSkip)
        sync(overlaySwitch, overlay)

        findViewById<TextView>(R.id.stateWord).setText(if (master) R.string.on else R.string.off)
        findViewById<TextView>(R.id.stateDesc).setText(
            when {
                !master -> R.string.state_paused
                autoSkip -> R.string.state_skipping
                overlay -> R.string.state_button_only
                else -> R.string.state_nothing
            }
        )

        // Options only matter while the master switch is on.
        for ((rowId, sw) in listOf(R.id.rowAutoSkip to autoSkipSwitch, R.id.rowOverlay to overlaySwitch)) {
            findViewById<View>(rowId).apply {
                isEnabled = master
                alpha = if (master) 1f else 0.4f
            }
            sw.isEnabled = master
        }

        val service = serviceEnabled()
        findViewById<View>(R.id.setupNotice).visibility = if (service) View.GONE else View.VISIBLE
        findViewById<View>(R.id.restrictedHelp).visibility = if (service) View.GONE else View.VISIBLE
        setRow(a11yRow, getString(if (service) R.string.on else R.string.off), service)
        val battery = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        setRow(batteryRow, getString(if (battery) R.string.battery_unrestricted else R.string.battery_optimised), battery)
    }

    private fun sync(sw: Switch, value: Boolean) {
        if (sw.isChecked != value) sw.isChecked = value
    }
}
