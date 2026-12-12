package com.legendsayantan.adbtools.services

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.legendsayantan.adbtools.lib.MuteGroup
import rikka.shizuku.Shizuku

/**
 * Quick Settings tile that mutes or unmutes the MixedAudio mute group in one tap.
 * Active (highlighted) means the group is muted.
 */
class MuteGroupTileService : TileService() {
    private val handler = Handler(Looper.getMainLooper())

    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }

    override fun onClick() {
        super.onClick()
        if (!shizukuReady()) {
            toast("Shizuku is not running or permission is not granted")
            return
        }
        if (MuteGroup.getApps(this).isEmpty()) {
            toast("Pick apps for the mute group in MixedAudio first")
            return
        }
        val mute = qsTile?.state != Tile.STATE_ACTIVE
        updateTile(if (mute) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE)
        MuteGroup.setMuted(this, mute) { error ->
            handler.post {
                if (error != null) toast("Mute group failed: $error")
                refresh()
            }
        }
    }

    private fun refresh() {
        if (!shizukuReady() || MuteGroup.getApps(this).isEmpty()) {
            updateTile(Tile.STATE_INACTIVE)
            return
        }
        MuteGroup.queryMuted(this) { muted ->
            handler.post {
                updateTile(if (muted == true) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE)
            }
        }
    }

    private fun updateTile(state: Int) {
        val tile = qsTile ?: return
        tile.state = state
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (state == Tile.STATE_ACTIVE) "Muted" else "Playing"
        }
        tile.updateTile()
    }

    private fun shizukuReady(): Boolean = try {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED
    } catch (e: Exception) {
        false
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
