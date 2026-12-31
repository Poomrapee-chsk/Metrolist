/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.remoteapi

import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.add_to_queue
import com.metrolist.shared.generated.resources.albums
import com.metrolist.shared.generated.resources.app_name
import com.metrolist.shared.generated.resources.back
import com.metrolist.shared.generated.resources.clear_search
import com.metrolist.shared.generated.resources.connect
import com.metrolist.shared.generated.resources.drag_to_reorder
import com.metrolist.shared.generated.resources.filter_videos
import com.metrolist.shared.generated.resources.more_options
import com.metrolist.shared.generated.resources.next
import com.metrolist.shared.generated.resources.now_playing
import com.metrolist.shared.generated.resources.pause
import com.metrolist.shared.generated.resources.play
import com.metrolist.shared.generated.resources.play_next
import com.metrolist.shared.generated.resources.previous
import com.metrolist.shared.generated.resources.queue
import com.metrolist.shared.generated.resources.remove
import com.metrolist.shared.generated.resources.repeat
import com.metrolist.shared.generated.resources.search
import com.metrolist.shared.generated.resources.search_no_results
import com.metrolist.shared.generated.resources.shuffle
import com.metrolist.shared.generated.resources.songs
import com.metrolist.shared.generated.resources.volume
import com.metrolist.shared.generated.resources.web_remote_add_to_queue_hint
import com.metrolist.shared.generated.resources.web_remote_added
import com.metrolist.shared.generated.resources.web_remote_added_by
import com.metrolist.shared.generated.resources.web_remote_already_queued
import com.metrolist.shared.generated.resources.web_remote_failed
import com.metrolist.shared.generated.resources.web_remote_name
import com.metrolist.shared.generated.resources.web_remote_nothing_playing
import com.metrolist.shared.generated.resources.web_remote_offline
import com.metrolist.shared.generated.resources.web_remote_pairing_code
import com.metrolist.shared.generated.resources.web_remote_pairing_failed
import com.metrolist.shared.generated.resources.web_remote_pairing_hint
import com.metrolist.shared.generated.resources.web_remote_play_next_hint
import com.metrolist.shared.generated.resources.web_remote_position
import com.metrolist.shared.generated.resources.web_remote_queue_added
import com.metrolist.shared.generated.resources.web_remote_queue_empty
import com.metrolist.shared.generated.resources.web_remote_queue_own
import com.metrolist.shared.generated.resources.web_remote_queue_played
import com.metrolist.shared.generated.resources.web_remote_search_empty
import com.metrolist.shared.generated.resources.web_remote_search_hint
import com.metrolist.shared.generated.resources.web_remote_title
import org.jetbrains.compose.resources.getString

/** Text for the web remote page, keyed by the names app.js uses. "lang" is the language of the page. */
internal suspend fun webRemoteStrings(languageTag: String): Map<String, String> =
    mapOf("lang" to languageTag) +
        mapOf(
            "app_name" to Res.string.app_name,
            "title" to Res.string.web_remote_title,
            "search" to Res.string.search,
            "play" to Res.string.play,
            "pause" to Res.string.pause,
            "next" to Res.string.next,
            "previous" to Res.string.previous,
            "shuffle" to Res.string.shuffle,
            "repeat" to Res.string.repeat,
            "queue" to Res.string.queue,
            "volume" to Res.string.volume,
            "play_next" to Res.string.play_next,
            "add_to_queue" to Res.string.add_to_queue,
            "remove" to Res.string.remove,
            "connect" to Res.string.connect,
            "no_results" to Res.string.search_no_results,
            "clear_search" to Res.string.clear_search,
            "reorder" to Res.string.drag_to_reorder,
            "position" to Res.string.web_remote_position,
            "pairing_hint" to Res.string.web_remote_pairing_hint,
            "pairing_code" to Res.string.web_remote_pairing_code,
            "pairing_failed" to Res.string.web_remote_pairing_failed,
            "nothing_playing" to Res.string.web_remote_nothing_playing,
            "queue_empty" to Res.string.web_remote_queue_empty,
            "now_playing" to Res.string.now_playing,
            "more_options" to Res.string.more_options,
            "play_next_hint" to Res.string.web_remote_play_next_hint,
            "add_to_queue_hint" to Res.string.web_remote_add_to_queue_hint,
            "already_queued" to Res.string.web_remote_already_queued,
            "queue_added" to Res.string.web_remote_queue_added,
            "queue_own" to Res.string.web_remote_queue_own,
            "queue_played" to Res.string.web_remote_queue_played,
            "search_empty" to Res.string.web_remote_search_empty,
            "songs" to Res.string.songs,
            "videos" to Res.string.filter_videos,
            "albums" to Res.string.albums,
            "back" to Res.string.back,
            "your_name" to Res.string.web_remote_name,
            // Read without arguments, so app.js gets the text with its placeholder.
            "added_by" to Res.string.web_remote_added_by,
            "added" to Res.string.web_remote_added,
            "offline" to Res.string.web_remote_offline,
            "failed" to Res.string.web_remote_failed,
            "search_hint" to Res.string.web_remote_search_hint,
        ).mapValues { (_, resource) -> getString(resource) }
