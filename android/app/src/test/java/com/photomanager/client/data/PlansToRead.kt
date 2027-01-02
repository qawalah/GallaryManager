package com.photomanager.client.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Plans as `/api/progress` sends them, for the tests that read one and the tests that draw one. */
object PlansToRead {
    const val INBOX = "/volume1/homes/Somebody/Photos/Inbox/2027-01-01 23.56"
    const val RAW = "/volume1/homes/Somebody/Photos Raw"
    private const val RAW_INBOX = "$RAW/Inbox/2027-01-01 23.56"

    fun pairs(vararg of: Pair<String, String>) = buildJsonArray { of.forEach { (a, b) -> add(buildJsonArray { add(a); add(b) }) } }

    /**
     * The sort the owner sent a picture of (2027-01-02): 205 photos, 204 RAW files and 13 sidecars, into four new
     * folders built where the photos are. [gathered] is false for a server that names no folder of its own.
     */
    fun sort(gathered: Boolean = true, notes: List<String> = emptyList()): JsonObject = buildJsonObject {
        put("task", "bydate"); put("title", "Sort into folders"); put("writes", true); put("blocked", "")
        putJsonObject("impact") {
            put("verb", "Move"); put("unit", "files"); put("count", 422); put("from", INBOX); put("risk", "")
            put("undo", "Files are moved, not copied. Nothing is overwritten: a name already taken gets a number.")
            put("into", into("RAW tree" to RAW, "Previews tree" to "/volume1/homes/Somebody/Photos Previews"))
        }
        put("stats", pairs("Folders it will fill" to "4 (4 new)", "New folders built in" to INBOX, "Photos examined" to "205", "To move" to "205",
            "  their RAW files" to "204", "  their previews" to "0", "Already in the right folder" to "0", "No capture time - left alone" to "0",
            "Not photos - left alone" to "0", "Videos filed with their shoot" to "0", "Videos filed by their own date" to "0",
            "Videos left where they are" to "0", "Files to move, sidecars included" to "422", "Developed versions carried" to "0",
            "  orphaned, left alone" to "0", "Folders unreadable" to "0"))
        putJsonArray("columns") { add("File"); add("Taken"); add("Where it was") }
        putJsonArray("notes") {
            add("The Destination folder is blank, so the new folders are built inside the Inbox. Photos does not show them there. Choose the library to file them into it.")
            add("The date comes from the photo, never from the file. A file's timestamp says when it was last copied.")
            add("Folders you already had are walked through, not kept: '100MSDCF' is a fact about the card reader, not about the photos.")
            notes.forEach { add(it) }
        }
        val days = listOf("2026/12" to 92, "2026/11" to 61, "2026/10" to 40, "2019/04" to 12)
        if (gathered) put("groups", buildJsonArray { days.forEach { (where, n) -> add(buildJsonObject {
            put("key", "to:$where"); put("label", "$where  (new)"); put("note", "")
            putJsonArray("cells") { add("$n photos, $n RAW"); add("") } }) } })
        put("rows", buildJsonArray {
            var n = 4700
            days.forEach { (where, count) -> repeat(count) { i ->
                n++
                fun row(name: String, from: String, to: String, why: String) = add(buildJsonObject {
                    put("name", name); put("detail", why); put("source", "$from/$name"); put("target", "$to/$where/$name")
                    putJsonArray("cells") { add(why); add("") }; if (gathered) put("group", "to:$where") })
                row("DSC0$n.JPG", INBOX, INBOX, "taken ${where.replace('/', '-')}-02")
                if (n != 4701) row("DSC0$n.ARW", RAW_INBOX, RAW_INBOX, "the RAW file of DSC0$n.JPG")
                if (i < 3 || where == "2026/12" && i == 3) row("DSC0$n.xmp", INBOX, INBOX, "travels with DSC0$n.JPG")
            } }
        })
    }

    fun into(vararg of: Pair<String, String>): JsonArray = buildJsonArray { of.forEach { (a, b) -> add(buildJsonObject { put("label", a); put("path", b) }) } }

    /** A report: nothing to apply, and its figures are the answer. */
    fun report(): JsonObject = buildJsonObject {
        put("title", "Space"); put("writes", false); put("blocked", "")
        put("stats", pairs("Everything, all trees" to "1.6 TB", "RAWs" to "1.1 TB", "Previews" to "0 B", "Photos" to "48,211"))
        putJsonArray("columns") { add("Folder"); add("Photos"); add("RAWs"); add("Total") }
        putJsonArray("notes") { add("Nothing is written. Click a folder to open it in another tool.") }
        put("rows", buildJsonArray { add(buildJsonObject { put("name", "2021/San Francisco"); put("detail", "1.6 MB in 2021/San Francisco"); put("source", "/volume1/Photos/2021/San Francisco")
            putJsonArray("cells") { add("20"); add("737 KB"); add("1.6 MB") } }) })
    }

    /** One that writes into the photos and cannot be taken back, and leaves most of them alone for a few reasons. */
    fun strip(blocked: String = ""): JsonObject = buildJsonObject {
        put("title", "Strip location"); put("writes", true); put("blocked", blocked)
        putJsonObject("impact") { put("verb", "Strip the location from"); put("unit", "photos"); put("count", 3); put("from", "/volume1/Photos"); put("risk", "high")
            put("undo", "The location is removed from the file itself. Nothing here can bring it back."); put("into", into()) }
        put("stats", pairs("Photos with a location" to "3", "Already without one" to "71", "Folders unreadable" to "2"))
        putJsonArray("notes") { add("The location only. The photo itself is not touched.") }
        put("rows", buildJsonArray { listOf("2024/عيد/IMG_1.JPG", "2024/عيد/IMG_2.JPG", "2023/A very long name for a folder that somebody typed with every guest at the party in it/IMG_3.JPG").forEach { p ->
            add(buildJsonObject { put("name", p.substringAfterLast('/')); put("detail", "location taken out of the photo"); put("source", "/volume1/Photos/$p"); put("target", "/volume1/Photos/$p") }) } })
        put("skipped", pairs(*(1..250).map { "/volume1/Photos/2022/DSC_$it.JPG" to "already without a location" }.toTypedArray(), "/volume1/Photos/2022/a.RW2" to "it could not be checked"))
        putJsonArray("errors") { if (blocked.isNotBlank()) add("could not read /volume1/Photos/2020: permission denied") }
    }
}
