package com.photomanager.client.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A bar on a chart: its name, and the number it goes up to. The last one has none and takes the rest. */
data class Band(val name: String, val edge: String)
data class BandSet(val set: String, val title: String, val unit: String, val about: String, val mine: Boolean,
                   val rows: List<Band>)
data class CameraName(val model: String, val name: String, val how: String, val photos: String)
data class NameRow(val path: String, val was: String, val name: String, val depth: Int, val folder: Boolean, val problem: String = "")
data class FlowRow(val id: String, val name: String, val on: Boolean, val every: Int, val byApp: Boolean,
                   val steps: List<String>, val trouble: List<String>, val raw: JsonObject)
data class Recipe(val key: String, val name: String, val line: String, val every: Int, val missing: List<String>, val raw: JsonObject)
data class FlowBook(val at: String, val flows: List<FlowRow>, val recipes: List<Recipe>)

/**
 * The tools that are an editor of their own rather than a form, for the
 * screens in `ui/Editors.kt`. They ask the same routes as the web page does.
 */
object Editors {
    /** The ones with a screen here. Any other is still on the library's full page. */
    val here = setOf("bands", "cameras", "rename", "flows", "flowsummary", "search")

    /** A tool that only lists: its plan, waited for. */
    private suspend fun listed(api: Api, tool: String, opts: Map<String, String> = emptyMap()): JsonObject {
        val first = api.plan(tool, opts)
        first.str("blocked").takeIf { it.isNotBlank() }?.let { throw ApiError(it, 400) }
        while (true) {
            val s = api.progress(first.str("id"))
            s.str("error").takeIf { it.isNotBlank() }?.let { throw ApiError(it.trim().lines().last(), 500) }
            if (s.str("phase") != "planning") {
                val p = s["plan"] as? JsonObject ?: JsonObject(emptyMap())
                p.str("blocked").takeIf { it.isNotBlank() }?.let { throw ApiError(it, 400) }
                return p
            }
            kotlinx.coroutines.delay(200)
        }
    }

    // ------------------------------------------------------------- chart bands

    suspend fun bands(api: Api): List<BandSet> = (listed(api, "bands")["data"] as? JsonObject).list("sets").map { d ->
        BandSet(d.str("set"), d.str("title"), d.str("unit"), d.str("about"), d.str("how") == "yours",
                d.list("rows").map { Band(it.str("name"), it.str("edge")) })
    }

    /** 1/500 as well as 0.002, and a comma where a keypad has one. */
    fun number(typed: String): Double? {
        val t = typed.trim().replace(',', '.')
        if ('/' !in t) return t.toDoubleOrNull()
        val under = t.substringAfter('/').trim().toDoubleOrNull() ?: return null
        return if (under == 0.0) null else (t.substringBefore('/').trim().toDoubleOrNull() ?: return null) / under
    }

    /** In order of their numbers, the one without a number last, and a name made for those without one. */
    fun tidy(rows: List<Band>): List<Band> {
        val sorted = rows.filter { it.edge.isNotBlank() }.sortedBy { number(it.edge) ?: Double.MAX_VALUE } + rows.filter { it.edge.isBlank() }
        return sorted.mapIndexed { i, b ->
            val from = sorted.getOrNull(i - 1)?.edge.orEmpty()
            val to = if (i == sorted.lastIndex) "" else b.edge
            b.copy(name = b.name.trim().ifEmpty { when {
                from.isEmpty() -> "under $to"
                to.isEmpty() -> "$from and over"
                else -> "$from to $to"
            } }, edge = to)
        }
    }

    suspend fun keepBands(api: Api, set: String, rows: List<Band>) = api.post("/api/bands", obj(
        "set" to JsonPrimitive(set), "rows" to JsonArray(tidy(rows).map { obj("name" to JsonPrimitive(it.name), "edge" to JsonPrimitive(it.edge)) })))

    suspend fun resetBands(api: Api, set: String) = api.post("/api/bands", obj("set" to JsonPrimitive(set), "reset" to JsonPrimitive(true)))

    // ------------------------------------------------------------- camera names

    suspend fun cameras(api: Api): List<CameraName> = listed(api, "cameras").list("rows").map { r ->
        val cells = r.words("cells")
        CameraName(r.str("name"), r.str("detail"), cells.getOrElse(1) { "" }, cells.getOrElse(2) { "" })
    }

    suspend fun nameCamera(api: Api, model: String, name: String) =
        api.post("/api/cameras", obj("model" to JsonPrimitive(model), "name" to JsonPrimitive(name.trim())))

    // ------------------------------------------------------------- renaming

    data class Names(val rows: List<NameRow>, val kept: List<Pair<String, String>>, val capped: Boolean)

    suspend fun names(api: Api, folder: String, values: Map<String, String>): Names {
        val o = api.get("/api/rename-list", listOf("path" to folder, "depth" to values["depth"], "start" to values["start"]))
        return Names(o.list("rows").map { NameRow(it.str("path"), it.str("name"), it.str("name"), it.int("depth"), it.str("kind") == "folder") },
                     o.list("kept").map { it.str("name") to it.str("pattern") }, o.bool("capped"))
    }

    private fun wanted(rows: List<NameRow>) = JsonArray(rows.map { obj("path" to JsonPrimitive(it.path), "name" to JsonPrimitive(it.name)) })

    /** The same rows, each with what is wrong with its name. */
    suspend fun check(api: Api, rows: List<NameRow>): List<NameRow> {
        val said = api.post("/api/rename", obj("do" to JsonPrimitive("check"), "rows" to wanted(rows))).list("rows").associate { it.str("path") to it.str("problem") }
        return rows.map { it.copy(problem = said[it.path].orEmpty()) }
    }

    /** Named by a pattern: a folder the pattern has no answer for keeps its name. */
    suspend fun byPattern(api: Api, rows: List<NameRow>, pattern: String): List<NameRow> {
        val got = api.post("/api/rename", obj("do" to JsonPrimitive("pattern"), "pattern" to JsonPrimitive(pattern), "rows" to wanted(rows))).words("names")
        return if (got.size == rows.size) rows.zip(got) { r, n -> r.copy(name = n) } else rows
    }

    fun replace(rows: List<NameRow>, find: String, put: String) =
        if (find.isEmpty()) rows else rows.map { it.copy(name = it.name.replace(find, put, ignoreCase = true)) }

    fun numbered(rows: List<NameRow>): List<NameRow> {
        val wide = rows.size.toString().length.coerceAtLeast(2)
        return rows.mapIndexed { i, r -> r.copy(name = "${(i + 1).toString().padStart(wide, '0')} ${r.name}") }
    }

    fun tidied(rows: List<NameRow>) = rows.map { it.copy(name = it.name.replace('_', ' ').replace(Regex("\\s+"), " ").trim()) }

    /** Only the rows with another name. (how many, moves to undo with, what went wrong) */
    suspend fun rename(api: Api, rows: List<NameRow>, values: Map<String, String> = emptyMap()): Triple<Int, List<Pair<String, String>>, List<String>> {
        val o = api.post("/api/rename", obj("do" to JsonPrimitive("apply"), "rows" to wanted(rows),
            "with_raw" to JsonPrimitive(values["with_raw"] != "false"), "with_previews" to JsonPrimitive(values["with_previews"] != "false")), slow = true)
        return Triple(o.int("renamed"), Reading.moves(o), o.words("failed"))
    }

    suspend fun putNamesBack(api: Api, moves: List<Pair<String, String>>) = Reading.left(api.post("/api/rename", obj("do" to JsonPrimitive("undo"),
        "moves" to JsonArray(moves.map { JsonArray(listOf(JsonPrimitive(it.first), JsonPrimitive(it.second))) })), slow = true))

    // ------------------------------------------------------------- flows

    suspend fun flows(api: Api): FlowBook {
        val o = api.get("/api/flows", emptyList())
        return FlowBook(o.str("at"), o.list("flows").map(::flow), o.list("recipes").map { r ->
            Recipe(r.str("key"), r.str("name"), r.str("line"), r.int("every", 15), r.words("missing"), r) })
    }

    private fun flow(f: JsonObject) = FlowRow(f.str("id"), f.str("name"), f.bool("on"), f.int("every", 15), f.str("fired_by") != "dsm",
        f.list("steps").filter { it.bool("on", true) }.map { it.str("title").ifBlank { it.str("task") } }, f.words("trouble"), f)

    /** The whole list goes back, as it came but for what was changed: a step this app knows nothing about stays as it is. */
    suspend fun keepFlows(api: Api, book: FlowBook, rows: List<FlowRow>) = api.post("/api/flows", obj("at" to JsonPrimitive(book.at),
        "flows" to JsonArray(rows.map { JsonObject(it.raw + mapOf("on" to JsonPrimitive(it.on), "every" to JsonPrimitive(it.every))) })))

    fun from(r: Recipe) = FlowRow("", r.name, false, r.every, true, emptyList(), emptyList(), obj("id" to JsonPrimitive(""),
        "name" to JsonPrimitive(r.name), "deep" to JsonPrimitive(true), "fired_by" to JsonPrimitive("app"), "steps" to (r.raw["steps"] ?: JsonArray(emptyList()))))

    private fun obj(vararg of: Pair<String, JsonElement>) = JsonObject(mapOf(*of))
}
