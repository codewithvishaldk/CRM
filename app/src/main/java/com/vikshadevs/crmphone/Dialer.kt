package com.vikshadevs.crmphone

import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.telecom.TelecomManager

/** The app has to be the phone's default Phone app, because only that app is told when a call is really answered. */
object Dialer {
    fun isDefault(c: Context): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= 29) c.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_DIALER)
            else c.getSystemService(TelecomManager::class.java).defaultDialerPackage == c.packageName
        } catch (e: Exception) {
            false
        }
    }

    fun request(a: Activity, code: Int) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val rm = a.getSystemService(RoleManager::class.java)
                if (rm.isRoleAvailable(RoleManager.ROLE_DIALER)) a.startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_DIALER), code)
            } else {
                val i = Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER)
                i.putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, a.packageName)
                a.startActivityForResult(i, code)
            }
        } catch (e: Exception) {
            AppLog.add("default phone app request failed: ${e.message}")
        }
    }
}
