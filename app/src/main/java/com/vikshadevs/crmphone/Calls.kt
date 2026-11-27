package com.vikshadevs.crmphone

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.CallLog
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Calls {
    fun hhmm(): String = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())

    @SuppressLint("MissingPermission")
    fun simHandle(c: Context): PhoneAccountHandle? {
        val idx = Prefs.sim(c)
        if (idx <= 0) return null
        return try {
            val list = c.getSystemService(TelecomManager::class.java).callCapablePhoneAccounts
            if (idx - 1 < list.size) list[idx - 1] else null
        } catch (e: Exception) {
            null
        }
    }

    /** Places a call. Works from the background (PC call button) as well as from the dial pad. */
    @SuppressLint("MissingPermission")
    fun place(c: Context, number: String) {
        val clean = number.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        if (clean.isEmpty()) return
        val uri = Uri.fromParts("tel", clean, null)
        val handle = simHandle(c)
        try {
            val ex = Bundle()
            if (handle != null) ex.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
            c.getSystemService(TelecomManager::class.java).placeCall(uri, ex)
            AppLog.add("dialling $clean")
        } catch (e: Exception) {
            try {
                val i = Intent(Intent.ACTION_CALL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (handle != null) i.putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
                c.startActivity(i)
                AppLog.add("dialling $clean (intent)")
            } catch (e2: Exception) {
                AppLog.add("dial failed: ${e2.message}")
            }
        }
    }

    /**
     * Talk time (seconds) of the call that just ended, read from the phone's call log.
     * 0 = not answered. -1 = log entry not there yet. -2 = no permission.
     */
    fun lastOutgoingDuration(c: Context, since: Long): Int {
        return try {
            c.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.DURATION, CallLog.Calls.TYPE),
                "${CallLog.Calls.DATE} >= ?",
                arrayOf((since - 15000).toString()),
                "${CallLog.Calls.DATE} DESC"
            )?.use { cur ->
                var found = -1
                while (cur.moveToNext()) {
                    if (cur.getInt(1) == CallLog.Calls.OUTGOING_TYPE) { found = cur.getInt(0); break }
                }
                found
            } ?: -1
        } catch (e: SecurityException) {
            -2
        } catch (e: Exception) {
            -1
        }
    }
}
