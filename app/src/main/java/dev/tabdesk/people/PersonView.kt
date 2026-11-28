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
 */
class PersonView(ctx: Context) : View(ctx) {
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

    /** Draws [look] in [pose], its clock [phase] ms ahead ([PixelPeople.phaseOf]); nothing changes if none did. */
    fun show(look: Look, pose: String, phase: Long) {
        val k = "$look $pose $phase"
        if (k == key) return
        key = k
        this.look = look; this.pose = pose; this.phase = phase
        drawings.clear()
        moment = null
        bar = PixelPeople.get(context).bar(look.agent).toBitmap()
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

    private fun unit(h: Int) = (h / rows).coerceAtLeast(1)

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val h = MeasureSpec.getSize(heightSpec)
        setMeasuredDimension(unit(h) * PixelPeople.SIZE, h)
    }

    override fun onDraw(canvas: Canvas) {
        val s = sprite ?: return
        val u = unit(height)
        val top = (height - rows * u) / 2
        dst.set(0, top, PixelPeople.SIZE * u, top + PixelPeople.SIZE * u)
        canvas.drawBitmap(s, null, dst, paint)
        val b = bar ?: return
        val left = (PixelPeople.SIZE - PixelPeople.BAR_WIDTH) / 2 * u
        dst.set(left, dst.bottom, left + PixelPeople.BAR_WIDTH * u, dst.bottom + PixelPeople.BAR_HEIGHT * u)
        canvas.drawBitmap(b, null, dst, paint)
    }
}
