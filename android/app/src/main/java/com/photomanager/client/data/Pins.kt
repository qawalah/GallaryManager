package com.photomanager.client.data

/** Photos taken near each other (`/api/places`): the newest is on top. */
data class Pin(val lat: Double, val lon: Double, val count: Int, val cover: String)

/** [first] are the pins the map opened with, which decide what the whole of it is. */
data class Pins(val all: List<Pin> = emptyList(), val first: List<Pin> = emptyList(), val zoom: Int = START,
                val asked: Boolean = false, val loading: Boolean = false, val error: String = "") {
    companion object {
        /** The server's squares, in degrees, by its zoom (`GRIDS` in core/browse.py; a test compares them). */
        val GRIDS = listOf(4.0, 2.0, 1.0, 0.5, 0.2, 0.08, 0.03, 0.012, 0.005, 0.002)
        const val START = 4
        /** Up to here a square is as large as the 25 km a pin's number is counted in. */
        const val COUNTED = 5

        /** The finest squares whose pins still lie [apart] pixels from each other. */
        fun zoomFor(scale: Double, apart: Float) = (GRIDS.indexOfLast { it * scale / 360 >= apart } + 1).coerceAtLeast(1)

        /** What a press on a pin asks the library for: all the pin was counted from, or the square it stands for. */
        fun near(p: Pin, zoom: Int): Map<String, String> {
            val km = if (zoom <= COUNTED) 25.0 else GRIDS[zoom - 1] * 111 * 0.75
            fun n(v: Double, digits: Int) = "%.${digits}f".format(java.util.Locale.US, v)
            return mapOf("near_lat" to n(p.lat, 6), "near_lon" to n(p.lon, 6), "within_km" to n(km, 2))
        }

        fun read(o: kotlinx.serialization.json.JsonObject): List<Pin> = o.list("pins").mapNotNull { p ->
            fun num(k: String) = (p[k] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()
            Pin(num("lat") ?: return@mapNotNull null, num("lon") ?: return@mapNotNull null, p.int("count"), p.str("cover"))
        }
    }
}
