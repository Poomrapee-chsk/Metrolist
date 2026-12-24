/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.api.navidrome

import com.metrolist.shared.model.AlbumTiny
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

const val NAVIDROME_ID_PREFIX = "navidrome:"

fun isNavidromeSongId(id: String): Boolean = id.startsWith(NAVIDROME_ID_PREFIX)

fun navidromeSongId(rawId: String): String =
    if (isNavidromeSongId(rawId)) rawId else "$NAVIDROME_ID_PREFIX$rawId"

fun extractNavidromeRawId(songId: String): String = songId.removePrefix(NAVIDROME_ID_PREFIX)

@Serializable
data class SubsonicEnvelope(
    @SerialName("subsonic-response")
    val response: SubsonicResponse,
)

@Serializable
data class SubsonicResponse(
    val status: String = "",
    val version: String = "",
    val error: SubsonicError? = null,
    val albumList2: SubsonicAlbumList2? = null,
    val album: SubsonicAlbumDetail? = null,
    val artists: SubsonicArtists? = null,
    val artist: SubsonicArtistDetail? = null,
    val playlists: SubsonicPlaylists? = null,
    val playlist: SubsonicPlaylistDetail? = null,
    val searchResult3: SubsonicSearchResult3? = null,
    val song: SubsonicSong? = null,
)

@Serializable
data class SubsonicError(
    val code: Int = 0,
    val message: String = "",
)

@Serializable
data class SubsonicAlbumList2(
    val album: List<SubsonicAlbum> = emptyList(),
)

@Serializable
data class SubsonicAlbum(
    val id: String,
    val name: String = "",
    val artist: String? = null,
    val artistId: String? = null,
    val coverArt: String? = null,
    val songCount: Int = 0,
    val duration: Int = 0,
    val year: Int? = null,
)

@Serializable
data class SubsonicAlbumDetail(
    val id: String,
    val name: String = "",
    val artist: String? = null,
    val artistId: String? = null,
    val coverArt: String? = null,
    val songCount: Int = 0,
    val duration: Int = 0,
    val year: Int? = null,
    val song: List<SubsonicSong> = emptyList(),
)

@Serializable
data class SubsonicArtists(
    val index: List<SubsonicArtistIndex> = emptyList(),
)

@Serializable
data class SubsonicArtistIndex(
    val name: String = "",
    val artist: List<SubsonicArtist> = emptyList(),
)

@Serializable
data class SubsonicArtist(
    val id: String,
    val name: String = "",
    val coverArt: String? = null,
    val albumCount: Int = 0,
)

@Serializable
data class SubsonicArtistDetail(
    val id: String,
    val name: String = "",
    val coverArt: String? = null,
    val albumCount: Int = 0,
    val album: List<SubsonicAlbum> = emptyList(),
)

@Serializable
data class SubsonicPlaylists(
    val playlist: List<SubsonicPlaylist> = emptyList(),
)

@Serializable
data class SubsonicPlaylist(
    val id: String,
    val name: String = "",
    val songCount: Int = 0,
    val duration: Int = 0,
    val coverArt: String? = null,
)

@Serializable
data class SubsonicPlaylistDetail(
    val id: String,
    val name: String = "",
    val songCount: Int = 0,
    val duration: Int = 0,
    val coverArt: String? = null,
    val entry: List<SubsonicSong> = emptyList(),
)

@Serializable
data class SubsonicSearchResult3(
    val artist: List<SubsonicArtist> = emptyList(),
    val album: List<SubsonicAlbum> = emptyList(),
    val song: List<SubsonicSong> = emptyList(),
)

@Serializable
data class SubsonicSong(
    val id: String,
    val title: String = "",
    val album: String? = null,
    val albumId: String? = null,
    val artist: String? = null,
    val artistId: String? = null,
    val duration: Int? = null,
    val coverArt: String? = null,
    val contentType: String? = null,
    val bitRate: Int? = null,
    val track: Int? = null,
    val year: Int? = null,
)

data class NavidromeAlbum(
    val id: String,
    val name: String,
    val artist: String,
    val artistId: String?,
    val coverArtUrl: String?,
    val songCount: Int,
    val durationSeconds: Int,
    val year: Int?,
)

data class NavidromeArtist(
    val id: String,
    val name: String,
    val coverArtUrl: String?,
    val albumCount: Int,
)

data class NavidromePlaylist(
    val id: String,
    val name: String,
    val songCount: Int,
    val durationSeconds: Int,
    val coverArtUrl: String?,
)

data class NavidromeTrack(
    val rawId: String,
    val title: String,
    val artist: String,
    val artistId: String?,
    val album: String?,
    val albumId: String?,
    val durationSeconds: Int?,
    val coverArtUrl: String?,
    val contentType: String?,
    val bitRateKbps: Int?,
) {
    fun toSongItem(): SongItem =
        SongItem(
            id = navidromeSongId(rawId),
            title = title,
            artists = listOf(ArtistTiny(id = artistId?.let { "$NAVIDROME_ID_PREFIX$it" }, name = artist)),
            album = album?.let { AlbumTiny(id = albumId?.let { aId -> "$NAVIDROME_ID_PREFIX$aId" }, name = it) },
            duration = durationSeconds?.toLong(),
            thumbnail = coverArtUrl,
            isExplicit = false,
            isLocal = false,
        )
}

data class NavidromeSearchResults(
    val artists: List<NavidromeArtist>,
    val albums: List<NavidromeAlbum>,
    val tracks: List<NavidromeTrack>,
)
