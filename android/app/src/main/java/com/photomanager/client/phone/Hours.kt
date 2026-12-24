package com.photomanager.client.phone

import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime

/** The part of the day something may run by itself. Past midnight when it ends before it starts. */
@Serializable
data class Hours(val on: Boolean = false, val from: Int = 23, val until: Int = 7) {
    /** The same hour twice is the whole day, not none of it. */
    fun open(now: LocalTime): Boolean = when {
        !on || from == until -> true
        from < until -> now.hour in from until until
        else -> now.hour >= from || now.hour < until
    }

    /** How long until it may run, zero when it may now. */
    fun wait(now: ZonedDateTime): Duration {
        if (open(now.toLocalTime())) return Duration.ZERO
        val at = now.withHour(from).withMinute(0).withSecond(0).withNano(0)
        return Duration.between(now, if (at.isAfter(now)) at else at.plusDays(1))
    }

    val words get() = if (!on || from == until) "" else "${clock(from)} to ${clock(until)}"

    companion object { fun clock(hour: Int) = "%02d:00".format(java.util.Locale.ROOT, hour) }
}
