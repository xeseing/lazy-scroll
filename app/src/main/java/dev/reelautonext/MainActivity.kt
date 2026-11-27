package dev.reelautonext

import android.app.Activity
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.Switch
import android.widget.TextView

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    // Held as a field: SharedPreferences keeps listeners only weakly. Also picks up tile changes while open.
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> refresh() }

    private lateinit var masterSwitch: Switch
    private lateinit var autoSkipSwitch: Switch
    private lateinit var overlaySwitch: Switch
    private lateinit var masterFooter: TextView
    private lateinit var a11yRow: View
    private lateinit var batteryRow: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        // Rounded cards clip their rows' ripples.
        for (id in intArrayOf(R.id.groupMaster, R.id.groupOptions, R.id.groupSetup, R.id.groupAbout)) {
            findViewById<View>(id).clipToOutline = true
        }
        masterFooter = findViewById(R.id.masterFooter)

        masterSwitch = switchRow(R.id.rowMaster, R.id.masterSwitch, KEY_ENABLED, false, haptic = true)
        autoSkipSwitch = switchRow(R.id.rowAutoSkip, R.id.autoSkipSwitch, KEY_AUTO_SKIP, AUTO_SKIP_DEFAULT)
        overlaySwitch = switchRow(R.id.rowOverlay, R.id.overlaySwitch, KEY_OVERLAY, OVERLAY_DEFAULT)

        a11yRow = valueRow(R.id.rowA11y, R.string.a11y_title) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        batteryRow = valueRow(R.id.rowBattery, R.string.battery_title) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
        valueRow(R.id.rowTile, R.string.tile_title) {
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
        }.setValue(getString(R.string.tile_add))
        valueRow(R.id.rowMadeBy, R.string.made_by_title, null).setValue(getString(R.string.made_by))
        valueRow(R.id.rowVersion, R.string.version_title, null)
            .setValue(packageManager.getPackageInfo(packageName, 0).versionName.orEmpty())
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

    /** Row with a Switch bound to a boolean pref; tapping anywhere on the row toggles it. */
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

    /** Title / value / chevron row; no click action = plain info row without chevron. */
    private fun valueRow(id: Int, title: Int, onClick: (() -> Unit)?): View = findViewById<View>(id).apply {
        findViewById<TextView>(R.id.rowTitle).setText(title)
        if (onClick != null) {
            setOnClickListener { onClick() }
        } else {
            isClickable = false
            isFocusable = false
            background = null
            findViewById<View>(R.id.rowChevron).visibility = View.GONE
        }
    }

    private fun View.setValue(text: CharSequence) {
        findViewById<TextView>(R.id.rowValue).text = text
    }

    private fun serviceEnabled(): Boolean {
        val me = ComponentName(this, ReelScrollService::class.java)
        val list = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?: return false
        return list.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    private fun refresh() {
        val master = prefs.getBoolean(KEY_ENABLED, false)
        sync(masterSwitch, master)
        sync(autoSkipSwitch, prefs.getBoolean(KEY_AUTO_SKIP, AUTO_SKIP_DEFAULT))
        sync(overlaySwitch, prefs.getBoolean(KEY_OVERLAY, OVERLAY_DEFAULT))

        // Options only matter while the master switch is on.
        for ((rowId, sw) in listOf(R.id.rowAutoSkip to autoSkipSwitch, R.id.rowOverlay to overlaySwitch)) {
            findViewById<View>(rowId).apply {
                isEnabled = master
                alpha = if (master) 1f else 0.4f
            }
            sw.isEnabled = master
        }

        val service = serviceEnabled()
        masterFooter.setText(if (service) R.string.master_footer else R.string.master_footer_setup)
        masterFooter.setTextColor(getColor(if (service) R.color.text2 else R.color.warn))

        a11yRow.setValue(getString(if (service) R.string.on else R.string.off))
        val battery = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        batteryRow.setValue(getString(if (battery) R.string.battery_unrestricted else R.string.battery_optimised))
    }

    private fun sync(sw: Switch, value: Boolean) {
        if (sw.isChecked != value) sw.isChecked = value
    }
}
