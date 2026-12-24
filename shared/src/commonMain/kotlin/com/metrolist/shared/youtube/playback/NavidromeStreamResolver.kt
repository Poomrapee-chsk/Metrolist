/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.youtube.playback

import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.shared.api.navidrome.NavidromeRepository
import com.metrolist.shared.api.navidrome.isNavidromeSongId
import com.metrolist.shared.model.SongItem

class NavidromeStreamResolver(
    private val delegate: StreamResolver,
) : StreamResolver by delegate {
    override suspend fun resolve(
        videoId: String,
        hints: ContentHints,
        audioQuality: AudioQuality,
        sourceSong: SongItem?,
    ): PlaybackResource =
        if (isNavidromeSongId(videoId)) {
            NavidromeRepository.resolveStreamResource(videoId, sourceSong)
        } else {
            delegate.resolve(videoId, hints, audioQuality, sourceSong)
        }

    override suspend fun refresh(
        videoId: String,
        hints: ContentHints,
        audioQuality: AudioQuality,
        sourceSong: SongItem?,
    ): PlaybackResource =
        if (isNavidromeSongId(videoId)) {
            NavidromeRepository.resolveStreamResource(videoId, sourceSong)
        } else {
            delegate.refresh(videoId, hints, audioQuality, sourceSong)
        }

    override suspend fun resolveRemote(
        videoId: String,
        hints: ContentHints,
        audioQuality: AudioQuality,
        sourceSong: SongItem?,
        refresh: Boolean,
        excludedProfiles: Set<String>,
    ): PlaybackResource =
        if (isNavidromeSongId(videoId)) {
            NavidromeRepository.resolveStreamResource(videoId, sourceSong)
        } else {
            delegate.resolveRemote(videoId, hints, audioQuality, sourceSong, refresh, excludedProfiles)
        }
}
