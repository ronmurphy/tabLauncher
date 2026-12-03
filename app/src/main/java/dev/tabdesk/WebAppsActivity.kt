package dev.tabdesk

import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.window.OnBackInvokedDispatcher

/**
 * TabDesk Web Apps: the websites a browser made into apps or shortcuts, in one list, in a window of its own. Add opens
 * a site in the browser picked (Chrome or Firefox, the default browser first), where the user taps its menu; the new
 * one shows up here by itself, since the list follows the installed apps and the desktop's shortcuts ([WebApps]).
 * Each one says which browser it runs in, and opens in a window or full screen, as its chip says. It runs in the home
 * screen's process, which keeps the app list.
 */
class WebAppsActivity : TabActivity() {
    companion object {
        /** A site to fill in (Start's "pwa:"). Only fills the field: nothing opens until the user taps. */
        const val EXTRA_ADDRESS = "dev.tabdesk.extra.ADDRESS"
    }

    private sealed class Item {
        class Header(val text: String) : Item()
        class App(val app: AppInfo, val site: String?) : Item()
        class Short(val info: ShortcutInfo, val icon: Drawable?, val site: String?) : Item()
        class None(val text: String) : Item()

        val label: String get() = when (this) {
            is App -> app.label
            is Short -> info.shortLabel?.toString() ?: site ?: "Shortcut"
            else -> ""
        }
        /** Its key in [Prefs.floatApps]. */
        val key: String get() = when (this) {
            is App -> app.key
            is Short -> WebApps.keyOf(info)
            else -> ""
        }
        val browser: WebApps.Browser? get() = when (this) {
            is App -> WebApps.browserOf(app.pkg)
            is Short -> WebApps.browserOf(info.`package`)
            else -> null
        }
    }

    private lateinit var rootView: FrameLayout
    private lateinit var content: LinearLayout
    private lateinit var list: ListView
    private lateinit var field: EditText
    private lateinit var pickRow: LinearLayout
    private lateinit var chips: LinearLayout
    private lateinit var openButton: TextView
    private lateinit var steps: TextView
    private lateinit var stepsMore: TextView
    private lateinit var getRow: LinearLayout
    private var items: List<Item> = emptyList()
    private val adapter = Adapter()
    private var themeKey = ""
    private val appsChanged: () -> Unit = { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        Fonts.load(this)
        window.setDecorFitsSystemWindows(false)
        pal = Palette.resolve(this)
        themeKey = themeKeyNow()
        buildUi()
        if (Build.VERSION.SDK_INT >= 33)
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { handleBack() }
        fill(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        fill(intent)
    }

    override fun onResume() {
        super.onResume()
        if (themeKeyNow() != themeKey) { recreate(); return }
        Apps.listeners += appsChanged
        refresh()
    }

    override fun onPause() {
        super.onPause()
        Apps.listeners -= appsChanged
    }

    @Deprecated("Android 12 only; later versions use the OnBackInvokedCallback")
    override fun onBackPressed() = handleBack()

    private fun handleBack() { if (!overlays.dismissTop()) finish() }

    private fun themeKeyNow() = "${Prefs.themeMode}/${Prefs.accent}/${Prefs.font}/" +
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)

    private fun fill(i: Intent?) {
        val a = i?.getStringExtra(EXTRA_ADDRESS)?.trim()?.take(200) ?: return
        field.setText(a)
        field.setSelection(a.length)
    }

    // ------------------------------------------------------------ the window

    private fun buildUi() {
        overlays = Overlays(this)
        rootView = FrameLayout(this).apply { setBackgroundColor(pal.surfaceSolid) }
        content = linear(this, true)
        rootView.addView(content, flp(MATCH, MATCH))

        val bar = linear(this, false) { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(18), 0, dp(6), 0) }
        bar.addView(TextView(this).label(pal.text, 17f, bold = true).apply { text = "Web apps"; isSingleLine = true },
            llp(0, WRAP, 1f))
        content.addView(bar, llp(MATCH, dp(56)))
        content.addView(Hairline(this).apply { setBackgroundColor(pal.divider) }, llp(MATCH, 1))

        list = ListView(this).apply {
            divider = null
            selector = android.graphics.drawable.ColorDrawable(0)
            clipToPadding = false
            setPadding(dp(8), 0, dp(8), dp(16))
            addHeaderView(addSection(), null, false)
            addFooterView(TextView(this@WebAppsActivity).label(pal.textDim, 13f).apply {
                text = if (canFloat) "Tap one to open it. Its chip says how it opens, here and from Start, the desktop " +
                    "and the dock: tap the chip to switch. Long-press for more."
                else "Tap one to open it. Long-press for more."
                setLineSpacing(0f, 1.1f)
                setPadding(dp(10), dp(12), dp(10), dp(4))
            }, null, false)
            adapter = this@WebAppsActivity.adapter
        }
        content.addView(list, llp(MATCH, 0, 1f))

        rootView.addView(overlays, flp(MATCH, MATCH))
        rootView.setOnApplyWindowInsetsListener { _, ins ->
            val b = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            content.setPadding(b.left, b.top, b.right, b.bottom)
            overlays.setInsets(b, 0)
            WindowInsets.CONSUMED
        }
        setContentView(rootView)
        window.insetsController?.setSystemBarsAppearance(
            if (pal.dark) 0 else WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
    }

    /** "Add a website": the address, which browser makes it, Open in that browser, and what to tap there. */
    private fun addSection(): View {
        val box = linear(this, true) { setPadding(dp(10), dp(14), dp(10), dp(6)) }
        box.addView(TextView(this).label(pal.textDim, 13f, bold = true).apply { text = "Add a website" },
            llp(MATCH, WRAP).apply { bottomMargin = dp(8) })
        field = EditText(this).apply {
            hint = "e.g. facebook.com"
            textSize = 16f; setTextColor(pal.text); setHintTextColor(pal.textDim)
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            background = rounded(pal.field, dpf(12)); setPadding(dp(14), 0, dp(14), 0)
            setOnEditorActionListener { _, id, ev ->
                if (id == EditorInfo.IME_ACTION_GO || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { add(); true } else false
            }
        }
        box.addView(field, llp(MATCH, dp(44)))

        pickRow = linear(this, false) { gravity = Gravity.CENTER_VERTICAL }
        pickRow.addView(TextView(this).label(pal.textDim, 13.5f).apply { text = "Make it with" }, llp(WRAP, WRAP))
        chips = linear(this, false) { gravity = Gravity.CENTER_VERTICAL }
        pickRow.addView(chips, llp(WRAP, WRAP))
        box.addView(pickRow, llp(MATCH, WRAP).apply { topMargin = dp(10) })

        val card = linear(this, true) {
            background = rounded(pal.accentSoft, dpf(12))
            setPadding(dp(14), dp(12), dp(14), dp(10))
        }
        openButton = overlays.button("Open", true) { add() }
        card.addView(openButton, llp(WRAP, dp(40)).apply { bottomMargin = dp(10) })
        steps = TextView(this).label(pal.text, 14f, bold = true).apply { setLineSpacing(0f, 1.1f) }
        stepsMore = TextView(this).label(pal.textDim, 13f).apply { setLineSpacing(0f, 1.1f) }
        card.addView(steps, llp(MATCH, WRAP))
        card.addView(stepsMore, llp(MATCH, WRAP).apply { topMargin = dp(2) })
        getRow = linear(this, false) {}
        card.addView(getRow, llp(MATCH, WRAP).apply { topMargin = dp(4) })
        box.addView(card, llp(MATCH, WRAP).apply { topMargin = dp(10) })
        return box
    }

    /** The browser that makes the next web app: the one picked last, else the default browser, else the first one. */
    private fun picked(): WebApps.Browser? {
        val mine = WebApps.browsers(this)
        return mine.firstOrNull { it.name == Prefs.webBrowser } ?: mine.firstOrNull()
    }

    /** The browser chips, and what the card under them says for the browser picked. */
    private fun showSteps() {
        val mine = WebApps.browsers(this)
        val b = picked()
        chips.removeAllViews()
        mine.forEach { br ->
            chips.addView(chip(br.name, br == b, pal.accent, small = false) { Prefs.webBrowser = br.name; showSteps() },
                llp(WRAP, dp(34)).apply { marginStart = dp(8) })
        }
        pickRow.visibility = if (mine.isEmpty()) View.GONE else View.VISIBLE
        getRow.removeAllViews()
        if (b != null) {
            openButton.text = "Open in ${b.name}"
            openButton.visibility = View.VISIBLE
            steps.text = b.steps
            stepsMore.text = b.stepsMore
        } else {
            openButton.visibility = View.GONE
            steps.text = "Web apps need a browser that makes them (${WebApps.BROWSERS.joinToString(" or ") { it.name }}), " +
                "and none is installed."
            stepsMore.text = "Get one from the Play Store, then come back here."
            WebApps.BROWSERS.forEach { br ->
                getRow.addView(overlays.button("Get ${br.name}", false) {
                    safeStart(Intent(Intent.ACTION_VIEW, Uri.parse(br.store)))
                }, llp(WRAP, dp(40)))
            }
        }
    }

    private fun add() {
        val b = picked() ?: run { showSteps(); toast("Get Chrome or Firefox first"); return }
        val typed = field.text.toString().trim()
        if (typed.isEmpty()) { toast("Type a website first, like facebook.com"); field.requestFocus(); return }
        val url = WebApps.address(typed) ?: run { toast("That isn't a web address. Try something like facebook.com"); return }
        hideIme()
        if (!WebApps.openIn(this, b, url)) { showSteps(); toast("${b.name} isn't installed") }
    }

    /**
     * A rounded chip: [on] filled softly in [color] with its outline, else an outline in the divider's grey. [small] is
     * a tag (a web app's browser), not something to tap.
     */
    private fun chip(text: String, on: Boolean, color: Int, small: Boolean, onClick: (() -> Unit)? = null) =
        TextView(this).label(if (on) color else pal.textDim, if (small) 11.5f else 13.5f, bold = true).apply {
            this.text = text
            gravity = Gravity.CENTER
            isSingleLine = true
            setPadding(dp(if (small) 8 else 14), 0, dp(if (small) 8 else 14), 0)
            background = rounded(if (on) withAlpha(color, if (pal.dark) 0x30 else 0x1E) else Color.TRANSPARENT,
                dpf(if (small) 11 else 17), dp(1), if (on) color else pal.divider)
            if (onClick != null) {
                setOnClickListener { onClick() }
                isSelected = on
            }
        }

    /** A browser's colour, lighter on a dark theme so it reads. */
    private fun tint(c: Int) = if (pal.dark) mix(c, Color.WHITE, 0.35f) else c

    // ------------------------------------------------------------ the list

    private fun refresh() {
        showSteps()
        val la = getSystemService(LauncherApps::class.java)
        val dpi = resources.displayMetrics.densityDpi
        val rows = (WebApps.apps().map { Item.App(it, WebApps.siteOf(this, it.pkg)) } +
            WebApps.shortcuts(this).map { s ->
                Item.Short(s, try { la.getShortcutIconDrawable(s, dpi) } catch (_: Exception) { null }, WebApps.site(WebApps.urlOf(s)))
            }).sortedBy { it.label.lowercase() }
        val out = ArrayList<Item>()
        out += Item.Header(if (rows.isEmpty()) "Your web apps" else "Your web apps (${rows.size})")
        if (rows.isEmpty()) out += Item.None("None yet. Add a website above.")
        out += rows
        items = out
        adapter.notifyDataSetChanged()
    }

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(i: Int) = items[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(i: Int) = if (items[i] is Item.Header || items[i] is Item.None) 0 else 1
        override fun isEnabled(i: Int) = getItemViewType(i) == 1
        override fun getView(i: Int, convertView: View?, parent: ViewGroup): View = when (val it = items[i]) {
            is Item.Header -> textRow(convertView, it.text, header = true)
            is Item.None -> textRow(convertView, it.text, header = false)
            else -> ((convertView as? RowView) ?: RowView()).also { v -> v.bind(it) }
        }
    }

    private fun textRow(convert: View?, text: String, header: Boolean): View =
        ((convert as? TextView) ?: TextView(this)).apply {
            label(pal.textDim, if (header) 13f else 14f, bold = header)
            this.text = text
            setPadding(dp(10), dp(if (header) 16 else 4), dp(10), dp(6))
        }

    /** Whether [it] opens in a window. */
    private fun floats(it: Item) = canFloat && it.key in Prefs.floatApps

    /** One web app: its icon, name, browser and site, how it opens (a chip that switches it), and Uninstall or Remove. */
    private inner class RowView : LinearLayout(this@WebAppsActivity) {
        val img = ImageView(context)
        val name = TextView(context).label(pal.text, 15f, bold = true).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END }
        val line = linear(context, false) { gravity = Gravity.CENTER_VERTICAL }
        val info = TextView(context).label(pal.textDim, 12.5f).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END }
        val mode = FrameLayout(context)
        val remove = overlays.button("", false) { item?.let { removeItem(it) } }
        var item: Item? = null

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(62)
            setPadding(dp(10), dp(6), dp(4), dp(6))
            background = rippleBg(pal.ripple, dpf(12))
            addView(img, llp(dp(40), dp(40)))
            addView(linear(context, true) {
                addView(name, llp(MATCH, WRAP))
                addView(line, llp(MATCH, WRAP).apply { topMargin = dp(3) })
            }, llp(0, WRAP, 1f).apply { marginStart = dp(12); marginEnd = dp(8) })
            addView(mode, llp(WRAP, WRAP))
            addView(remove, llp(WRAP, dp(38)).apply { marginStart = dp(2) })
            setOnClickListener { item?.let { openItem(it) } }
            setOnLongClickListener { item?.let { itemMenu(it, this) }; true }
        }

        fun bind(it: Item) {
            item = it
            name.text = it.label
            val b = it.browser
            line.removeAllViews()
            if (b != null) line.addView(chip(b.name, true, tint(b.color), small = true), llp(WRAP, dp(20)).apply { marginEnd = dp(6) })
            line.addView(info, llp(0, WRAP, 1f))
            when (it) {
                is Item.App -> {
                    img.setImageDrawable(BitmapDrawable(resources, it.app.icon))
                    info.text = it.site ?: "Web app"
                    remove.text = "Uninstall"
                }
                is Item.Short -> {
                    img.setImageDrawable(it.icon)
                    info.text = it.site ?: "Shortcut"
                    remove.text = "Remove"
                }
                else -> {}
            }
            bindMode(it)
        }

        /** The "In a window" / "Full screen" chip; a tap switches it, for here, Start, the desktop and the dock. */
        fun bindMode(it: Item) {
            mode.removeAllViews()
            if (!canFloat) return
            val on = floats(it)
            mode.addView(chip(if (on) "In a window" else "Full screen", on, pal.accent, small = false) {
                Prefs.floatApps = if (on) Prefs.floatApps - it.key else Prefs.floatApps + it.key
                bindMode(it)
            }.apply {
                contentDescription = "${it.label} opens ${if (on) "in a window" else "full screen"}. Tap to switch."
            }, flp(WRAP, dp(32), Gravity.CENTER_VERTICAL))
        }
    }

    /** Opens [it] in a window or full screen ([window]; as its chip says unless given). */
    private fun openItem(it: Item, window: Boolean = floats(it)) {
        val la = getSystemService(LauncherApps::class.java)
        val inWindow = window && canFloat
        // A web app's own window can't be dragged on ZUI: open its page in a window of TabDesk's instead.
        if (inWindow) when (it) {
            is Item.App -> if (WebApps.openInWindow(this, it.app)) return
            is Item.Short -> { if (!WebApps.openInWindow(this, it.info)) toast("Can't open it"); return }
            else -> {}
        }
        try {
            when (it) {
                is Item.App -> la.startMainActivity(it.app.component, it.app.user, null, if (inWindow) floatingOptions() else null)
                is Item.Short -> la.startShortcut(it.info, null, null)
                else -> {}
            }
        } catch (_: Exception) { toast("Can't open it") }
    }

    private fun removeItem(it: Item) {
        when (it) {
            // Android asks first, as for any app.
            is Item.App -> safeStart(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", it.app.pkg, null)))
            is Item.Short -> {
                WebApps.removeShortcut(this, it.info)
                Prefs.floatApps = Prefs.floatApps - it.key
                toast("Removed ${it.label}")
                refresh()
            }
            else -> {}
        }
    }

    private fun itemMenu(it: Item, v: View) {
        val entries = ArrayList<MenuEntry>()
        entries += MenuEntry("Open", icon = SymbolDrawable(this, "open_in_new", pal.text)) { openItem(it) }
        if (canFloat) entries += if (floats(it)) MenuEntry("Open full screen", G.MONITOR) { openItem(it, window = false) }
            else MenuEntry("Open in a window", G.RESTORE) { openItem(it, window = true) }
        when (it) {
            is Item.App -> {
                entries += MenuEntry("App info", icon = SymbolDrawable(this, "info", pal.text)) {
                    safeStart(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${it.app.pkg}")))
                }
                entries += MenuEntry("Change icon", G.IMAGE) { dev.tabdesk.icons.WebAppIcon.choose(this, it.app) }
                entries += MenuEntry("Uninstall", G.TRASH) { removeItem(it) }
            }
            is Item.Short -> entries += MenuEntry("Remove", G.TRASH) { removeItem(it) }
            else -> {}
        }
        overlays.menu(v.rectIn(rootView), entries, it.label)
    }
}
