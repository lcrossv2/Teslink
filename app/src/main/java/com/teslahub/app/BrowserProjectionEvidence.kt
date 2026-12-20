package com.teslahub.app

import android.content.Context
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject

/** A short local record of authorized player milestones, with no payload or client identity. */
internal object BrowserProjectionEvidence {
    private const val SAMPLES = 8
    private val stages = setOf("connecting", "waiting_keyframe", "buffering", "awaiting_picture",
        "presented", "playing_unmeasured", "paused", "play_blocked", "no_picture",
        "unsupported", "media_error", "reconnecting")
    private val limits = mapOf("fragments" to 1_000_000, "width" to 4096, "height" to 4096,
        "frames" to 1_000_000, "dropped" to 1_000_000, "presentedFrames" to 1_000_000,
        "bufferMs" to 120_000, "mediaError" to 4)
    private var lastWrite = -2_000L

    @Synchronized fun record(context: Context, submitted: JSONObject) {
        val stage = submitted.opt("stage") as? String ?: return
        if (stage !in stages) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastWrite < 1_500L) return
        lastWrite = now
        val sample = JSONObject().put("timeMs", System.currentTimeMillis()).put("stage", stage)
        for ((key, max) in limits) {
            val number = submitted.opt(key) as? Number ?: continue
            val value = number.toDouble()
            if (value in 0.0..max.toDouble() && value == value.toInt().toDouble()) sample.put(key, value.toInt())
        }
        val receiver = TeslaReceiverClient.diagnostics()
        sample.put("headlessFrames", receiver.optLong("videoFrames"))
        sample.put("headlessKeyframes", receiver.optLong("keyFrames"))
        val existing = snapshot(context)
        val excludeLast = existing.optJSONObject(existing.length() - 1)?.optString("stage") == stage
        val end = if (excludeLast) existing.length() - 1 else existing.length()
        val updated = JSONArray()
        for (i in maxOf(0, end - SAMPLES + 1) until end) updated.put(existing.getJSONObject(i))
        updated.put(sample)
        context.getSharedPreferences("teslink_projection_evidence", Context.MODE_PRIVATE)
            .edit().putString("samples", updated.toString()).apply()
    }

    fun snapshot(context: Context): JSONArray = try {
        JSONArray(context.getSharedPreferences("teslink_projection_evidence", Context.MODE_PRIVATE)
            .getString("samples", "[]") ?: "[]")
    } catch (_: org.json.JSONException) { JSONArray() }
}
