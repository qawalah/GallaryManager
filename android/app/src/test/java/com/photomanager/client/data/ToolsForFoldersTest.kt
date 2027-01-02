package com.photomanager.client.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Which tools are offered in an open folder, and which of their boxes the folder goes into. */
class ToolsForFoldersTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun box(name: String, kind: String = "folder", many: Boolean = false, tree: Boolean = false, setting: String = "", help: String = "") =
        ToolOption(name, name, kind, "", help = help, many = many, tree = tree, setting = setting)

    private fun tool(name: String, vararg boxes: ToolOption, settings: Boolean = false, inline: Boolean = false, editor: String = "") =
        Tool(name, name, "", "", true, settings, inline, editor, "", false, emptyList(), listOf(ToolGroup("", false, boxes.toList())))

    @Test fun theFolderGoesIntoTheBoxTheToolWorksOn() {
        assertEquals("from", tool("a", box("from"), box("into")).worksOn?.name)
        assertEquals("whatever order they come in", "from", tool("a", box("into"), box("from")).worksOn?.name)
        assertEquals("not the top of a tree from Setup", "only",
                     tool("a", box("library", tree = true, setting = "library"), box("only", many = true)).worksOn?.name)
        assertEquals("a list that is read", "folders", tool("a", box("folders", "folders", setting = "library"), box("out")).worksOn?.name)
        assertEquals("not one of folders to skip", null, tool("a", box("skip_here", "folders")).worksOn)
        assertEquals("not where something is written", null, tool("a", box("script_into", setting = "library")).worksOn)
        assertEquals(null, tool("a", box("dump", "file"), box("name", "text")).worksOn)
    }

    @Test fun onlyWhatCanTakeThemIsOffered() {
        val all = listOf(
            Family("Organize", "", listOf(tool("one", box("folder")), tool("many", box("folder", many = true)), tool("none"),
                                          tool("files", box("folder"), editor = "files"), tool("new", box("folder"), editor = "not here yet")), "blue"),
            Family("Settings", "", listOf(tool("setup", box("library"), settings = true))),
            Family("Hidden", "", listOf(tool("undo", box("folder"), inline = true))))
        fun names(n: Int) = Tools.forFolders(all, n).map { f -> f.label to f.tools.map { it.name } }
        assertEquals(listOf("Organize" to listOf("one", "many")), names(1))
        assertEquals(listOf("Organize" to listOf("many")), names(3))
        assertEquals("under its heading's own colour", "blue", Tools.forFolders(all).first().tone)
    }

    @Test fun whatLeavingItEmptyMeansIsTheServersSentence() {
        assertEquals("Blank leaves RAW files alone.", box("raw", help = "The top of the RAW tree. Blank leaves RAW files alone.").blank)
        assertEquals("", box("folder", help = "The folder to measure. Every photo in it is.").blank)
    }

    /**
     * Every tool of the server as it is today. One that is added there is offered by itself, and this asks whoever
     * added it to look at which of its boxes was filled.
     */
    @Test fun theRealServersToolsGetTheFolderWhereItBelongs() {
        RealServer(tmp.newFolder()).use { real ->
            val o = runBlocking { real.link.again(); real.api.tasks() }
            val got = Tools.forFolders(Tools.families(o)).flatMap { it.tools }
            // Most call it "folder". These are the others, and the two that have both that and another.
            val other = got.filter { it.worksOn!!.name != "folder" }.associate { it.name to it.worksOn!!.name }
            assertEquals(mapOf("remirror" to "only", "timeline" to "folders", "filed" to "inbox", "search" to "folders", "compare" to "folders"), other)
            assertEquals("folder", got.first { it.name == "bydate" }.worksOn!!.name)
            for (gone in listOf("files", "remirror_video", "remirror_previews", "import-timeline", "import-places", "history", "flows", "setup", "demo", "reindex"))
                assertFalse(gone, got.any { it.name == gone })
            assertTrue("nothing that takes a folder was left behind", got.size >= 28)
            val several = Tools.forFolders(Tools.families(o), 2).flatMap { it.tools }.map { it.name }.toSet()
            assertEquals(setOf("bydate", "remirror", "timeline", "unlocate", "label", "tags", "search", "compare", "tidy", "cleanup", "delfolder", "mend_xmp"), several)
        }
    }
}
