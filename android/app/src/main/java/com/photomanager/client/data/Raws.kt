package com.photomanager.client.data

/**
 * Whether RAW files are listed among the photos. The server leaves them out of
 * Photos, Albums and Folders until its question names them, because a RAW mostly
 * lies beside a JPEG of the same shot. `raws` asks for the ones in a separate RAW
 * folder too; a server before 4.9.0 does not know the word and passes over it.
 */
object Raws {
    private const val EVERY = "jpeg,image,raw,video"

    /** A kind somebody chose in Filter is theirs, and is left as it is. */
    fun ask(ask: Map<String, String>, shown: Boolean): Map<String, String> =
        if (!shown || !ask["kinds"].isNullOrBlank()) ask else ask + mapOf("kinds" to EVERY, "raws" to "1")
}
