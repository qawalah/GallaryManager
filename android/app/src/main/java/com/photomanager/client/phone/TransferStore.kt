package com.photomanager.client.phone

import android.content.Context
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

    val ftpPort: Int = 2121,
    val ftpUser: String = "camera",
    val ftpPassword: String = "",

    /** Before 2.1.0 only on or off, while receiving. Still read, for whoever turned it off. */
    val track: Boolean = true,
    val locate: String = "",
    /** Put what was written down into new photos, whichever way they came. */
    val insert: Boolean = true,
    val blurry: String = Blurry.LEAVE.name,
    val sendInbox: Boolean = false,

    /** How the last sending of each kind ended, by its name. Kept, because the
     *  one that matters ran in the night and the app has been closed since. */
    val last: Map<String, LastSent> = emptyMap(),
) {
    val locating get() = Locate.entries.firstOrNull { it.name == locate } ?: if (track) Locate.CAMERA else Locate.NEVER
    val onBlurry get() = Blurry.entries.firstOrNull { it.name == blurry } ?: Blurry.LEAVE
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

    /** Six digits: a camera's keypad has no kinder way to type. Made once. */
    suspend fun withPassword(): TransferSettings {
        change {
            if (it.ftpPassword.isNotBlank()) it
            else it.copy(ftpPassword = "%06d".format(SecureRandom().nextInt(1_000_000)))
        }
        return now()
    }
}
