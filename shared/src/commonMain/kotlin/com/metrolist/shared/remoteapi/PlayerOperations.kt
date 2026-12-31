/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.remoteapi

import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.MusicQueueEntry
import com.metrolist.shared.playback.MusicQueueState
import com.metrolist.shared.playback.PlayerSession
import com.metrolist.shared.playback.QUEUE_SOURCE_ADDED_MANUALLY
import com.metrolist.shared.playback.asManuallyAddedQueueItem
import com.metrolist.shared.playback.isRecommendedQueueSource
import com.metrolist.shared.ui.playback.PlaybackController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Who added which queue entry. The app keeps running when its UI is recreated, for example after a theme change, so
 * [shared] outlives the server. Only used on Main.
 */
internal class QueueContributors {
    private class Contribution(
        val songId: String,
        val name: String,
    )

    private var contributions = emptyMap<Long, Contribution>()

    fun record(
        added: List<MusicQueueEntry>,
        queue: List<MusicQueueEntry>,
        name: String,
    ) {
        val present = queue.mapTo(mutableSetOf()) { it.key }
        contributions = contributions.filterKeys { it in present } + added.associate { it.key to Contribution(it.song.id, name) }
    }

    // A new player numbers its entries from zero again, so the song has to match too.
    fun nameFor(entry: MusicQueueEntry): String? = contributions[entry.key]?.takeIf { it.songId == entry.song.id }?.name

    companion object {
        val shared = QueueContributors()
    }
}

/** Queue, seek and volume operations, offered where the app has a [PlayerSession]. */
internal class PlayerOperations(
    private val session: PlayerSession,
    private val playback: PlaybackController,
    private val contributors: QueueContributors = QueueContributors.shared,
    private val loadSongs: suspend (videoIds: List<String>) -> List<SongItem>,
) {
    val list: List<ApiOperation> =
        listOf(
            ApiOperation(
                name = "player_state",
                description =
                    "Get the full player state, including volume, shuffle and repeat. Pass the last revision as after to " +
                        "wait up to ${MAX_WAIT.inWholeSeconds} seconds for a change.",
                inputSchema =
                    objectSchema {
                        stringProperty("after", "Revision from an earlier player_state response.")
                    },
                handler = ::playerState,
            ),
            ApiOperation(
                name = "get_queue",
                description = "List the songs in the queue. Each has an entry_id that the other queue tools accept.",
                inputSchema = objectSchema {},
                handler = { queue() },
            ),
            ApiOperation(
                name = "add_to_queue",
                description = "Add songs to the queue without interrupting playback.",
                inputSchema =
                    objectSchema(required = listOf("video_ids")) {
                        objectProperty("video_ids") {
                            put("type", "array")
                            put("description", "Video IDs to add in order.")
                            putJsonObject("items") { put("type", "string") }
                        }
                        booleanProperty("play_next", "Add after the current song instead of at the end. Defaults to false.")
                        booleanProperty(
                            "after_added",
                            "Add after the upcoming songs that people added, ahead of the rest of the queue. Defaults to false.",
                        )
                    },
                handler = ::addToQueue,
            ),
            ApiOperation(
                name = "play_queue_entry",
                description = "Jump to a song in the queue.",
                inputSchema = entrySchema(),
                handler = ::playEntry,
            ),
            ApiOperation(
                name = "remove_from_queue",
                description = "Remove a song from the queue.",
                inputSchema = entrySchema(),
                handler = ::removeEntry,
            ),
            ApiOperation(
                name = "move_in_queue",
                description = "Move a song to the place another queue entry has now.",
                inputSchema =
                    objectSchema(required = listOf("entry_id", "target_entry_id")) {
                        stringProperty("entry_id", "Queue entry to move, from get_queue.")
                        stringProperty("target_entry_id", "Queue entry whose place it takes, from get_queue.")
                    },
                handler = ::moveEntry,
            ),
            ApiOperation(
                name = "move_up_in_queue",
                description = "Move a song after the upcoming songs that people added, ahead of the rest of the queue.",
                inputSchema =
                    objectSchema(required = listOf("entry_id")) {
                        stringProperty("entry_id", "Queue entry from get_queue.")
                        booleanProperty("play_next", "Move it right after the current song instead. Defaults to false.")
                    },
                handler = ::moveEntryUp,
            ),
            ApiOperation(
                name = "seek",
                description = "Seek within the current song.",
                inputSchema =
                    objectSchema(required = listOf("position_seconds")) {
                        numberProperty("position_seconds", "Position from the start of the song.")
                    },
                handler = ::seek,
            ),
            ApiOperation(
                name = "set_volume",
                description = "Set the player volume. It is separate from the device's own volume.",
                inputSchema =
                    objectSchema(required = listOf("volume")) {
                        integerProperty("volume", "Volume from 0 to 100.")
                    },
                handler = ::setVolume,
            ),
            ApiOperation(
                name = "set_shuffle",
                description = "Turn shuffle on or off.",
                inputSchema =
                    objectSchema(required = listOf("enabled")) {
                        booleanProperty("enabled", "Whether shuffle is on.")
                    },
                handler = ::setShuffle,
            ),
            ApiOperation(
                name = "set_repeat",
                description = "Set the repeat mode.",
                inputSchema =
                    objectSchema(required = listOf("mode")) {
                        objectProperty("mode") {
                            put("type", "string")
                            putJsonArray("enum") { REPEAT_MODES.forEach { add(it) } }
                        }
                    },
                handler = ::setRepeat,
            ),
        )

    private class Snapshot(
        val revision: String,
        val positionMs: Long,
        val isPlaying: Boolean,
        val speed: Float,
        val json: JsonObject,
    )

    // Only read and written on Main. A queue can hold thousands of songs, so its hash is kept until the list changes.
    private var hashedQueue: List<MusicQueueEntry>? = null
    private var queueHash = 0

    // One at a time, so the entries that appear after an addition belong to that request.
    private val additions = Mutex()

    private fun queueRevision(entries: List<MusicQueueEntry>): String {
        if (entries !== hashedQueue) {
            queueHash =
                entries.fold(entries.size) { hash, entry ->
                    listOf(hash, entry.key, entry.song.id, contributors.nameFor(entry), entry.isUserAdded()).hashCode()
                }
            hashedQueue = entries
        }
        return queueHash.toUInt().toString(HEX)
    }

    private fun snapshot(): Snapshot {
        val queue = session.queueState.value
        val queueRevision = queueRevision(queue.entries)
        val positionMs = session.currentPositionMs().coerceAtLeast(0)
        val durationMs = session.duration.value.coerceAtLeast(0)
        val content =
            buildJsonObject {
                session.currentSong.value?.let { put("song", it.toJson()) }
                // Playback intent stays true while a song loads, which is what a play button should show.
                put("is_playing", session.wantsPlaybackState.value)
                put("is_loading", session.isPlaybackLoading.value)
                if (durationMs > 0) put("duration_seconds", durationMs / MILLIS)
                put("volume", (session.volume.value * PERCENT).roundToInt())
                put("shuffle", session.shuffleModeEnabled.value)
                put("repeat", REPEAT_MODES[session.repeatMode.value.coerceIn(REPEAT_MODES.indices)])
                put("can_skip_next", session.canSkipNext.value)
                put("queue_revision", queueRevision)
                put("queue_length", queue.entries.size)
                put("queue_index", queue.currentIndex)
                queue.entries.getOrNull(queue.currentIndex)?.let { put("entry_id", it.key.toString()) }
                session.queueTitle.value?.let { put("queue_title", it) }
            }
        val revision = content.hashCode().toUInt().toString(HEX)
        return Snapshot(
            revision = revision,
            positionMs = positionMs,
            isPlaying = session.isPlaying.value,
            speed = session.playbackSpeedFlow.value,
            json =
                JsonObject(
                    content +
                        mapOf(
                            "revision" to JsonPrimitive(revision),
                            "position_seconds" to JsonPrimitive(positionMs / MILLIS),
                            "speed" to JsonPrimitive(session.playbackSpeedFlow.value),
                        ),
                ),
        )
    }

    private suspend fun playerState(arguments: JsonObject): JsonElement {
        val after = arguments.string("after")
        return withContext(Dispatchers.Main) {
            val first = snapshot()
            var current = first
            if (after != null) {
                val start = TimeSource.Monotonic.markNow()
                while (current.revision == after && start.elapsedNow() < MAX_WAIT) {
                    delay(POLL_INTERVAL)
                    current = snapshot()
                    // The revision leaves out the position, so a seek only shows as a jump from where playback should be.
                    val played = if (first.isPlaying) start.elapsedNow().inWholeMilliseconds * first.speed else 0f
                    if (abs(current.positionMs - first.positionMs - played.toLong()) > SEEK_TOLERANCE_MS) break
                }
            }
            current.json
        }
    }

    private suspend fun queue(): JsonElement =
        withContext(Dispatchers.Main) {
            val state = session.queueState.value
            buildJsonObject {
                put("queue_revision", queueRevision(state.entries))
                put("queue_index", state.currentIndex)
                putJsonArray("entries") {
                    state.entries.forEach { entry ->
                        add(
                            buildJsonObject {
                                entry.song.toJson().forEach { (key, value) -> put(key, value) }
                                put("entry_id", entry.key.toString())
                                put("user_added", entry.isUserAdded())
                                contributors.nameFor(entry)?.let { put("added_by", it) }
                            },
                        )
                    }
                }
            }
        }

    private suspend fun addToQueue(arguments: JsonObject): JsonElement {
        val ids = arguments.strings("video_ids")
        if (ids.isEmpty()) throw ApiException("Pass at least one video ID.")
        val songs = loadSongs(ids).map(SongItem::asManuallyAddedQueueItem)
        if (songs.isEmpty()) throw ApiException("There are no playable songs.")
        val playNext = arguments.boolean("play_next") == true
        val afterAdded = arguments.boolean("after_added") == true
        val name = callerName()
        withContext(Dispatchers.Main) {
            additions.withLock {
                val before = session.queueState.value
                if (playNext) playback.playNext(songs) else playback.addToQueue(songs)
                val (state, added) = awaitAdded(songs, before) ?: return@withLock
                if (name != null) recordContribution(added, state, name)
                if (afterAdded && !playNext) placeAfterAdded(added, state, before)
            }
        }
        return buildJsonObject { put("added_songs", songs.size) }
    }

    // The queue state follows the player a moment later, and stays as it was when the song was already playing.
    private suspend fun awaitAdded(
        songs: List<SongItem>,
        before: MusicQueueState,
    ): Pair<MusicQueueState, List<MusicQueueEntry>>? {
        val ids = songs.mapTo(mutableSetOf()) { it.id }
        val earlier = manualEntries(before).mapTo(mutableSetOf()) { it.key }

        fun added(state: MusicQueueState) = manualEntries(state).filter { it.key !in earlier && it.song.id in ids }
        val state = withTimeoutOrNull(QUEUE_UPDATE_WAIT) { session.queueState.first { added(it).isNotEmpty() } } ?: return null
        return state to added(state)
    }

    // The player appends to the whole queue, so this moves the new songs up behind the ones people added before.
    private suspend fun placeAfterAdded(
        added: List<MusicQueueEntry>,
        state: MusicQueueState,
        before: MusicQueueState,
    ) {
        val addedKeys = added.map { it.key }
        val others = state.entries.map { it.key } - addedKeys.toSet()
        val current = state.entries.getOrNull(state.currentIndex)?.key ?: return
        val anchor = upcomingAdded(before).lastOrNull { it.key in others }?.key ?: current
        val index = others.indexOf(anchor)
        if (index < 0) return
        val order = others.take(index + 1) + addedKeys + others.drop(index + 1)
        if (!session.reorderQueueEntries(order)) return
        // The next addition looks for its place in this state, so wait until it shows the new order.
        withTimeoutOrNull(QUEUE_UPDATE_WAIT) { session.queueState.first { it.entries.map(MusicQueueEntry::key) == order } }
    }

    private fun recordContribution(
        added: List<MusicQueueEntry>,
        state: MusicQueueState,
        name: String,
    ) {
        contributors.record(added, state.entries, name)
        hashedQueue = null
    }

    private suspend fun callerName(): String? = currentCoroutineContext()[ApiCaller]?.client?.name

    private fun MusicQueueEntry.isUserAdded(): Boolean =
        song.queueSourceTitle == QUEUE_SOURCE_ADDED_MANUALLY || contributors.nameFor(this) != null

    /** The songs people added that play next, before the player returns to its own queue. */
    private fun upcomingAdded(state: MusicQueueState): List<MusicQueueEntry> =
        state.entries.drop(state.currentIndex + 1).takeWhile { it.isUserAdded() }

    // Adding a song that autoplay had already suggested keeps its entry and only makes it a manual one.
    private fun manualEntries(state: MusicQueueState): List<MusicQueueEntry> =
        state.entries.filterNot { it.song.queueSourceTitle.isRecommendedQueueSource() }

    private suspend fun playEntry(arguments: JsonObject): JsonElement =
        onEntry(arguments) { key ->
            session.skipToQueueEntry(key)
            true
        }

    private suspend fun removeEntry(arguments: JsonObject): JsonElement =
        onEntry(arguments) { key ->
            session.removeQueueEntry(key)?.also {
                // The remote offers no undo, so do not leave one pending in the app.
                session.discardQueueUndo(session.pendingQueueRemovals())
            } != null
        }

    private suspend fun moveEntry(arguments: JsonObject): JsonElement {
        val target = arguments.entryId("target_entry_id")
        val name = callerName()
        return onEntry(arguments) { key ->
            val state = session.queueState.value
            // A song dropped among the ones people added becomes one of them, or it would split their part of the queue.
            if (upcomingAdded(state).any { it.key == target }) {
                moveAsAdded(state, key, target, name)
            } else {
                session.moveQueueEntry(key, target)
            }
        }
    }

    private suspend fun moveEntryUp(arguments: JsonObject): JsonElement {
        val playNext = arguments.boolean("play_next") == true
        val name = callerName()
        return onEntry(arguments) { key ->
            val state = session.queueState.value
            val from = state.entries.indexOfFirst { it.key == key }
            if (from == state.currentIndex) throw ApiException("This song is already playing.")
            val last = state.currentIndex + if (playNext) 0 else upcomingAdded(state).size
            // Taking out an earlier entry shifts the others back by one.
            val to = if (from > last) last + 1 else last
            moveAsAdded(state, key, state.entries[to].key, name)
        }
    }

    private fun moveAsAdded(
        state: MusicQueueState,
        key: Long,
        target: Long,
        name: String?,
    ): Boolean {
        val entry = state.entries.first { it.key == key }
        if (entry.isUserAdded() || key == state.entries.getOrNull(state.currentIndex)?.key) return session.moveQueueEntry(key, target)
        val moved = session.moveQueueEntry(key, target, entry.song.copy(queueSourceTitle = QUEUE_SOURCE_ADDED_MANUALLY))
        if (moved && name != null) recordContribution(listOf(entry), state, name)
        return moved
    }

    private suspend fun onEntry(
        arguments: JsonObject,
        action: (Long) -> Boolean,
    ): JsonElement {
        val key = arguments.entryId("entry_id")
        return withContext(Dispatchers.Main) {
            val exists =
                session.queueState.value.entries
                    .any { it.key == key }
            if (!exists || !action(key)) throw ApiException("The queue changed. Use get_queue and try again.")
            snapshot().json
        }
    }

    private suspend fun seek(arguments: JsonObject): JsonElement {
        val seconds =
            arguments.double("position_seconds")?.takeIf { it.isFinite() && it >= 0 }
                ?: throw ApiException("Pass position_seconds of 0 or more.")
        return change {
            val end = session.duration.value.takeIf { it > 0 } ?: Long.MAX_VALUE
            session.seekTo((seconds * MILLIS).roundToLong().coerceAtMost(end))
        }
    }

    private suspend fun setVolume(arguments: JsonObject): JsonElement {
        val volume = arguments.int("volume")?.takeIf { it in 0..PERCENT.toInt() } ?: throw ApiException("Pass a volume from 0 to 100.")
        return change { session.setVolume(volume / PERCENT) }
    }

    private suspend fun setShuffle(arguments: JsonObject): JsonElement {
        val enabled = arguments.boolean("enabled") ?: throw ApiException("Missing required argument: enabled")
        return change { if (session.shuffleModeEnabled.value != enabled) session.toggleShuffle() }
    }

    private suspend fun setRepeat(arguments: JsonObject): JsonElement {
        val mode = REPEAT_MODES.indexOf(arguments.requireString("mode"))
        if (mode < 0) throw ApiException("Unknown repeat mode.")
        return change {
            repeat((mode - session.repeatMode.value).mod(REPEAT_MODES.size)) { session.cycleRepeatMode() }
        }
    }

    private suspend fun change(action: () -> Unit): JsonElement =
        withContext(Dispatchers.Main) {
            action()
            snapshot().json
        }

    private fun JsonObject.entryId(key: String): Long = requireString(key).toLongOrNull() ?: throw ApiException("Invalid $key.")

    private companion object {
        /** In the order of [PlayerSession.repeatMode]. */
        val REPEAT_MODES = listOf("off", "one", "all")
        val MAX_WAIT = 25.seconds
        val POLL_INTERVAL = 500.milliseconds
        val QUEUE_UPDATE_WAIT = 1.seconds
        const val SEEK_TOLERANCE_MS = 2_000L
        const val MILLIS = 1000.0
        const val PERCENT = 100f
        const val HEX = 16

        fun entrySchema() =
            objectSchema(required = listOf("entry_id")) {
                stringProperty("entry_id", "Queue entry from get_queue.")
            }
    }
}
