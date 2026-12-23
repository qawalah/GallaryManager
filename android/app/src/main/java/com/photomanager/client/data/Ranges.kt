package com.photomanager.client.data

/**
 * The values worth offering at each end of a range, as (what is shown, what is asked).
 *
 * The same lists the server's Search declares (`COMMON` in core/find.py). Written here too because the filter
 * and Search are drawn before anything is known about the server's tools, and an older server sends none.
 */
object Ranges {
    val focal = listOf(14, 18, 24, 28, 35, 50, 70, 85, 105, 135, 200, 300, 400, 600).map { "$it mm" to "$it" }
    val aperture = listOf("1.2", "1.4", "1.8", "2", "2.8", "4", "5.6", "8", "11", "16", "22").map { "f/$it" to it }
    val iso = listOf(100, 200, 400, 800, 1600, 3200, 6400, 12800, 25600).map { "ISO $it" to "$it" }
    val shutter = listOf("1/8000", "1/4000", "1/2000", "1/1000", "1/500", "1/250", "1/125", "1/60", "1/30", "1/15",
                         "1/8", "1/4", "1/2", "1", "2", "5", "10", "30").map { (if ('/' in it) it else "$it s") to it }
    val stars = (0..5).map { (if (it == 0) "No stars" else if (it == 1) "1 star" else "$it stars") to "$it" }

    private val whole = Regex("""\d+([.,]\d+)?(/\d+([.,]\d+)?)?""")

    /** Is this a number yet? "1/" is somebody half way through 1/250, and asking for it would be refused. */
    fun ready(text: String) = text.isBlank() || whole.matches(text.trim())

    /**
     * How a value is said: by its name in the list, or as it was typed.
     * A chart asks for shutter speeds in seconds, and 0.0025 is 1/400 to everybody.
     */
    fun say(value: String, common: List<Pair<String, String>>): String {
        if (value.isBlank()) return "Any"
        common.firstOrNull { it.second == value }?.let { return it.first }
        val n = value.toDoubleOrNull() ?: return value
        if (common.none { '/' in it.second } || n <= 0 || n >= 1) return value
        val under = Math.round(1 / n)
        return if (under > 1 && Math.abs(1 / n - under) < under * 0.002) "1/$under" else value
    }
}
