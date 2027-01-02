package com.photomanager.client.phone

import android.content.Context
import com.photomanager.client.data.Every
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.photomanager.client.data.store
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.SecureRandom

/** What to do about blurry photos as they arrive. */
enum class Blurry(val words: String) {
    LEAVE("Leave them"), TAG("Tag them blurry"), ASIDE("Move them to _Culled")
}

@Serializable
data class LastSent(val words: String, val at: Long, val trouble: Boolean = false)

@Serializable
data class TransferSettings(
    /** The server photos are sent to. Its id, like everywhere else, never its address. */
    val server: String = "",
    /** Folders on it: one for the phone's own photos, one for the camera's. */
    val backupInto: String = "",
    val inboxInto: String = "",

    val folders: List<String> = emptyList(),
    val auto: Boolean = false,
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
    val hours: Hours = Hours(),
    /** The same three for the camera's inbox. */
    val inboxWifiOnly: Boolean = true,
    val inboxChargingOnly: Boolean = false,
    val inboxHours: Hours = Hours(),

    val ftpPort: Int = 2121,
    val ftpUser: String = "camera",
    val ftpPassword: String = "",

    /** A hotspot of the app's own while receiving ([Hotspot]), and its password, kept so the camera remembers it. */
    val hotspot: Boolean = false,
    val hotspotPassword: String = "",
    val hotspotFast: Boolean = false,

    /** Before 3.1.0 only on or off, while receiving. Still read, for whoever turned it off. */
    val track: Boolean = true,
    val locate: String = "",
    /** Which folder of the inbox photos from the camera go into ([Every]), and what the next one is called. */
    val loads: String = Every.TIME.name,
    val loadName: String = "",
    /** Also make the folders the camera names, inside that one. */
    val cameraFolders: Boolean = false,
    /** Put what was written down into new photos, whichever way they came. */
    val insert: Boolean = true,
    /** Hand the server where this phone was as it is written down ([ShareWorker]), and since when that is on. */
    val share: Boolean = false,
    val shareFrom: Long = 0,
    /** The newest position each server has, by its id, and how the last sending of them went. */
    val shared: Map<String, Long> = emptyMap(),
    val shareSaid: LastSent? = null,
    /** Folders on a server with photos that wait for a position, as "id|folder", and since when. */
    val unplaced: Map<String, Long> = emptyMap(),
    val placedSaid: LastSent? = null,
    val blurry: String = Blurry.LEAVE.name,
    val sendInbox: Boolean = false,

    /** Folders and marks kept the same as the server's ([SyncWorker]). What is kept is the server's to remember. */
    val sync: Boolean = false,
    /** This phone in the server's list. Made once. */
    val device: String = "",
    /** Where each folder is on this phone, for the ones that were changed. */
    val syncFolders: Map<String, String> = emptyMap(),
    val syncWifiOnly: Boolean = true,
    val syncSaid: LastSent? = null,

    /** How the last sending of each kind ended, by its name. Kept, because the
     *  one that matters ran in the night and the app has been closed since. */
    val last: Map<String, LastSent> = emptyMap(),

    /** When each kind last ran to its end with nothing left over, by its name. */
    val good: Map<String, Long> = emptyMap(),
) {
    val locating get() = Locate.entries.firstOrNull { it.name == locate } ?: if (track) Locate.CAMERA else Locate.NEVER
    /** Turned on: from the start of this day. Before that it was written down for this phone alone. */
    fun sharing(on: Boolean, today: java.time.LocalDate = java.time.LocalDate.now()) = copy(share = on,
        shareFrom = if (on) today.atStartOfDay(java.time.ZoneId.systemDefault()).toEpochSecond() else shareFrom)

    fun wifi(what: What) = if (what == What.INBOX) inboxWifiOnly else wifiOnly
    fun charging(what: What) = if (what == What.INBOX) inboxChargingOnly else chargingOnly
    fun hours(what: What) = if (what == What.INBOX) inboxHours else hours

    fun automatic(what: What) = when (what) {
        What.PHONE -> auto
        What.INBOX -> sendInbox
        // Only when a card is there and somebody asks.
        What.CARD -> false
    }

    /** Whole days a kind that sends by itself has gone without finishing, once that is too many. */
    fun behind(what: What, now: Long = System.currentTimeMillis()): Long? {
        val since = good[what.name] ?: return null
        return ((now - since) / DAY).takeIf { automatic(what) && it >= PATIENCE }
    }

    /** The count of days starts when sending by itself is turned on, not in 1970. */
    fun counting(now: Long = System.currentTimeMillis()) = copy(good = What.entries
        .filter(::automatic).associate { it.name to (good[it.name] ?: now) })

    val every get() = Every.entries.firstOrNull { it.name == loads } ?: Every.TIME
    val onBlurry get() = Blurry.entries.firstOrNull { it.name == blurry } ?: Blurry.LEAVE

    companion object {
        private const val DAY = 24 * 3600_000L
        const val PATIENCE = 3L
    }
}

class TransferStore(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val key = stringPreferencesKey("transfer.v1")

    val all: Flow<TransferSettings> = context.store.data.map { p ->
        try { p[key]?.let { json.decodeFromString<TransferSettings>(it) } } catch (e: Exception) { null }
            ?: TransferSettings()
    }

    suspend fun now() = all.first()

    suspend fun change(how: (TransferSettings) -> TransferSettings) {
        context.store.edit { p ->
            val was = try { p[key]?.let { json.decodeFromString<TransferSettings>(it) } }
                      catch (e: Exception) { null } ?: TransferSettings()
            p[key] = json.encodeToString(how(was))
        }
    }

    /** Digits: a camera's keypad has no kinder way to type. Made once. */
    suspend fun withPassword(): TransferSettings {
        change {
            it.copy(ftpPassword = it.ftpPassword.ifBlank { "%06d".format(SecureRandom().nextInt(1_000_000)) },
                    // Eight is the fewest a Wi-Fi password may have.
                    hotspotPassword = it.hotspotPassword.ifBlank { "%08d".format(SecureRandom().nextInt(100_000_000)) })
        }
        return now()
    }
}
