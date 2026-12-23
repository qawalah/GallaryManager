package com.photomanager.client.phone

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.media.ExifInterface
import android.mtp.MtpConstants
import android.mtp.MtpDevice
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.photomanager.client.data.Card
import com.photomanager.client.data.CardFile
import com.photomanager.client.data.Shot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Something with photos on it, plugged into the phone. */
sealed interface CardSource {
    val id: String
    val name: String

    /** A card or a drive Android shows as a folder. */
    data class Folder(val top: File, override val name: String) : CardSource { override val id get() = top.path }

    /** The same, reached through Android's own file screen, where paths are not given out. */
    data class Picked(val tree: Uri, override val name: String) : CardSource { override val id get() = tree.toString() }

    /** A camera on its own cable (PTP or MTP). */
    data class Camera(val device: UsbDevice, override val name: String) : CardSource { override val id get() = device.deviceName }
}

/** What is plugged in, and what is on it. */
object Cards {
    private const val ALLOWED = "com.photomanager.client.USB_ALLOWED"
    private val _here = MutableStateFlow<List<CardSource>>(emptyList())
    val here: StateFlow<List<CardSource>> = _here.asStateFlow()
    private var picked: CardSource.Picked? = null
    private var ear: BroadcastReceiver? = null
    private var asked: ((Boolean) -> Unit)? = null

    /** Hear of cards coming and going for as long as the app runs. */
    @Synchronized fun listen(context: Context) {
        val app = context.applicationContext
        refresh(app)
        if (ear != null) return
        ear = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.action == ALLOWED) {
                    asked?.invoke(i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)); asked = null
                }
                refresh(app)
            }
        }
        val usb = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED); addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(ALLOWED)
        }
        val media = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED); addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_REMOVED); addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
            addAction(Intent.ACTION_MEDIA_EJECT); addDataScheme("file")
        }
        for (f in listOf(usb, media))
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(ear, f, Context.RECEIVER_NOT_EXPORTED)
            else @Suppress("UnspecifiedRegisterReceiverFlag") app.registerReceiver(ear, f)
    }

    fun refresh(context: Context) {
        val folders = folders(context)
        val cameras = usb(context)?.deviceList.orEmpty().values.filter(::isCamera).map {
            CardSource.Camera(it, listOfNotNull(it.manufacturerName, it.productName).joinToString(" ").trim().ifBlank { "Camera" }) }
        _here.value = folders + cameras + listOfNotNull(picked?.takeIf { reaches(context, it) })
    }

    fun pick(context: Context, tree: Uri) {
        try { context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        catch (e: SecurityException) { }                 // good until the app closes, which is enough
        val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val name = context.contentResolver.query(doc, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        picked = CardSource.Picked(tree, name?.ifBlank { null } ?: "Chosen folder")
        refresh(context)
    }

    private fun reaches(context: Context, s: CardSource.Picked) = try {
        context.contentResolver.query(DocumentsContract.buildDocumentUriUsingTree(s.tree,
            DocumentsContract.getTreeDocumentId(s.tree)), arrayOf(Document.COLUMN_DOCUMENT_ID), null, null, null)
            ?.use { it.count > 0 } == true
    } catch (e: Exception) { false }

    private fun folders(context: Context): List<CardSource> {
        val found = if (Build.VERSION.SDK_INT >= 30)
            context.getSystemService(StorageManager::class.java).storageVolumes
                .filter { !it.isPrimary && it.isRemovable && it.state in
                    listOf(Environment.MEDIA_MOUNTED, Environment.MEDIA_MOUNTED_READ_ONLY) }
                .mapNotNull { v -> v.directory?.let { it to v.getDescription(context) } }
        // Older ones only give the path of a slot of their own, not of a reader.
        else Storage.roots(context).drop(1).map { it to "SD card" }
        return found.filter { (f, _) -> f.listFiles() != null }.map { (f, n) -> CardSource.Folder(f, n) }
    }

    private fun usb(context: Context) = context.getSystemService(UsbManager::class.java)

    private fun isCamera(d: UsbDevice) = (0 until d.interfaceCount)
        .any { d.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_STILL_IMAGE }

    /** Android asks once for each camera, unless it was the camera that opened the app. */
    fun allow(context: Context, s: CardSource, then: (Boolean) -> Unit) {
        val m = usb(context)
        if (s !is CardSource.Camera || m == null || m.hasPermission(s.device)) { then(true); return }
        asked = then
        // Changeable, because Android writes the answer into it. Addressed to this app alone.
        val flag = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        m.requestPermission(s.device, PendingIntent.getBroadcast(context, 0,
            Intent(ALLOWED).setPackage(context.packageName), flag))
    }

    /** Every photo on it, with what goes beside them. */
    @Throws(IOException::class)
    fun files(context: Context, s: CardSource): List<CardFile> = when (s) {
        is CardSource.Folder -> s.top.walkTopDown().onEnter { it == s.top || Card.enters(it.name) }
            .filter { it.isFile && wanted(it.name) }
            .map { OnDisk(s.top, it) }.toList()
        is CardSource.Picked -> Tree(context.applicationContext, s.tree).files()
        is CardSource.Camera -> OnCamera.files(context.applicationContext, usb(context), s.device)
    }

    private fun wanted(name: String) = com.photomanager.client.data.Backup.wanted(name)

    // ------------------------------------------------------------------ a folder

    class OnDisk(private val top: File, private val f: File) :
        CardFile(Card.place(f.relativeTo(top).invariantSeparatorsPath), f.length(), f.lastModified()) {
        override fun open(): InputStream = FileInputStream(f)
        override fun piece(from: Long, many: Int) = RandomAccessFile(f, "r").use { r ->
            r.seek(from); ByteArray(many).also { r.readFully(it) } }
        override fun shot() = open().use(::read)
        override fun there() = f.exists()
    }

    // ------------------------------------------------------------------ Android's file screen

    private class Tree(private val context: Context, private val tree: Uri) {
        fun files(): List<CardFile> {
            val out = ArrayList<CardFile>()
            fun walk(id: String, at: String) {
                val inside = ArrayList<Pair<String, String>>()
                val c = try {
                    context.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), arrayOf(
                        Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
                        Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED), null, null, null)
                } catch (e: Exception) { throw IOException(Card.PULLED) } ?: throw IOException(Card.PULLED)
                c.use {
                    while (it.moveToNext()) {
                        val name = it.getString(1) ?: continue
                        if (it.getString(2) == Document.MIME_TYPE_DIR) { if (Card.enters(name)) inside += it.getString(0) to "$at$name/" }
                        else if (wanted(name)) out += OnScreen(
                            DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(0)), "$at$name", it.getLong(3), it.getLong(4))
                    }
                }
                inside.forEach { (i, a) -> walk(i, a) }
            }
            walk(DocumentsContract.getTreeDocumentId(tree), "")
            return out
        }

        private inner class OnScreen(private val uri: Uri, path: String, size: Long, modified: Long) :
            CardFile(Card.place(path), size, modified) {
            private fun file(): ParcelFileDescriptor = try { context.contentResolver.openFileDescriptor(uri, "r") }
                catch (e: SecurityException) { null } ?: throw IOException("it could not be read")
            override fun open(): InputStream = ParcelFileDescriptor.AutoCloseInputStream(file())
            override fun piece(from: Long, many: Int): ByteArray? = try {
                (open() as FileInputStream).use { s ->
                    s.channel.position(from)
                    ByteArray(many).also { java.io.DataInputStream(s).readFully(it) }
                }
            } catch (e: java.nio.channels.NonReadableChannelException) { null }
            override fun shot() = open().use(::read)
            override fun there() = try { file().close(); true } catch (e: Exception) { false }
        }
    }

    // ------------------------------------------------------------------ the camera's own cable

    private class OnCamera(private val context: Context, private val m: MtpDevice, private val handle: Int,
                           path: String, size: Long, private val made: Long, private val model: String) :
        CardFile(Card.place(path), size, made) {
        private var local: File? = null

        /** A camera gives whole files, so it is fetched once, and gone again after. */
        override fun open(): InputStream {
            val f = local ?: File(context.externalCacheDir ?: context.cacheDir, "camera.part").also { to ->
                to.delete()
                if (to.parentFile!!.usableSpace < size + 100_000_000) throw IOException("this phone has no room to pass it on")
                if (!m.importFile(handle, to.path) || to.length() != size) { to.delete(); throw IOException("the camera did not give all of it") }
                local = to
            }
            return FileInputStream(f)
        }

        override fun piece(from: Long, many: Int): ByteArray? = try {
            val out = ByteArray(many); var had = 0
            while (had < many) {
                val want = minOf(many - had, 256 * 1024)
                val block = ByteArray(want)
                val n = m.getPartialObject64(handle, from + had, want.toLong(), block).toInt()
                if (n <= 0) break
                block.copyInto(out, had, 0, n); had += n
            }
            if (had == many) out else null
        } catch (e: IOException) { null }           // many cameras cannot, and then all of it is read

        /** By the photo if the camera shows a piece of it, by the camera's list if not. */
        override fun shot(): Shot? = piece(0, minOf(size, 256L * 1024).toInt())?.let { read(ByteArrayInputStream(it)) }
            ?: made.takeIf { it > 0 }?.let { Shot(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(it)), model) }

        override fun there() = m.storageIds?.isNotEmpty() == true
        override fun close() { local?.delete(); local = null }

        companion object {
            private var open: Pair<String, MtpDevice>? = null

            @Synchronized private fun device(usb: UsbManager?, d: UsbDevice): MtpDevice {
                open?.let { (id, m) -> if (id == d.deviceName && m.storageIds != null) return m; m.close(); open = null }
                val to = try { usb?.openDevice(d) } catch (e: SecurityException) { null }
                    ?: throw IOException("Android did not let the app talk to the camera. Connect it again and allow it.")
                val m = MtpDevice(d)
                if (!m.open(to)) { to.close(); throw IOException(NO_ANSWER) }
                open = d.deviceName to m
                return m
            }

            fun files(context: Context, usb: UsbManager?, d: UsbDevice): List<CardFile> {
                val m = device(usb, d)
                val stores = m.storageIds?.takeIf { it.isNotEmpty() } ?: throw IOException(NO_ANSWER)
                val model = m.deviceInfo?.model.orEmpty()
                val out = ArrayList<CardFile>()
                for (store in stores) {
                    // Everything at once, folders too: asking folder by folder
                    // is what some cameras answer wrongly.
                    val all = m.getObjectHandles(store, 0, 0)?.toList().orEmpty().mapNotNull { m.getObjectInfo(it) }
                    val dirs = all.filter { it.format == MtpConstants.FORMAT_ASSOCIATION }.associateBy { it.objectHandle }
                    fun path(parent: Int): List<String> {
                        val up = ArrayList<String>(); var at = dirs[parent]
                        while (at != null && up.size < 20) { up.add(0, at.name); at = dirs[at.parent] }
                        return up
                    }
                    for (o in all) {
                        if (o.format == MtpConstants.FORMAT_ASSOCIATION || !wanted(o.name)) continue
                        val at = path(o.parent)
                        if (!at.all(Card::enters)) continue
                        out += OnCamera(context, m, o.objectHandle, (at + o.name).joinToString("/"), o.compressedSizeLong,
                                        o.dateCreated.takeIf { it > 0 } ?: o.dateModified, model)
                    }
                }
                return out
            }

            const val NO_ANSWER = "The camera did not show its photos. Turn it on, and set its USB connection to PTP or MTP."
        }
    }

    private fun read(from: InputStream): Shot? = try {
        val x = ExifInterface(from)
        x.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.takeIf { it.length >= 19 }?.let {
            Shot(it.substring(0, 10).replace(':', '-') + it.substring(10, 19), x.getAttribute(ExifInterface.TAG_MODEL)?.trim('\u0000', ' ').orEmpty()) }
    } catch (e: Exception) { null }
}
