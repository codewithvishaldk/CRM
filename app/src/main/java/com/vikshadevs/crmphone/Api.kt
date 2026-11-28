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

    private fun devQ(c: Context): String = "&dev=" + URLEncoder.encode(Prefs.devId(c), "UTF-8") + "&model=" + URLEncoder.encode(Prefs.model(), "UTF-8")

    /** 403 from the CRM = login expired, or another phone owns this account: log out here and remember why. */
    fun authCheck(c: Context, code: Int, body: String) {
        if (code != 403 || Prefs.token(c).isEmpty()) return
        val other = body.contains("other_device")
        Prefs.logout(c)
        Prefs.setNotice(c, if (other) "You were logged out: this account is now logged in on another phone." else "Login expired. Please log in again.")
        AppLog.add(if (other) "logged out: account is used on another phone" else "login expired")
        try { CallService.stop(c) } catch (e: Exception) { }
    }

    /** The phone logs out: tells the CRM so another phone can log in. */
    fun remoteLogout(c: Context, token: String) {
        get(c, "app.php?t=$token&a=logout&v=1" + devQ(c), 6000)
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
            val body = "username=" + URLEncoder.encode(user, "UTF-8") + "&password=" + URLEncoder.encode(pass, "UTF-8") + devQ(c)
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

    fun app(c: Context, action: String, extra: String = ""): Res {
        val r = get(c, "app.php?t=${Prefs.token(c)}&a=$action&v=1${devQ(c)}$extra")
        authCheck(c, r.code, r.body)
        return r
    }

    /** Same events MacroDroid used to send: started, ended (with d = talk seconds), incoming (with n = caller number). */
    fun event(c: Context, e: String, n: String? = null, d: Int? = null): Boolean {
        var extra = ""
        if (n != null) extra += "&n=" + URLEncoder.encode(n, "UTF-8")
        if (d != null && d > 0) extra += "&d=$d"
        for (i in 1..3) {
            val r = get(c, "event.php?t=${Prefs.token(c)}&e=$e&src=app$extra")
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
            val k = URL("$base/app.php?t=${Prefs.token(c)}&a=api&f=$fn${devQ(c)}").openConnection() as HttpURLConnection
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
            if (code == 403) { authCheck(c, code, txt); j.put("auth", true); if (txt.contains("other_device")) j.put("error", "You were logged out: this account is now logged in on another phone.") }
            j
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("error", "No internet or the CRM is not reachable")
        } finally {
            conn?.disconnect()
        }
    }

    /** Disposition buttons + the call that still waits for its disposition. Blocking. */
    fun boot(c: Context): JSONObject {
        val r = app(c, "boot")
        val j = try { JSONObject(r.body) } catch (e: Exception) { JSONObject().put("ok", false).put("error", if (r.code == -1) "No internet or the CRM is not reachable" else "Server error (${r.code})") }
        if (r.code == 403) { j.put("auth", true); if (r.body.contains("other_device")) j.put("error", "You were logged out: this account is now logged in on another phone.") }
        return j
    }

    /** One chunk of a call recording (raw bytes). The CRM answers {ok, have}: how many bytes it already holds, so an upload can always resume. */
    fun rec(c: Context, key: String, off: Long, fin: Boolean, reset: Boolean, extra: String, body: ByteArray): Res {
        val base = Prefs.base(c).trimEnd('/')
        var conn: HttpURLConnection? = null
        return try {
            val u = "$base/app.php?t=${Prefs.token(c)}&a=rec&v=1${devQ(c)}&k=$key&off=$off&fin=${if (fin) 1 else 0}${if (reset) "&rst=1" else ""}$extra"
            val k = URL(u).openConnection() as HttpURLConnection
            conn = k
            k.connectTimeout = 15000
            k.readTimeout = 40000
            k.requestMethod = "POST"
            k.doOutput = true
            k.setFixedLengthStreamingMode(body.size)
            k.setRequestProperty("Content-Type", "application/octet-stream")
            k.setRequestProperty("User-Agent", "CrmPhone/2.2")
            k.outputStream.use { it.write(body) }
            val code = k.responseCode
            val st = if (code in 200..299) k.inputStream else k.errorStream
            val txt = st?.bufferedReader()?.use { it.readText() } ?: ""
            authCheck(c, code, txt)
            Res(code, txt)
        } catch (e: Exception) {
            Res(-1, e.message ?: e.javaClass.simpleName)
        } finally {
            conn?.disconnect()
        }
    }
}
