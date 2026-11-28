package com.vikshadevs.crmphone

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telecom.Call
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.net.URLEncoder

/**
 * Records every call (from dialling, so the ringing, busy and voicemail messages are on the recording too, until the call ends)
 * and uploads the file to the CRM when the call is over. The admin listens to it in the CRM.
 *
 * Android (10 and newer) does not let a normal app record the phone line itself. So the recorder first tries the line (VOICE_CALL);
 * if that gives only silence it switches to the microphone and the call goes on speaker, so both voices are on the recording.
 *
 * Upload: small chunks, resumable, never while a call is on (so the call quality is never touched), retried until it works.
 */
object Rec {
    private val SOURCES = intArrayOf(MediaRecorder.AudioSource.VOICE_CALL, MediaRecorder.AudioSource.MIC)
    private val NAMES = arrayOf("line", "mic")
    private const val CHUNK = 256 * 1024

    private var mr: MediaRecorder? = null
    private var file: File? = null
    private var key = ""
    private var startedMs = 0L
    private var srcIdx = 0
    private var phone = ""
    private var outgoing = true
    private var note = ""
    private var maxAmp = 0
    private var checks = 0
    private var silentNoted = false
    private val h = Handler(Looper.getMainLooper())
    private var watch: Runnable? = null
    private var ctx: Context? = null

    @Volatile var active = false
    @Volatile var usingMic = false
    @Volatile var speakerDone = false
    @Volatile var uploading = false
    @Volatile var lastMsg = ""

    private fun dir(c: Context): File = File(c.filesDir, "rec").also { it.mkdirs() }

    // ------------------------------------------------------------------ recording
    @Synchronized
    fun begin(c: Context, number: String, out: Boolean) {
        if (active) return
        if (c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            lastMsg = "Microphone permission is missing: call not recorded"
            AppLog.add(lastMsg)
            return
        }
        ctx = c.applicationContext
        startedMs = System.currentTimeMillis()
        key = "r$startedMs"
        phone = number
        outgoing = out
        note = ""
        maxAmp = 0
        checks = 0
        silentNoted = false
        speakerDone = false
        file = File(dir(c), "$key.m4a")
        if (!open(c, 0)) {
            lastMsg = "Recorder could not start: call not recorded"
            AppLog.add(lastMsg)
            return
        }
        active = true
        lastMsg = "Recording"
        startWatch()
        Live.changed()
    }

    @Suppress("DEPRECATION")
    private fun newRecorder(c: Context): MediaRecorder = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(c) else MediaRecorder()

    /** Tries the sources one after the other, starting at index `from`. */
    private fun open(c: Context, from: Int): Boolean {
        val f = file ?: return false
        var i = from
        while (i < SOURCES.size) {
            var r: MediaRecorder? = null
            try {
                r = newRecorder(c)
                r.setAudioSource(SOURCES[i])
                r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                r.setAudioChannels(1)
                r.setAudioSamplingRate(22050)
                r.setAudioEncodingBitRate(48000)
                r.setOutputFile(f.absolutePath)
                r.prepare()
                r.start()
                mr = r
                srcIdx = i
                usingMic = i != 0
                AppLog.add("recording started (${NAMES[i]})")
                return true
            } catch (e: Exception) {
                AppLog.add("recorder ${NAMES[i]} failed: ${e.message}")
                try { r?.release() } catch (x: Exception) { }
                f.delete()
                i++
            }
        }
        usingMic = false
        return false
    }

    private fun startWatch() {
        stopWatch()
        val w = object : Runnable {
            override fun run() {
                if (!active) return
                synchronized(Rec) {
                    try { maxAmp = maxOf(maxAmp, mr?.maxAmplitude ?: 0) } catch (e: Exception) { }
                    checks++
                    val c = ctx
                    if (c != null && srcIdx == 0 && checks >= 5 && maxAmp == 0) {
                        // the line itself is not available to this app: record the microphone instead
                        AppLog.add("line recording is silent: switching to the microphone")
                        try { mr?.stop() } catch (e: Exception) { }
                        try { mr?.release() } catch (e: Exception) { }
                        mr = null
                        file?.delete()
                        maxAmp = 0
                        checks = 0
                        if (open(c, 1)) {
                            note = "mic"
                            CrmInCallService.inst?.recRoute()
                            Live.changed()
                        } else {
                            active = false
                            lastMsg = "Recorder could not start: call not recorded"
                            Live.changed()
                            return
                        }
                    } else if (srcIdx == 1 && checks >= 15 && maxAmp == 0 && !silentNoted) {
                        silentNoted = true
                        note = (note + " silent").trim()
                        AppLog.add("recording is silent (microphone blocked?)")
                    }
                }
                h.postDelayed(this, 1000)
            }
        }
        watch = w
        h.postDelayed(w, 1000)
    }

    private fun stopWatch() {
        watch?.let { h.removeCallbacks(it) }
        watch = null
    }

    @Synchronized
    fun stop(c: Context, crmCallId: Int, talkSecs: Int) {
        if (!active) return
        active = false
        stopWatch()
        val r = mr
        mr = null
        var ok = true
        try { r?.stop() } catch (e: Exception) { ok = false; AppLog.add("recorder stop: ${e.message}") }
        try { r?.release() } catch (e: Exception) { }
        val f = file
        file = null
        Live.changed()
        if (f == null) return
        val secs = ((System.currentTimeMillis() - startedMs) / 1000).toInt()
        if (!ok || !f.exists() || f.length() < 2048 || secs < 2) { f.delete(); lastMsg = "Call too short to record"; return }
        val m = JSONObject()
            .put("key", key).put("phone", phone).put("dir", if (outgoing) "out" else "in")
            .put("started", startedMs).put("dur", secs).put("talk", talkSecs)
            .put("call_id", crmCallId).put("src", NAMES[srcIdx]).put("note", note.trim())
        try { File(dir(c), "$key.json").writeText(m.toString()) } catch (e: Exception) { AppLog.add("rec meta: ${e.message}") }
        lastMsg = "Recorded ${secs}s, uploading"
        AppLog.add("recorded ${secs}s (${NAMES[srcIdx]}${if (note.isNotBlank()) ", " + note.trim() else ""})")
        kick(c)
    }

    // ------------------------------------------------------------------ upload queue
    fun pending(c: Context): Int = try { dir(c).listFiles { f -> f.name.endsWith(".json") }?.size ?: 0 } catch (e: Exception) { 0 }

    private fun callOn(): Boolean = CrmInCallService.calls().any { it.state != Call.STATE_DISCONNECTED }

    fun kick(c: Context) {
        if (uploading || Prefs.token(c).isEmpty()) return
        val app = c.applicationContext
        Thread { upload(app) }.also { it.isDaemon = true }.start()
    }

    /** A recording that was cut off (phone switched off, app killed) has no meta file: give it one so it still goes to the CRM. */
    private fun recover(c: Context) {
        val d = dir(c)
        val fs = d.listFiles { f -> f.name.endsWith(".m4a") } ?: return
        for (f in fs) {
            val k = f.name.removeSuffix(".m4a")
            if (k == key && active) continue
            if (File(d, "$k.json").exists()) continue
            if (System.currentTimeMillis() - f.lastModified() < 5 * 60 * 1000L) continue
            if (f.length() < 2048) { f.delete(); continue }
            val st = k.removePrefix("r").toLongOrNull() ?: f.lastModified()
            val m = JSONObject().put("key", k).put("phone", "").put("dir", "out").put("started", st)
                .put("dur", ((f.lastModified() - st) / 1000).toInt().coerceAtLeast(0)).put("talk", 0).put("call_id", 0).put("src", "?").put("note", "recovered")
            try { File(d, "$k.json").writeText(m.toString()) } catch (e: Exception) { }
        }
    }

    private fun upload(c: Context) {
        synchronized(this) { if (uploading) return; uploading = true }
        try {
            recover(c)
            val metas = dir(c).listFiles { f -> f.name.endsWith(".json") }?.sortedBy { it.name } ?: return
            for (mf in metas) {
                if (Prefs.token(c).isEmpty() || callOn()) return          // never while a call is on: the call quality stays clean
                val meta = try { JSONObject(mf.readText()) } catch (e: Exception) { mf.delete(); continue }
                val f = File(dir(c), meta.optString("key") + ".m4a")
                if (!f.exists()) { mf.delete(); continue }
                if (!send(c, f, meta)) return                              // retried by the next kick (every 30 s while the CRM service runs)
                f.delete()
                mf.delete()
                lastMsg = "Uploaded"
                AppLog.add("recording uploaded")
            }
        } catch (e: Exception) {
            AppLog.add("upload: ${e.message}")
        } finally {
            uploading = false
        }
    }

    private fun send(c: Context, f: File, meta: JSONObject): Boolean {
        val total = f.length()
        val k = meta.optString("key")
        val extra = "&call_id=${meta.optInt("call_id")}&phone=${URLEncoder.encode(meta.optString("phone"), "UTF-8")}&dir=${meta.optString("dir")}" +
            "&started=${meta.optLong("started")}&dur=${meta.optInt("dur")}&talk=${meta.optInt("talk")}&src=${URLEncoder.encode(meta.optString("src"), "UTF-8")}" +
            "&note=${URLEncoder.encode(meta.optString("note"), "UTF-8")}&bytes=$total"
        var off = 0L
        var tries = 0
        var reset = false
        val res: Boolean = RandomAccessFile(f, "r").use { raf ->
            while (true) {
                if (callOn()) return false
                val n = minOf(CHUNK.toLong(), total - off).toInt().coerceAtLeast(0)
                val buf = ByteArray(n)
                if (n > 0) { raf.seek(off); raf.readFully(buf) }
                val fin = off + n >= total
                val r = Api.rec(c, k, off, fin, reset, if (fin) extra else "", buf)
                reset = false
                if (r.code == 403) return false
                val j = try { JSONObject(r.body) } catch (e: Exception) { null }
                if (r.ok && j != null && j.optBoolean("ok")) {
                    off += n
                    tries = 0
                    if (fin) return true
                    continue
                }
                val have = j?.optLong("have", -1L) ?: -1L
                if (j != null && have > total) { reset = true; off = 0L; if (++tries > 4) return false; continue }       // server holds a longer file than ours: start again
                if (j != null && have >= 0 && have != off) { off = have; if (++tries > 6) return false; continue }       // server is at another position: carry on from there
                lastMsg = "Upload failed (${r.code}), will retry"
                if (++tries > 3) return false
                try { Thread.sleep(2000L * tries) } catch (e: InterruptedException) { return false }
            }
            @Suppress("UNREACHABLE_CODE")
            false
        }
        return res
    }
}
