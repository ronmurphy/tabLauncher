package dev.tabdesk

import dev.tabdesk.agent.Agent
import dev.tabdesk.agent.AgentPerson
import dev.tabdesk.agent.AgentService
import dev.tabdesk.people.PersonView
import dev.tabdesk.customize.Customize
import dev.tabdesk.helper.AdbKey
import dev.tabdesk.helper.HelperClient

import android.app.SearchManager
import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Insets
import android.graphics.Paint
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.DragEvent
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.SectionIndexer
import android.widget.TextView
import android.view.animation.DecelerateInterpolator
import kotlin.math.min

// ==================================================================== taskbar

class Taskbar(private val act: HomeActivity) : LinearLayout(act) {
    companion object { const val MAX_RECENTS = 5; const val MAX_RUNNING = 12 }

    private val pal = act.pal
    private val scale = Prefs.taskbarDp / 56f
    private fun s(v: Number) = dp(v.toFloat() * scale)

    private val startBtn = FrameLayout(act)
    private val pins = LinearLayout(act)
    private val recentDivider = View(act)
    private val recents = LinearLayout(act)
    private val strip = AppStrip()
    val battery = BatteryView(act, pal.text, pal.accent)
    private val helperIcon = FrameLayout(act)
    private val desktopBtn = FrameLayout(act)
    private val dockBtn = FrameLayout(act)
    /** "<app> is using the tablet" with Stop, while an app lets an agent use it (agent control). */
    private val agentPill = LinearLayout(act)
    private val agentText = TextView(act)
    private val agentBtn = RoomyText(act)
    /** The agent itself, as its Pixel Person, posed by what it's doing (AgentPerson). */
    private val agentPerson = PersonView(act)

    /** Lit while the widget dock is open. */
    fun setDockActive(on: Boolean) {
        dockBtn.background = if (on) android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(pal.ripple),
            rounded(withAlpha(pal.accent, 0x33), dpf(12)), null) else rippleBg(pal.ripple, dpf(12))
    }
    private var dropIndex = -1
    private var draggingKey: String? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Pins, then a divider and recently used apps; recents that don't fit are dropped rather than clipped. */
    private inner class AppStrip : LinearLayout(act) {
        override fun onMeasure(w: Int, h: Int) {
            val item = s(50)
            val room = ((MeasureSpec.getSize(w) - pins.childCount * item - dp(13)) / item).coerceAtLeast(0)
            for (i in 0 until recents.childCount) {
                val v = recents.getChildAt(i)
                val vis = if (i < room) VISIBLE else GONE
                if (v.visibility != vis) v.visibility = vis
            }
            val div = if (room > 0 && recents.childCount > 0 && pins.childCount > 0) VISIBLE else GONE
            if (recentDivider.visibility != div) recentDivider.visibility = div
            super.onMeasure(w, h)
        }
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setWillNotDraw(false)
        background = android.graphics.drawable.ColorDrawable(pal.taskbar)

        startBtn.apply {
            background = rippleBg(pal.ripple, dpf(12))
            contentDescription = "Start"
            addView(ImageView(act).apply { setImageDrawable(Glyph(G.START, pal.accent)) }, flp(s(28), s(28), Gravity.CENTER))
            setOnClickListener { act.toggleStart() }
            onMenu { act.showSettings() }
        }
        addView(startBtn, llp(s(48), s(46)))
        addView(View(act).apply { setBackgroundColor(pal.divider) }, llp(1, s(26)).apply { setMargins(dp(8), 0, dp(6), 0) })

        strip.gravity = Gravity.CENTER_VERTICAL
        pins.gravity = Gravity.CENTER_VERTICAL
        recents.gravity = Gravity.CENTER_VERTICAL
        strip.addView(pins, llp(WRAP, MATCH))
        recentDivider.setBackgroundColor(pal.divider)
        strip.addView(recentDivider, llp(1, s(22)).apply { setMargins(dp(6), 0, dp(6), 0) })
        strip.addView(recents, llp(WRAP, MATCH))
        addView(strip, llp(0, MATCH, 1f))

        // While an app lets an agent use the tablet: the agent as its Pixel Person, who, and Stop (Continue once
        // stopped). The agent can never read or tap the taskbar, so only a person can press it.
        agentPerson.apply {
            visibility = GONE
            setOnClickListener { act.showSettings(Customize.AGENT) }
        }
        addView(agentPerson, llp(WRAP, MATCH).apply { marginEnd = dp(4) })
        agentPill.apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(withAlpha(pal.accent, 0x33), dpf(16))
            setPadding(dp(12), 0, dp(4), 0)
            setOnClickListener { act.showSettings(Customize.AGENT) }
            addView(agentText.apply { label(pal.text, 13f); isSingleLine = true; ellipsize = TextUtils.TruncateAt.END },
                llp(WRAP, WRAP).apply { marginEnd = dp(8) })
            addView(agentBtn.apply {
                label(pal.onAccent, 13f, bold = true); gravity = Gravity.CENTER
                setPadding(dp(12), 0, dp(12), 0)
                background = rounded(pal.accent, dpf(13))
                setOnClickListener { if (Agent.control == Agent.ACTIVE) AgentService.stopFromTabDesk() else Agent.resume() }
            }, llp(WRAP, dp(28)))
            visibility = GONE
        }
        addView(agentPill, llp(WRAP, dp(36)).apply { marginEnd = dp(6) })

        // The widget dock: widgets and Folder Views in a panel at the right, kept off the desktop.
        dockBtn.apply {
            background = rippleBg(pal.ripple, dpf(12))
            contentDescription = "Widgets"
            tooltipText = "Widgets"
            addView(ImageView(act).apply { setImageDrawable(Glyph(G.WIDGETS, pal.textDim)) }, flp(s(20), s(20), Gravity.CENTER))
            setOnClickListener { Previews.hide(); act.dock.toggle() }
        }
        addView(dockBtn, llp(s(38), s(44)).apply { marginEnd = dp(2) })

        battery.setPadding(dp(8), 0, dp(8), 0)
        battery.background = rippleBg(pal.ripple, dpf(12))
        // Tap: Android's own notification / quick-settings panel. Long-press or right-click: battery usage.
        battery.setOnClickListener { act.openShade() }
        battery.onMenu { act.safeStart(Intent(Intent.ACTION_POWER_USAGE_SUMMARY)) }
        addView(battery, llp(WRAP, s(44)))

        val clock = linear(act, true) {
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            setPadding(dp(10), 0, dp(10), 0)
            background = rippleBg(pal.ripple, dpf(12))
            setOnClickListener { act.openCalendar() }
        }
        // WRAP width (not the column's default MATCH) so they re-measure when the text grows, e.g. 7:59 → 8:00,
        // and a little spare room on the right for glyphs that draw past their measured width ("Nov").
        clock.addView(RoomyClock(act).apply {
            format12Hour = "h:mm a"; format24Hour = "HH:mm"
            label(pal.text, 14.5f * scale.coerceAtMost(1.1f), bold = true)
        }, llp(WRAP, WRAP))
        clock.addView(RoomyClock(act).apply {
            format12Hour = "EEE d MMM"; format24Hour = "EEE d MMM"
            label(pal.textDim, 11.5f)
        }, llp(WRAP, WRAP))
        addView(clock, llp(WRAP, s(44)).apply { marginStart = dp(2) })

        // The helper, once set up: lit while it's running, dim when it isn't. Tap: Customize → Helper.
        helperIcon.apply {
            background = rippleBg(pal.ripple, dpf(12))
            addView(ImageView(act), flp(s(20), s(20), Gravity.CENTER))
            setOnClickListener { act.showSettings(Customize.HELPER) }
        }
        addView(helperIcon, llp(s(34), s(44)))

        // Show desktop, at the far end as on other desktops: minimises every window, and brings them back. Only
        // with floating windows and the helper.
        desktopBtn.apply {
            background = rippleBg(pal.ripple, dpf(12))
            contentDescription = "Show desktop"
            tooltipText = "Show desktop"
            addView(ImageView(act).apply { setImageDrawable(Glyph(G.DESKTOP, pal.textDim)) }, flp(s(20), s(20), Gravity.CENTER))
            setOnClickListener { Previews.hide(); Windows.showDesktop(act) }
        }
        addView(desktopBtn, llp(s(34), s(44)))
        bindHelper()
        bindAgent()
    }

    fun bindAgent() {
        val state = Agent.control
        val pkg = Agent.controller
        if (state == Agent.IDLE || pkg == null) { agentPill.visibility = GONE; agentPerson.visibility = GONE; return }
        agentPill.visibility = VISIBLE
        agentBtn.text = if (state == Agent.ACTIVE) "Stop" else "Continue"
        // The agent's own name, as its app sends it, goes over the approved app's: that one is always shown.
        val own = AgentPerson.who?.name?.takeIf { AgentPerson.pkg == pkg }
        agentText.isSingleLine = own == null
        agentText.maxLines = if (own != null) 2 else 1
        agentText.text = if (own == null) Agent.usingText() else android.text.SpannableStringBuilder().apply {
            append(own)
            append("\n")
            val from = length
            append(Agent.usingText())
            setSpan(android.text.style.RelativeSizeSpan(0.85f), from, length, 0)
            setSpan(android.text.style.ForegroundColorSpan(pal.textDim), from, length, 0)
        }
        bindPerson()
    }

    /** The agent's Pixel Person: who it says it is, posed by what it's doing. */
    fun bindPerson() {
        val pkg = Agent.controller
        if (Agent.control == Agent.IDLE || pkg == null) { agentPerson.visibility = GONE; return }
        val app = Agent.label(pkg)
        // Another app's person isn't this one's: draw the approved app's default until its own call begins.
        val mine = AgentPerson.pkg == pkg
        val look = if (mine) AgentPerson.look(act, app) else dev.tabdesk.people.PixelPeople.get(act).defaultLook(pkg, "unknown", app.firstOrNull())
        val pose = if (mine) AgentPerson.pose(Agent.control) else "think"
        // Its moving parts' clock, from the name its default look comes from (DroidACP uses the chat's tab).
        val seed = AgentPerson.who?.name?.takeIf { mine } ?: pkg
        agentPerson.show(look, pose, dev.tabdesk.people.PixelPeople.phaseOf(seed))
        val who = AgentPerson.who?.takeIf { mine }
        val name = who?.name?.let { n -> n + (who.model?.let { " ($it)" } ?: "") + ", through $app" } ?: app
        agentPerson.contentDescription = "$name: " + (if (mine) AgentPerson.doing(Agent.control) else "using the tablet")
        agentPerson.tooltipText = agentPerson.contentDescription
        agentPerson.visibility = VISIBLE
    }

    fun bindHelper() {
        desktopBtn.visibility = if (HelperClient.connected && act.canFloat) VISIBLE else GONE
        if (!AdbKey.exists(act)) { helperIcon.visibility = GONE; return }
        helperIcon.visibility = VISIBLE
        val on = HelperClient.connected
        (helperIcon.getChildAt(0) as ImageView).setImageDrawable(Glyph(G.PULSE, if (on) pal.accent else pal.textDim))
        val label = when {
            on -> "Helper running: the taskbar shows running apps"
            HelperClient.starting -> "Helper starting\u2026"
            else -> "Helper not running" + (HelperClient.problem?.let { " ($it)" } ?: "") + ": the taskbar shows recent apps"
        }
        helperIcon.contentDescription = label
        helperIcon.tooltipText = label
    }

    fun applyInsets(bars: Insets) {
        val h = dp(Prefs.taskbarDp) + bars.bottom
        if (layoutParams.height != h) { layoutParams.height = h; requestLayout() }
        setPadding(dp(6) + bars.left, 0, dp(6) + bars.right, bars.bottom)
    }

    fun setStartActive(on: Boolean) {
        startBtn.background = rippleBg(pal.ripple, dpf(12), if (on) pal.accentSoft else Color.TRANSPARENT)
    }

    fun bindPins() {
        pins.removeAllViews()
        for (key in Prefs.pins) {
            val app = Apps.get(key) ?: continue
            pins.addView(appView(app), llp(s(50), s(48)))
        }
        bindRecents()
    }

    /** After the pins: the apps that are running, when the helper says so; otherwise recently used ones. */
    /** The apps the recent/running part shows, in order, and whether they're running apps (from the helper). */
    private var shownKeys: List<String> = emptyList()
    private var shownRunning = false

    /**
     * The recent or running apps after the pinned ones. [force] rebuilds the buttons (icons or settings changed);
     * otherwise, when the same apps are running, only their marks change, so a press on a button isn't cut short.
     */
    fun bindRecents(force: Boolean = true) {
        val pinned = Prefs.pins.mapNotNull { Apps.get(it) }
        val running = HelperClient.connected
        val list = (if (running) HelperClient.tasks.asSequence().filter { it.running }.mapNotNull { Apps.ofTask(it) }
            else Recents.shown().asSequence().mapNotNull { Apps.firstOf(it) })
            .distinctBy { it.key }
            .filter { a -> pinned.none { if (a.pkg == act.packageName) it.key == a.key else it.pkg == a.pkg } }
            .filter { running || !Prefs.isHidden(it.key) }
            .toList()
        // Running apps keep their places and a new one goes at the end, so buttons don't move under the pointer.
        val ordered = if (running && shownRunning) {
            val byKey = list.associateBy { it.key }
            shownKeys.mapNotNull { byKey[it] } + list.filter { it.key !in shownKeys }
        } else list
        val shown = ordered.take(if (running) MAX_RUNNING else MAX_RECENTS)
        val keys = shown.map { it.key }
        if (force || keys != shownKeys || running != shownRunning) {
            recents.removeAllViews()
            shown.forEach { recents.addView(appView(it, recent = !running), llp(s(50), s(48))) }
            shownKeys = keys; shownRunning = running
            strip.requestLayout()
        }
        markRunning()
    }

    /** A short line under each running app; longer, in the accent colour, for one showing in a window now. */
    private fun markRunning() {
        val tasks = HelperClient.tasks
        for (group in listOf(pins, recents)) for (i in 0 until group.childCount) {
            val f = group.getChildAt(i) as FrameLayout
            val bar = f.findViewWithTag<View>("run") ?: continue
            val app = Apps.get(f.tag as String)
            val mine = tasks.filter { it.running && it.isOf(app) }
            bar.visibility = if (mine.isEmpty()) View.GONE else View.VISIBLE
            // A running app shows its windows' previews under the pointer; its name is on them, so no tooltip.
            f.tooltipText = if (mine.isEmpty()) f.contentDescription else null
            val visible = mine.any { it.visible }
            bar.background = rounded(if (visible) pal.accent else pal.textDim, dpf(1.5f))
            val w = if (visible) s(16) else s(6)
            if (bar.layoutParams.width != w) { bar.layoutParams.width = w; bar.requestLayout() }
        }
    }

    fun refreshDots() {
        for (group in listOf(pins, recents)) for (i in 0 until group.childCount) {
            val f = group.getChildAt(i) as FrameLayout
            val app = Apps.get(f.tag as String) ?: continue
            (f.getChildAt(0) as IconView).dot = Badges.has(app.pkg)
        }
    }

    private fun appView(app: AppInfo, recent: Boolean = false): View {
        val f = FrameLayout(act)
        f.tag = app.key
        f.contentDescription = app.label
        f.tooltipText = app.label   // shown when a mouse pointer rests on it
        f.background = rippleBg(pal.ripple, dpf(12))
        val icon = IconView(act).apply { bitmap = app.icon; dotColor = pal.accent; dotRing = pal.surfaceSolid; dot = Badges.has(app.pkg) }
        f.addView(icon, flp(s(34), s(34), Gravity.CENTER))
        f.addView(View(act).apply { tag = "run"; visibility = View.GONE },
            flp(s(6), dp(3), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = s(1) })
        f.setOnTouchListener(PressHelper(f,
            // With the helper, a running app's button minimises its window or brings it back.
            onTap = { if (!Windows.tap(act, app, f)) { Previews.hide(); act.launch(app, icon) } },
            onMiddle = { act.launchInWindow(app, icon) },
            onHover = { v, on -> Previews.hover(act, app, v, on) },
            onLong = { v, _, _ ->
                Previews.hide()
                act.appMenu(app, v, extra = if (!recent) null else MenuEntry("Remove from taskbar", G.CLOSE) {
                    Recents.remove(app.pkg); bindRecents()
                })
            },
            onDrag = { v, _, _ ->
                act.overlays.dismissAll()
                val size = dp(54)
                val p = DragPayload(DragPayload.TASKBAR, app.key, null, size / 2f, size / 2f, size, size, v)
                if (v.startDragAndDrop(null, BitmapShadow(app.icon, size), p, View.DRAG_FLAG_OPAQUE)) v.alpha = 0.25f
            }))
        return f
    }

    // ---------------------------------------------------------- drop: pin or reorder

    override fun onDragEvent(e: DragEvent): Boolean {
        val p = e.localState as? DragPayload ?: return false
        val key = p.appKey ?: return false
        when (e.action) {
            DragEvent.ACTION_DRAG_STARTED -> { draggingKey = key; return true }
            DragEvent.ACTION_DRAG_ENTERED, DragEvent.ACTION_DRAG_LOCATION -> { dropIndex = indexAt(e.x); invalidate() }
            DragEvent.ACTION_DRAG_EXITED -> { dropIndex = -1; invalidate() }
            DragEvent.ACTION_DROP -> {
                val i = indexAt(e.x)
                dropIndex = -1; invalidate()
                act.pinAt(key, i)
                return true
            }
            DragEvent.ACTION_DRAG_ENDED -> { dropIndex = -1; draggingKey = null; invalidate() }
        }
        return true
    }

    /** Pins other than the one being dragged, in order. */
    private fun others(): List<View> = (0 until pins.childCount).map { pins.getChildAt(it) }.filter { it.tag != draggingKey }

    private fun indexAt(x: Float): Int {
        val px = x - strip.left - pins.left
        return others().count { it.left + it.width / 2f < px }
    }

    override fun dispatchDraw(c: Canvas) {
        super.dispatchDraw(c)
        paint.color = pal.divider
        c.drawRect(0f, 0f, width.toFloat(), 1f, paint)
        if (dropIndex < 0) return
        val o = others()
        val x = strip.left + pins.left + when {
            o.isEmpty() -> dp(4)
            dropIndex < o.size -> o[dropIndex].left
            else -> o.last().right
        }.toFloat()
        val h = dp(Prefs.taskbarDp)
        paint.color = pal.accent
        c.drawRoundRect(x - dpf(1.5f), h * 0.22f, x + dpf(1.5f), h * 0.78f, dpf(2), dpf(2), paint)
    }
}

// ==================================================================== start menu

/**
 * Equal-width cells in as few, evenly filled rows as fit, centred. Cells aim for at least [minCell]
 * wide (and grow up to 2× that to fill a row); rather than start a third row they shrink down to
 * [tightCell], so a full A–Z plus 0–9 still sits on two lines.
 */
private class EvenGrid(ctx: android.content.Context, private val minCell: Int, private val tightCell: Int, private val cellH: Int) : ViewGroup(ctx) {
    private var per = 1
    private var cellW = 0
    private var left = 0

    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws)
        val n = childCount
        if (n == 0) { setMeasuredDimension(w, 0); return }
        val inner = w - paddingLeft - paddingRight
        val maxPer = maxOf(1, inner / minCell)
        var lines = (n + maxPer - 1) / maxPer
        if (lines > 2 && (n + 1) / 2 <= inner / tightCell) lines = 2
        per = (n + lines - 1) / lines
        cellW = minOf(inner / per, minCell * 2)
        left = paddingLeft + (inner - per * cellW) / 2
        for (i in 0 until n) getChildAt(i).measure(
            MeasureSpec.makeMeasureSpec(cellW, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(cellH, MeasureSpec.EXACTLY))
        setMeasuredDimension(w, paddingTop + paddingBottom + lines * cellH)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val x = left + (i % per) * cellW
            val y = paddingTop + (i / per) * cellH
            getChildAt(i).layout(x, y, x + cellW, y + cellH)
        }
    }
}

class StartMenu(private val act: HomeActivity) : LinearLayout(act) {
    private val pal = act.pal
    val search = EditText(act)
    private val clear = ImageView(act)
    private val list = ListView(act)
    private val adapter = Adapter()
    var isOpen = false; private set
    /** "TabDesk x.y.z is available", when the daily check found a new version. */
    private val updateRow = TextView(act)

    private sealed class Row {
        class H(val letter: String) : Row()
        class A(val app: AppInfo, val added: Boolean = false) : Row()
        class Web(val q: String) : Row()
        class Calc(val result: String) : Row()
        class Url(val address: String) : Row()
        /** "pwa:site": make the site an app, in TabDesk Web Apps. */
        class Pwa(val address: String) : Row()
    }

    /** A–Z bar: one button per first character the visible apps actually start with. */
    private val letters = EvenGrid(act, dp(30), dp(20), dp(32))
    /** Character picked in the bar (list shows only those apps), or null for the full list. */
    private var letter: String? = null

    private var rows: List<Row> = emptyList()
    private var sections: Array<Any> = emptyArray()
    private var sectionPos = IntArray(0)

    init {
        orientation = VERTICAL
        isClickable = true
        elevation = dpf(18)
        background = rounded(pal.surface, dpf(22), 1, pal.divider)
        clipToOutline = true
        setPadding(dp(12), dp(14), dp(12), dp(6))

        // search field
        val box = linear(act, false) {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(pal.field, dpf(16))
            setPadding(dp(14), 0, dp(6), 0)
        }
        box.addView(ImageView(act).apply { setImageDrawable(Glyph(G.SEARCH, pal.textDim)) }, llp(dp(20), dp(20)))
        search.apply {
            hint = "Search apps"; background = null
            setTextColor(pal.text); setHintTextColor(pal.textDim); textSize = 15.5f; typeface = Fonts.regular
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setPadding(dp(10), 0, dp(4), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { if (!s.isNullOrEmpty()) letter = null; refresh() }
            })
            setOnEditorActionListener { _, _, _ -> launchFirst(); true }
        }
        box.addView(search, llp(0, dp(46), 1f))
        clear.apply {
            setImageDrawable(Glyph(G.CLOSE, pal.textDim)); setPadding(dp(8), dp(8), dp(8), dp(8))
            background = rippleBg(pal.ripple, dpf(16)); visibility = GONE; contentDescription = "Clear"
            setOnClickListener { search.setText("") }
        }
        box.addView(clear, llp(dp(34), dp(34)))
        addView(box, llp(MATCH, WRAP))
        addView(letters, llp(MATCH, WRAP).apply { topMargin = dp(8) })

        // app list
        list.apply {
            divider = null; dividerHeight = 0
            selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_IF_CONTENT_SCROLLS
            clipToPadding = false
            setPadding(0, dp(8), 0, dp(8))
            adapter = this@StartMenu.adapter
            isFastScrollEnabled = true
        }
        addView(list, llp(MATCH, 0, 1f))

        updateRow.label(pal.text, 13f, bold = true).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(14), 0)
            background = rippleBg(pal.ripple, dpf(12), pal.accentSoft); visibility = GONE
            setOnClickListener { act.showSettings(Customize.ABOUT) }
        }
        addView(updateRow, llp(MATCH, dp(40)).apply { setMargins(dp(4), dp(4), dp(4), dp(8)) })

        // footer
        addView(View(act).apply { setBackgroundColor(pal.divider) }, llp(MATCH, 1))
        val footer = linear(act, false) { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, 0) }
        footer.addView(footerButton(G.WIDGETS, "Widgets") { act.closeStart(false); act.widgets.showPicker(null) }, llp(0, dp(56), 1f))
        footer.addView(footerButton(G.IMAGE, "Wallpaper") { act.closeStart(false); act.pickWallpaper() }, llp(0, dp(56), 1f))
        footer.addView(footerButton(G.SLIDERS, "Customize") { act.closeStart(false); act.showSettings() }, llp(0, dp(56), 1f))
        footer.addView(footerButton(G.GEAR, "Settings") { act.closeStart(false); act.safeStart(Intent(android.provider.Settings.ACTION_SETTINGS)) }, llp(0, dp(56), 1f))
        addView(footer, llp(MATCH, WRAP))
    }

    private fun footerButton(glyph: Int, text: String, onClick: () -> Unit) = linear(act, true) {
        gravity = Gravity.CENTER
        background = rippleBg(pal.ripple, dpf(14))
        addView(ImageView(act).apply { setImageDrawable(Glyph(glyph, pal.text)) }, llp(dp(21), dp(21)))
        addView(TextView(act).label(pal.textDim, 11.5f).apply { this.text = text; setPadding(0, dp(4), 0, 0) }, llp(WRAP, WRAP))
        setOnClickListener { onClick() }
    }

    fun position(screenW: Int, screenH: Int, bars: Insets, ime: Int) {
        val lp = layoutParams as FrameLayout.LayoutParams
        val bottom = maxOf(dp(Prefs.taskbarDp) + bars.bottom, ime) + dp(8)
        lp.gravity = Gravity.BOTTOM or Gravity.START
        lp.width = min(dp(420), screenW - dp(16) - bars.left - bars.right)
        lp.height = min(dp(680), screenH - bars.top - bottom - dp(8))
        lp.leftMargin = dp(8) + bars.left
        lp.bottomMargin = bottom
        layoutParams = lp
    }

    fun open() {
        isOpen = true
        letter = null
        val update = Updates.available
        updateRow.visibility = if (update != null) VISIBLE else GONE
        if (update != null) updateRow.text = "TabDesk ${update.version} is available · Update"
        search.setText("")
        refresh()
        list.setSelection(0)
        animate().cancel()
        visibility = VISIBLE
        alpha = 0f; translationY = dpf(28)
        animate().alpha(1f).translationY(0f).setDuration(200).setInterpolator(DecelerateInterpolator(2.2f)).start()
    }

    /** Fades out; [done] runs when hidden. */
    fun close(animate: Boolean, done: () -> Unit) {
        isOpen = false
        search.clearFocus()
        animate().cancel()
        if (animate) animate().alpha(0f).translationY(dpf(18)).setDuration(130).withEndAction(done).start()
        else { alpha = 0f; done() }
    }

    // ---------------------------------------------------------- content

    fun refresh() {
        val q = search.text.toString().trim().lowercase()
        clear.visibility = if (q.isEmpty()) GONE else VISIBLE
        val out = ArrayList<Row>()
        letters.visibility = if (q.isEmpty()) VISIBLE else GONE
        val all = Apps.visible()
        if (q.isEmpty()) bindLetters(all)
        val pick = letter
        if (q.isEmpty() && pick != null) {
            all.filter { sectionOf(it.label) == pick }.forEach { out += Row.A(it) }
            sections = emptyArray(); sectionPos = IntArray(0)
        } else if (q.isEmpty()) {
            val since = System.currentTimeMillis() - 14L * 24 * 3600_000
            val removed = Prefs.removedAdded
            val fresh = Apps.visible().filter { !it.system && it.installed > since && it.key !in removed }.sortedByDescending { it.installed }.take(3)
            if (fresh.isNotEmpty()) { out += Row.H("Recently added"); fresh.forEach { out += Row.A(it, added = true) } }
            val secs = ArrayList<Any>(); val pos = ArrayList<Int>()
            var last = ""
            for (app in all) {
                val l = sectionOf(app.label)
                if (l != last) { secs += l; pos += out.size; out += Row.H(l); last = l }
                out += Row.A(app)
            }
            sections = secs.toTypedArray(); sectionPos = pos.toIntArray()
        } else {
            val raw = search.text.toString().trim()
            val web = WebAddress.query(raw)
            val pwa = WebApps.query(raw)
            if (pwa != null) {
                // "pwa:site.com" fills in TabDesk Web Apps, which opens it in Chrome to install.
                out += if (WebAddress.looksLike(pwa)) Row.Pwa(pwa)
                    else Row.H("Type a website after pwa:   e.g. pwa:facebook.com")
            } else if (web != null) {
                // "web:site.com" opens the site; "web:anything else" searches for it.
                out += when {
                    web.isEmpty() -> Row.H("Type a website after web:   e.g. web:wikipedia.org")
                    WebAddress.looksLike(web) -> Row.Url(web)
                    else -> Row.Web(web)
                }
            } else {
                Calc.answer(raw)?.let { out += Row.Calc(it) }
                out += Apps.visible().mapNotNull { a -> score(a.label.lowercase(), q).takeIf { it >= 0 }?.let { it to a } }
                    .sortedBy { it.first }.map { Row.A(it.second) }
                out += Row.Web(raw)
            }
            sections = emptyArray(); sectionPos = IntArray(0)
        }
        rows = out
        adapter.notifyDataSetChanged()
    }

    private fun sectionOf(label: String): String {
        val c = label.firstOrNull()?.uppercaseChar() ?: '#'
        return if (c.isLetterOrDigit()) c.toString() else "#"
    }

    /** Rebuild the A–Z bar from the apps' first characters (digits first, then letters, "#" last). */
    private fun bindLetters(apps: List<AppInfo>) {
        val keys = apps.map { sectionOf(it.label) }.distinct()
            .sortedWith(compareBy<String>({ it == "#" }, { !it[0].isDigit() }, { it }))
        if (letter != null && letter !in keys) letter = null
        letters.removeAllViews()
        for (k in keys) {
            val on = k == letter
            letters.addView(TextView(act).label(if (on) pal.onAccent else pal.text, 13.5f, bold = true).apply {
                text = k; gravity = Gravity.CENTER
                background = if (on) rounded(pal.accent, dpf(9)) else rippleBg(pal.ripple, dpf(9))
                contentDescription = if (k == "#") "Apps starting with a symbol" else "Apps starting with $k"
                setOnClickListener {
                    letter = if (letter == k) null else k
                    refresh(); list.setSelection(0)
                }
            })
        }
    }

    /** Back with a letter picked: show the full list again. */
    fun clearLetter(): Boolean {
        if (letter == null) return false
        letter = null; refresh(); list.setSelection(0)
        return true
    }

    private fun score(label: String, q: String): Int {
        if (label.startsWith(q)) return 0
        val words = label.split(' ', '-', '.', '_').filter { it.isNotEmpty() }
        if (words.any { it.startsWith(q) }) return 1
        if (label.contains(q)) return 2
        if (q.length >= 2 && words.joinToString("") { it.take(1) }.startsWith(q)) return 3
        return -1
    }

    private fun launchFirst() {
        rows.firstOrNull { it !is Row.H }?.let { activate(it, null) }
    }

    /** Tap (or Enter on the top row). */
    private fun activate(r: Row, icon: View?) {
        when (r) {
            is Row.A -> act.launch(r.app, icon)
            is Row.Web -> webSearch(r.q)
            is Row.Url -> openUrl(r.address)
            is Row.Pwa -> makeApp(r.address)
            is Row.Calc -> copy(r.result)
            else -> {}
        }
    }

    private fun openUrl(address: String) {
        act.safeStart(Intent(Intent.ACTION_VIEW, Uri.parse(WebAddress.normalize(address))).addCategory(Intent.CATEGORY_BROWSABLE))
        act.closeStart(false)
    }

    private fun makeApp(address: String) {
        act.safeStart(Intent(act, WebAppsActivity::class.java).putExtra(WebAppsActivity.EXTRA_ADDRESS, address))
        act.closeStart(false)
    }

    private fun copy(text: String) {
        act.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Result", text))
        act.toast("Copied $text")
    }

    private fun webSearch(q: String) {
        act.safeStart(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q))
        act.closeStart(false)
    }

    private class Holder(val icon: IconView, val label: TextView) { var row: Row? = null }

    private inner class Adapter : BaseAdapter(), SectionIndexer {
        override fun getCount() = rows.size
        override fun getItem(p: Int) = rows[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(p: Int) = if (rows[p] is Row.H) 0 else 1
        override fun isEnabled(p: Int) = false
        override fun areAllItemsEnabled() = false

        override fun getView(p: Int, convert: View?, parent: ViewGroup): View {
            val row = rows[p]
            if (row is Row.H) {
                val tv = (convert as? TextView) ?: TextView(act).label(pal.accent, 12.5f, bold = true).apply {
                    setPadding(dp(14), dp(10), dp(14), dp(2))
                    layoutParams = AbsListView.LayoutParams(MATCH, WRAP)
                }
                tv.text = row.letter
                return tv
            }
            val v = convert ?: appRow()
            val h = v.tag as Holder
            h.row = row
            when (row) {
                is Row.A -> {
                    h.icon.bitmap = row.app.icon; h.icon.drawable = null; h.icon.dot = Badges.has(row.app.pkg)
                    h.label.text = row.app.label
                }
                is Row.Web -> {
                    h.icon.bitmap = null; h.icon.drawable = Glyph(G.GLOBE, pal.accent); h.icon.dot = false
                    h.label.text = "Search the web for “${row.q}”"
                }
                is Row.Url -> {
                    h.icon.bitmap = null; h.icon.drawable = Glyph(G.GLOBE, pal.accent); h.icon.dot = false
                    h.label.text = "Open ${row.address}"
                }
                is Row.Pwa -> {
                    h.icon.bitmap = null; h.icon.drawable = Glyph(G.GLOBE, pal.accent); h.icon.dot = false
                    h.label.text = "Make ${row.address} an app"
                }
                is Row.Calc -> {
                    h.icon.bitmap = null; h.icon.drawable = Glyph(G.EQUALS, pal.accent); h.icon.dot = false
                    h.label.text = "= ${row.result}   ·  tap to copy"
                }
                else -> {}
            }
            return v
        }

        override fun getSections(): Array<Any> = this@StartMenu.sections
        override fun getPositionForSection(s: Int) = sectionPos.getOrElse(s) { 0 }
        override fun getSectionForPosition(p: Int): Int {
            var s = 0
            for (i in sectionPos.indices) if (sectionPos[i] <= p) s = i else break
            return s
        }
    }

    private fun appRow(): View {
        val row = linear(act, false) {
            gravity = Gravity.CENTER_VERTICAL
            background = rippleBg(pal.ripple, dpf(12))
            setPadding(dp(10), 0, dp(10), 0)
            layoutParams = AbsListView.LayoutParams(MATCH, dp(50))
        }
        val icon = IconView(act).apply { dotColor = pal.accent; dotRing = pal.surfaceSolid }
        row.addView(icon, llp(dp(34), dp(34)))
        val label = TextView(act).label(pal.text, 15f).apply {
            isSingleLine = true; ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(14), 0, 0, 0)
        }
        row.addView(label, llp(0, WRAP, 1f))
        val h = Holder(icon, label)
        row.tag = h
        row.setOnTouchListener(PressHelper(row,
            onTap = { h.row?.let { activate(it, icon) } },
            onMiddle = { h.row?.let { r -> if (r is Row.A) act.launchInWindow(r.app, icon) else activate(r, icon) } },
            onLong = { v, _, _ ->
                (h.row as? Row.A)?.let { r ->
                    act.appMenu(r.app, v, inStart = true, extra = if (!r.added) null else MenuEntry("Remove from Recently added", G.CLOSE) {
                        Prefs.removedAdded += r.app.key; this@StartMenu.refresh()
                    })
                }
            },
            onDrag = { v, _, _ ->
                val app = (h.row as? Row.A)?.app ?: return@PressHelper
                act.overlays.dismissAll()
                val size = dp(58)
                val p = DragPayload(DragPayload.MENU, app.key, null, size / 2f, size / 2f, size, size, null)
                if (v.startDragAndDrop(null, BitmapShadow(app.icon, size), p, View.DRAG_FLAG_OPAQUE)) act.hideStartForDrag()
            }))
        return row
    }
}
