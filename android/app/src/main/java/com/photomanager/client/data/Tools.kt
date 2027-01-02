package com.photomanager.client.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** One thing a tool asks, as the server describes it. Values travel as text both ways. */
data class ToolOption(
    val name: String, val label: String, val kind: String, val default: String,
    val help: String = "", val choices: List<Triple<String, String, String>> = emptyList(),
    val min: Double? = null, val max: Double? = null, val many: Boolean = false,
    val suffixes: List<String> = emptyList(), val needsOff: String = "", val onlyWhen: String = "",
    val tree: Boolean = false,
    val variables: List<Pair<String, String>> = emptyList(),
    /** The other end of a range this box starts, what the two are called together, and values worth offering. */
    val to: String = "", val pair: String = "", val common: List<Pair<String, String>> = emptyList(),
    /** The Setup value this box falls back to, by its name there. */
    val setting: String = "",
) {
    /** Takes several folders in one run. */
    val several get() = many || kind == "folders"

    /** What leaving this empty means, in the server's own sentence, or blank when it does not say. */
    val blank get() = help.split(Regex("(?<=\\.)\\s+")).filter { it.startsWith("Blank ") }.joinToString(" ")

    val isOn get() = default == "true"

    /**
     * Shown only while another choice has a value it belongs to ("what=restore",
     * "which=stars|exact", or several with a comma, which must all be so). A
     * tree that comes from the server's Setup has nothing to ask either.
     */
    fun shown(values: Map<String, String>): Boolean =
        !(tree && default.isNotBlank() && values["mirror"] == "true") &&
        onlyWhen.split(',').filter { it.isNotBlank() }.all { part ->
            values[part.substringBefore('=')].orEmpty() in part.substringAfter('=').split('|') }

    fun locked(values: Map<String, String>) = needsOff.isNotBlank() && values[needsOff] == "true"
}

data class ToolGroup(val name: String, val advanced: Boolean, val options: List<ToolOption>)

data class Tool(
    val name: String, val title: String, val line: String, val summary: String,
    val writes: Boolean, val settings: Boolean, val inline: Boolean, val editor: String,
    val runLabel: String, val foldGroups: Boolean, val openGroups: List<String>, val groups: List<ToolGroup>,
) {
    val options get() = groups.flatMap { it.options }
    fun defaults() = options.associate { it.name to it.default }

    /**
     * The box that says which folder this tool works on, or null when there is none to give it.
     *
     * It is the first one the server lists, since a tool asks what to work on before it asks where to put it, leaving out:
     * the top of a tree that mirrors another (`tree`), which is a place from Setup and not a folder somebody is looking at;
     * a list with nothing in Setup behind it, which is folders to skip or to prefer, not to read;
     * and a place that is written into, by the names the server gives those.
     */
    val worksOn: ToolOption? get() = options.firstOrNull { o ->
        (o.kind == "folder" || o.kind == "folders" && o.setting.isNotBlank()) && !o.tree &&
            o.name !in setOf("into", "out", "to") && !o.name.endsWith("_into") }
}

data class Family(val label: String, val note: String, val tools: List<Tool>,
                  /** The colour the server gives this group: blue, teal, orange, purple or grey. */
                  val tone: String = "")

/** A row's own button: "Put it back" opens Undo with that run filled in. */
data class RowAct(val label: String, val task: String, val option: String, val value: String)

data class PlanRow(val name: String, val detail: String, val source: String, val target: String,
                   val act: RowAct?,
                   /** Which of [PlanView.groups] it belongs under, and what it says in each of [PlanView.columns] after its name. */
                   val group: String = "", val cells: List<String> = emptyList())

/** A heading the server gathers rows under, and what it comes to. A folder that is filled has a key that begins "to:". */
data class PlanHeading(val key: String, val label: String, val says: String, val note: String)

data class PlanView(
    val title: String, val blocked: String, val writes: Boolean, val headline: String,
    val from: String, val into: List<Pair<String, String>>, val risk: String, val undo: String,
    val stats: List<Pair<String, String>>, val notes: List<String>, val rows: List<PlanRow>,
    val skipped: List<Pair<String, String>>, val errors: List<String>, val button: String,
    /** Charts, a tree or an editor: drawn by the server's own page, not here. */
    val moreOnPage: Boolean,
    val columns: List<String> = emptyList(), val groups: List<PlanHeading> = emptyList(),
)

data class ToolResult(val done: Int, val failed: Int, val cancelled: Boolean,
                      val stats: List<Pair<String, String>>, val details: List<String>,
                      /** The run's number in History when it moved something, so it can be put back. */
                      val undo: String = "",
                      /** The folder in the library where the photos are now. */
                      val photosIn: String = "")

/**
 * The tools a server offers, read off its own description of them.
 *
 * Nothing here names a tool. The server declares each with its options, its web
 * page draws a form from that, and so does this app - so a tool added to the
 * server is in the phone app the same day, on the NAS and on the phone alike.
 */
object Tools {
    /** `/api/tasks`, as the groups the web page shows, and hidden ones after them. Settings have a screen of their own. */
    fun families(o: JsonObject): List<Family> {
        val all = o.list("tasks").map(::tool).associateBy { it.name }
        val out = o.list("families").mapNotNull { f ->
            val tools = f.words("tasks").mapNotNull { all[it] }.filterNot { it.inline }
            if (tools.isEmpty()) null else Family(f.str("label"), f.str("note"), tools, f.str("tone"))
        }.toMutableList()
        val filed = out.flatMap { it.tools }.mapTo(HashSet()) { it.name }
        filed += o.words("settings_tasks")
        // Anything the server forgot to file is still a tool somebody can use.
        val rest = all.values.filterNot { it.inline || it.name in filed }
        if (rest.isNotEmpty()) out += Family("Other", "", rest)
        return out
    }

    /** What the library keeps about itself, in the server's own sections; one list from a server older than those. */
    fun settings(o: JsonObject): List<Family> {
        val all = o.list("tasks").map(::tool).associateBy { it.name }
        val left = o.words("settings_tasks").mapNotNull { all[it] }.filterNot { it.inline }.toMutableList()
        val out = o.list("settings_sections").mapNotNull { s ->
            val tools = s.words("tasks").mapNotNull { n -> left.firstOrNull { it.name == n } }
            left -= tools.toSet()
            if (tools.isEmpty()) null else Family(s.str("label"), s.str("note"), tools, "paper")
        }
        return if (left.isEmpty()) out else out + Family(if (out.isEmpty()) "This library" else "Other", "", left, "paper")
    }

    /**
     * The same groups, with only the tools that can be given this many folders. File explorer is left out, being the page
     * the folders are on, and so is an editor this app has no screen for: a folder cannot be handed to the full page.
     */
    fun forFolders(all: List<Family>, many: Int = 1): List<Family> = all.mapNotNull { f ->
        val fit = f.tools.filter { t -> !t.settings && !t.inline && t.editor != "files" &&
            (t.editor.isBlank() || t.editor in Editors.here) && t.worksOn?.let { many == 1 || it.several } == true }
        if (fit.isEmpty()) null else f.copy(tools = fit)
    }

    fun byName(o: JsonObject): Map<String, Tool> = o.list("tasks").map(::tool).associateBy { it.name }

    fun tool(o: JsonObject) = Tool(
        name = o.str("name"), title = o.str("title"), line = o.str("line"),
        summary = o.str("summary"), writes = o.bool("writes"), settings = o.bool("settings"),
        inline = o.bool("inline"), editor = o.str("editor"), runLabel = o.str("run_label"),
        foldGroups = o.bool("fold_groups"), openGroups = o.words("open_groups"),
        groups = o.list("groups").map { g ->
            ToolGroup(g.str("name"), g.bool("advanced"), g.list("options").map(::option))
        },
    )

    private fun option(o: JsonObject) = ToolOption(
        name = o.str("name"), label = o.str("label"), kind = o.str("kind"),
        default = text(o["default"]), help = o.str("help"),
        choices = o.list("choices").map { Triple(it.str("value"), it.str("label"), it.str("group")) },
        min = text(o["min"]).toDoubleOrNull(), max = text(o["max"]).toDoubleOrNull(),
        many = o.bool("many"), suffixes = o.words("suffixes"),
        needsOff = o.str("needs_off"), onlyWhen = o.str("only_when"), tree = o.bool("tree"),
        variables = o.list("variables").map { it.str("name") to it.str("label") },
        to = o.str("to"), pair = o.str("pair"),
        common = o.list("common").map { it.str("label") to it.str("value") }, setting = o.str("setting"),
    )

    private fun text(e: Any?): String = when (e) {
        null, JsonNull -> ""
        is JsonPrimitive -> e.contentOrNull.orEmpty()
        is JsonArray -> e.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.joinToString("\n")
        else -> ""
    }

    fun plan(p: JsonObject): PlanView {
        val impact = p["impact"] as? JsonObject
        val count = impact.int("count")
        val verb = impact.str("verb").ifBlank { "Apply" }
        val unit = impact.str("unit").ifBlank { "files" }
        return PlanView(
            title = p.str("title"), blocked = p.str("blocked"),
            writes = p.bool("writes"),
            headline = "$verb ${"%,d".format(count)} ${one(unit, count)}",
            from = impact.str("from"),
            into = impact.list("into").map { it.str("label") to it.str("path") },
            risk = impact.str("risk"), undo = impact.str("undo"),
            stats = pairs(p["stats"]), notes = p.words("notes"),
            rows = p.list("rows").map { r ->
                val a = r["act"] as? JsonObject
                PlanRow(r.str("name"),
                        r.str("detail").ifBlank { r.words("cells").filter { it.isNotBlank() }.joinToString("  ·  ") },
                        r.str("source"), r.str("target"),
                        a?.takeIf { it.str("task").isNotBlank() }?.let {
                            RowAct(it.str("label"), it.str("task"), it.str("option"), text(it["value"])) },
                        r.str("group"), r.words("cells"))
            },
            skipped = pairs(p["skipped"]), errors = p.words("errors"),
            button = "$verb ${"%,d".format(count)}",
            moreOnPage = (p["charts"] as? JsonObject)?.isNotEmpty() == true ||
                (p["tree"] as? JsonArray)?.isNotEmpty() == true || p.str("editor").isNotBlank() ||
                (p["picks"] as? JsonObject)?.isNotEmpty() == true,
            columns = p.words("columns"),
            groups = p.list("groups").map { g ->
                PlanHeading(g.str("key"), g.str("label"), g.words("cells").filter { it.isNotBlank() }.joinToString("  ·  "), g.str("note")) },
        )
    }

    fun result(r: JsonObject) = ToolResult(r.int("done"), r.int("failed"), r.bool("cancelled"),
                                           pairs(r["stats"]), r.words("details"),
                                           if (r.int("moved") > 0 && r.int("no") > 0) r.int("no").toString() else "",
                                           r.str("photos_in"))

    private fun one(unit: String, n: Int) =
        if (n == 1 && unit.endsWith("s") && !unit.endsWith("ss")) unit.dropLast(1) else unit

    private fun pairs(e: Any?): List<Pair<String, String>> = (e as? JsonArray).elements().mapNotNull {
        val a = it as? JsonArray ?: return@mapNotNull null
        text(a.getOrNull(0)) to text(a.getOrNull(1))
    }

    /**
     * Look, then do, then say what happened - without a person in between.
     * Only for the camera inbox's own steps, which were switched on by hand.
     */
    suspend fun runNow(api: Api, task: String, opts: Map<String, String>, seen: (PlanView) -> Unit = {}): ToolResult {
        val id = api.plan(task, opts).let { got ->
            got.str("blocked").takeIf { it.isNotBlank() }?.let { throw ApiError(it, 400) }
            got.str("id")
        }
        val ready = until(api, id) { it.str("phase") != "planning" }
        val p = ready["plan"] as? JsonObject
        p?.let { seen(plan(it)) }
        p.str("blocked").takeIf { it.isNotBlank() }?.let { throw ApiError(it, 400) }
        if (p.list("rows").isEmpty()) return ToolResult(0, 0, false, emptyList(), emptyList())
        api.apply(id)
        val done = until(api, id) { it.bool("finished") }
        return result(done["result"] as? JsonObject ?: JsonObject(emptyMap()))
    }

    private suspend fun until(api: Api, id: String, enough: (JsonObject) -> Boolean): JsonObject {
        while (true) {
            val s = api.progress(id)
            s.str("error").takeIf { it.isNotBlank() }?.let {
                throw ApiError(it.trim().lines().last(), 500)
            }
            if (enough(s)) return s
            kotlinx.coroutines.delay(300)
        }
    }
}
