package com.boombox.app

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class BoomTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        BoomSoundService.toggle(this)
        syncTile()
    }

    private fun syncTile() {
        val tile = qsTile ?: return
        val enabled = BoomPrefs.isEnabled(this)
        tile.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "BoomSound"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (enabled) {
                BoomPrefs.PRESET_NAMES[BoomPrefs.getPreset(this)]
            } else {
                "Đang tắt"
            }
        }
        tile.updateTile()
    }
}
// END BoomTileService
