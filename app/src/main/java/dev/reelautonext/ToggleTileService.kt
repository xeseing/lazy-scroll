package dev.reelautonext

import android.content.Context
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Quick Settings tile for the master switch (KEY_ENABLED). */
class ToggleTileService : TileService() {
    private val prefs by lazy { getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }

    override fun onClick() {
        super.onClick()
        prefs.edit().putBoolean(KEY_ENABLED, !prefs.getBoolean(KEY_ENABLED, false)).apply()
        refresh()
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val on = prefs.getBoolean(KEY_ENABLED, false)
        tile.label = getString(R.string.app_name)
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = getString(if (on) R.string.on else R.string.off)
        tile.updateTile()
    }
}
