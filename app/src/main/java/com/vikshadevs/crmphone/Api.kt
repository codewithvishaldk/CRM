package com.vikshadevs.crmphone

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONObject

object Api {
    class Res(val code: Int, val body: String) {
        val ok: Boolean get() = code in 200..299
    }

    fun get(c: Context, path: String, timeoutMs: Int = 8000): Res {
        val base = Prefs.base(c).trimEnd('/')
        var conn: HttpURLConnection? = null
        return try {
            val k = URL("$base/$path").openConnection() as HttpURLConnection
            conn = k
            k.connectTimeout = timeoutMs
            k.readTimeout = timeoutMs
            k.requestMethod = "GET"
            k.setRequestProperty("User-Agent", "CrmPhone/1.0")
            val code = k.responseCode
            val st = if (code in 200..299) k.inputStream else k.errorStream
            Res(code, st?.bufferedReader()?.use { it.readText() } ?: "")
        } catch (e: Exception) {
            Res(-1, e.message ?: e.javaClass.simpleName)
        } finally {
            conn?.disconnect()
        }
    }

    /** Username + password login. Returns the HTTP result; body is JSON {ok, token, name}. */
    fun login(c: Context, user: String, pass: String): Res {
        val base = Prefs.base(c).trimEnd('/')
        var conn: HttpURLConnection? = null
        return try {
            val k = URL("$base/app.php?a=login").openConnection() as HttpURLConnection
            conn = k
            k.connectTimeout = 10000
            k.readTimeout = 10000
            k.requestMethod = "POST"
            k.doOutput = true
            k.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            k.setRequestProperty("User-Agent", "CrmPhone/1.0")
            val body = "username=" + URLEncoder.encode(user, "UTF-8") + "&password=" + URLEncoder.encode(pass, "UTF-8")
            k.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = k.responseCode
            val st = if (code in 200..299) k.inputStream else k.errorStream
            Res(code, st?.bufferedReader()?.use { it.readText() } ?: "")
        } catch (e: Exception) {
            Res(-1, e.message ?: e.javaClass.simpleName)
        } finally {
            conn?.disconnect()
        }
    }

    fun app(c: Context, action: String, extra: String = ""): Res =
        get(c, "app.php?t=${Prefs.token(c)}&a=$action&v=1$extra")

    /** Same events MacroDroid used to send: started, ended (with d = talk seconds), incoming (with n = caller number). */
    fun event(c: Context, e: String, n: String? = null, d: Int? = null): Boolean {
        var extra = ""
        if (n != null) extra += "&n=" + URLEncoder.encode(n, "UTF-8")
        if (d != null && d > 0) extra += "&d=$d"
        for (i in 1..3) {
            val r = get(c, "event.php?t=${Prefs.token(c)}&e=$e$extra")
            if (r.ok) {
                AppLog.add("sent $e" + (if (d != null && d > 0) " (talk ${d}s)" else ""))
                return true
            }
            AppLog.add("send $e failed (${r.code}) try $i")
            if (r.code == 403) return false
            try { Thread.sleep(1500) } catch (x: InterruptedException) { return false }
        }
        return false
    }

    /** Any agent function of the web CRM (queue, search, call_start, disposition ...). Blocking: call it from a background thread. */
    fun call(c: Context, fn: String, body: JSONObject = JSONObject()): JSONObject {
        val base = Prefs.base(c).trimEnd('/')
        var conn: HttpURLConnection? = null
        return try {
            val k = URL("$base/app.php?t=${Prefs.token(c)}&a=api&f=$fn").openConnection() as HttpURLConnection
            conn = k
            k.connectTimeout = 10000
            k.readTimeout = 25000
            k.requestMethod = "POST"
            k.doOutput = true
            k.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            k.setRequestProperty("User-Agent", "CrmPhone/2.0")
            k.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = k.responseCode
            val st = if (code in 200..299) k.inputStream else k.errorStream
            val txt = st?.bufferedReader()?.use { it.readText() } ?: ""
            val j = try { JSONObject(txt) } catch (e: Exception) { JSONObject().put("ok", false).put("error", "Server error ($code)") }
            if (code == 403) j.put("auth", true)
            j
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("error", "No internet or the CRM is not reachable")
        } finally {
            conn?.disconnect()
        }
    }
}
