/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.api.navidrome

import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.state.GlobalYouTube
import com.metrolist.shared.youtube.playback.PlaybackResource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object NavidromeRepository {
    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision.asStateFlow()

    fun notifyConfigChanged() {
        _revision.value++
    }

    fun isEnabledAndConfigured(settings: Settings = Settings.shared): Boolean =
        settings.navidromeEnabled &&
            settings.navidromeServerUrl.isNotBlank() &&
            settings.navidromeUsername.isNotBlank()

    fun currentClient(settings: Settings = Settings.shared): NavidromeClient? {
        if (!isEnabledAndConfigured(settings)) return null
        return NavidromeClient(
            httpClient = GlobalYouTube.client,
            rawBaseUrl = settings.navidromeServerUrl,
            username = settings.navidromeUsername,
            password = settings.navidromePassword,
        )
    }

    suspend fun testConnection(
        serverUrl: String,
        username: String,
        password: String,
    ): Result<Unit> {
        val normalized = NavidromeClient.normalizeBaseUrl(serverUrl)
        if (normalized.isBlank() || username.isBlank()) {
            return Result.failure(IllegalArgumentException("Server URL and username are required"))
        }
        val client =
            NavidromeClient(
                httpClient = GlobalYouTube.client,
                rawBaseUrl = normalized,
                username = username.trim(),
                password = password,
            )
        return client.ping()
    }

    suspend fun resolveStreamResource(
        videoId: String,
        sourceSong: SongItem?,
    ): PlaybackResource {
        val client = currentClient() ?: error("Navidrome is not configured")
        val rawId = extractNavidromeRawId(videoId)
        val track = client.getSong(rawId).getOrNull()
        val streamUrl = client.streamUrl(rawId)
        return PlaybackResource(
            videoId = videoId,
            url = streamUrl,
            headers = emptyMap(),
            loudnessDb = null,
            expiresAt = null,
            mimeType = track?.contentType,
            bitrate = track?.bitRateKbps?.let { it * 1000 },
            durationSeconds = (track?.durationSeconds ?: sourceSong?.duration)?.toLong(),
            clientName = "NAVIDROME",
            profileId = "NAVIDROME_STREAM",
            requireBoundedRange = false,
        )
    }
}
