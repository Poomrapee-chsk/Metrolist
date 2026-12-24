/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@file:Suppress("ktlint:standard:no-wildcard-imports")

package com.metrolist.shared.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.metrolist.shared.api.navidrome.NavidromeAlbum
import com.metrolist.shared.api.navidrome.NavidromeArtist
import com.metrolist.shared.api.navidrome.NavidromePlaylist
import com.metrolist.shared.api.navidrome.NavidromeRepository
import com.metrolist.shared.api.navidrome.NavidromeSearchResults
import com.metrolist.shared.api.navidrome.NavidromeTrack
import com.metrolist.shared.api.navidrome.navidromeSongId
import com.metrolist.shared.generated.resources.*
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.components.ExpressiveFilterChip
import com.metrolist.shared.ui.components.images.AsyncImage
import com.metrolist.shared.ui.icons.MetrolistIcons
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

enum class NavidromeTab {
    ALBUMS,
    ARTISTS,
    PLAYLISTS,
    SEARCH,
}

private sealed interface NavidromeRoute {
    data object Root : NavidromeRoute

    data class AlbumDetail(
        val albumId: String,
        val title: String,
    ) : NavidromeRoute

    data class ArtistDetail(
        val artistId: String,
        val name: String,
    ) : NavidromeRoute

    data class PlaylistDetail(
        val playlistId: String,
        val name: String,
    ) : NavidromeRoute
}

@Composable
fun NavidromeLibraryContent(
    onPlaySongs: (List<SongItem>, Int) -> Unit,
    currentSongId: String?,
    isPlaying: Boolean,
    bottomPadding: Dp = 0.dp,
    modifier: Modifier = Modifier,
) {
    val configRevision by NavidromeRepository.revision.collectAsState()
    val client = remember(configRevision) { NavidromeRepository.currentClient() }

    if (client == null) {
        Box(
            modifier = modifier.fillMaxSize().padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = MetrolistIcons.Outlined.Storage,
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = stringResource(Res.string.navidrome_not_configured_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = stringResource(Res.string.navidrome_not_configured_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    var selectedTab by remember { mutableStateOf(NavidromeTab.ALBUMS) }
    val backStack = remember { mutableStateListOf<NavidromeRoute>(NavidromeRoute.Root) }
    val currentRoute = backStack.lastOrNull() ?: NavidromeRoute.Root
    var searchQuery by remember { mutableStateOf("") }

    var albums by remember { mutableStateOf<List<NavidromeAlbum>>(emptyList()) }
    var artists by remember { mutableStateOf<List<NavidromeArtist>>(emptyList()) }
    var playlists by remember { mutableStateOf<List<NavidromePlaylist>>(emptyList()) }
    var searchResults by remember { mutableStateOf<NavidromeSearchResults?>(null) }

    var detailAlbum by remember { mutableStateOf<NavidromeAlbum?>(null) }
    var detailTracks by remember { mutableStateOf<List<NavidromeTrack>>(emptyList()) }
    var detailArtistAlbums by remember { mutableStateOf<List<NavidromeAlbum>>(emptyList()) }
    var detailPlaylist by remember { mutableStateOf<NavidromePlaylist?>(null) }

    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var reloadNonce by remember { mutableStateOf(0) }

    LaunchedEffect(configRevision, selectedTab, currentRoute, reloadNonce) {
        if (selectedTab == NavidromeTab.SEARCH && currentRoute == NavidromeRoute.Root) {
            return@LaunchedEffect
        }
        isLoading = true
        errorMessage = null
        val result: Result<Unit> =
            when (currentRoute) {
                NavidromeRoute.Root -> {
                    when (selectedTab) {
                        NavidromeTab.ALBUMS -> client.getAlbums().map { albums = it }
                        NavidromeTab.ARTISTS -> client.getArtists().map { artists = it }
                        NavidromeTab.PLAYLISTS -> client.getPlaylists().map { playlists = it }
                        NavidromeTab.SEARCH -> Result.success(Unit)
                    }
                }

                is NavidromeRoute.AlbumDetail -> {
                    client.getAlbumTracks(currentRoute.albumId).map { (album, tracks) ->
                        detailAlbum = album
                        detailTracks = tracks
                    }
                }

                is NavidromeRoute.ArtistDetail -> {
                    client.getArtistAlbums(currentRoute.artistId).map { (_, artistAlbums) ->
                        detailArtistAlbums = artistAlbums
                    }
                }

                is NavidromeRoute.PlaylistDetail -> {
                    client.getPlaylistTracks(currentRoute.playlistId).map { (playlist, tracks) ->
                        detailPlaylist = playlist
                        detailTracks = tracks
                    }
                }
            }
        isLoading = false
        errorMessage = result.exceptionOrNull()?.message
    }

    LaunchedEffect(configRevision, selectedTab, searchQuery) {
        if (selectedTab != NavidromeTab.SEARCH || currentRoute != NavidromeRoute.Root) return@LaunchedEffect
        val trimmed = searchQuery.trim()
        if (trimmed.isEmpty()) {
            searchResults = null
            errorMessage = null
            return@LaunchedEffect
        }
        delay(300)
        isLoading = true
        errorMessage = null
        client
            .search(trimmed)
            .onSuccess { searchResults = it }
            .onFailure { errorMessage = it.message }
        isLoading = false
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (currentRoute == NavidromeRoute.Root) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val tabs =
                    listOf(
                        NavidromeTab.ALBUMS to stringResource(Res.string.navidrome_albums),
                        NavidromeTab.ARTISTS to stringResource(Res.string.navidrome_artists),
                        NavidromeTab.PLAYLISTS to stringResource(Res.string.navidrome_playlists),
                        NavidromeTab.SEARCH to stringResource(Res.string.search),
                    )
                tabs.forEach { (tab, label) ->
                    ExpressiveFilterChip(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        label = { Text(label) },
                    )
                }
            }
            if (selectedTab == NavidromeTab.SEARCH) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(stringResource(Res.string.navidrome_search_placeholder)) },
                    singleLine = true,
                    leadingIcon = { Icon(MetrolistIcons.Outlined.Search, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        } else {
            val headerTitle =
                when (currentRoute) {
                    is NavidromeRoute.AlbumDetail -> detailAlbum?.name ?: currentRoute.title
                    is NavidromeRoute.ArtistDetail -> currentRoute.name
                    is NavidromeRoute.PlaylistDetail -> detailPlaylist?.name ?: currentRoute.name
                    NavidromeRoute.Root -> ""
                }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) }) {
                    Icon(MetrolistIcons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                }
                Text(
                    text = headerTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if ((currentRoute is NavidromeRoute.AlbumDetail || currentRoute is NavidromeRoute.PlaylistDetail) &&
                    detailTracks.isNotEmpty()
                ) {
                    FilledTonalButton(
                        onClick = { onPlaySongs(detailTracks.map { it.toSongItem() }, 0) },
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text(stringResource(Res.string.navidrome_play_all))
                    }
                }
            }
        }

        when {
            isLoading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    LoadingIndicator()
                }
            }

            errorMessage != null -> {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Button(onClick = { reloadNonce++ }, shapes = ButtonDefaults.shapes()) {
                            Text(stringResource(Res.string.retry))
                        }
                    }
                }
            }

            else -> {
                val listPadding = PaddingValues(bottom = bottomPadding + 16.dp, top = 4.dp)
                when (currentRoute) {
                    NavidromeRoute.Root -> {
                        when (selectedTab) {
                            NavidromeTab.ALBUMS -> {
                                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = listPadding) {
                                    itemsIndexed(albums, key = { _, a -> a.id }) { _, album ->
                                        NavidromeAlbumRow(album = album) {
                                            backStack.add(NavidromeRoute.AlbumDetail(album.id, album.name))
                                        }
                                    }
                                }
                            }

                            NavidromeTab.ARTISTS -> {
                                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = listPadding) {
                                    itemsIndexed(artists, key = { _, a -> a.id }) { _, artist ->
                                        NavidromeArtistRow(artist = artist) {
                                            backStack.add(NavidromeRoute.ArtistDetail(artist.id, artist.name))
                                        }
                                    }
                                }
                            }

                            NavidromeTab.PLAYLISTS -> {
                                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = listPadding) {
                                    itemsIndexed(playlists, key = { _, p -> p.id }) { _, playlist ->
                                        NavidromePlaylistRow(playlist = playlist) {
                                            backStack.add(NavidromeRoute.PlaylistDetail(playlist.id, playlist.name))
                                        }
                                    }
                                }
                            }

                            NavidromeTab.SEARCH -> {
                                val results = searchResults
                                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = listPadding) {
                                    if (results != null) {
                                        if (results.artists.isNotEmpty()) {
                                            item {
                                                SectionHeader(stringResource(Res.string.navidrome_artists))
                                            }
                                            itemsIndexed(results.artists, key = { _, a -> "art:${a.id}" }) { _, artist ->
                                                NavidromeArtistRow(artist = artist) {
                                                    backStack.add(NavidromeRoute.ArtistDetail(artist.id, artist.name))
                                                }
                                            }
                                        }
                                        if (results.albums.isNotEmpty()) {
                                            item {
                                                SectionHeader(stringResource(Res.string.navidrome_albums))
                                            }
                                            itemsIndexed(results.albums, key = { _, a -> "alb:${a.id}" }) { _, album ->
                                                NavidromeAlbumRow(album = album) {
                                                    backStack.add(NavidromeRoute.AlbumDetail(album.id, album.name))
                                                }
                                            }
                                        }
                                        if (results.tracks.isNotEmpty()) {
                                            item {
                                                SectionHeader(stringResource(Res.string.tracks))
                                            }
                                            val songItems = results.tracks.map { it.toSongItem() }
                                            itemsIndexed(results.tracks, key = { idx, t -> "trk:${t.rawId}:$idx" }) { index, track ->
                                                NavidromeTrackRow(
                                                    track = track,
                                                    isCurrent = currentSongId == navidromeSongId(track.rawId),
                                                    isPlaying = isPlaying,
                                                    onClick = { onPlaySongs(songItems, index) },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    is NavidromeRoute.AlbumDetail,
                    is NavidromeRoute.PlaylistDetail,
                    -> {
                        val songItems = remember(detailTracks) { detailTracks.map { it.toSongItem() } }
                        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = listPadding) {
                            itemsIndexed(detailTracks, key = { idx, t -> "${t.rawId}:$idx" }) { index, track ->
                                NavidromeTrackRow(
                                    track = track,
                                    isCurrent = currentSongId == navidromeSongId(track.rawId),
                                    isPlaying = isPlaying,
                                    onClick = { onPlaySongs(songItems, index) },
                                )
                            }
                        }
                    }

                    is NavidromeRoute.ArtistDetail -> {
                        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = listPadding) {
                            itemsIndexed(detailArtistAlbums, key = { _, a -> a.id }) { _, album ->
                                NavidromeAlbumRow(album = album) {
                                    backStack.add(NavidromeRoute.AlbumDetail(album.id, album.name))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun NavidromeAlbumRow(
    album: NavidromeAlbum,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NavidromeCover(url = album.coverArtUrl, isCircular = false, fallbackIcon = MetrolistIcons.Outlined.Album)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = album.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle =
                listOfNotNull(
                    album.artist.takeIf { it.isNotBlank() },
                    album.year?.toString(),
                ).joinToString(" • ")
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun NavidromeArtistRow(
    artist: NavidromeArtist,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NavidromeCover(url = artist.coverArtUrl, isCircular = true, fallbackIcon = MetrolistIcons.Outlined.Person)
        Spacer(Modifier.width(12.dp))
        Text(
            text = artist.name,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun NavidromePlaylistRow(
    playlist: NavidromePlaylist,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NavidromeCover(
            url = playlist.coverArtUrl,
            isCircular = false,
            fallbackIcon = MetrolistIcons.AutoMirrored.Outlined.QueueMusic,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${playlist.songCount}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NavidromeTrackRow(
    track: NavidromeTrack,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
) {
    val titleColor = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NavidromeCover(url = track.coverArtUrl, isCircular = false, fallbackIcon = MetrolistIcons.Outlined.MusicNote)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.bodyLarge,
                color = titleColor,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle =
                listOfNotNull(
                    track.artist.takeIf { it.isNotBlank() },
                    track.album?.takeIf { it.isNotBlank() },
                ).joinToString(" • ")
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        track.durationSeconds?.let { seconds ->
            Spacer(Modifier.width(8.dp))
            Text(
                text = formatTrackDuration(seconds),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NavidromeCover(
    url: String?,
    isCircular: Boolean,
    fallbackIcon: ImageVector,
) {
    val shape = if (isCircular) CircleShape else RoundedCornerShape(8.dp)
    if (!url.isNullOrBlank()) {
        AsyncImage(
            model = url,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(48.dp).clip(shape),
        )
    } else {
        Surface(
            modifier = Modifier.size(48.dp).clip(shape),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = fallbackIcon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

private fun formatTrackDuration(totalSeconds: Int): String {
    val mins = totalSeconds / 60
    val secs = totalSeconds % 60
    return "$mins:${secs.toString().padStart(2, '0')}"
}
