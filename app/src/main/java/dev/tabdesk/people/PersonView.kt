package dev.tabdesk.people

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.View

/**
 * One Pixel Person on its agent's bar, as DroidACP draws them: a whole number of screen pixels per sprite pixel, the
 * largest that fits the view's height, with no smoothing.
 *
 * It moves a little, as in DroidACP (thinking dots, a rising Zzz, a blink): each moment is worked out from the clock
 * ([PixelPeople.moment]), so a clock that jumps settles at once. The clock only runs while the person is on screen
 * and moves, and never with Android's "Remove animations" on; then it's drawn still.
 *
 * With [fit] (the desktop's Pixel Person item), it fills the size it's given instead, centred, as large as fits both
 * ways.
 */
class PersonView(ctx: Context, private val fit: Boolean = false) : View(ctx) {
    private var sprite: Bitmap? = null
    private var bar: Bitmap? = null
    private var key = ""
    private var look: Look? = null
    private var pose = ""
    private var phase = 0L
    private var moment: Moment? = null
    /** The drawings of this look and pose so far, by moment: an animation shows the same few again and again. */
    private val drawings = HashMap<Moment, Bitmap>()
    /** On screen, as Android last said ([onVisibilityAggregated]). */
    private var onScreen = false
    private val paint = Paint().apply { isFilterBitmap = false; isAntiAlias = false; isDither = false }
    private val dst = Rect()
    private val tick = Runnable { step() }

    /**
     * Draws [look] in [pose], its clock [phase] ms ahead ([PixelPeople.phaseOf]), with its agent's bar under it unless
     * not [withBar]; nothing changes if none did.
     */
    fun show(look: Look, pose: String, phase: Long, withBar: Boolean = true) {
        val k = "$look $pose $phase $withBar"
        if (k == key) return
        key = k
        this.look = look; this.pose = pose; this.phase = phase
        drawings.clear()
        moment = null
        bar = if (withBar) PixelPeople.get(context).bar(look.agent).toBitmap() else null
        step()
    }

    /** Draws the moment it is now, and when it moves, comes back when the picture next changes. */
    private fun step() {
        removeCallbacks(tick)
        val l = look ?: return
        val people = PixelPeople.get(context)
        val now = System.currentTimeMillis()
        val moving = onScreen && ValueAnimator.areAnimatorsEnabled()
        val m = if (moving) people.moment(pose, now, phase) else Moment.STILL
        if (m != moment) {
            moment = m
            sprite = drawings.getOrPut(m) { people.render(pose, l, m).toBitmap() }
            invalidate()
        }
        if (moving) people.nextChange(pose, now, phase)?.let { postDelayed(tick, (it - now).coerceIn(1, 1000)) }
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible == onScreen) return
        onScreen = isVisible
        step()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        onScreen = false
        step()
    }

    private fun Sprite.toBitmap() = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)

    /** Sprite pixels from the top of the person to the bottom of its bar. */
    private val rows = PixelPeople.SIZE + PixelPeople.BAR_HEIGHT

    /** Without a bar, a fitted person (or the room) is centred on its own height. */
    private val tall get() = if (fit && bar == null) PixelPeople.SIZE else rows

    private fun unit(w: Int, h: Int) = (if (fit) minOf(h / tall, w / PixelPeople.SIZE) else h / rows).coerceAtLeast(1)

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val h = MeasureSpec.getSize(heightSpec)
        if (fit) setMeasuredDimension(MeasureSpec.getSize(widthSpec), h)
        else setMeasuredDimension(unit(0, h) * PixelPeople.SIZE, h)
    }

    override fun onDraw(canvas: Canvas) {
        val s = sprite ?: return
        val u = unit(width, height)
        val top = (height - tall * u) / 2
        val left0 = if (fit) (width - PixelPeople.SIZE * u) / 2 else 0
        dst.set(left0, top, left0 + PixelPeople.SIZE * u, top + PixelPeople.SIZE * u)
        canvas.drawBitmap(s, null, dst, paint)
        val b = bar ?: return
        val left = left0 + (PixelPeople.SIZE - PixelPeople.BAR_WIDTH) / 2 * u
        dst.set(left, dst.bottom, left + PixelPeople.BAR_WIDTH * u, dst.bottom + PixelPeople.BAR_HEIGHT * u)
        canvas.drawBitmap(b, null, dst, paint)
    }
}
