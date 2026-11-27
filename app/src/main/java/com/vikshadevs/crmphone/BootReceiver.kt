package com.vikshadevs.crmphone

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (Prefs.token(c).isNotEmpty()) {
            try { CallService.start(c) } catch (e: Exception) { }
        }
    }
}
