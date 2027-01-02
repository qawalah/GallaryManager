package com.photomanager.client.phone

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.photomanager.client.data.Api
import com.photomanager.client.data.Words
import java.io.File

/**
 * Photos handed to another app.
 *
 * Another app cannot read the server, so its file is fetched here first, whole
 * and as it is. A photo that is on this phone already is handed over where it
 * lies. Only the chosen files are opened to the other app, and only to read.
 */
object Sharing {
    /** More than this does not fit in what Android passes between two apps. */
    const val MOST = 100
    private const val DAY = 24 * 3600 * 1000L

    private fun top(context: Context) = File(context.cacheDir, "shared")

    /** What was shared before. Kept for a day, because the other app may still be reading it. */
    fun tidy(context: Context) {
        top(context).listFiles().orEmpty().filter { System.currentTimeMillis() - it.lastModified() > DAY }
            .forEach { it.deleteRecursively() }
    }

    fun room(context: Context) = File(top(context), java.util.UUID.randomUUID().toString()).apply { mkdirs() }

    /** [into] is this photo's own folder: two of them may have one name. */
    suspend fun ready(context: Context, api: Api, path: String, local: Boolean, into: File): Uri {
        if (local) try { if (File(path).canRead()) return uri(context, File(path)) }
                   catch (e: IllegalArgumentException) { }         // on a memory card: a copy, then
        into.mkdirs()
        val file = File(into, Words.leafOf(path).ifBlank { "photo" })
        api.download(path, file)
        return uri(context, file)
    }

    private fun uri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, context.packageName + ".shared", file)

    fun type(name: String): String {
        val end = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(end)
            ?: when (end) {
                "jpg", "jpeg" -> "image/jpeg"
                "arw", "cr2", "cr3", "nef", "raf", "dng", "orf", "rw2", "heic", "heif" -> "image/*"
                "mp4", "mov", "mts", "m4v" -> "video/*"
                else -> "application/octet-stream"
            }
    }

    /** One kind when they are all of it, so that the list of apps is the right one. */
    fun kind(names: List<String>): String {
        val all = names.map(::type).distinct()
        val first = all.map { it.substringBefore('/') }.distinct()
        return all.singleOrNull() ?: first.singleOrNull()?.let { "$it/*" } ?: "*/*"
    }

    fun intent(uris: List<Uri>, names: List<String>): Intent {
        val send = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE)
        send.type = kind(names)
        if (uris.size == 1) send.putExtra(Intent.EXTRA_STREAM, uris[0])
        else send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        // The leave to read goes with the clip, to the list of apps and the one chosen.
        send.clipData = ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, null)
    }
}
