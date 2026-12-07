package com.Two.assistant.agent

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import com.Two.assistant.voice.VoiceSessionManager

@RequiresApi(Build.VERSION_CODES.N)
class TwoKillSwitchTileService : TileService() {
    override fun onClick() {
        super.onClick()
        // Instantly kill running voice session and screen automation
        VoiceSessionManager.stop(this)

        val tile = qsTile ?: return
        tile.state = Tile.STATE_INACTIVE
        tile.updateTile()
    }

    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        tile.state = if (VoiceSessionManager.isActive.value) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }
}
