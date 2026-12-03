package dev.tabdesk

import dev.tabdesk.icons.IconTrace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

/** Tracing the shape inside a web app's full-colour icon, for drawing it in an icon style. */
class IconTraceTest {
    private val blue = 0xFF0866FF.toInt()
    private val white = 0xFFFFFFFF.toInt()
    private val n = 40

    /** A blue disc on transparent, with [inner] drawn where [at] says. */
    private fun icon(inner: Int = white, at: (Int, Int) -> Boolean): IntArray = IntArray(n * n) { i ->
        val x = i % n; val y = i / n
        val dx = x - n / 2 + 0.5f; val dy = y - n / 2 + 0.5f
        when {
            dx * dx + dy * dy > (n / 2f) * (n / 2f) -> 0
            at(x, y) -> inner
            else -> blue
        }
    }

    @Test
    fun theLetterOnADiscIsTheShape() {
        // A white bar, like the stem of Facebook's "f".
        val m = IconTrace.mask(icon { x, y -> x in 18..22 && y in 8..34 }, n, n)
        assertNotNull(m)
        assertEquals(255, m!![20 * n + 20] ushr 24)          // on the bar: drawn
        assertEquals(0, m[20 * n + 10] ushr 24)              // on the disc: not
        assertEquals(0, m[0] ushr 24)                         // outside the icon: not
    }

    @Test
    fun aDarkShapeOnALightIconIsTracedToo() {
        val m = IconTrace.mask(icon(inner = 0xFF202020.toInt()) { x, y -> x in 12..28 && y in 14..26 }
            .map { if (it == blue) white else it }.toIntArray(), n, n)
        assertNotNull(m)
        assertEquals(255, m!![20 * n + 20] ushr 24)
    }

    @Test
    fun aDrawingOnABadgeIsTracedNotTheBadge() {
        // White icon, a black badge in the middle, a green bar drawn on the badge (like Re:ANIME's "Re").
        val black = 0xFF080808.toInt(); val green = 0xFFB8F818.toInt()
        val px = icon { _, _ -> false }.mapIndexed { i, c ->
            val x = i % n; val y = i / n
            when {
                c == 0 -> 0
                x in 17..23 && y in 12..28 -> green
                x in 11..29 && y in 9..31 -> black
                else -> white
            }
        }.toIntArray()
        val m = IconTrace.mask(px, n, n)
        assertNotNull(m)
        assertEquals(255, m!![20 * n + 20] ushr 24)          // on the green bar: drawn
        assertEquals(0, m[20 * n + 13] ushr 24)              // on the black badge beside it: not
        assertEquals(0, m[20 * n + 4] ushr 24)               // on the white: not
    }

    @Test
    fun anIconOfOneColourHasNothingToTrace() {
        assertNull(IconTrace.mask(icon { _, _ -> false }, n, n))
    }

    @Test
    fun anIconOfSeveralEqualPartsHasNoBackgroundToTraceOn() {
        // A ring around two halves, each about a third: whichever is "main", the rest is most of the icon.
        val red = 0xFFE53935.toInt(); val green = 0xFF43A047.toInt()
        val px = icon { _, _ -> false }.mapIndexed { i, c ->
            val x = i % n; val y = i / n
            val dx = x - n / 2 + 0.5f; val dy = y - n / 2 + 0.5f
            when {
                c == 0 -> 0
                dx * dx + dy * dy > 16f * 16f -> blue
                x < n / 2 -> red
                else -> green
            }
        }.toIntArray()
        assertNull(IconTrace.mask(px, n, n))
    }

    @Test
    fun aPhotoIsTooBusyToTrace() {
        val r = Random(1)
        assertNull(IconTrace.mask(IntArray(n * n) { 0xFF000000.toInt() or r.nextInt(0xFFFFFF) }, n, n))
    }
}
