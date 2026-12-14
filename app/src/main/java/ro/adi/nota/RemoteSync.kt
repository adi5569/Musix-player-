package ro.adi.nota

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class RemoteState(val tracks: List<Track> = emptyList(), val syncing: Boolean = false)

private const val TAG_BATCH = 20

/** Muzica de pe servere: întâi lista salvată, apoi cea actualizată, apoi etichetele fișierelor noi. */
@Composable
fun rememberRemoteTracks(context: Context, enabled: Boolean, refresh: Int): RemoteState {
    val store = remember { ServerStore.get(context) }
    val servers = store.servers
    var state by remember { mutableStateOf(RemoteState()) }

    LaunchedEffect(enabled, servers, refresh) {
        if (!enabled || servers.isEmpty()) {
            state = RemoteState()
            return@LaunchedEffect
        }
        val app = context.applicationContext
        val songs = LinkedHashMap<Long, List<RemoteSong>>()
        fun publish(syncing: Boolean) {
            val tracks = servers.flatMap { server -> songs[server.id].orEmpty().map { it.toTrack(server) } }
            state = RemoteState(tracks, syncing)
        }
        servers.forEach { songs[it.id] = withContext(Dispatchers.IO) { RemoteLibrary.cached(app, it) } }
        publish(true)

        val reachable = mutableListOf<Server>()
        servers.forEach { server ->
            store.status[server.id] = "Se conectează…"
            try {
                val found = withContext(Dispatchers.IO) {
                    RemoteLibrary.list(app, server) { ensureActive() }.also { RemoteLibrary.save(app, server, it) }
                }
                songs[server.id] = found
                reachable += server
                store.status[server.id] = songCount(found.size)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                store.status[server.id] = describeError(e)
            }
            publish(true)
        }

        reachable.forEach { server ->
            val list = songs[server.id].orEmpty().toMutableList()
            val untagged = list.indices.filter { !list[it].tagged }
            var done = 0
            untagged.chunked(TAG_BATCH).forEach { batch ->
                store.status[server.id] = "Citesc etichetele: $done din ${untagged.size}"
                withContext(Dispatchers.IO) {
                    batch.forEach {
                        ensureActive()
                        list[it] = RemoteLibrary.readTags(app, server, list[it])
                    }
                    RemoteLibrary.save(app, server, list)
                }
                done += batch.size
                songs[server.id] = list.toList()
                publish(true)
            }
            store.status[server.id] = songCount(list.size)
        }
        publish(false)
    }
    return state
}
