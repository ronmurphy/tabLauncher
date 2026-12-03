package dev.tabdesk.icons

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.tabdesk.*

/**
 * Which icon a new web app gets, asked once when it appears: drawn in the icon style (the shape in the site's icon,
 * traced), or the site's own icon, as two cards to pick from. Asked on the desktop as soon as it's in sight, and
 * asked again if it closed unanswered (TabDesk went out of sight); Web Apps' Change icon offers the same cards later.
 */
object WebAppIcon {
    private val main = Handler(Looper.getMainLooper())
    /** New web apps not asked about yet, by app key. */
    private val pending = LinkedHashSet<String>()
    private var asking = false

    /** A web app was just made ([Apps] noticed it). */
    fun added(key: String) { pending += key }

    /** Whether the icon style draws apps its own way: otherwise both cards would show the same icon. */
    private fun styled() = !(Icons.spec.style == Icons.ORIGINAL && Icons.spec.pack == null && Icons.spec.effect == IconEffects.NONE)

    /** Asks about the next new web app, if any; [act] is the desktop, in sight. */
    fun askPending(act: HomeActivity) {
        if (asking) return
        while (true) {
            val key = pending.firstOrNull() ?: return
            pending.remove(key)
            val app = Apps.get(key) ?: continue
            if (Prefs.iconOf(key) != null || !styled()) continue
            asking = true
            Apps.previewChoices(app, listOf(null, Icons.OWN)) { b ->
                if (act.isDestroyed) asking = false else show(act, app, b[0], b[1], isNew = true)
            }
            return
        }
    }

    /** The same two cards for a web app already there (Web Apps' Change icon), its current icon picked. */
    fun choose(act: TabActivity, app: AppInfo) {
        Apps.previewChoices(app, listOf(null, Icons.OWN)) { b -> if (!act.isDestroyed) show(act, app, b[0], b[1], isNew = false) }
    }

    private fun show(act: TabActivity, app: AppInfo, styledIcon: Bitmap?, ownIcon: Bitmap?, isNew: Boolean) = with(act) {
        val card = overlays.dialogCard(dp(470), null)
        if (isNew) card.addView(TextView(this).label(pal.textDim, 13f).apply { text = "${app.label} is ready" })
        card.addView(TextView(this).label(pal.text, 19f, bold = true).apply {
            text = if (isNew) "Which icon for ${app.label}?" else "Icon for ${app.label}"
        }, llp(MATCH, WRAP).apply { topMargin = dp(2); bottomMargin = dp(14) })

        var own = Prefs.iconOf(app.key) == Icons.OWN
        var answered = false
        val cards = ArrayList<Pair<LinearLayout, ImageView>>()
        fun mark() = cards.forEachIndexed { i, (c, tick) ->
            val on = (i == 1) == own
            c.background = rounded(pal.field, dpf(16), dp(if (on) 2 else 1), if (on) pal.accent else pal.divider)
            c.isSelected = on
            tick.visibility = if (on) android.view.View.VISIBLE else android.view.View.INVISIBLE
        }
        /** One choice: the icon large, then as it looks on the taskbar, and what it is. */
        fun choice(icon: Bitmap?, title: String, sub: String, isOwn: Boolean) = linear(this, true) {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(12), dp(12), dp(12), dp(14))
            contentDescription = "$title, $sub"
            val top = FrameLayout(context)
            top.addView(IconView(context).apply { bitmap = icon }, flp(dp(76), dp(76), Gravity.CENTER))
            val tick = ImageView(context).apply {
                setImageDrawable(Glyph(G.CHECK, pal.onAccent))
                background = rounded(pal.accent, dpf(12))
                setPadding(dp(4), dp(4), dp(4), dp(4))
            }
            top.addView(tick, flp(dp(24), dp(24), Gravity.TOP or Gravity.END))
            addView(top, llp(MATCH, dp(84)))
            val strip = FrameLayout(context).apply { background = rounded(pal.taskbar, dpf(10)) }
            strip.addView(IconView(context).apply { bitmap = icon }, flp(dp(30), dp(30), Gravity.CENTER))
            addView(strip, llp(MATCH, dp(42)).apply { topMargin = dp(10) })
            addView(TextView(context).label(pal.text, 15f, bold = true).apply { text = title; gravity = Gravity.CENTER },
                llp(MATCH, WRAP).apply { topMargin = dp(10) })
            addView(TextView(context).label(pal.textDim, 12.5f).apply { text = sub; gravity = Gravity.CENTER }, llp(MATCH, WRAP))
            setOnClickListener { own = isOwn; mark() }
            cards += this to tick
        }
        val row = linear(this, false) {}
        row.addView(choice(styledIcon, "In your style", "drawn like your other icons", false), llp(0, WRAP, 1f))
        row.addView(choice(ownIcon, "Its own icon", "as the site made it", true),
            llp(0, WRAP, 1f).apply { marginStart = dp(12) })
        card.addView(row, llp(MATCH, WRAP))
        mark()

        lateinit var layer: Overlays.Layer
        val buttons = linear(this, false) { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        buttons.addView(overlays.button(if (isNew) "Change later" else "Cancel", false) {
            answered = true; overlays.dismiss(layer)
        }, llp(WRAP, dp(40)))
        buttons.addView(overlays.button("Done", true) {
            answered = true
            val v = if (own) Icons.OWN else null
            if (Prefs.iconOf(app.key) != v) { Prefs.setIcon(app.key, v); Apps.rerender(app.key) }
            overlays.dismiss(layer)
        }, llp(WRAP, dp(40)).apply { marginStart = dp(8) })
        card.addView(buttons, llp(MATCH, WRAP).apply { topMargin = dp(16) })
        // Only its buttons answer it: a tap beside it (a screenshot gesture, say) leaves it open.
        layer = overlays.show(card, dim = true, modal = true, onDismiss = closed@{
            if (!isNew) return@closed
            asking = false
            // Closed unanswered (TabDesk went out of sight, or Back): asked again when the desktop is back.
            if (!answered) { val rest = pending.toList(); pending.clear(); pending += app.key; pending += rest }
            else main.post { (this as? HomeActivity)?.let { if (!isDestroyed) askPending(it) } }
        })
    }
}
