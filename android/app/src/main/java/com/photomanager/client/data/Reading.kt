package com.photomanager.client.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Every answer the library screens read, turned into the little that each
 * screen needs.
 *
 * Kept out of the view model and away from Android so it can be run against
 * payloads DUMPED FROM THE SERVER (`app/src/test/resources/fixtures`, made by
 * `tools/fixtures.sh`), not written by hand - a hand-written fixture only proves
 * the client agrees with what somebody believed the server sends.
 */

/** One photograph or clip, from any list - the type every grid and the viewer share. */
data class Pic(
    val path: String,
    val name: String,
    val kind: String = "jpeg",
    val taken: String = "",
    val stars: Int = 0,
    val colour: String = "",
    val located: Boolean = false,
    val size: Long = 0,
    val group: String = "",
) {
    val isVideo get() = kind == "video"
    val isRaw get() = kind == "raw"
    val isPicture get() = kind == "jpeg" || kind == "raw" || kind == "image"
}

data class Group(val key: String, val label: String, val count: Int)

/** One page of a list that the server holds the whole of. */
data class Page(
    val items: List<Pic>,
    val total: Int,
    val offset: Int,
    val groups: List<Group>,
    val error: String = "",
)

data class Tile(val label: String, val value: String, val note: String)
data class Meter(val label: String, val have: Int, val of: Int)
data class Bucket(val label: String, val count: Int, val ask: Map<String, String>)
data class Chart(val kind: String, val dim: String, val title: String, val note: String,
                 val rows: List<Bucket>, val more: Int)
data class Dashboard(val tiles: List<Tile>, val meters: List<Meter>, val charts: List<Chart>,
                     val measured: String, val ready: Boolean)

data class Album(val key: String, val title: String, val why: String, val count: Int,
                 val cover: String)

data class Place(val name: String, val path: String)
data class FolderTile(val path: String, val name: String, val photos: Int, val videos: Int,
                      val cover: String, val newest: String)
data class Inside(
    val where: String,
    val crumbs: List<Place>,
    val folders: List<FolderTile>,
    val items: List<Pic>,
    val total: Int,
    val offset: Int,
    val up: String,
    val atTop: Boolean,
    /** How many library trees the index holds; with more than one, "the top" lists them. */
    val roots: Int = 1,
)

data class Choice(val name: String, val label: String, val count: Int)

data class Beside(val what: String, val path: String, val kind: String, val size: Long,
                  val there: Boolean)
data class Detail(
    val name: String,
    val folder: String,
    val rows: List<Pair<String, String>>,
    val tags: List<String>,
    val files: List<Beside>,
    val lat: Double?,
    val lon: Double?,
)

data class Marks(
    val path: String = "",
    val stars: Int = 0,
    val colour: String = "",
    val tags: List<String> = emptyList(),
    val vocab: List<String> = emptyList(),
    /** The colour's own name in this library ("red" is "Edit" in Lightroom's set). */
    val colourNames: Map<String, String> = emptyMap(),
    val shot: String = "",
    val loaded: Boolean = false,
)

object Reading {

    fun pic(o: JsonObject) = Pic(
        path = o.str("path"),
        name = o.str("name").ifBlank { Words.leafOf(o.str("path")) },
        kind = o.str("kind", "jpeg"),
        taken = o.str("taken"),
        stars = o.int("stars"),
        colour = o.str("colour"),
        located = o.bool("located"),
        size = o.long("size"),
        group = o.str("group"),
    )

    fun page(o: JsonObject) = Page(
        items = o.list("items").map(::pic).filter { it.path.isNotEmpty() },
        total = o.int("total"),
        offset = o.int("offset"),
        groups = o.list("groups").map { Group(it.str("key"), it.str("label"), it.int("count")) },
        error = o.str("error"),
    )

    fun dashboard(o: JsonObject): Dashboard {
        val meters = (o["done"] as? JsonArray).elements().mapNotNull { row ->
            val r = row as? JsonArray ?: return@mapNotNull null
            Meter(text(r.getOrNull(0)), number(r.getOrNull(1)).toInt(),
                  number(r.getOrNull(2)).toInt())
        }
        val charts = o.list("charts").map { c ->
            Chart(
                kind = c.str("kind"), dim = c.str("dim"), title = c.str("title"),
                note = c.str("note"),
                rows = (c["rows"] as? JsonArray).elements().mapNotNull { row ->
                    val r = row as? JsonArray ?: return@mapNotNull null
                    Bucket(text(r.getOrNull(0)), number(r.getOrNull(1)).toInt(),
                           ask(r.getOrNull(3)))
                },
                more = c.int("more"),
            )
        }
        val state = o["state"] as? JsonObject
        return Dashboard(
            tiles = o.list("tiles").map { Tile(it.str("label"), it.str("value"), it.str("note")) },
            meters = meters,
            charts = charts,
            measured = o.str("measured"),
            ready = state == null || state.bool("ready"),
        )
    }

    fun albums(o: JsonObject): List<Album> = o.list("albums").map {
        Album(it.str("key"), it.str("title"), it.str("why"), it.int("count"), it.str("cover"))
    }

    fun inside(o: JsonObject) = Inside(
        where = o.str("where"),
        crumbs = o.list("crumbs").map { Place(it.str("name").ifBlank { Words.leafOf(it.str("path")) },
                                              it.str("path")) },
        folders = o.list("folders").map {
            FolderTile(it.str("path"), it.str("name").ifBlank { Words.leafOf(it.str("path")) },
                       it.int("photos"), it.int("videos"), it.str("cover"), it.str("newest"))
        },
        items = o.list("items").map(::pic).filter { it.path.isNotEmpty() },
        total = o.int("total"),
        offset = o.int("offset"),
        up = o.str("up"),
        atTop = o.bool("at_top"),
        roots = ((o["state"] as? JsonObject)?.get("roots") as? JsonArray)?.size ?: 1,
    )

    /** Every criterion the filter sheet offers, each from what the library holds. */
    fun choices(o: JsonObject): Map<String, List<Choice>> {
        val out = LinkedHashMap<String, List<Choice>>()
        for ((key, value) in o) {
            val arr = value as? JsonArray ?: continue
            val rows = arr.mapNotNull { e ->
                val r = e as? JsonObject ?: return@mapNotNull null
                val name = r.str("name")
                if (name.isBlank()) null
                else Choice(name, r.str("label").ifBlank { name }, r.int("count"))
            }
            out[key] = rows
        }
        return out
    }

    fun detail(o: JsonObject): Detail {
        val rows = ArrayList<Pair<String, String>>()
        fun add(label: String, value: String) { if (value.isNotBlank()) rows += label to value }
        add("Taken", o.str("taken"))
        add("Camera", o.str("camera"))
        add("Lens", o.str("lens"))
        add("Exposure", Words.exposure(o.double("fnumber"), o.str("shutter"), o.intOrNull("iso")))
        add("Focal length", Words.focal(o.double("focal"), o.double("focal35")))
        add("Size", Words.readableSize(o.long("size")))
        add("Kind", o.str("kind"))
        return Detail(
            name = o.str("name"),
            folder = o.str("folder"),
            rows = rows,
            tags = o.words("tags"),
            files = o.list("files").map {
                Beside(it.str("what"), it.str("path"), it.str("kind"), it.long("size"),
                       it.bool("there", true))
            },
            lat = o.double("lat"),
            lon = o.double("lon"),
        )
    }

    /**
     * Marks from `/api/photo`. A GET carries `vocab` and the colour names; the
     * answer to a POST does not - so [before] fills in what an edit's answer
     * leaves out, or the tag suggestions vanish the moment one is used.
     */
    fun marks(o: JsonObject, before: Marks? = null): Marks {
        val shot = o["shot"] as? JsonObject
        val bits = listOfNotNull(
            shot?.let { Words.focal(it.double("focal"), it.double("focal35")) }
                ?.takeIf { it.isNotBlank() },
            shot?.let { Words.exposure(it.double("fnumber"), it.str("shutter"), it.intOrNull("iso")) }
                ?.takeIf { it.isNotBlank() },
        )
        val names = o.list("colours").associate { it.str("colour") to it.str("name") }
            .filterKeys { it.isNotBlank() }
        val vocab = o.words("vocab")
        return Marks(
            path = o.str("path"),
            stars = o.int("stars"),
            colour = o.str("colour"),
            tags = o.words("tags"),
            vocab = if (o.containsKey("vocab")) vocab else before?.vocab.orEmpty(),
            colourNames = if (o.containsKey("colours")) names else before?.colourNames.orEmpty(),
            shot = if (shot != null) bits.joinToString("  ·  ") else before?.shot.orEmpty(),
            loaded = true,
        )
    }

    /** The five words on Shift + 1-5 in the web app, so the two cannot disagree. */
    fun quickTags(tasks: JsonObject): List<String> =
        (tasks["keys"] as? JsonObject).words("quick_tags").map { it.trim() }
            .filter { it.isNotEmpty() }.take(5)

    /** What an undo had to leave where it is, each with its reason. */
    fun left(o: JsonObject): List<String> =
        (o["left"] as? JsonArray).elements().map { text(it) }.filter { it.isNotBlank() }

    /** A delete's moves, in either shape the server has used. */
    fun moves(o: JsonObject): List<Pair<String, String>> =
        (o["moves"] as? JsonArray).elements().mapNotNull { m ->
            when (m) {
                is JsonArray -> {
                    val from = text(m.getOrNull(0)); val to = text(m.getOrNull(1))
                    if (from.isBlank() || to.isBlank()) null else from to to
                }
                is JsonObject -> {
                    val from = m.str("from"); val to = m.str("to")
                    if (from.isBlank() || to.isBlank()) null else from to to
                }
                else -> null
            }
        }

    // ---------------------------------------------------------------- odds

    private fun text(e: JsonElement?): String =
        (e as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull.orEmpty()

    private fun number(e: JsonElement?): Double =
        (e as? JsonPrimitive)?.takeIf { it !is JsonNull }?.doubleOrNull ?: 0.0

    /** A chart bucket's ask, every value as the text a query string carries. */
    private fun ask(e: JsonElement?): Map<String, String> {
        val o = e as? JsonObject ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        for ((k, v) in o) {
            val value = when (v) {
                is JsonArray -> v.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    .joinToString(",")
                is JsonPrimitive -> if (v is JsonNull) "" else v.content
                else -> ""
            }
            if (value.isNotBlank()) out[k] = value
        }
        return out
    }
}

fun JsonObject?.double(key: String): Double? =
    (this?.get(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.doubleOrNull

fun JsonObject?.intOrNull(key: String): Int? =
    (this?.get(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.let {
        it.intOrNull ?: it.doubleOrNull?.toInt()
    }

