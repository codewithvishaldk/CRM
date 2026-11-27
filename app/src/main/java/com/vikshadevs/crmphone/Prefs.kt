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
    fun logout(c: Context) { sp(c).edit().putString("token", "").putString("name", "").apply() }

    /** 0 = phone default, 1 = SIM 1, 2 = SIM 2 (used for calls placed from the CRM / dial pad) */
    fun sim(c: Context): Int = sp(c).getInt("sim", 0)
    fun setSim(c: Context, v: Int) { sp(c).edit().putInt("sim", v).apply() }

    fun overlay(c: Context): Boolean = sp(c).getBoolean("overlay", true)
    fun setOverlay(c: Context, v: Boolean) { sp(c).edit().putBoolean("overlay", v).apply() }
}
