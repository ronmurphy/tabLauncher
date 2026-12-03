package dev.tabdesk.icons

import kotlin.math.abs

/**
 * The shape inside a full-colour icon, for drawing it in an icon style: Facebook's white "f" on its blue disc. Used
 * for web apps, which have no one-colour version of their icon to trace, and whose names say little (Facebook isn't
 * a chat app).
 *
 * The icon's main colour (the most of it) is taken as its background; everything else in it is the shape. When that
 * shape is itself mostly one colour with a second drawn on it (a badge: Re:ANIME's green "Re" on a black brush
 * stroke), the drawing is the shape, since the badge's outline alone would be a blob.
 */
object IconTrace {
    /** How far from a colour (summed over red, green and blue) a pixel starts to count as another, and fully does. */
    private const val NEAR = 60
    private const val FAR = 150

    /**
     * [px] (ARGB, [w] × [h]) as a mask: white, as opaque as the pixel is part of the shape. Null when there's nothing
     * clear to trace: a photo or a many-colour logo, an icon of one colour, or a "shape" that is most of the icon
     * (a few colours in about equal parts, none of them a background).
     */
    fun mask(px: IntArray, w: Int, h: Int): IntArray? {
        require(px.size == w * h)
        val counts = HashMap<Int, Int>()
        var opaque = 0
        for (c in px) if (c ushr 24 > 200) { opaque++; counts.merge(bucket(c), 1, Int::plus) }
        if (opaque < 64) return null
        // A logo of a colour or two (and their blended edges) is mostly a few colours; a photo spreads over many.
        if (counts.values.sortedDescending().take(3).sum() < opaque * 0.75f) return null
        val main = centre(counts.maxByOrNull { it.value }!!.key)
        val out = IntArray(px.size)
        var inside = 0
        for (i in px.indices) {
            val c = px[i]
            val a = c ushr 24
            if (a == 0) continue
            val v = soft(dist(c, main)) * a / 255
            if (v > 127) inside++
            out[i] = (v shl 24) or 0xFFFFFF
        }
        if (inside < opaque * 0.03f || inside > opaque * 0.6f) return null
        return drawingOnBadge(px, out, inside) ?: out
    }

    /**
     * Inside [shape] ([inside] pixels of it), a colour covering most of it (a badge) with a second colour on it, a
     * fair part of it: that second colour's drawing as a mask. Null when the shape is one thing (Facebook's "f").
     */
    private fun drawingOnBadge(px: IntArray, shape: IntArray, inside: Int): IntArray? {
        val counts = HashMap<Int, Int>()
        for (i in px.indices) if (shape[i] ushr 24 > 127) counts.merge(bucket(px[i]), 1, Int::plus)
        val badge = centre(counts.maxByOrNull { it.value }?.key ?: return null)
        var onBadge = 0
        var others = 0
        val rest = HashMap<Int, Int>()
        for (i in px.indices) if (shape[i] ushr 24 > 127) {
            if (dist(px[i], badge) < FAR) onBadge++ else { others++; rest.merge(bucket(px[i]), 1, Int::plus) }
        }
        if (onBadge < inside * 0.45f || others < inside * 0.12f) return null
        val drawing = centre(rest.maxByOrNull { it.value }!!.key)
        val out = IntArray(px.size)
        for (i in px.indices) {
            val c = px[i]
            val a = c ushr 24
            if (a == 0) continue
            out[i] = ((255 - soft(dist(c, drawing))) * a / 255 shl 24) or 0xFFFFFF
        }
        return out
    }

    /** A colour to 4 bits a channel, so near shades count as one. */
    private fun bucket(c: Int) = (((c shr 20) and 0xF) shl 8) or (((c shr 12) and 0xF) shl 4) or ((c shr 4) and 0xF)

    /** A [bucket]'s middle colour, as red, green and blue. */
    private fun centre(k: Int) = intArrayOf(((k shr 8) and 0xF) * 16 + 8, ((k shr 4) and 0xF) * 16 + 8, (k and 0xF) * 16 + 8)

    private fun dist(c: Int, to: IntArray) =
        abs(((c shr 16) and 255) - to[0]) + abs(((c shr 8) and 255) - to[1]) + abs((c and 255) - to[2])

    /** 0 near a colour, 255 far from it, blended between. */
    private fun soft(d: Int) = ((d - NEAR) * 255 / (FAR - NEAR)).coerceIn(0, 255)
}
