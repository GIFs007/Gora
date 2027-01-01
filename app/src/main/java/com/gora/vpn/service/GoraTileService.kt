package com.gora.vpn.service

import android.annotation.SuppressLint
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.R
import com.gora.vpn.MainActivity
import com.gora.vpn.data.model.VpnConnectionState
import com.gora.vpn.vpn.GoraVpnService
import com.gora.vpn.vpn.VpnStateHub

class GoraTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile(VpnStateHub.connectionState.value)
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        val state = VpnStateHub.connectionState.value
        if (state.isActiveOrTransitioning) {
            GoraVpnService.startDisconnect(this)
            updateTile(VpnConnectionState.Disconnecting)
        } else {
            val prepareIntent = VpnService.prepare(this)
            if (prepareIntent != null) {
                // Need user consent dialog — launch app
                val launch = Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val pending = android.app.PendingIntent.getActivity(
                        this,
                        0,
                        launch,
                        android.app.PendingIntent.FLAG_IMMUTABLE
                    )
                    startActivityAndCollapse(pending)
                } else {
                    @Suppress("DEPRECATION")
                    startActivityAndCollapse(launch)
                }
            } else {
                GoraVpnService.startConnect(this)
                updateTile(VpnConnectionState.Connecting)
            }
        }
    }

    private fun updateTile(state: VpnConnectionState) {
        val tile = qsTile ?: return
        tile.label = getString(R.string.app_name)
        when (state) {
            is VpnConnectionState.Connected -> {
                tile.state = Tile.STATE_ACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = getString(R.string.tile_subtitle_connected)
                }
            }
            is VpnConnectionState.Connecting,
            is VpnConnectionState.Reconnecting,
            is VpnConnectionState.Registering,
            is VpnConnectionState.Scanning -> {
                tile.state = Tile.STATE_ACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = getString(R.string.tile_subtitle_connecting)
                }
            }
            else -> {
                tile.state = Tile.STATE_INACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = getString(R.string.tile_subtitle_disconnected)
                }
            }
        }
        tile.updateTile()
    }
}
