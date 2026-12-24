package com.photomanager.client

import com.photomanager.client.data.Api
import com.photomanager.client.data.Reading
import com.photomanager.client.data.bool
import com.photomanager.client.data.int
import com.photomanager.client.data.str
import com.photomanager.client.data.words
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Files on their way to another folder. */
data class Carrying(val move: Boolean, val done: Int = 0, val total: Int = 0, val id: String = "")

/** What the Files page does to files, on whichever library is showing. A photo's RAW, preview and marks go with it. */
class FilesState(
    private val scope: CoroutineScope,
    private val api: () -> Api?,
    private val say: (String, (() -> Unit)?) -> Unit,
    private val changed: () -> Unit,
) {
    private val _picked = MutableStateFlow<Set<String>>(emptySet())
    val picked: StateFlow<Set<String>> = _picked.asStateFlow()
    private val _carrying = MutableStateFlow<Carrying?>(null)
    val carrying: StateFlow<Carrying?> = _carrying.asStateFlow()

    fun pick(path: String) = _picked.update { if (path in it) it - path else it + path }
    fun clear() { _picked.value = emptySet() }

    private fun doing(what: suspend (Api) -> Unit) = scope.launch {
        val api = api() ?: return@launch
        try { what(api) } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { say(e.message ?: "That did not work.", null) }
        finally { changed() }
    }

    fun carry(into: String, move: Boolean) {
        val paths = _picked.value.toList()
        if (paths.isEmpty() || _carrying.value != null) return
        _carrying.value = Carrying(move)
        doing { api ->
            try {
                val id = api.carry(paths, into, move).str("id")
                var wait = 150L; var missed = 0
                while (true) {
                    // The server goes on when the phone loses it for a moment.
                    val s = try { api.carried(id).also { missed = 0 } } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException || ++missed >= 5) throw e
                        delay(2000); continue
                    }
                    if (s.str("error").isNotBlank()) throw IllegalStateException(s.str("error").trim().lines().last())
                    _carrying.value = Carrying(move, s.int("done"), s.int("total"), id)
                    if (s.bool("finished")) {
                        val r = s["result"] as? kotlinx.serialization.json.JsonObject
                        val moves = Reading.moves(r ?: kotlinx.serialization.json.JsonObject(emptyMap()))
                        val bad = r.words("errors")
                        say("${r.int("done")} ${if (move) "moved" else "copied"}." + if (bad.isEmpty()) "" else " ${bad.size} not: ${bad.first()}",
                            if (move && moves.isNotEmpty()) ({ undo(moves) }) else null)
                        break
                    }
                    delay(wait); wait = (wait * 3 / 2).coerceAtMost(1000)
                }
                clear()
            } finally { _carrying.value = null }
        }
    }

    fun stop() { _carrying.value?.id?.takeIf { it.isNotBlank() }?.let { id -> doing { it.carryStop(id) } } }

    fun rename(path: String, name: String) = doing { api ->
        val moves = Reading.moves(api.renameFile(path, name))
        clear(); say("Renamed.", if (moves.isEmpty()) null else ({ undo(moves) }))
    }

    fun newFolder(into: String, name: String) = doing { it.makeFolder(into, name) }

    fun delete() {
        val paths = _picked.value.toList()
        if (paths.isNotEmpty()) doing { api ->
            val moves = Reading.moves(api.deleteFiles(paths))
            clear(); say("Deleted. It is in the Recycle Bin.", if (moves.isEmpty()) null else ({ undo(moves) }))
        }
    }

    private fun undo(moves: List<Pair<String, String>>) {
        doing { api ->
            val left = Reading.left(api.undoFiles(moves))
            say(if (left.isEmpty()) "Put back." else "${left.size} could not be put back. ${left.first()}", null)
        }
    }
}
