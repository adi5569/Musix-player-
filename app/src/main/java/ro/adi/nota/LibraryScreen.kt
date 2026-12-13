@file:OptIn(ExperimentalMaterial3Api::class)

package ro.adi.nota

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private val TABS = listOf("Albume", "Artiști", "Melodii")

@Composable
fun LibraryTabs(
    tab: Int,
    onTab: (Int) -> Unit,
    tracks: List<Track>,
    albums: List<Album>,
    artists: List<Artist>,
    currentUri: String?,
    onPlay: (List<Track>, Int) -> Unit,
    onShuffle: (List<Track>) -> Unit,
    onAlbum: (Album) -> Unit,
    onArtist: (Artist) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tab) {
            TABS.forEachIndexed { i, label ->
                Tab(selected = tab == i, onClick = { onTab(i) }, text = { Text(label) })
            }
        }
        when (tab) {
            0 -> AlbumGrid(albums, onAlbum)
            1 -> ArtistList(artists, onArtist)
            else -> SongList(tracks, currentUri, onPlay) {
                if (tracks.isNotEmpty()) {
                    FilledTonalButton(
                        onClick = { onShuffle(tracks) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Rounded.Shuffle, null)
                        Text("  Amestecă tot")
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumGrid(albums: List<Album>, onAlbum: (Album) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(albums, key = { it.key }) { album ->
            Column(Modifier.clickable { onAlbum(album) }) {
                Artwork(
                    album.tracks.first().uri,
                    Modifier.fillMaxWidth().aspectRatio(1f),
                    sizePx = 384,
                    shape = MaterialTheme.shapes.medium,
                )
                Text(
                    album.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    album.artist,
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
private fun ArtistList(artists: List<Artist>, onArtist: (Artist) -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) {
        items(artists, key = { it.name }) { artist ->
            ListItem(
                headlineContent = { Text(artist.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = { Text(songCount(artist.tracks.size)) },
                leadingContent = { Artwork(artist.tracks.first().uri, Modifier.size(48.dp), shape = CircleShape) },
                modifier = Modifier.clickable { onArtist(artist) },
            )
        }
    }
}

/** Ecranul de detaliu pentru un album sau un artist. */
@Composable
fun CollectionScreen(
    title: String,
    subtitle: String,
    tracks: List<Track>,
    currentUri: String?,
    onPlay: (List<Track>, Int) -> Unit,
    onPlayAll: (List<Track>) -> Unit,
    onShuffle: (List<Track>) -> Unit,
) {
    SongList(tracks, currentUri, onPlay) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(
                tracks.firstOrNull()?.uri,
                Modifier.size(128.dp),
                sizePx = 384,
                shape = MaterialTheme.shapes.medium,
            )
            Column(Modifier.padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "$subtitle • ${songCount(tracks.size)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onPlayAll(tracks) }) { Icon(Icons.Rounded.PlayArrow, "Redă") }
                    FilledTonalButton(onClick = { onShuffle(tracks) }) { Icon(Icons.Rounded.Shuffle, "Amestecă") }
                }
            }
        }
    }
}

@Composable
private fun SongList(
    tracks: List<Track>,
    currentUri: String?,
    onPlay: (List<Track>, Int) -> Unit,
    header: @Composable () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize()) {
        item { header() }
        itemsIndexed(tracks, key = { _, t -> t.uri }) { i, track ->
            val subtitle = listOf(track.artist, track.album).filter { it.isNotBlank() }.joinToString(" • ")
            ListItem(
                headlineContent = {
                    Text(
                        track.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (track.uri == currentUri) MaterialTheme.colorScheme.primary else Color.Unspecified,
                    )
                },
                supportingContent = {
                    Text(
                        subtitle.ifBlank { track.fileName.substringAfterLast('.').uppercase() },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingContent = { Artwork(track.uri, Modifier.size(48.dp)) },
                trailingContent = { if (track.durationMs > 0) Text(formatTime(track.durationMs)) },
                modifier = Modifier.clickable { onPlay(tracks, i) },
            )
        }
    }
}

private fun songCount(count: Int) = if (count == 1) "1 melodie" else "$count melodii"
