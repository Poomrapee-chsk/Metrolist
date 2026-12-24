/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.api.navidrome

import com.metrolist.shared.utils.md5Hex
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.URLBuilder
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlin.random.Random

class NavidromeClient(
    private val httpClient: HttpClient,
    rawBaseUrl: String,
    private val username: String,
    private val password: String,
) {
    val baseUrl: String = normalizeBaseUrl(rawBaseUrl)

    private val json =
        Json {
            ignoreUnknownKeys = true
        }

    suspend fun ping(): Result<Unit> =
        runCatching {
            request("ping")
            Unit
        }

    suspend fun getAlbums(
        type: String = "alphabeticalByName",
        size: Int = 100,
        offset: Int = 0,
    ): Result<List<NavidromeAlbum>> =
        runCatching {
            val response =
                request("getAlbumList2") {
                    parameter("type", type)
                    parameter("size", size)
                    parameter("offset", offset)
                }
            response.albumList2
                ?.album
                .orEmpty()
                .map { it.toDomain() }
        }

    suspend fun getAlbumTracks(albumId: String): Result<Pair<NavidromeAlbum, List<NavidromeTrack>>> =
        runCatching {
            val response =
                request("getAlbum") {
                    parameter("id", albumId)
                }
            val detail = response.album ?: error("Album not found")
            val album =
                NavidromeAlbum(
                    id = detail.id,
                    name = detail.name,
                    artist = detail.artist.orEmpty(),
                    artistId = detail.artistId,
                    coverArtUrl = coverArtUrl(detail.coverArt),
                    songCount = detail.songCount,
                    durationSeconds = detail.duration,
                    year = detail.year,
                )
            album to detail.song.map { it.toDomain() }
        }

    suspend fun getArtists(): Result<List<NavidromeArtist>> =
        runCatching {
            val response = request("getArtists")
            response.artists
                ?.index
                .orEmpty()
                .flatMap { it.artist }
                .map { it.toDomain() }
        }

    suspend fun getArtistAlbums(artistId: String): Result<Pair<NavidromeArtist, List<NavidromeAlbum>>> =
        runCatching {
            val response =
                request("getArtist") {
                    parameter("id", artistId)
                }
            val detail = response.artist ?: error("Artist not found")
            val artist =
                NavidromeArtist(
                    id = detail.id,
                    name = detail.name,
                    coverArtUrl = coverArtUrl(detail.coverArt),
                    albumCount = detail.albumCount,
                )
            artist to detail.album.map { it.toDomain() }
        }

    suspend fun getPlaylists(): Result<List<NavidromePlaylist>> =
        runCatching {
            val response = request("getPlaylists")
            response.playlists
                ?.playlist
                .orEmpty()
                .map { it.toDomain() }
        }

    suspend fun getPlaylistTracks(playlistId: String): Result<Pair<NavidromePlaylist, List<NavidromeTrack>>> =
        runCatching {
            val response =
                request("getPlaylist") {
                    parameter("id", playlistId)
                }
            val detail = response.playlist ?: error("Playlist not found")
            val playlist =
                NavidromePlaylist(
                    id = detail.id,
                    name = detail.name,
                    songCount = detail.songCount,
                    durationSeconds = detail.duration,
                    coverArtUrl = coverArtUrl(detail.coverArt),
                )
            playlist to detail.entry.map { it.toDomain() }
        }

    suspend fun search(query: String): Result<NavidromeSearchResults> =
        runCatching {
            val response =
                request("search3") {
                    parameter("query", query)
                    parameter("artistCount", 25)
                    parameter("albumCount", 25)
                    parameter("songCount", 50)
                }
            val result = response.searchResult3
            NavidromeSearchResults(
                artists = result?.artist.orEmpty().map { it.toDomain() },
                albums = result?.album.orEmpty().map { it.toDomain() },
                tracks = result?.song.orEmpty().map { it.toDomain() },
            )
        }

    suspend fun getSong(rawId: String): Result<NavidromeTrack> =
        runCatching {
            val response =
                request("getSong") {
                    parameter("id", rawId)
                }
            response.song?.toDomain() ?: error("Track not found")
        }

    fun streamUrl(rawId: String): String =
        buildAuthenticatedUrl("stream") {
            parameters.append("id", rawId)
        }

    fun coverArtUrl(
        coverArtId: String?,
        size: Int = 512,
    ): String? {
        val id = coverArtId?.takeIf { it.isNotBlank() } ?: return null
        return buildAuthenticatedUrl("getCoverArt") {
            parameters.append("id", id)
            parameters.append("size", size.toString())
        }
    }

    private suspend fun request(
        endpoint: String,
        configure: HttpRequestBuilder.() -> Unit = {},
    ): SubsonicResponse {
        val (salt, token) = authTokenPair()
        val httpResponse =
            httpClient.get("$baseUrl/rest/$endpoint") {
                parameter("u", username)
                parameter("t", token)
                parameter("s", salt)
                parameter("v", SUBSONIC_API_VERSION)
                parameter("c", CLIENT_NAME)
                parameter("f", "json")
                configure()
            }
        val body = httpResponse.bodyAsText()
        if (!httpResponse.status.isSuccess()) {
            error("HTTP ${httpResponse.status.value}: ${httpResponse.status.description}")
        }
        val envelope = json.decodeFromString<SubsonicEnvelope>(body)
        val subsonic = envelope.response
        if (subsonic.status != "ok") {
            val err = subsonic.error
            error(err?.message?.takeIf { it.isNotBlank() } ?: "Subsonic error ${err?.code ?: -1}")
        }
        return subsonic
    }

    private fun buildAuthenticatedUrl(
        endpoint: String,
        configure: URLBuilder.() -> Unit,
    ): String {
        val (salt, token) = authTokenPair()
        return URLBuilder("$baseUrl/rest/$endpoint")
            .apply {
                parameters.append("u", username)
                parameters.append("t", token)
                parameters.append("s", salt)
                parameters.append("v", SUBSONIC_API_VERSION)
                parameters.append("c", CLIENT_NAME)
                parameters.append("f", "json")
                configure()
            }.buildString()
    }

    private fun authTokenPair(): Pair<String, String> {
        val salt = generateSalt()
        val token = md5Hex(password + salt)
        return salt to token
    }

    private fun SubsonicAlbum.toDomain(): NavidromeAlbum =
        NavidromeAlbum(
            id = id,
            name = name,
            artist = artist.orEmpty(),
            artistId = artistId,
            coverArtUrl = coverArtUrl(coverArt),
            songCount = songCount,
            durationSeconds = duration,
            year = year,
        )

    private fun SubsonicArtist.toDomain(): NavidromeArtist =
        NavidromeArtist(
            id = id,
            name = name,
            coverArtUrl = coverArtUrl(coverArt),
            albumCount = albumCount,
        )

    private fun SubsonicPlaylist.toDomain(): NavidromePlaylist =
        NavidromePlaylist(
            id = id,
            name = name,
            songCount = songCount,
            durationSeconds = duration,
            coverArtUrl = coverArtUrl(coverArt),
        )

    private fun SubsonicSong.toDomain(): NavidromeTrack =
        NavidromeTrack(
            rawId = id,
            title = title,
            artist = artist.orEmpty(),
            artistId = artistId,
            album = album,
            albumId = albumId,
            durationSeconds = duration,
            coverArtUrl = coverArtUrl(coverArt),
            contentType = contentType,
            bitRateKbps = bitRate,
        )

    companion object {
        private const val SUBSONIC_API_VERSION = "1.16.1"
        private const val CLIENT_NAME = "Metrolist"

        fun normalizeBaseUrl(url: String): String {
            val trimmed = url.trim().trimEnd('/')
            return if (trimmed.endsWith("/rest")) {
                trimmed.removeSuffix("/rest")
            } else {
                trimmed
            }
        }

        private fun generateSalt(): String {
            val chars = "0123456789abcdef"
            return buildString(12) {
                repeat(12) {
                    append(chars[Random.nextInt(chars.length)])
                }
            }
        }
    }
}
