package com.adoff.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.adoff.app.data.Prefs
import com.adoff.app.service.AdVpnService

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = Prefs(context)
        if (!prefs.masterEnabled || !prefs.dnsEnabled) return

        runCatching {
            ContextCompat.startForegroundService(
                context,
                Intent(context, AdVpnService::class.java)
                    .setAction(AdVpnService.ACTION_START)
            )
        }
    }
}
