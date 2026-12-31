/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.remoteapi

import com.metrolist.shared.deviceconnect.DeviceCrypto
import com.metrolist.shared.generated.resources.Res
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * The code that lets one browser become a client. It exists only after the user asks for it on this device, works
 * once, and goes away after [CODE_LIFETIME] or [MAX_ATTEMPTS] wrong guesses.
 */
class WebRemotePairing(
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    private val lock = SynchronizedObject()
    private val _code = MutableStateFlow<String?>(null)
    val code: StateFlow<String?> = _code.asStateFlow()
    private var expiry: TimeMark? = null
    private var attempts = 0

    fun start() {
        synchronized(lock) {
            _code.value = randomCode()
            expiry = timeSource.markNow() + CODE_LIFETIME
            attempts = 0
        }
    }

    fun cancel() {
        synchronized(lock) { clear() }
    }

    fun redeem(presented: String): Boolean =
        synchronized(lock) {
            val expected = _code.value ?: return@synchronized false
            if (expiry?.hasPassedNow() != false) {
                clear()
                return@synchronized false
            }
            val matches = presented == expected
            if (matches || ++attempts >= MAX_ATTEMPTS) clear()
            matches
        }

    private fun clear() {
        _code.value = null
        expiry = null
    }

    // Rejects the values above the last full range, so every code is equally likely.
    private fun randomCode(): String {
        while (true) {
            val value = DeviceCrypto.secureRandomBytes(RANDOM_BYTES).fold(0) { sum, byte -> (sum shl 8) or byte.toUByte().toInt() }
            if (value < RANDOM_LIMIT) return (value % CODE_RANGE).toString().padStart(CODE_LENGTH, '0')
        }
    }

    companion object {
        val shared = WebRemotePairing()

        const val CODE_LENGTH = 6
        const val MAX_ATTEMPTS = 5
        val CODE_LIFETIME = 5.minutes
        private const val CODE_RANGE = 1_000_000
        private const val RANDOM_BYTES = 3
        private const val RANDOM_LIMIT = 16_000_000
    }
}

/**
 * Serves the browser page and turns a pairing code into a client token. The page itself holds no data, so it needs
 * no token; everything it shows comes from the API with the token it received.
 */
class WebRemote(
    private val clients: ApiClientStore,
    private val pairing: WebRemotePairing,
    private val strings: suspend () -> Map<String, String>,
    private val enabled: () -> Boolean,
) {
    val isEnabled: Boolean get() = enabled()

    /** Returns null for paths that belong to the API. */
    internal suspend fun handle(
        request: ApiRequest,
        path: String,
    ): ApiResponse? {
        if (path == PAIR_PATH) return if (request.method == "POST") pair(request) else ApiResponse(METHOD_NOT_ALLOWED)
        val (file, type) = FILES[path] ?: return if (path == STRINGS_PATH && request.method == "GET") stringTable() else null
        if (request.method != "GET") return ApiResponse(METHOD_NOT_ALLOWED)
        return ApiResponse(OK, Res.readBytes("files/web-remote/$file").decodeToString(), type, PAGE_HEADERS)
    }

    private suspend fun stringTable(): ApiResponse =
        ApiResponse(OK, buildJsonObject { strings().forEach { (key, text) -> put(key, text) } }.toString(), headers = PAGE_HEADERS)

    private suspend fun pair(request: ApiRequest): ApiResponse {
        // The code travels in a header, so the body with the name is only read once the code is right.
        val code = request.authorization?.takeIf { it.startsWith(PAIRING_PREFIX) }?.removePrefix(PAIRING_PREFIX)
        if (code == null || !pairing.redeem(code)) return ApiResponse(UNAUTHORIZED)
        val added =
            clients.add(pairedName(request) ?: browserName(request.userAgent))
                ?: return ApiResponse(CONFLICT, errorJson("The client limit is reached.", null).toString())
        return ApiResponse(OK, buildJsonObject { put("token", added.token) }.toString(), headers = PAGE_HEADERS)
    }

    /** The name the person entered, which the queue shows next to the songs they add. */
    private suspend fun pairedName(request: ApiRequest): String? =
        request
            .readBody()
            ?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() as? JsonObject }
            ?.string("name")

    private companion object {
        const val PAIR_PATH = "/web/pair"
        const val STRINGS_PATH = "/web/strings.json"
        const val PAIRING_PREFIX = "Pairing "
        const val OK = 200
        const val UNAUTHORIZED = 401
        const val METHOD_NOT_ALLOWED = 405
        const val CONFLICT = 409

        val FILES =
            mapOf(
                "" to ("index.html" to "text/html; charset=utf-8"),
                "/web/app.js" to ("app.js" to "text/javascript; charset=utf-8"),
                "/web/style.css" to ("style.css" to "text/css; charset=utf-8"),
                "/web/icon.svg" to ("icon.svg" to "image/svg+xml"),
            )

        val PAGE_HEADERS =
            mapOf(
                "Content-Security-Policy" to
                    "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; img-src 'self' https:; " +
                    "base-uri 'none'; form-action 'none'; frame-ancestors 'none'",
                "X-Content-Type-Options" to "nosniff",
                "Referrer-Policy" to "no-referrer",
                "Cache-Control" to "no-store",
            )
    }
}

/** A short product name for the client list, so the user can tell paired browsers apart. */
private fun browserName(userAgent: String?): String {
    val agent = userAgent.orEmpty()
    // Order matters: Edge and Chrome also name Chrome and Safari.
    val browser = listOf("Edg" to "Edge", "Firefox" to "Firefox", "Chrome" to "Chrome", "Safari" to "Safari")
    val system = listOf("Android" to "Android", "iPhone" to "iPhone", "Windows" to "Windows", "Mac OS" to "macOS", "Linux" to "Linux")
    return listOfNotNull(
        browser.firstOrNull { it.first in agent }?.second ?: "Browser",
        system.firstOrNull { it.first in agent }?.second,
    ).joinToString(" · ")
}
