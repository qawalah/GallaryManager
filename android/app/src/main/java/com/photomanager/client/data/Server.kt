package com.photomanager.client.data

/**
 * One server this app has met.
 *
 * Kept against [id], never against [url]. A phone moves between wifi, mobile
 * data and a VPN, and the same NAS is a different address on each of them - so
 * an app that remembers addresses spends its life being told it cannot connect
 * to something that is right there. The id comes from the server itself, is
 * made once on its first run and never changes, and it is the only thing here
 * that is allowed to be an identity.
 *
 * The three consequences, all of them handled in [Servers]:
 *  - same id at a new address  -> the address is updated, quietly. Nothing to ask.
 *  - new id at a known address -> a different server has taken that address, or
 *    this one was rebuilt and lost its settings. Say so; do not merge.
 *  - two entries with one id    -> cannot happen, because the id is the key.
 */
data class Server(
    val id: String,
    /** What the server calls itself, from Setup. Shown everywhere. */
    val name: String,
    /**
     * The address it was first met at. Kept for old saved settings; what is
     * actually used is [ways], which always includes it.
     */
    val url: String,
    /**
     * Every address this server has answered on - home wifi, Tailscale, a
     * hostname. Which one works depends on the network the phone is on this
     * minute, so all of them are kept and asked at once (see [Link]).
     */
    val addresses: List<String> = emptyList(),
    /** Blank until the server says it needs one. Never sent anywhere else. */
    val password: String = "",
    val username: String = "photos",
    /** "windows" / "linux" / "darwin" - only ever used to phrase a path. */
    val platform: String = "",
    /** Whether the last look said a password is needed. */
    val locked: Boolean = false,
    /** The server's release, as of the last look. For the about line only. */
    val release: String = "",
    /** What that build said it can do, so a screen can hide itself honestly. */
    val can: Set<String> = emptySet(),
    /** When it last answered, so a list can say "not seen since Tuesday". */
    val seen: Long = 0L,
    /** The library on the phone itself (`phone.PhoneLibrary`), not one on the network. */
    val local: Boolean = false,
) {
    val host: String get() = url.removePrefix("https://").removePrefix("http://")

    /** Every way in, local first, one spelling each. */
    val ways: List<String> get() =
        Words.inOrder((listOf(url) + addresses).map { Words.normalAddress(it) }
                          .filter { it.isNotEmpty() }.distinct())

    /**
     * Does this build offer that? Asked rather than worked out from the release
     * number, because a release number is a thing this app will one day be
     * older than.
     *
     * An empty list means a server that answered before this app started asking
     * - assume yes and let the call itself fail, which says something useful,
     * rather than hiding a screen for a server that has it.
     */
    fun can(what: String): Boolean = can.isEmpty() || what in can
}

/** What a shout on the network turned up, before it is a saved connection. */
data class Found(
    val id: String,
    val name: String,
    val url: String,
    val platform: String,
    val locked: Boolean,
)
