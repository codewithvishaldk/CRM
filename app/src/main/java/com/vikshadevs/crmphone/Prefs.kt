package com.vikshadevs.crmphone

import android.content.Context

object Prefs {
    const val DEFAULT_BASE = "https://vaidhya.vikshadevs.in"
    private fun sp(c: Context) = c.getSharedPreferences("crm", Context.MODE_PRIVATE)

    fun base(c: Context): String = sp(c).getString("base", DEFAULT_BASE) ?: DEFAULT_BASE
    fun token(c: Context): String = sp(c).getString("token", "") ?: ""
    fun save(c: Context, base: String, token: String) {
        sp(c).edit().putString("base", base).putString("token", token).apply()
    }

    fun name(c: Context): String = sp(c).getString("name", "") ?: ""
    fun setName(c: Context, v: String) { sp(c).edit().putString("name", v).apply() }
    /** Id of this phone. The CRM lets one phone use an account at a time. ANDROID_ID stays the same after a re-install. */
    fun devId(c: Context): String {
        val s = sp(c)
        var d = s.getString("dev", "") ?: ""
        if (d.isEmpty()) {
            val a = try { android.provider.Settings.Secure.getString(c.contentResolver, android.provider.Settings.Secure.ANDROID_ID) ?: "" } catch (e: Exception) { "" }
            d = if (a.length >= 8 && a != "9774d56d682e549c") "a$a" else "u" + java.util.UUID.randomUUID().toString().replace("-", "")
            s.edit().putString("dev", d).apply()
        }
        return d
    }

    fun model(): String = (android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL).trim().take(60)

    /** Reason shown on the login screen after the app logged itself out. */
    fun notice(c: Context): String = sp(c).getString("notice", "") ?: ""
    fun setNotice(c: Context, v: String) { sp(c).edit().putString("notice", v).apply() }

    fun logout(c: Context) { sp(c).edit().putString("token", "").putString("name", "").apply() }

    /** 0 = phone default, 1 = SIM 1, 2 = SIM 2 (used for calls placed from the CRM / dial pad) */
    fun sim(c: Context): Int = sp(c).getInt("sim", 0)
    fun setSim(c: Context, v: Int) { sp(c).edit().putInt("sim", v).apply() }

    fun overlay(c: Context): Boolean = sp(c).getBoolean("overlay", true)
    fun setOverlay(c: Context, v: Boolean) { sp(c).edit().putBoolean("overlay", v).apply() }

    /** While recording from the microphone the call is put on speaker, so the customer's voice is recorded too. */
    fun recSpeaker(c: Context): Boolean = sp(c).getBoolean("rec_speaker", true)
    fun setRecSpeaker(c: Context, v: Boolean) { sp(c).edit().putBoolean("rec_speaker", v).apply() }
}
