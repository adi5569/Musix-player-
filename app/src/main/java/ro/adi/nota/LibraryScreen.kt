@file:OptIn(ExperimentalMaterial3Api::class)

package ro.adi.nota

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith

private val TABS = listOf("Albume", "Artiști", "Melodii", "Liste")
const val FAVORITES_ID = -1L

/** Acțiunile din meniul unei melodii. */
class SongActions(
    val playNext: (Track) -> Unit,
    val enqueue: (Track) -> Unit,
    val addToPlaylist: (Track) -> Unit,
    val toggleFavorite: (Track) -> Unit,
    val isFavorite: (Track) -> Boolean,
)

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
    actions: SongActions,
    sort: SongSort,
    onSort: (SongSort) -> Unit,
    favoriteCount: Int,
    playlists: List<Playlist>,
    onList: (Long) -> Unit,
    onNewList: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        val sorted = remember(tracks, sort) { tracks.sortedFor(sort) }
        // Taburile, „Amestecă tot" și sortarea sunt într-o singură pastilă; ultimele două apar doar la Melodii.
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).animateContentSize(),
            shape = RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f),
        ) {
            Column(Modifier.padding(6.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    TABS.forEachIndexed { i, label ->
                        val selected = tab == i
                        val background by animateColorAsState(
                            if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                            label = "tabBackground",
                        )
                        Box(
                            Modifier.weight(1f).clip(RoundedCornerShape(26.dp)).background(background)
                                .clickable { onTab(i) }.padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                label,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                AnimatedVisibility(visible = tab == 2 && sorted.isNotEmpty()) {
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(onClick = { onShuffle(sorted) }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Shuffle, null)
                            Text("  Amestecă tot")
                        }
                        SortMenu(sort, onSort)
                    }
                }
            }
        }
        AnimatedContent(
            targetState = tab,
            transitionSpec = {
                val forward = targetState > initialState
                (slideInHorizontally(tween(260)) { if (forward) it / 5 else -it / 5 } + fadeIn(tween(260)))
                    .togetherWith(
                        slideOutHorizontally(tween(260)) { if (forward) -it / 5 else it / 5 } + fadeOut(tween(160))
                    )
            },
            label = "tabs",
        ) { page ->
        when (page) {
            0 -> AlbumGrid(albums, onAlbum)
            1 -> ArtistList(artists, onArtist)
            2 -> SongList(sorted, currentUri, onPlay, actions) {}
            else -> Playlists(favoriteCount, playlists, onList, onNewList)
        }
        }
    }
}

@Composable
private fun SortMenu(sort: SongSort, onSort: (SongSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.AutoMirrored.Rounded.Sort, "Sortează") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SongSort.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    trailingIcon = { if (option == sort) Icon(Icons.Rounded.Check, null) },
                    onClick = {
                        open = false
                        onSort(option)
                    },
                )
            }
        }
    }
}

@Composable
private fun Playlists(
    favoriteCount: Int,
    playlists: List<Playlist>,
    onList: (Long) -> Unit,
    onNewList: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottomInset.current)) {
        item {
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                headlineContent = { Text("Favorite") },
                supportingContent = { Text(songCount(favoriteCount)) },
                leadingContent = { Icon(Icons.Rounded.Favorite, null, tint = MaterialTheme.colorScheme.primary) },
                modifier = Modifier.clickable { onList(FAVORITES_ID) },
            )
        }
        items(playlists, key = { it.id }) { playlist ->
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                headlineContent = { Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = { Text(songCount(playlist.uris.size)) },
                leadingContent = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null) },
                modifier = Modifier.animateItem().clickable { onList(playlist.id) },
            )
        }
        item {
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                headlineContent = { Text("Listă nouă") },
                leadingContent = { Icon(Icons.Rounded.Add, null) },
                modifier = Modifier.clickable(onClick = onNewList),
            )
        }
    }
}

@Composable
private fun AlbumGrid(albums: List<Album>, onAlbum: (Album) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        contentPadding = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 12.dp + LocalBottomInset.current),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(albums, key = { it.key }) { album ->
            Column(Modifier.animateItem().clickable { onAlbum(album) }) {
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
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottomInset.current)) {
        items(artists, key = { it.name }) { artist ->
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                headlineContent = { Text(artist.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = { Text(songCount(artist.tracks.size)) },
                leadingContent = { Artwork(artist.tracks.first().uri, Modifier.size(48.dp), shape = CircleShape) },
                modifier = Modifier.animateItem().clickable { onArtist(artist) },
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
    actions: SongActions,
    onRemove: ((Track) -> Unit)? = null,
) {
    SongList(tracks, currentUri, onPlay, actions, onRemove) {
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
    actions: SongActions,
    onRemove: ((Track) -> Unit)? = null,
    header: @Composable () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottomInset.current)) {
        item { header() }
        itemsIndexed(tracks, key = { _, t -> t.uri }) { i, track ->
            val subtitle = listOf(track.artist, track.album).filter { it.isNotBlank() }.joinToString(" • ")
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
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
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (track.durationMs > 0) Text(formatTime(track.durationMs))
                        SongMenu(track, actions, onRemove)
                    }
                },
                modifier = Modifier.animateItem().clickable { onPlay(tracks, i) },
            )
        }
    }
}

@Composable
private fun SongMenu(track: Track, actions: SongActions, onRemove: ((Track) -> Unit)?) {
    var open by remember { mutableStateOf(false) }
    fun pick(action: (Track) -> Unit) {
        open = false
        action(track)
    }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, "Opțiuni: ${track.title}") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Redă următoarea") }, onClick = { pick(actions.playNext) })
            DropdownMenuItem(text = { Text("Adaugă la coadă") }, onClick = { pick(actions.enqueue) })
            DropdownMenuItem(text = { Text("Adaugă în listă") }, onClick = { pick(actions.addToPlaylist) })
            DropdownMenuItem(
                text = { Text(if (actions.isFavorite(track)) "Scoate de la favorite" else "Adaugă la favorite") },
                onClick = { pick(actions.toggleFavorite) },
            )
            if (onRemove != null) {
                DropdownMenuItem(text = { Text("Scoate din listă") }, onClick = { pick(onRemove) })
            }
        }
    }
}

fun songCount(count: Int) = if (count == 1) "1 melodie" else "$count melodii"
