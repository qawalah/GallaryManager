package com.photomanager.client.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal val Context.store by preferencesDataStore(name = "photomanager")

@Serializable
private data class SavedServer(
    val id: String,
    val name: String,
    val url: String,
    val addresses: List<String> = emptyList(),
    val password: String = "",
    val username: String = "photos",
    val platform: String = "",
    val locked: Boolean = false,
    val release: String = "",
    val can: List<String> = emptyList(),
    val seen: Long = 0L,
    val local: Boolean = false,
)

@Serializable
private data class Saved(
    val servers: List<SavedServer> = emptyList(),
    val current: String = "",
    /** The folder each server was last left in, so reopening lands where you were. */
    val lastFolder: Map<String, String> = emptyMap(),
)

/**
 * Every server this app knows, and which one is being looked at.
 *
 * One blob of JSON rather than a key per field: the interesting operations here
 * are "add this one", "this one moved" and "forget this one", and all three are
 * a read-modify-write of the whole list. Splitting it across preference keys
 * would make each of those three writes that can half-happen.
 */
class Servers(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val key: Preferences.Key<String> = stringPreferencesKey("servers.v1")

    val all: Flow<List<Server>> = context.store.data.map { read(it).servers.map(::toServer) }
    val current: Flow<Server?> = context.store.data.map { prefs ->
        val saved = read(prefs)
        saved.servers.firstOrNull { it.id == saved.current }?.let(::toServer)
            ?: saved.servers.firstOrNull()?.let(::toServer)
    }

    private fun read(prefs: Preferences): Saved =
        try {
            prefs[key]?.let { json.decodeFromString<Saved>(it) } ?: Saved()
        } catch (e: Exception) {
            // Settings written by a newer version of this app, or a half-written
            // file. Starting empty is bad; crashing on every launch with no way
            // back is worse, and the servers can be found again in one tap.
            Saved()
        }

    private fun toServer(s: SavedServer) = Server(
        id = s.id, name = s.name, url = s.url, addresses = s.addresses,
        password = s.password,
        username = s.username, platform = s.platform, locked = s.locked,
        release = s.release, can = s.can.toSet(), seen = s.seen, local = s.local,
    )

    private fun into(s: Server) = SavedServer(
        id = s.id, name = s.name, url = s.url, addresses = s.ways,
        password = s.password,
        username = s.username, platform = s.platform, locked = s.locked,
        release = s.release, can = s.can.toList(), seen = s.seen, local = s.local,
    )

    private suspend fun change(how: (Saved) -> Saved) {
        context.store.edit { prefs ->
            prefs[key] = json.encodeToString(how(read(prefs)))
        }
    }

    /**
     * Add it, or bring what is known about it up to date.
     *
     * The password is the one field an update must never touch: the answer that
     * brings this news is usually the unauthenticated `/api/client`, which knows
     * nothing about passwords, and an update that copied its blank over the one
     * you typed would sign you out every time the app looked at the network.
     */
    suspend fun remember(server: Server, andShow: Boolean = false) = change { saved ->
        val had = saved.servers.firstOrNull { it.id == server.id }
        // Addresses only ever grow here: news about a server never takes a way
        // in away. Removing one is [dropAddress], and only on purpose.
        val ways = Words.inOrder(((had?.let { listOf(it.url) + it.addresses } ?: emptyList()) +
                                  server.ways).map { Words.normalAddress(it) }
                                     .filter { it.isNotEmpty() }.distinct())
        val row = into(server).copy(
            url = had?.url ?: server.url,
            addresses = ways,
            password = if (server.password.isNotEmpty()) server.password
                       else had?.password.orEmpty(),
            username = if (server.username.isNotEmpty()) server.username
                       else had?.username ?: "photos",
        )
        saved.copy(
            servers = saved.servers.filterNot { it.id == server.id } + row,
            current = if (andShow || saved.current.isEmpty()) server.id else saved.current,
        )
    }

    /**
     * "This phone", as it is since it started: a new port and a new password
     * each time. Replaced whole, because yesterday's port may belong to another
     * app today, and this row must never offer it.
     */
    suspend fun rememberPhone(server: Server, andShow: Boolean) = change { saved ->
        val had = saved.servers.firstOrNull { it.local }
        saved.copy(
            servers = listOf(into(server)) + saved.servers.filterNot { it.local || it.id == server.id },
            current = if (andShow || saved.current.isEmpty() || saved.current == had?.id) server.id
                      else saved.current,
        )
    }

    /**
     * What a look at the network learned - name, release, what it can do -
     * written onto the row that is ALREADY there. Never adds a row and never
     * touches the addresses: a look that finishes after the server was
     * forgotten, or after an address was removed, must not bring either back.
     */
    suspend fun noteSeen(id: String, name: String, locked: Boolean, release: String,
                         can: Set<String>, platform: String) = change { saved ->
        saved.copy(servers = saved.servers.map {
            if (it.id != id) it
            else it.copy(name = name.ifBlank { it.name }, locked = locked,
                         release = release.ifBlank { it.release },
                         can = if (can.isEmpty()) it.can else can.toList(),
                         platform = platform.ifBlank { it.platform },
                         seen = System.currentTimeMillis())
        })
    }

    suspend fun setPassword(id: String, word: String) = change { saved ->
        saved.copy(servers = saved.servers.map {
            if (it.id == id) it.copy(password = word) else it
        })
    }

    /** Add a way in to the server with THIS id - not to whichever one is selected. */
    suspend fun addAddress(id: String, address: String) = change { saved ->
        val a = Words.normalAddress(address)
        if (a.isEmpty()) saved
        else saved.copy(servers = saved.servers.map {
            if (it.id == id) it.copy(addresses = Words.inOrder((it.addresses + a).distinct()))
            else it
        })
    }

    /**
     * Take one away. The first address is the record of where it was met, so
     * removing that one promotes the next rather than leaving a server with
     * nothing to try.
     */
    suspend fun dropAddress(id: String, address: String) = change { saved ->
        val a = Words.normalAddress(address)
        saved.copy(servers = saved.servers.map { s ->
            if (s.id != id) s
            else {
                val left = (listOf(s.url) + s.addresses).map { Words.normalAddress(it) }
                    .filter { it.isNotEmpty() && it != a }.distinct()
                if (left.isEmpty()) s
                else s.copy(url = left.first(), addresses = left)
            }
        })
    }

    suspend fun show(id: String) = change { it.copy(current = id) }

    suspend fun forget(id: String) = change { saved ->
        val left = saved.servers.filterNot { it.id == id }
        saved.copy(
            servers = left,
            current = if (saved.current == id) left.firstOrNull()?.id.orEmpty()
                      else saved.current,
            lastFolder = saved.lastFolder - id,
        )
    }

    suspend fun rememberFolder(id: String, path: String) = change { saved ->
        saved.copy(lastFolder = saved.lastFolder + (id to path))
    }

    fun lastFolder(id: String): Flow<String> =
        context.store.data.map { read(it).lastFolder[id].orEmpty() }
}
