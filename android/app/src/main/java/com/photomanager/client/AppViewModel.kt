package com.photomanager.client

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import com.photomanager.client.data.Album
import com.photomanager.client.data.Api
import com.photomanager.client.data.AppPrefs
import com.photomanager.client.data.Choice
import com.photomanager.client.data.Dashboard
import com.photomanager.client.data.Detail
import com.photomanager.client.data.Discovery
import com.photomanager.client.data.Found
import com.photomanager.client.data.Group
import com.photomanager.client.data.Inside
import com.photomanager.client.data.Link
import com.photomanager.client.data.Marking
import com.photomanager.client.data.Marks
import com.photomanager.client.data.Pic
import com.photomanager.client.data.Probe
import com.photomanager.client.data.Raws
import com.photomanager.client.data.Reading
import com.photomanager.client.data.Server
import com.photomanager.client.data.Servers
import com.photomanager.client.data.Words
import com.photomanager.client.data.bool
import com.photomanager.client.data.int
import com.photomanager.client.data.list
import com.photomanager.client.data.long
import com.photomanager.client.data.str
import com.photomanager.client.data.words
import com.photomanager.client.phone.PhoneLibrary
import com.photomanager.client.phone.PhoneService
import com.photomanager.client.phone.Sharing
import com.photomanager.client.phone.Storage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

/** What the app is for, one seat each on the bar. */
enum class Mode { VIEW, MAP, TOOLS, TRANSFER }

/** Every page, and which of them it belongs to. Settings and Servers belong to none. */
enum class Where(val mode: Mode?) {
    HOME(Mode.VIEW), PHOTOS(Mode.VIEW), ALBUMS(Mode.VIEW), FOLDERS(Mode.VIEW),
    SEARCH(Mode.VIEW), FILES(Mode.VIEW),
    TOOLS(Mode.TOOLS), RUNS(Mode.TOOLS), PAGE(Mode.TOOLS),
    TRANSFER(Mode.TRANSFER), CAMERA(Mode.TRANSFER), CARD(Mode.TRANSFER), BACKUP(Mode.TRANSFER), SYNC(Mode.TRANSFER),
    TIMELINE(Mode.MAP), MAP(Mode.MAP),
    SETTINGS(null), SERVERS(null),
}

/** How many of the newest photos Home lays out: one large, and three pairs. */
private const val LATEST = 7

/** Which list the viewer is paging through. The viewer is not married to a folder. */
enum class Source { PHOTOS, FOLDERS, FILES, SEARCH, LATEST }

/** The second pass over a library sees only what is still undecided. A drop-down, not chips. */
enum class Show(val words: String, val ask: Map<String, String>) {
    ALL("Everything", emptyMap()),
    UNRATED("Not rated yet", mapOf("stars_to" to "0")),
    LOW("2 stars and below", mapOf("stars_to" to "2")),
}

data class Entry(
    val name: String, val path: String, val kind: String,
    val size: Long = 0, val when_: String = "",
) {
    val isFolder get() = kind == "folder"
    val isPicture get() = kind == "jpeg" || kind == "raw" || kind == "image"
    val isVideo get() = kind == "video"
    val showable get() = isPicture || isVideo
    fun asPic() = Pic(path = path, name = name, kind = kind, size = size)
}

data class Folder(
    val path: String = "",
    val parent: String = "",
    val crumbs: List<Pair<String, String>> = emptyList(),
    val folders: List<Entry> = emptyList(),
    val files: List<Entry> = emptyList(),
    val roots: List<Pair<String, String>> = emptyList(),
) {
    val pictures get() = files.filter { it.showable }
    val others get() = files.count { !it.showable }
}

data class Grid(
    val items: List<Pic> = emptyList(),
    val groups: Map<String, Group> = emptyMap(),
    val total: Int = 0,
    /** How many were ASKED for, not how many are held - see [AppViewModel.loadPhotos]. */
    val asked: Int = 0,
    val more: Boolean = false,
    val loading: Boolean = false,
    val by: String = "date",
    val ask: Map<String, String> = emptyMap(),
    val show: Show = Show.ALL,
    val album: String = "",
    val albumTitle: String = "",
    val error: String = "",
) {
    val filtered get() = ask.isNotEmpty() || show != Show.ALL
}

data class FolderView(
    val inside: Inside? = null,
    val path: String = "",
    val asked: Int = 0,
    val more: Boolean = false,
    val loading: Boolean = false,
    val error: String = "",
)

data class Home(val board: Dashboard? = null, val loading: Boolean = false, val error: String = "",
                /** Photos in the server's Inbox, outside its library, and which folder that is. */
                val waiting: Int = 0, val inbox: String = "", val library: String = "",
                /** The newest photos, laid out on Home. Null until the library has answered. */
                val latest: List<Pic>? = null)

data class Hit(val name: String, val path: String, val cells: List<String>) {
    fun asPic() = Pic(path = path, name = name, kind = com.photomanager.client.data.Backup.kindOf(name))
}

/** A message, and - only if THIS message has one - what its Undo does. */
data class Note(val text: String, val undo: (() -> Unit)? = null, val n: Long = System.nanoTime())

/** A selection being marked. */
data class Batch(
    val label: String,
    val done: Int,
    val failed: Int,
    val total: Int,
    val running: Boolean,
)

data class Viewer(val source: Source, val start: Int)

/**
 * Everything the screens read, and the only place that talks to a server.
 *
 * One view model rather than one per screen: every screen is about the SAME
 * connection, and the thing that goes wrong in a multi-server app is two
 * screens disagreeing about which server they are on.
 */
class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val servers = Servers(app)
    private val http = Api.http()
    val link = Link(http)
    /** What the app keeps for itself: its look, where it opens, how large the photos are. */
    val prefs = AppPrefs(app)

    /** Thumbnails get the same password gate as every other request. */
    val images: ImageLoader = ImageLoader.Builder(app)
        .okHttpClient(Api.gate(http) { api() })
        .crossfade(true)
        .build()

    private val _where = MutableStateFlow(Where.SERVERS)
    val where: StateFlow<Where> = _where.asStateFlow()

    private val _known = MutableStateFlow<List<Server>>(emptyList())
    val known: StateFlow<List<Server>> = _known.asStateFlow()

    private val _server = MutableStateFlow<Server?>(null)
    val server: StateFlow<Server?> = _server.asStateFlow()

    val probes: StateFlow<Map<String, Probe>> get() = link.probes

    private val _found = MutableStateFlow<List<Found>>(emptyList())
    val found: StateFlow<List<Found>> = _found.asStateFlow()

    private val _looking = MutableStateFlow(false)
    val looking: StateFlow<Boolean> = _looking.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _note = MutableStateFlow<Note?>(null)
    val note: StateFlow<Note?> = _note.asStateFlow()

    // library
    private val _home = MutableStateFlow(Home())
    val home: StateFlow<Home> = _home.asStateFlow()
    private val _grid = MutableStateFlow(Grid())
    val grid: StateFlow<Grid> = _grid.asStateFlow()
    private val _albums = MutableStateFlow<List<Album>>(emptyList())
    val albums: StateFlow<List<Album>> = _albums.asStateFlow()
    private val _inside = MutableStateFlow(FolderView())
    val inside: StateFlow<FolderView> = _inside.asStateFlow()
    private val _choices = MutableStateFlow<Map<String, List<Choice>>>(emptyMap())
    val choices: StateFlow<Map<String, List<Choice>>> = _choices.asStateFlow()

    // files (the explorer under View)
    private val _folder = MutableStateFlow(Folder())
    val folder: StateFlow<Folder> = _folder.asStateFlow()
    private val _status = MutableStateFlow<Map<String, Int>>(emptyMap())
    val status: StateFlow<Map<String, Int>> = _status.asStateFlow()

    // viewer
    private val _viewer = MutableStateFlow<Viewer?>(null)
    val viewer: StateFlow<Viewer?> = _viewer.asStateFlow()
    private val _marks = MutableStateFlow<Map<String, Marks>>(emptyMap())
    val marks: StateFlow<Map<String, Marks>> = _marks.asStateFlow()
    private val _detail = MutableStateFlow<Detail?>(null)
    val detail: StateFlow<Detail?> = _detail.asStateFlow()
    private val _culling = MutableStateFlow(false)
    val culling: StateFlow<Boolean> = _culling.asStateFlow()
    private val _culled = MutableStateFlow<List<Marking.Before>>(emptyList())
    val culled: StateFlow<List<Marking.Before>> = _culled.asStateFlow()

    // marking
    private val _quick = MutableStateFlow<List<String>>(emptyList())
    val quickTags: StateFlow<List<String>> = _quick.asStateFlow()
    /** Words applied in this session, which `/api/choices` (the index) does not know yet. */
    private val _fresh = MutableStateFlow<List<String>>(emptyList())
    private val _selected = MutableStateFlow<Set<String>>(emptySet())
    val selected: StateFlow<Set<String>> = _selected.asStateFlow()
    private val _batch = MutableStateFlow<Batch?>(null)
    val batch: StateFlow<Batch?> = _batch.asStateFlow()
    @Volatile private var stopBatch = false

    // search & runs
    private val _hits = MutableStateFlow<List<Hit>>(emptyList())
    val hits: StateFlow<List<Hit>> = _hits.asStateFlow()
    private val _foundNote = MutableStateFlow("")
    val foundNote: StateFlow<String> = _foundNote.asStateFlow()
    private val _disk = MutableStateFlow<List<String>>(emptyList())
    val disk: StateFlow<List<String>> = _disk.asStateFlow()
    private val _sharing = MutableStateFlow<android.content.Intent?>(null)
    val sharing: StateFlow<android.content.Intent?> = _sharing.asStateFlow()
    private val _jobs = MutableStateFlow<List<com.photomanager.client.data.Job>>(emptyList())
    val jobs: StateFlow<List<com.photomanager.client.data.Job>> = _jobs.asStateFlow()

    /** One sequence number per screen; an answer that does not carry the current one is dropped. */
    private var gridSeq = 0
    private var insideSeq = 0
    private var marksSeq = HashMap<String, Int>()
    private var netJob: kotlinx.coroutines.Job? = null
    private var netCallback: ConnectivityManager.NetworkCallback? = null

    val tools = ToolsState(app, viewModelScope, { api() }, { _server.value }, { say(it) }, { stale() }) { tool ->
        // Geotag on this phone goes by where the phone was, whichever way it was opened.
        if (_server.value?.local == true && tool in setOf("geotag", "timeline")) PhoneLibrary.scanPlaces(app)
    }
    val files = FilesState(viewModelScope, { api() }, { words, undo -> say(words, undo) }) {
        if (_folder.value.path.isNotEmpty()) openFolder(_folder.value.path)
        stale()
    }
    val transfer = TransferState(app, viewModelScope, { say(it) }) { if (_server.value?.local == true) stale() }
    /** The page each mode was left on, so its seat goes back there. */
    private val left = HashMap<Mode, Where>()
    /** The page Settings and Servers were each opened from. */
    private val before = HashMap<Where, Where>()
    /** Whether the page chosen under "Opens on" has been shown. Once: another library after that starts at Home. */
    private var opened = false
    /** Which of the server's own screens the full page opens on. */
    private val _page = MutableStateFlow("")
    val page: StateFlow<String> = _page.asStateFlow()

    private val _starting = MutableStateFlow(false)
    /** The phone's own library is on its way up, and there is nothing to show yet. */
    val starting: StateFlow<Boolean> = _starting.asStateFlow()

    private val _pins = MutableStateFlow(com.photomanager.client.data.Pins())
    val pins: StateFlow<com.photomanager.client.data.Pins> = _pins.asStateFlow()
    private val pinsKept = HashMap<Int, List<com.photomanager.client.data.Pin>>()
    private var pinsFor = 0
    /** Where the fingers have taken the map, kept while its photos are looked at. Null shows all of it. */
    var mapAt by androidx.compose.runtime.mutableStateOf<com.photomanager.client.data.MapView?>(null)

    // Below everything it uses: a collector can run before the constructor ends.
    init {
        Api.device = PhoneLibrary.deviceName(app)
        transfer.ready()
        viewModelScope.launch { servers.all.collect { _known.value = it } }
        viewModelScope.launch {
            servers.current.collect { picked ->
                if (picked != null && picked.local) {
                    // The saved row is from last time: an address and a password
                    // that are both gone. Start it, and the row that comes back
                    // is the one to use.
                    val on = PhoneLibrary.state.value as? PhoneLibrary.State.On
                    if (on?.server?.url != picked.url) {
                        if (_server.value == null) _starting.value = true
                        openPhone(andShow = false)
                        return@collect
                    }
                }
                _starting.value = false
                val changed = picked?.id != _server.value?.id || picked?.url != _server.value?.url && picked?.local == true
                val passwordChanged = !changed && picked?.password != _server.value?.password
                _server.value = picked
                link.follow(picked)
                if (picked == null) { _where.value = Where.SERVERS; return@collect }
                if (changed) arrive(picked)
                else if (passwordChanged) everything()
            }
        }
        watchNetwork()
    }

    /** Start "This phone", and show it. The screen that asks for permission comes first. */
    fun openPhone(andShow: Boolean = true) = viewModelScope.launch {
        _busy.value = true
        val s = PhoneLibrary.start(getApplication())
        _busy.value = false
        _starting.value = false
        if (s != null) servers.rememberPhone(s, andShow)
        else {
            (PhoneLibrary.state.value as? PhoneLibrary.State.Failed)?.let { say(it.why) }
            _where.value = Where.SERVERS
        }
    }

    /** A mode's seat on the bar: where it was left, or its first page. */
    fun go(mode: Mode) {
        val first = when (mode) { Mode.VIEW -> Where.HOME; Mode.MAP -> Where.TIMELINE; Mode.TOOLS -> Where.TOOLS; Mode.TRANSFER -> Where.TRANSFER }
        // Pressed again while there: back to the start of it.
        go(if (_where.value.mode == mode) first else left[mode] ?: first)
    }

    /** Something changed the photos: what is on screen is asked for again, the rest when it is opened. */
    private fun stale() {
        _pins.value = com.photomanager.client.data.Pins(); pinsKept.clear()
        if (_where.value == Where.MAP) loadPins(com.photomanager.client.data.Pins.START)
        _home.value = Home(); _albums.value = emptyList()
        loadPhotos(true); loadHome(); loadChoices()
        if (_inside.value.inside != null) openInside(_inside.value.path)
        // What a tool moved is not in the open folder any more, and the folder itself may be gone.
        _folder.value.let { if (it.path.isNotEmpty()) openFolder(it.path, orElse = it.parent) }
    }

    /** Show the phone's inbox in Folders. */
    fun seeInbox(at: String = Storage.inbox.path) = viewModelScope.launch {
        val s = PhoneLibrary.start(getApplication()) ?: run { openPhone(); return@launch }
        servers.rememberPhone(s, andShow = true)
        _server.first { it?.url == s.url }
        openInside(at)
        go(Where.FOLDERS)
    }

    /** A folder of this phone in Files, whether its library covers it or not. */
    fun seeOnPhone(path: String) = viewModelScope.launch {
        val s = PhoneLibrary.start(getApplication()) ?: run { openPhone(); return@launch }
        servers.rememberPhone(s, andShow = true)
        _server.first { it?.url == s.url }
        openFolder(path).join(); go(Where.FILES)
    }

    /** A folder of the library showing, from the result of a tool. */
    fun seeFolder(path: String) { tools.close(); openInside(path); go(Where.FOLDERS) }

    /** Sort into folders, on the photos waiting in the server's Inbox. */
    fun sortInbox() = viewModelScope.launch {
        tools.open("bydate", mapOf("folder" to _home.value.inbox, "into" to _home.value.library), from = Where.HOME).join()
        go(Where.TOOLS)
    }

    /** One of the tools, on the phone's inbox, straight to its list. */
    fun onInbox(tool: String, filled: Map<String, String>) = viewModelScope.launch {
        val s = PhoneLibrary.start(getApplication()) ?: run { openPhone(); return@launch }
        servers.rememberPhone(s, andShow = true)
        _server.first { it?.url == s.url }
        tools.open(tool, mapOf("folder" to Storage.inbox.path) + filled, look = true, from = Where.CAMERA).join()
        go(Where.TOOLS)
    }

    /** The library the camera's photos are sent to, on screen. */
    private suspend fun destination(): Boolean {
        val id = transfer.settings.value.server
        if (known.value.none { it.id == id }) return false
        servers.show(id)
        _server.first { it?.id == id }
        return true
    }

    /** The photos that were sent, where they are now. */
    fun seeSent() = viewModelScope.launch { if (destination()) seeFolder(transfer.settings.value.inboxInto) }

    /** One of the server's tools, on the folder the camera's photos are sent to. */
    fun onSent(tool: String) = viewModelScope.launch {
        val from = _where.value
        if (!destination()) return@launch
        val at = transfer.settings.value.inboxInto
        val filled = HashMap(mapOf("folder" to at))
        // What the phone wrote down goes ahead, so the list has it to work with.
        if (tool == "geotag") try { transfer.handOver(api()) }
            catch (e: Exception) { say(e.message ?: "The positions were not sent."); return@launch }
        if (tool == "bydate") try {
            api()?.client()?.list("trees")?.firstOrNull { it.str("key") == "library" }?.str("path")
                ?.takeIf { it.isNotBlank() }?.let { filled["into"] = it }
        } catch (e: Exception) { say(e.message ?: "The server did not answer."); return@launch }
        tools.open(tool, filled, from = from).join()
        go(Where.TOOLS)
    }

    /** One screen back. The first page of the app is where it ends. */
    fun back() {
        val at = _where.value
        go(when {
            at.mode == null -> before[at] ?: Where.HOME
            // The photos of one place go back to the map they were picked on.
            at == Where.PHOTOS && "near_lat" in _grid.value.ask -> { clearFilters(); Where.MAP }
            at.mode == Mode.MAP -> before.remove(at) ?: Where.HOME
            at == Where.PAGE && pageFrom == Where.SETTINGS -> Where.SETTINGS
            at == Where.TOOLS || at == Where.TRANSFER || at.mode == Mode.VIEW -> Where.HOME
            at.mode == Mode.TOOLS -> Where.TOOLS
            else -> Where.TRANSFER
        }, back = true)
    }

    /**
     * Every tool is drawn here, the editors too (`ui/Editors.kt`). The library's
     * own page is for an editor this app does not know yet, and one key away
     * from every tool besides.
     */
    fun openTool(t: com.photomanager.client.data.Tool) {
        if (t.editor == "files") { go(Where.FILES); return }
        if (t.editor.isNotBlank() && t.editor !in com.photomanager.client.data.Editors.here) { fullPage(t.name); return }
        val from = if (_where.value == Where.SETTINGS) Where.SETTINGS else Where.TOOLS
        viewModelScope.launch { tools.open(t.name, from = from).join(); if (from != Where.TOOLS) go(Where.TOOLS) }
    }

    /** A tool, on the folders somebody is looking at, at its first step. Back from it is back to them. */
    fun openToolOn(t: com.photomanager.client.data.Tool, folders: List<String>) = viewModelScope.launch {
        val box = t.worksOn ?: return@launch
        tools.open(t.name, mapOf(box.name to folders.joinToString("\n")), from = _where.value).join()
        if (tools.run.value?.tool?.name == t.name) go(Where.TOOLS)
    }

    /** One of the library's settings, by name: Setup, from a page that says it is needed. */
    fun openSetting(name: String) = viewModelScope.launch {
        val from = _where.value
        tools.open(name, from = from).join()
        if (tools.run.value?.tool?.name == name) go(Where.TOOLS)
    }

    /** Back inside a tool: to its form, then to wherever it was opened from. */
    fun toolBack() {
        val from = tools.run.value?.from ?: return
        tools.back()
        if (tools.run.value == null && from != Where.TOOLS) go(from, back = true)
    }

    private var pageFrom = Where.TOOLS
    fun fullPage(at: String) { pageFrom = _where.value; _page.value = at; go(Where.PAGE) }

    /** The server's own page, signed in: the address and the cookie, or null with a reason said. */
    suspend fun signIn(): Triple<String, String, String>? = try {
        api()?.signIn()
    } catch (e: Exception) { say(e.message ?: "The page did not open."); null }

    fun api(): Api? = _server.value?.let { Api(it, http, link) }

    /** `back` is a step back, which must not become the place Back goes to next. */
    fun go(to: Where, back: Boolean = false) {
        if (to.mode == null && _where.value != to && !back) before[to] = _where.value
        // Opened from Transfer or a tool, the Timeline goes back there.
        if (to.mode == Mode.MAP && !back) _where.value.let { from ->
            if (from.mode == Mode.TRANSFER || from.mode == Mode.TOOLS) before[to] = from else if (from != to) before.remove(to) }
        _where.value = to
        to.mode?.let { left[it] = to }
        when (to) {
            Where.HOME -> if (_home.value.board == null) loadHome()
            Where.PHOTOS -> if (_grid.value.items.isEmpty() && !_grid.value.loading) loadPhotos(true)
            Where.ALBUMS -> if (_albums.value.isEmpty()) loadAlbums()
            Where.FOLDERS -> if (_inside.value.inside == null) openInside(_inside.value.path)
            Where.FILES -> if (_folder.value.path.isEmpty()) openFolder("")
            Where.MAP -> if (!_pins.value.asked || _pins.value.error.isNotBlank()) loadPins(com.photomanager.client.data.Pins.START)
            Where.TOOLS, Where.SETTINGS -> if (tools.list.value.families.isEmpty()) tools.load()
            Where.TRANSFER, Where.CAMERA, Where.BACKUP -> transfer.recount()
            Where.CARD -> transfer.listenForCards()
            Where.SYNC -> transfer.lookAtSync()
            else -> {}
        }
    }

    /** How much of the phone the small pictures kept here take, and letting go of them. They come back as they are looked at. */
    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    suspend fun picturesKept(): Long = withContext(Dispatchers.IO) { images.diskCache?.size ?: 0 }

    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    suspend fun forgetPictures() = withContext(Dispatchers.IO) { images.memoryCache?.clear(); images.diskCache?.clear() }

    fun say(what: String, undo: (() -> Unit)? = null) { _note.value = Note(what, undo) }

    fun clearNote(n: Note) { if (_note.value?.n == n.n) _note.value = null }

    // ------------------------------------------------------------- arriving

    /** A different server: look for it, learn what it is, then open the library. */
    private fun arrive(s: Server) = viewModelScope.launch {
        _home.value = Home(); _grid.value = Grid(); _albums.value = emptyList()
        _inside.value = FolderView(); _folder.value = Folder(); files.clear(); _choices.value = emptyMap()
        _marks.value = emptyMap(); _selected.value = emptySet(); _viewer.value = null
        _pins.value = com.photomanager.client.data.Pins(); pinsKept.clear(); mapAt = null
        _quick.value = emptyList(); _fresh.value = emptyList()
        tools.forget()
        left.remove(Mode.VIEW); left.remove(Mode.TOOLS)
        val first = if (opened) Where.HOME else prefs.now.value.opens.where
        val landed = _where.value == Where.SERVERS || _where.value == Where.PAGE
        opened = true
        if (landed) _where.value = first
        else if (_where.value == Where.TOOLS || _where.value == Where.SETTINGS) tools.load()
        lookAgain()
        everything()
        // Asked for now that the library has answered, and only if nobody has gone elsewhere meanwhile.
        if (landed && first != Where.HOME && _where.value == first) go(first)
    }

    private suspend fun lookAgain() {
        val s = _server.value ?: return
        val got = link.again() ?: return
        // The phone calls itself by its model; here it is "This phone".
        servers.noteSeen(s.id, if (s.local) PhoneLibrary.NAME else got.said.str("name"), got.said.bool("locked"),
                         got.said.str("release"), got.said.words("can").toSet(),
                         got.said.str("platform"))
    }

    /** Reload what the screens show - after a new server or a just-typed password. */
    private fun everything() {
        loadHome(); loadPhotos(true); loadAlbums(); loadChoices(); loadQuickTags()
        if (_inside.value.inside != null) openInside(_inside.value.path)
    }

    /**
     * Re-pick the address when the phone changes network - and touch nothing
     * else. A network blip must not walk the Folders tab back to the top or
     * swap four hundred held photographs for the first page under an open
     * viewer. Debounced, because one handover is three callbacks.
     */
    private fun watchNetwork() {
        val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE)
            as? ConnectivityManager ?: return
        var first = true
        val cb = object : ConnectivityManager.NetworkCallback() {
            // The first call is the registration itself, not a change of network.
            override fun onAvailable(network: Network) { if (first) first = false else nudge() }
            override fun onLost(network: Network) = nudge()
        }
        try {
            cm.registerDefaultNetworkCallback(cb)
            netCallback = cb
        } catch (e: Exception) { }
    }

    private fun nudge() {
        netJob?.cancel()
        netJob = viewModelScope.launch {
            delay(1500)
            if (_server.value != null) lookAgain()
        }
    }

    override fun onCleared() {
        val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE)
            as? ConnectivityManager
        netCallback?.let { try { cm?.unregisterNetworkCallback(it) } catch (e: Exception) { } }
        super.onCleared()
    }

    // ------------------------------------------------------------- servers

    fun lookForServers() = viewModelScope.launch {
        _looking.value = true
        try {
            // A shout answered is a claim, not a proof: each one is asked over
            // HTTP before it is listed.
            val heard = Discovery.find(getApplication())
            val real = heard.filter { f -> Link.whoIsAt(http, f.url)?.str("id") == f.id }
            _found.value = real
            if (real.isEmpty())
                say("Nothing answered. A broadcast cannot cross a VPN or a " +
                    "different network - type the address instead.")
        } finally {
            _looking.value = false
        }
    }

    /**
     * Ask an address what it is, then keep it. An address for a server already
     * saved is a second way in to it, not a new entry and not an overwrite.
     */
    fun connect(typed: String, password: String, andShow: Boolean = true) =
        viewModelScope.launch {
            val url = Words.normalAddress(typed)
            if (url.isEmpty()) { say("That does not look like an address."); return@launch }
            _busy.value = true
            try {
                val said = Link.whoIsAt(http, url)
                if (said == null) { say("Nothing answered at $url."); return@launch }
                if (said.str("app") != "photo-manager") {
                    say("Something answered there, but it is not a Gallery Manager.")
                    return@launch
                }
                val id = said.str("id")
                if (id.isBlank()) {
                    say("That server did not say which one it is. It is older " +
                        "than this app - update it to 2.0.0 or later.")
                    return@launch
                }
                val had = _known.value.firstOrNull { it.id == id }
                val clash = _known.value.firstOrNull { url in it.ways && it.id != id }
                if (had != null) {
                    servers.addAddress(id, url)
                    if (password.isNotEmpty()) servers.setPassword(id, password)
                    if (andShow) servers.show(id)
                    say("Added $url as another way in to ${had.name}.")
                    if (_server.value?.id == id) lookAgain()
                } else {
                    servers.remember(
                        Server(
                            id = id,
                            name = said.str("name").ifBlank { url },
                            url = url,
                            addresses = listOf(url),
                            password = password,
                            platform = said.str("platform"),
                            locked = said.bool("locked"),
                            release = said.str("release"),
                            can = said.words("can").toSet(),
                            seen = System.currentTimeMillis(),
                        ), andShow = andShow)
                }
                if (clash != null)
                    say("That address is now a different server from the one " +
                        "saved as \"${clash.name}\". Both are in the list.")
            } catch (e: Exception) {
                say(e.message ?: "That did not work.")
            } finally {
                _busy.value = false
            }
        }

    fun connectTo(f: Found, password: String) = connect(f.url, password)

    fun show(id: String) = viewModelScope.launch { servers.show(id) }

    fun forget(id: String) = viewModelScope.launch { servers.forget(id) }

    fun setPassword(id: String, word: String) = viewModelScope.launch {
        servers.setPassword(id, word)
    }

    fun addAddress(id: String, typed: String) = viewModelScope.launch {
        val url = Words.normalAddress(typed)
        if (url.isEmpty()) { say("That does not look like an address."); return@launch }
        servers.addAddress(id, url)
        if (_server.value?.id == id) lookAgain()
    }

    fun dropAddress(id: String, address: String) = viewModelScope.launch {
        servers.dropAddress(id, address)
        if (_server.value?.id == id) lookAgain()
    }

    fun refreshAll() = viewModelScope.launch {
        lookAgain()
        for (s in _known.value) {
            if (s.id == _server.value?.id || s.local) continue
            for (way in s.ways) {
                val said = Link.whoIsAt(http, way) ?: continue
                if (said.str("id") == s.id) {
                    servers.noteSeen(s.id, said.str("name"), said.bool("locked"),
                                     said.str("release"), said.words("can").toSet(),
                                     said.str("platform"))
                    break
                }
            }
        }
    }

    // ------------------------------------------------------------- home

    fun loadHome() = viewModelScope.launch {
        val api = api() ?: return@launch
        _home.update { it.copy(loading = true, error = "") }
        try {
            val board = Reading.dashboard(api.dashboard())
            _home.update { Home(board, latest = it.latest) }
            try {
                val got = Reading.page(api.timeline(emptyMap(), 0, LATEST, "date", "")).items
                _home.update { it.copy(latest = got) }
            } catch (e: Exception) { /* Home is still Home without them. */ }
            // Older servers do not know the question.
            val w = try { api.waiting() } catch (e: Exception) { return@launch }
            _home.update { it.copy(waiting = w.int("photos"), inbox = w.str("folder"),
                                      library = w.str("library")) }
        } catch (e: Exception) {
            _home.update { it.copy(loading = false, error = e.message ?: "Home did not load.") }
        }
    }

    /** A bar on Home is a question; tapping it asks the Photos grid that question. */
    fun askPhotos(ask: Map<String, String>) {
        setFilters(ask, show = Show.ALL)
        _where.value = Where.PHOTOS
    }

    // ------------------------------------------------------------- photos

    /**
     * The next page of the grid, or the first one again.
     *
     * Paging counts what was ASKED for, not what is held: a delete does not
     * reach the server's index straight away, so its list does not shrink, and
     * an offset worked out from what is held would hand back a photograph
     * already on screen - two tiles with one key, which is a crash, not a
     * wrong count. A page is also filtered against the paths already held.
     *
     * The `loading` guard applies only to "there is more"; a reset is a
     * different question and always goes.
     */
    fun loadPhotos(reset: Boolean) {
        val api = api() ?: return
        val g = _grid.value
        if (!reset && (g.loading || !g.more)) return
        val seq = ++gridSeq
        val offset = if (reset) 0 else g.asked
        _grid.value = if (reset) g.copy(items = emptyList(), groups = emptyMap(), asked = 0,
                                        loading = true, error = "", more = false)
                      else g.copy(loading = true)
        viewModelScope.launch {
            try {
                val now = _grid.value
                val ask = Raws.ask(if (now.album.isNotEmpty()) emptyMap() else now.ask + now.show.ask, prefs.now.value.raws)
                val got = api.timeline(ask, offset, PAGE, now.by, now.album)
                if (seq != gridSeq) return@launch
                val p = Reading.page(got)
                val cur = _grid.value
                val have = cur.items.mapTo(HashSet()) { it.path }
                val fresh = p.items.filter { have.add(it.path) }
                val asked = offset + PAGE
                _grid.value = cur.copy(
                    items = cur.items + fresh,
                    groups = cur.groups + p.groups.associateBy { it.key },
                    total = p.total, asked = asked, more = asked < p.total,
                    loading = false, error = p.error,
                )
            } catch (e: Exception) {
                if (seq != gridSeq) return@launch
                _grid.update { it.copy(loading = false, more = false,
                                       error = e.message ?: "That did not load.") }
            }
        }
    }

    /** Several criteria in ONE ask - two asks in one tap would race, and the second was dropped. */
    fun setFilters(ask: Map<String, String>, show: Show = _grid.value.show) {
        _selected.value = emptySet()
        _grid.update { it.copy(ask = ask.filterValues { v -> v.isNotBlank() }, show = show,
                               album = "", albumTitle = "") }
        loadPhotos(true)
    }

    fun setFilter(key: String, value: String) {
        val ask = _grid.value.ask.toMutableMap()
        if (value.isBlank()) ask.remove(key) else ask[key] = value
        setFilters(ask)
    }

    fun setShow(show: Show) = setFilters(_grid.value.ask, show)

    fun setBy(by: String) {
        _grid.update { it.copy(by = by) }
        loadPhotos(true)
    }

    /** RAW files in Photos, Albums and Folders, or not; what is on the screen is asked for again. */
    fun showRaws(yes: Boolean) {
        if (prefs.now.value.raws == yes) return
        prefs.change { it.copy(raws = yes) }
        _selected.value = emptySet()
        loadPhotos(true)
        if (_inside.value.inside != null) openInside(_inside.value.path)
    }

    fun clearFilters() = setFilters(emptyMap(), Show.ALL)

    // ------------------------------------------------------------- albums

    fun loadAlbums() = viewModelScope.launch {
        val api = api() ?: return@launch
        try { _albums.value = Reading.albums(api.albums()) }
        catch (e: Exception) { say(e.message ?: "Albums did not load.") }
    }

    /**
     * An album is a question; opening one asks the grid its question. The
     * server answers an album OR a filter, never both, so the filters are put
     * aside rather than shown lit and silently ignored.
     */
    fun openAlbum(a: Album) {
        _selected.value = emptySet()
        _grid.update { it.copy(album = a.key, albumTitle = a.title, ask = emptyMap(),
                               show = Show.ALL) }
        _where.value = Where.PHOTOS
        loadPhotos(true)
    }

    fun closeAlbum() {
        _grid.update { it.copy(album = "", albumTitle = "") }
        loadPhotos(true)
        _where.value = Where.ALBUMS
    }

    // ------------------------------------------------------------- folders

    fun openInside(path: String, more: Boolean = false) {
        val api = api() ?: return
        val f = _inside.value
        if (more && (f.loading || !f.more)) return
        val seq = ++insideSeq
        val offset = if (more) f.asked else 0
        _inside.value = if (more) f.copy(loading = true)
                        else FolderView(inside = if (f.path == path) f.inside else null,
                                        path = path, loading = true)
        viewModelScope.launch {
            try {
                val got = Reading.inside(api.inside(path, Raws.ask(emptyMap(), prefs.now.value.raws), offset, PAGE))
                if (seq != insideSeq) return@launch
                val cur = _inside.value
                val merged = if (more && cur.inside != null) {
                    val have = cur.inside.items.mapTo(HashSet()) { it.path }
                    got.copy(items = cur.inside.items + got.items.filter { have.add(it.path) },
                             folders = cur.inside.folders)
                } else got
                val asked = offset + PAGE
                _inside.value = FolderView(merged, path, asked, asked < got.total, false)
            } catch (e: Exception) {
                if (seq != insideSeq) return@launch
                _inside.update { it.copy(loading = false, error = e.message ?: "That folder did not load.") }
            }
        }
    }

    /**
     * Up a level. A root says `at_top` - nothing is above it IN THE LIBRARY -
     * but with two trees the level listing them side by side is above it, so
     * that is where up goes. False means there is nowhere further up.
     */
    fun insideUp(): Boolean {
        val i = _inside.value.inside ?: return false
        return when {
            i.up.isNotEmpty() -> { openInside(i.up); true }
            i.atTop && i.roots > 1 && _inside.value.path.isNotEmpty() -> { openInside(""); true }
            else -> false
        }
    }

    // ------------------------------------------------------------- filters

    fun loadChoices() = viewModelScope.launch {
        val api = api() ?: return@launch
        try { _choices.value = Reading.choices(api.choices()) } catch (e: Exception) { }
    }

    private fun loadQuickTags() = viewModelScope.launch {
        val api = api() ?: return@launch
        try { _quick.value = Reading.quickTags(api.tasks()) } catch (e: Exception) { }
    }

    /** Every tag word with how often the library uses it, plus this session's new ones. */
    fun tagWords(vocab: List<String> = emptyList()): List<Pair<String, Int>> {
        val counted = _choices.value["tags"].orEmpty().map { it.name to it.count }
        return counted + (vocab + _fresh.value).map { it to 0 }
    }

    // ------------------------------------------------------------- the explorer (View > Files)

    /** `orElse` is opened instead when the folder is not there any more. */
    fun openFolder(path: String, orElse: String = ""): kotlinx.coroutines.Job = viewModelScope.launch {
        val api = api() ?: return@launch
        _busy.value = true
        try {
            val got = api.files(path)
            _folder.value = Folder(
                path = got.str("path"),
                parent = got.str("parent"),
                crumbs = pairs(got, "crumbs"),
                folders = got.list("folders").map(::entry),
                files = got.list("files").map(::entry),
                roots = pairs(got, "roots"),
            )
            _status.value = emptyMap()
            _server.value?.let { servers.rememberFolder(it.id, got.str("path")) }
            askStatus(got.str("path"))
        } catch (e: Exception) {
            if (orElse.isNotEmpty() && e is com.photomanager.client.data.ApiError && e.code == 404) openFolder(orElse)
            else say(e.message ?: "That folder could not be read.")
        } finally {
            _busy.value = false
        }
    }

    private fun askStatus(path: String) = viewModelScope.launch {
        val api = api() ?: return@launch
        try {
            val got = api.folderStatus(path)
            _status.value = listOf("photos", "raws", "videos", "rated", "tagged",
                                   "located", "undated").associateWith { got.int(it) }
        } catch (e: Exception) {
            _status.value = emptyMap()
        }
    }

    fun up() {
        val parent = _folder.value.parent
        if (parent.isNotEmpty()) openFolder(parent)
    }

    // ------------------------------------------------------------- viewer

    fun openViewer(source: Source, index: Int) {
        _detail.value = null
        _viewer.value = Viewer(source, index)
    }

    /**
     * One of the photos on Home. Photos holds the same ones when nothing is
     * filtered, and paging on from there goes through the whole library.
     */
    fun openLatest(index: Int) {
        val pic = _home.value.latest?.getOrNull(index) ?: return
        val g = _grid.value
        val same = !g.filtered && g.album.isEmpty() && g.items.getOrNull(index)?.path == pic.path
        openViewer(if (same) Source.PHOTOS else Source.LATEST, index)
    }

    fun closeViewer() {
        _viewer.value = null
        _culling.value = false
        _detail.value = null
    }

    /** The list the open viewer pages through, whichever screen opened it. */
    fun roll(source: Source): List<Pic> = when (source) {
        Source.PHOTOS -> _grid.value.items
        Source.FOLDERS -> _inside.value.inside?.items.orEmpty()
        Source.FILES -> _folder.value.pictures.map { it.asPic() }
        Source.SEARCH -> hitPics()
        Source.LATEST -> _home.value.latest.orEmpty()
    }

    /** What the last search found, as something to page through. */
    fun hitPics(): List<Pic> = _hits.value.map { it.asPic() }

    /** Marks are fetched once the pager has come to rest, keyed by path - never "the current one". */
    fun loadMarks(path: String, force: Boolean = false) {
        if (path.isEmpty()) return
        if (!force && _marks.value[path]?.loaded == true) return
        val api = api() ?: return
        val seq = (marksSeq[path] ?: 0) + 1
        marksSeq[path] = seq
        viewModelScope.launch {
            try {
                val got = Reading.marks(api.photo(path))
                if (marksSeq[path] != seq) return@launch
                _marks.update { it + (path to got.copy(path = path)) }
            } catch (e: Exception) { }
        }
    }

    fun loadDetail(path: String) = viewModelScope.launch {
        val api = api() ?: return@launch
        _detail.value = null
        try { _detail.value = Reading.detail(api.item(path)) }
        catch (e: Exception) { say(e.message ?: "The details did not load.") }
    }

    fun closeDetail() { _detail.value = null }

    fun setStars(path: String, n: Int) = edit(path) { it.stars(path, n) }
    fun setColour(path: String, name: String) = edit(path) { it.colour(path, name) }
    fun addTag(path: String, word: String) {
        val w = Words.spelledAs(word, tagWords(_marks.value[path]?.vocab.orEmpty()))
        if (w.isBlank()) return
        if (_fresh.value.none { it.equals(w, true) }) _fresh.update { it + w }
        edit(path) { it.tag(path, w) }
    }
    fun removeTag(path: String, word: String) = edit(path) { it.untag(path, word) }

    fun toggleTag(path: String, word: String) {
        val has = _marks.value[path]?.tags.orEmpty().any { it.equals(word, true) }
        if (has) removeTag(path, word) else addTag(path, word)
    }

    /**
     * One mark on one photograph. The path is settled BEFORE the request and
     * the answer is written back only under that path - a POST that answers
     * after the page has turned must not land on the next photograph.
     */
    private fun edit(path: String, what: suspend (Api) -> JsonObject) = viewModelScope.launch {
        val api = api() ?: return@launch
        if (path.isEmpty()) return@launch
        try {
            val before = _marks.value[path]
            val got = Reading.marks(what(api), before).copy(path = path)
            _marks.update { it + (path to got) }
            patchPic(path) { it.copy(stars = got.stars, colour = got.colour) }
        } catch (e: Exception) {
            say(e.message ?: "That mark did not save.")
        }
    }

    private fun patchPic(path: String, how: (Pic) -> Pic) {
        _grid.update { g -> g.copy(items = g.items.map { if (it.path == path) how(it) else it }) }
        _inside.update { f ->
            val i = f.inside ?: return@update f
            f.copy(inside = i.copy(items = i.items.map { if (it.path == path) how(it) else it }))
        }
        _home.update { h -> h.copy(latest = h.latest?.map { if (it.path == path) how(it) else it }) }
    }

    private fun dropPic(path: String) {
        _grid.update { g -> g.copy(items = g.items.filterNot { it.path == path }) }
        _inside.update { f ->
            val i = f.inside ?: return@update f
            f.copy(inside = i.copy(items = i.items.filterNot { it.path == path }))
        }
        _folder.update { f -> f.copy(files = f.files.filterNot { it.path == path }) }
        _hits.update { h -> h.filterNot { it.path == path } }
        _home.update { h -> h.copy(latest = h.latest?.filterNot { it.path == path }) }
        _marks.update { it - path }
    }

    fun delete(path: String) = viewModelScope.launch {
        val api = api() ?: return@launch
        try {
            val moves = Reading.moves(api.delete(path))
            dropPic(path)
            if (moves.isEmpty()) say("Deleted.")
            else say("Deleted. It is in the Recycle Bin.") { undoMoves(moves) }
        } catch (e: Exception) {
            say(e.message ?: "That could not be deleted.")
        }
    }

    private fun undoMoves(moves: List<Pair<String, String>>) = viewModelScope.launch {
        val api = api() ?: return@launch
        try {
            val left = Reading.left(api.undo(moves))
            loadPhotos(true)
            if (_inside.value.inside != null) openInside(_inside.value.path)
            if (_folder.value.path.isNotEmpty()) openFolder(_folder.value.path)
            say(if (left.isEmpty()) "Put back." else "${left.size} could not be put back. ${left.first()}")
        } catch (e: Exception) {
            say(e.message ?: "That could not be put back.")
        }
    }

    // ------------------------------------------------------------- cull mode

    fun setCulling(on: Boolean) {
        _culling.value = on
        if (on) _culled.value = emptyList()
    }

    /**
     * One judgement in cull mode, on the photograph the finger was ON - which
     * the viewer passes in, because the pager's current page flips at the
     * halfway point of the scroll and for a moment names the wrong one.
     */
    fun judge(pic: Pic, j: Marking.Judgement) {
        val m = _marks.value[pic.path]
        val before = Marking.Before(pic.path, m?.stars ?: pic.stars, m?.colour ?: pic.colour,
                                    m?.tags.orEmpty(), j)
        _culled.update { it + before }
        when (j) {
            is Marking.Judgement.Rate -> setStars(pic.path, j.stars)
            Marking.Judgement.Clear -> setStars(pic.path, 0)
            Marking.Judgement.Reject -> edit(pic.path) { it.tag(pic.path, Marking.REJECT_WORD) }
            Marking.Judgement.Keep -> {}
        }
    }

    /** Puts the last judgement back, exactly as the photograph was. Returns its path. */
    fun undoJudgement(): String? {
        val last = _culled.value.lastOrNull() ?: return null
        _culled.update { it.dropLast(1) }
        for (u in Marking.undoFor(last)) when (u) {
            is Marking.Undo.Stars -> setStars(u.path, u.stars)
            is Marking.Undo.Untag -> removeTag(u.path, u.word)
        }
        return last.path
    }

    // ------------------------------------------------------------- a selection

    fun select(path: String) = _selected.update { if (path in it) it - path else it + path }
    fun selectOnly(path: String) { _selected.value = setOf(path) }
    fun clearSelection() { _selected.value = emptySet() }

    fun stop() { stopBatch = true }

    fun hideBatch() { if (_batch.value?.running != true) _batch.value = null }

    fun markSelected(label: String, each: suspend (Api, String) -> JsonObject) {
        val paths = _selected.value.toList()
        runBatch(label, paths) { api, p ->
            val got = Reading.marks(each(api, p), _marks.value[p]).copy(path = p)
            got
        }
    }

    fun shareSelected() = share(_selected.value.toList())

    /** Fetch these and offer them to the other apps. The bar shows how far it is, and Stop stops it. */
    fun share(paths: List<String>) {
        val api = api() ?: return
        val local = server.value?.local == true
        if (paths.isEmpty() || _batch.value?.running == true) return
        if (paths.size > Sharing.MOST) { say("Share up to ${Sharing.MOST} at a time."); return }
        stopBatch = false
        fun at(n: Int, running: Boolean = true) { _batch.value = Batch("Getting ready to share", n, 0, paths.size, running) }
        at(0)
        viewModelScope.launch {
            try {
                val uris = withContext(Dispatchers.IO) {
                    val app = getApplication<Application>()
                    Sharing.tidy(app)
                    val room = Sharing.room(app)
                    paths.mapIndexedNotNull { i, p ->
                        if (stopBatch) null else Sharing.ready(app, api, p, local, java.io.File(room, "$i")).also { at(i + 1) }
                    }
                }
                if (!stopBatch) _sharing.value = Sharing.intent(uris, paths)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { say(e.message ?: "It could not be shared.") }
            finally { _batch.value = null }
        }
    }

    fun shared() { _sharing.value = null }

    fun deleteSelected() {
        val paths = _selected.value.toList()
        val moves = java.util.Collections.synchronizedList(ArrayList<Pair<String, String>>())
        val gone = java.util.Collections.synchronizedList(ArrayList<String>())
        runBatch("Deleting", paths, after = {
            // In a finally, so Stop still offers the undo for what did go.
            val all = moves.toList()
            if (all.isNotEmpty()) say("${gone.size} deleted. They are in the Recycle Bin.") {
                undoMoves(all)
            }
        }) { api, p ->
            moves += Reading.moves(api.delete(p))
            gone += p
            null
        }
    }

    /**
     * Mark every selected photograph, four requests at a time, with progress
     * and a Stop. The grid is repainted in groups of eight, not once per
     * photograph - two hundred full list copies while you watch is a stall.
     */
    private fun runBatch(
        label: String,
        paths: List<String>,
        after: () -> Unit = {},
        each: suspend (Api, String) -> Marks?,
    ) {
        val api = api() ?: return
        if (paths.isEmpty()) return
        stopBatch = false
        _batch.value = Batch(label, 0, 0, paths.size, true)
        viewModelScope.launch {
            val pending = java.util.Collections.synchronizedList(ArrayList<Pair<String, Marks?>>())
            fun flush() {
                val take = synchronized(pending) { pending.toList().also { pending.clear() } }
                if (take.isEmpty()) return
                for ((p, m) in take) {
                    if (m == null) dropPic(p)
                    else {
                        _marks.update { it + (p to m) }
                        patchPic(p) { it.copy(stars = m.stars, colour = m.colour) }
                    }
                }
            }
            try {
                val out = Marking.applyAll(paths, parallel = 4,
                    progress = { d, f, t ->
                        _batch.value = Batch(label, d, f, t, true)
                        if (pending.size >= 8) flush()
                    },
                    stopped = { stopBatch },
                ) { p -> pending += p to each(api, p) }
                flush()
                _batch.value = Batch(label, out.done.size, out.failed.size, paths.size, false)
                _selected.value = emptySet()
                if (out.failed.isNotEmpty())
                    say("${out.failed.size} could not be changed: ${out.failed.first().second}")
            } finally {
                flush()
                after()
            }
        }
    }

    // ------------------------------------------------------------- search

    /** `here` is the folder to look in, or blank for the whole library. */
    fun search(options: Map<String, String>, here: String = "") = viewModelScope.launch {
        val api = api() ?: return@launch
        _busy.value = true
        _hits.value = emptyList()
        try {
            val got = api.search(options.filterValues { it.isNotBlank() },
                                 if (here.isNotBlank()) listOf(here) else emptyList())
            val blocked = got.str("blocked")
            if (blocked.isNotBlank()) { _foundNote.value = blocked; return@launch }
            _hits.value = got.list("rows").map { row ->
                Hit(name = row.str("name"), path = row.str("source"), cells = row.words("cells"))
            }
            val stats = (got["stats"] as? kotlinx.serialization.json.JsonArray)
            _foundNote.value = stats.statLine("Found") ?: "${_hits.value.size} found"
        } catch (e: Exception) {
            _foundNote.value = e.message ?: "That search did not run."
        } finally {
            _busy.value = false
        }
    }

    // ------------------------------------------------------------- the map of photos

    /** Pins as fine as the map is near. The ones on show stay until the others are there. */
    fun loadPins(zoom: Int) {
        pinsFor = zoom
        val now = _pins.value
        if (now.asked && now.zoom == zoom && now.error.isBlank()) return
        pinsKept[zoom]?.let { _pins.value = now.copy(all = it, zoom = zoom, loading = false); return }
        val api = api() ?: return
        _pins.value = now.copy(loading = true, error = "")
        viewModelScope.launch {
            val was = _server.value?.id
            try {
                val got = com.photomanager.client.data.Pins.read(api.places(zoom))
                if (_server.value?.id != was) return@launch
                pinsKept[zoom] = got
                if (pinsFor == zoom) _pins.update { it.copy(all = got, first = it.first.ifEmpty { got }, zoom = zoom, asked = true, loading = false) }
            } catch (e: Exception) {
                if (_server.value?.id == was && pinsFor == zoom) _pins.update { it.copy(asked = true, loading = false, error = e.message ?: "The map did not open.") }
            }
        }
    }

    fun photosNear(p: com.photomanager.client.data.Pin, zoom: Int) {
        setFilters(com.photomanager.client.data.Pins.near(p, zoom), Show.ALL)
        go(Where.PHOTOS)
    }

    /** The photos this phone took on one day, from the Timeline. */
    fun photosOf(day: String) = viewModelScope.launch {
        val s = PhoneLibrary.start(getApplication()) ?: run { openPhone(); return@launch }
        servers.rememberPhone(s, andShow = true)
        _server.first { it?.url == s.url }
        go(Where.SEARCH); search(mapOf("since" to day, "until" to day))
    }

    suspend fun valuesFor(dim: String): List<Pair<String, Int>> =
        try {
            api()?.values(dim) ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }

    // ------------------------------------------------------------- runs

    fun loadJobs() = viewModelScope.launch {
        val api = api() ?: return@launch
        try {
            val got = api.jobs()
            _jobs.value = com.photomanager.client.data.Going.jobs(got)
            _disk.value = com.photomanager.client.data.Going.disk(got)
        } catch (e: Exception) {
            say(e.message ?: "Could not read what is running.")
        }
    }

    fun stop(id: String) = viewModelScope.launch {
        try { api()?.cancel(id); loadJobs() } catch (e: Exception) { }
    }

    // ------------------------------------------------------------- odds

    private fun entry(o: JsonObject) = Entry(
        name = o.str("name"), path = o.str("path"), kind = o.str("kind"),
        size = o.long("size"), when_ = o.str("when"),
    )

    private fun pairs(o: JsonObject, key: String): List<Pair<String, String>> {
        val array = o[key] as? kotlinx.serialization.json.JsonArray ?: return emptyList()
        return array.mapNotNull { element ->
            when (element) {
                is kotlinx.serialization.json.JsonPrimitive -> {
                    val path = element.contentOrNullSafe() ?: return@mapNotNull null
                    Words.leafOf(path) to path
                }
                is JsonObject -> {
                    val path = element.str("path")
                    if (path.isBlank()) null else element.str("name").ifBlank { path } to path
                }
                is kotlinx.serialization.json.JsonArray -> {
                    val name = (element.getOrNull(0) as? kotlinx.serialization.json.JsonPrimitive)
                        ?.contentOrNullSafe().orEmpty()
                    val path = (element.getOrNull(1) as? kotlinx.serialization.json.JsonPrimitive)
                        ?.contentOrNullSafe().orEmpty()
                    if (path.isBlank()) null else name.ifBlank { path } to path
                }
                else -> null
            }
        }
    }

    companion object {
        const val PAGE = 120
    }
}

private fun kotlinx.serialization.json.JsonPrimitive.contentOrNullSafe(): String? =
    if (this is kotlinx.serialization.json.JsonNull) null else content

/** The value beside a named stat, from a plan's `stats` list of [name, value]. */
private fun kotlinx.serialization.json.JsonArray?.statLine(name: String): String? =
    this?.firstNotNullOfOrNull { element ->
        val row = element as? kotlinx.serialization.json.JsonArray ?: return@firstNotNullOfOrNull null
        val key = (row.getOrNull(0) as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNullSafe()
        val value = (row.getOrNull(1) as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNullSafe()
        if (key == name && value != null) "$name: $value" else null
    }
