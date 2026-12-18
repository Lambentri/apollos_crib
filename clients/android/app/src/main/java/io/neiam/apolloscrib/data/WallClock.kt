package io.neiam.apolloscrib.data

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/**
 * The time the board reads: a card's age, whether the last board is stale,
 * which tide is next.
 *
 * The system clock everywhere but the screenshot tests
 * (src/test/…/screenshots), which fix it so a picture says the same thing
 * every run.
 */
object WallClock {
    @Volatile
    var source: () -> Long = System::currentTimeMillis

    fun millis(): Long = source()

    fun localTime(): LocalTime = Instant.ofEpochMilli(millis()).atZone(ZoneId.systemDefault()).toLocalTime()
}
