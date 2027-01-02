package com.photomanager.client.data

import android.content.Context
import com.photomanager.client.Where
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Light or dark, whatever the phone itself is. */
enum class Light(val words: String) { PHONE("Same as the phone"), DAY("Light"), NIGHT("Dark") }

/** The page the app opens on. */
enum class Opens(val words: String, val where: Where) {
    HOME("Home", Where.HOME), PHOTOS("Photos", Where.PHOTOS), ALBUMS("Albums", Where.ALBUMS),
    FOLDERS("Folders", Where.FOLDERS), TOOLS("Tools", Where.TOOLS), TIMELINE("Timeline", Where.TIMELINE), MAP("Photo map", Where.MAP), TRANSFER("Transfer", Where.TRANSFER),
}

/** How large photos lie in the grid: the width each is given at least. */
enum class Tiles(val words: String, val dp: Int) { SMALL("Small", 76), MEDIUM("Medium", 104), LARGE("Large", 156) }

/** What Home is made of, in the order it comes in. */
enum class HomePart(val words: String) {
    LATEST("Latest photos"), WAITING("Photos waiting in the Inbox"), FIGURES("Library figures"),
    METERS("How far along"), CHARTS("Charts"),
}

/** How much of a section of Home is showing: its name alone, the first of it, or all of it. */
enum class Fold { SHUT, SOME, ALL }

/** What this app keeps for itself on this phone. Nothing here belongs to a library. */
data class AppSettings(val look: Light = Light.PHONE, val opens: Opens = Opens.HOME, val tiles: Tiles = Tiles.MEDIUM,
                       val homeOrder: List<HomePart> = HomePart.entries, val homeOff: Set<HomePart> = emptySet(),
                       /** Streets behind the Timeline's way and the photos. Off until asked for: whoever draws them learns where to.
                        *  Each map asks once, above itself, and [streetsAsked] is that it was answered. */
                       val streets: Boolean = false, val streetsAsked: Boolean = false,
                       /** The date bar: how the finger zooms, how long it holds still for that, and whether the lesson was seen. */
                       val zoomBy: ZoomBy = ZoomBy.PULL, val holdMs: Int = 600, val lessonSeen: Boolean = false,
                       /** The sections of Home left open. One that is not named here is shut. */
                       val homeOpen: Map<String, Fold> = emptyMap(),
                       /** RAW files among the photos, in Photos, Albums and Folders. Off: most lie beside a JPEG of the same shot. */
                       val raws: Boolean = false) {
    /** Up one place on Home. */
    fun up(p: HomePart): AppSettings {
        val at = homeOrder.indexOf(p)
        if (at < 1) return this
        return copy(homeOrder = homeOrder.toMutableList().apply { removeAt(at); add(at - 1, p) })
    }
}

/**
 * Read before the first screen is drawn, which is why it is not in the
 * DataStore with the servers: that one answers a moment later, and a dark app
 * would flash white at every start.
 */
class AppPrefs(context: Context) {
    private val kept = context.getSharedPreferences("app", Context.MODE_PRIVATE)
    private val _now = MutableStateFlow(AppSettings(
        read("look", Light.PHONE), read("opens", Opens.HOME), read("tiles", Tiles.MEDIUM),
        // A part this phone has not met is put last and shown: only what was put away is away.
        parts("homeOrder").let { it + (HomePart.entries - it.toSet()) }, parts("homeOff").toSet(),
        kept.getBoolean("streets", false), kept.getBoolean("streetsAsked", false), read("zoomBy", ZoomBy.PULL), kept.getInt("holdMs", 600), kept.getBoolean("lessonSeen", false),
        kept.getString("homeOpen", "").orEmpty().split(',').mapNotNull { one ->
            Fold.entries.firstOrNull { it.name == one.substringAfterLast('=') }?.let { one.substringBeforeLast('=') to it }
        }.toMap(), kept.getBoolean("raws", false)))
    val now: StateFlow<AppSettings> = _now.asStateFlow()

    /** A word a newer version of the app wrote is not one to stop at. */
    private inline fun <reified T : Enum<T>> read(key: String, or: T): T =
        enumValues<T>().firstOrNull { it.name == kept.getString(key, null) } ?: or

    private fun parts(key: String) = kept.getString(key, "").orEmpty().split(',')
        .mapNotNull { n -> HomePart.entries.firstOrNull { it.name == n } }.distinct()

    fun change(how: (AppSettings) -> AppSettings) {
        val s = how(_now.value)
        kept.edit().putString("look", s.look.name).putString("opens", s.opens.name)
            .putString("tiles", s.tiles.name)
            .putString("homeOrder", s.homeOrder.joinToString(",") { it.name })
            .putString("homeOff", s.homeOff.joinToString(",") { it.name })
            .putString("homeOpen", s.homeOpen.filterValues { it != Fold.SHUT }.entries.joinToString(",") { "${it.key}=${it.value.name}" })
            .putBoolean("streets", s.streets).putBoolean("streetsAsked", s.streetsAsked)
            .putString("zoomBy", s.zoomBy.name).putInt("holdMs", s.holdMs).putBoolean("lessonSeen", s.lessonSeen).putBoolean("raws", s.raws).apply()
        _now.value = s
    }
}
