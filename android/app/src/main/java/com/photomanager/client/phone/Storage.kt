package com.photomanager.client.phone

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import java.io.File

/**
 * The phone's own photo folders, as paths.
 *
 * Paths and not the media store, because "This phone" is the same server the
 * NAS runs and its tools move, rename and write files in folders. Android calls
 * that All files access and has its own screen for it, which nobody can be
 * sent past.
 */
object Storage {
    val main: File get() = Environment.getExternalStorageDirectory()
    val inbox: File get() = File(main, "DCIM/Inbox")
    val camera: File get() = File(main, "DCIM/Camera")

    /** The phone's storage, and a card if there is one. */
    fun roots(context: Context): List<File> =
        (listOf(main) + context.getExternalFilesDirs(null).filterNotNull().map {
            File(it.path.substringBefore("/Android/"))
        }).distinctBy { it.path }.filter { it.isDirectory }

    /** May see the photos, and see them whole. */
    fun allowed(context: Context): Boolean = reach(context) && whole(context)

    fun reach(context: Context): Boolean =
        // Throws, rather than saying no, while the storage is not mounted.
        if (Build.VERSION.SDK_INT >= 30)
            try { Environment.isExternalStorageManager() } catch (e: IndexOutOfBoundsException) { false }
        else has(context, Manifest.permission.WRITE_EXTERNAL_STORAGE)

    /**
     * Without this one Android hands out photos with the location blanked, and
     * says nothing. A backup would lose it for good and a tool would write the
     * blanked copy back, so there is no doing without it.
     */
    fun whole(context: Context): Boolean =
        Build.VERSION.SDK_INT < 29 || has(context, Manifest.permission.ACCESS_MEDIA_LOCATION)

    /** What Android asks about in a dialog, before its All files screen. */
    val dialogs: Array<String> get() = when {
        Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.ACCESS_MEDIA_LOCATION)
        Build.VERSION.SDK_INT >= 30 -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.ACCESS_MEDIA_LOCATION)
        Build.VERSION.SDK_INT == 29 -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.ACCESS_MEDIA_LOCATION)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE,
                        Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }

    fun has(context: Context, permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /** Android 11 and later: its own screen, for this app. */
    fun askScreen(context: Context): Intent {
        val mine = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                          Uri.parse("package:${context.packageName}"))
        return if (mine.resolveActivity(context.packageManager) != null) mine
               else Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
    }

    /** Tell the phone's other gallery apps, which only know what they are told. */
    fun announce(context: Context, files: List<File>) {
        if (files.isNotEmpty())
            MediaScannerConnection.scanFile(context, files.map { it.path }.toTypedArray(), null, null)
    }

    /** One on each storage: a deleted photo stays on the one it was on. */
    fun bins(context: Context): List<File> = roots(context).map { File(it, "#recycle") }
}
