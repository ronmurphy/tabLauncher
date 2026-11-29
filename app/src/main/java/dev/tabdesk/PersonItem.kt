package dev.tabdesk

import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import dev.tabdesk.people.Look
import dev.tabdesk.people.PeopleLink
import dev.tabdesk.people.PeopleShown
import dev.tabdesk.people.PeopleState
import dev.tabdesk.people.PersonView
import dev.tabdesk.people.PixelPeople

/**
 * The desktop's Pixel Person: the chat that's open in DroidACP, big, in its own look and pose, moving in step with the
 * person DroidACP draws (docs/people-link.md, Part 3). Under it: the chat and the agent, and what it's doing, each with
 * its switch in the item's menu ([item]'s opts). A tap opens DroidACP.
 */
class PersonItem(
    private val act: HomeActivity,
    val item: DesktopItem,
    onLong: (View) -> Unit,
    onDrag: (View, Float, Float) -> Unit,
) : LinearLayout(act) {
    companion object {
        /** In [DesktopItem.opts]: the switches are on unless these are set, so a new item shows both. */
        const val HIDE_NAME = 1
        const val HIDE_DOING = 2
        const val LABEL = "Pixel Person"
    }

    private val person = PersonView(act, fit = true)
    private val name = line(13f, bold = true)
    private val doing = line(12.5f)
    private val detail = line(11f, dim = true)

    val showName get() = item.opts and HIDE_NAME == 0
    val showDoing get() = item.opts and HIDE_DOING == 0

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val pal = act.pal
        background = rounded(withAlpha(pal.surfaceSolid, 0xE6), dpf(18), 1, pal.divider)
        elevation = dpf(4)
        setPadding(dp(8), dp(8), dp(8), dp(8))
        addView(person, llp(MATCH, 0, 1f))
        addView(name, llp(MATCH, WRAP).apply { topMargin = dp(4) })
        addView(doing, llp(MATCH, WRAP))
        addView(detail, llp(MATCH, WRAP))
        setOnTouchListener(PressHelper(this,
            onTap = { open() },
            onLong = { v, _, _ -> onLong(v) },
            onDrag = onDrag,
            onMiddle = { open() }))
        bind()
    }

    private fun line(size: Float, bold: Boolean = false, dim: Boolean = false) = TextView(act).apply {
        label(if (dim) act.pal.textDim else act.pal.text, size, bold)
        maxLines = 1; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER_HORIZONTAL
    }

    /** Draws what the link says now. */
    fun bind() {
        val people = PixelPeople.get(act)
        val state = PeopleLink.state
        val shown = PeopleShown.of(PeopleLink.reach, state, people.poses, showName, showDoing)
        if (shown.isChat && state != null) {
            val phaseId = state.phaseId ?: state.chat ?: ""
            person.show(lookOf(people, state, phaseId), shown.pose, PixelPeople.phaseOf(phaseId))
        } else {
            person.show(Look(), shown.pose, 0L, withBar = false)
        }
        set(name, shown.name)
        set(doing, shown.doing)
        // The tool's title only when there's room for it under the person.
        set(detail, shown.detail?.takeIf { height == 0 || height >= dp(170) })
        contentDescription = shown.description
        tooltipText = shown.description
    }

    private fun set(v: TextView, text: String?) {
        v.text = text ?: ""
        v.visibility = if (text.isNullOrEmpty()) GONE else VISIBLE
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (h != oldh) post { bind() }
    }

    /**
     * DroidACP's resolved look. A value TabDesk's `sprites.txt` doesn't have falls back to TabDesk's default look for
     * [phaseId], except the shirt (left out: the agent's own colours) and the letter (left out: none).
     */
    private fun lookOf(people: PixelPeople, s: PeopleState, phaseId: String): Look {
        val default = people.defaultLook(phaseId, s.colors ?: "unknown", null)
        return people.chosen(default, s.skin, s.hair, s.hairColor, s.accessories, s.letter, s.shirt, s.bottom, s.bottomColor)
    }

    private fun open() {
        val app = Apps.firstOf(PeopleLink.PACKAGE) ?: run { act.toast("DroidACP isn't installed"); return }
        act.launch(app, person)
    }
}
