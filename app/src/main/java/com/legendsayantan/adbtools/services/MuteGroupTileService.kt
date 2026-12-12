package com.legendsayantan.adbtools.services

import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.legendsayantan.adbtools.lib.MuteGroup
import rikka.shizuku.Shizuku

/**
 * Quick Settings tile that mutes or unmutes one mute group in one tap.
 * Tile 1 controls the first group in MixedAudio's list, tile 2 the second, tile 3 the third.
 * Active (highlighted) means the group is muted.
 */
open class MuteGroupTileService : TileService() {
    protected open val slot = 0
    private val handler = Handler(Looper.getMainLooper())

    private fun group() = MuteGroup.getGroups(this).getOrNull(slot)

    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }

    override fun onClick() {
        super.onClick()
        val group = group()
        if (group == null) {
            toast("Create mute group ${slot + 1} in MixedAudio first")
            return
        }
        if (!shizukuReady()) {
            toast("Shizuku is not running or permission is not granted")
            return
        }
        val mute = !group.muted
        updateTile(group.name, mute)
        MuteGroup.setMuted(this, group.id, mute) { error ->
            handler.post {
                if (error != null) toast("${group.name}: $error")
                refresh()
            }
        }
    }

    private fun refresh() {
        val group = group()
        if (group == null) {
            val tile = qsTile ?: return
            tile.label = "Mute group ${slot + 1}"
            tile.state = Tile.STATE_UNAVAILABLE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = "Not set up"
            tile.updateTile()
            return
        }
        updateTile(group.name, group.muted)
    }

    private fun updateTile(name: String, muted: Boolean) {
        val tile = qsTile ?: return
        tile.label = name
        tile.state = if (muted) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (muted) "Muted" else "Playing"
        }
        tile.updateTile()
    }

    private fun shizukuReady(): Boolean = try {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (e: Exception) {
        false
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}

class MuteGroupTile2Service : MuteGroupTileService() {
    override val slot = 1
}

class MuteGroupTile3Service : MuteGroupTileService() {
    override val slot = 2
}
