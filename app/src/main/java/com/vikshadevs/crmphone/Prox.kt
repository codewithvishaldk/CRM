package com.vikshadevs.crmphone

import android.content.Context
import android.os.PowerManager
import android.telecom.CallAudioState

/**
 * Proximity sensor: the screen goes off near the ear and comes back when the phone is moved away (like every phone app).
 * The lock belongs to the CALL, not to the call screen. (When it was tied to the screen, the screen going off paused the screen,
 * which released the lock, which switched the screen on again.)
 * It is off on speaker / bluetooth / headset and when the call is over.
 */
object Prox {
    private var lock: PowerManager.WakeLock? = null

    private fun wanted(): Boolean {
        val ph = Live.phase
        if (!(ph == "connecting" || ph == "ringing" || ph == "active")) return false
        val r = Live.route
        if (Live.speaker || r == CallAudioState.ROUTE_SPEAKER || r == CallAudioState.ROUTE_BLUETOOTH || r == CallAudioState.ROUTE_WIRED_HEADSET) return false
        return true
    }

    @Synchronized
    fun update(c: Context) {
        try {
            if (wanted()) {
                if (lock == null) {
                    val pm = c.applicationContext.getSystemService(PowerManager::class.java)
                    if (!pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) return
                    lock = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "crm:prox").also { it.setReferenceCounted(false) }
                }
                if (lock?.isHeld != true) lock?.acquire(4 * 60 * 60 * 1000L)
            } else if (lock?.isHeld == true) {
                lock?.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY)      // the screen stays off until the phone leaves the ear
            }
        } catch (e: Exception) {
            AppLog.add("proximity: ${e.message}")
        }
    }
}
