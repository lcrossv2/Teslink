package com.teslahub.app

/** A short settling window after USER_PRESENT, never a recurring idle check. */
class UnlockHandoff(private val timeoutMillis: Long = 5_000) {
    enum class Result { IDLE, WAIT, DELIVER, TIMEOUT }
    private var deadline: Long? = null
    val pending: Boolean get() = deadline != null

    fun signal(now: Long) { if (deadline == null) deadline = now + timeoutMillis }
    fun check(now: Long, locked: Boolean): Result {
        val until = deadline ?: return Result.IDLE
        if (!locked) { deadline = null; return Result.DELIVER }
        if (now >= until) { deadline = null; return Result.TIMEOUT }
        return Result.WAIT
    }
}
