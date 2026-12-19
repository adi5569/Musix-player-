package ro.adi.nota

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import kotlin.math.abs
import kotlin.math.min
import kotlinx.coroutines.launch

private enum class LyricsStatus { LOADING, OK, MISSING }

/** Versurile melodiei curente, animate după poziția de redare; ia locul copertei cât e deschis. */
@Composable
fun LyricsPanel(now: NowPlayingState, player: Player, modifier: Modifier = Modifier, onClose: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { Settings.get(context) }
    val uri = now.uri ?: return
    var lyrics by remember(uri) { mutableStateOf<Lyrics?>(null) }
    var status by remember(uri) { mutableStateOf(LyricsStatus.LOADING) }

    LaunchedEffect(uri, settings.lyricsAuto) {
        status = LyricsStatus.LOADING
        lyrics = LyricsRepo.load(context, uri, now.title, now.artist, now.album, now.duration, settings.lyricsAuto)
        status = if (lyrics != null) LyricsStatus.OK else LyricsStatus.MISSING
    }

    Box(modifier, contentAlignment = Alignment.Center) {
        when (status) {
            LyricsStatus.LOADING -> CircularProgressIndicator()
            LyricsStatus.OK -> lyrics?.let { LyricsLines(it, player, settings) }
            LyricsStatus.MISSING -> LyricsNotFound(now, uri, onClose) {
                lyrics = it
                status = LyricsStatus.OK
            }
        }
    }
}

@Composable
private fun LyricsLines(lyrics: Lyrics, player: Player, settings: Settings) {
    val position = rememberPosition(player)
    val lines = lyrics.lines
    val active by remember(lyrics) {
        derivedStateOf {
            if (!lyrics.synced) -1
            else lines.indexOfLast { it.timeMs <= position.value + settings.lyricsOffset }
        }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(active) {
        if (active >= 0) listState.animateScrollToItem(active, -listState.layoutInfo.viewportSize.height / 3)
    }
    val center = settings.lyricsAlign == LyricsAlign.CENTER
    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(vertical = 120.dp),
    ) {
        itemsIndexed(lines) { index, line ->
            val isActive = index == active
            val alpha by animateFloatAsState(if (!lyrics.synced || isActive) 1f else 0.4f, label = "lyricAlpha")
            val scale by animateFloatAsState(if (!lyrics.synced || isActive) 1f else 0.9f, label = "lyricScale")
            val blurDp = if (settings.lyricsBlur && lyrics.synced && !isActive && active >= 0) min(abs(index - active), 4) else 0
            Text(
                line.text,
                fontSize = settings.lyricsSize.sp.sp,
                lineHeight = (settings.lyricsSize.sp * 1.25f).sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = if (center) TextAlign.Center else TextAlign.Start,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = lyrics.synced) {
                        player.seekTo((line.timeMs - settings.lyricsOffset).coerceAtLeast(0))
                    }
                    .graphicsLayer {
                        this.alpha = alpha
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(if (center) 0.5f else 0f, 0.5f)
                    }
                    .blur(blurDp.dp)
                    .padding(horizontal = 24.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun LyricsNotFound(now: NowPlayingState, uri: String, onClose: () -> Unit, onFound: (Lyrics) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var title by rememberSaveable(uri) { mutableStateOf(LyricsRepo.cleanTitle(now.title)) }
    var artist by rememberSaveable(uri) { mutableStateOf(ArtistInfo.primary(now.artist)) }
    var searching by remember(uri) { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file ->
        if (file != null) {
            val found = LyricsRepo.import(context, uri, file)
            if (found != null) onFound(found)
            else Toast.makeText(context, "Fișierul nu conține versuri valide", Toast.LENGTH_SHORT).show()
        }
    }
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
    ) {
        Column(
            Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(Modifier.size(72.dp), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
                Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Search, null, Modifier.size(32.dp)) }
            }
            Text("Versuri negăsite", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Nu am găsit versuri automat. Poți modifica titlul sau artistul și să cauți manual, sau poți importa un fișier .lrc.",
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(title, { title = it }, label = { Text("Titlu") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(artist, { artist = it }, label = { Text("Artist (opțional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(2.dp))
            Button(
                onClick = {
                    searching = true
                    scope.launch {
                        val found = LyricsRepo.manual(context, uri, title, artist)
                        searching = false
                        if (found != null) onFound(found)
                        else Toast.makeText(context, "Nu am găsit nimic. Verifică internetul sau scrierea.", Toast.LENGTH_SHORT).show()
                    }
                },
                enabled = !searching && title.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (searching) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Icon(Icons.Rounded.Search, null)
                Text("  Caută")
            }
            TextButton(onClick = { pick.launch(arrayOf("*/*")) }) { Text("Importă fișier .lrc") }
            TextButton(onClick = onClose) { Text("Anulează") }
        }
    }
}
