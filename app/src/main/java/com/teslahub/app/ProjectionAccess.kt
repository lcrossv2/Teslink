package com.teslahub.app

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale

/** The first eligible hotspot browser owns the session until it expires or the owner resets it. */
internal class ProjectionAccess(
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private val random = SecureRandom()
    private var token = ""
    private var remote = ""
    private var expires = 0L

    @Synchronized fun forget() {
        token = ""
        remote = ""
        expires = 0L
    }

    @Synchronized fun open(cookie: String?, address: String): String? {
        if (token.isNotEmpty() && clock() < expires) {
            if (!permits(cookie, address)) return null
        } else {
            val nonce = ByteArray(24).also(random::nextBytes)
            token = nonce.joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 255) }
        }
        expires = clock() + 7_200_000L
        remote = address
        return token
    }

    @Synchronized fun permits(cookie: String?, address: String): Boolean {
        if (token.isEmpty() || address != remote || clock() >= expires || cookie == null) return false
        val value = cookie.split(';').firstOrNull { it.trimStart().startsWith("teslink_viewer=") }
            ?.trim()?.substringAfter('=') ?: return false
        return value.length == token.length && MessageDigest.isEqual(value.toByteArray(), token.toByteArray())
    }
}
