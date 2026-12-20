package com.teslahub.app

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import org.json.JSONObject

/** One system unlock receiver shared by the drive monitor and owned-server cleanup. */
object PhoneUnlockMonitor {
    private val handler = Handler(Looper.getMainLooper())
    private val handoff = UnlockHandoff()
    private val listeners = mutableSetOf<() -> Unit>()
    private var app: Context? = null
    private var broadcasts = 0L
    private var lastBroadcastAt = 0L
    private var lastUnlockedAt = 0L
    private var timedOut = false
    private val settle = object : Runnable {
        override fun run() {
            val context = app ?: return
            when (handoff.check(SystemClock.elapsedRealtime(), locked(context))) {
                UnlockHandoff.Result.WAIT -> handler.postDelayed(this, 250)
                UnlockHandoff.Result.DELIVER -> {
                    lastUnlockedAt = System.currentTimeMillis()
                    listeners.toList().forEach { it() }
                }
                UnlockHandoff.Result.TIMEOUT -> timedOut = true
                UnlockHandoff.Result.IDLE -> Unit
            }
        }
    }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_USER_PRESENT) return
            broadcasts++; lastBroadcastAt = System.currentTimeMillis(); timedOut = false
            val pending = handoff.pending
            handoff.signal(SystemClock.elapsedRealtime())
            if (!pending) handler.postDelayed(settle, 250)
        }
    }

    fun observe(context: Context, unlocked: () -> Unit): AutoCloseable {
        if (app == null) {
            app = context.applicationContext
            // USER_PRESENT is a protected system-only broadcast. Keep this exported system
            // receiver separate from non-exported app commands; privileged system senders
            // are not necessarily the system UID on every Android build.
            ContextCompat.registerReceiver(app!!, receiver, IntentFilter(Intent.ACTION_USER_PRESENT), ContextCompat.RECEIVER_EXPORTED)
        }
        listeners.add(unlocked)
        return AutoCloseable { listeners.remove(unlocked) }
    }

    fun locked(context: Context): Boolean = context.getSystemService(KeyguardManager::class.java).isKeyguardLocked

    fun snapshot(context: Context): JSONObject = JSONObject()
        .put("keyguardLocked", locked(context)).put("broadcastCount", broadcasts)
        .put("lastBroadcastAt", lastBroadcastAt).put("lastConfirmedUnlockAt", lastUnlockedAt)
        .put("settling", handoff.pending).put("settleTimedOut", timedOut)
}
