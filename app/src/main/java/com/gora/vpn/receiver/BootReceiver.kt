package com.gora.vpn.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.gora.vpn.data.preferences.GoraPreferences
import com.gora.vpn.vpn.GoraVpnService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val prefs = GoraPreferences(context.applicationContext)
                val settings = prefs.getSettings()
                if (settings.autoConnectOnBoot && VpnService.prepare(context) == null) {
                    GoraVpnService.startConnect(context)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
