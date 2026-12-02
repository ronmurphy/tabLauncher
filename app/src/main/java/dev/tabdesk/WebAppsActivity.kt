package dev.tabdesk

import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.content.res.Configuration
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
 * TabDesk Web Apps: the websites Chrome made into apps, and Chrome's shortcuts for the ones it couldn't, in a window
 * of its own. Add opens a site in Chrome, where the user taps Install; the new app shows up here by itself, since the
 * list follows the installed apps ([WebApps]). It runs in the home screen's process, which keeps the app list.
 */
class WebAppsActivity : TabActivity() {
    companion object {
        /** A site to fill in (Start's "pwa:"). Only fills the field: nothing opens until the user taps. */
        const val EXTRA_ADDRESS = "dev.tabdesk.extra.ADDRESS"
    }

    private sealed class Item {
        class Header(val text: String) : Item()
        class App(val app: AppInfo, val site: String?) : Item()
        class Short(val info: ShortcutInfo, val icon: Drawable?) : Item()
        class None(val text: String) : Item()
    }

    private lateinit var rootView: FrameLayout
    private lateinit var content: LinearLayout
    private lateinit var list: ListView
    private lateinit var field: EditText
    private lateinit var steps: TextView
    private lateinit var stepsMore: TextView
    private var getChrome: View? = null
    private lateinit var card: LinearLayout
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

    /** "Add a website": the address, Open in Chrome, and what to tap there. */
    private fun addSection(): View {
        val box = linear(this, true) { setPadding(dp(10), dp(14), dp(10), dp(6)) }
        box.addView(TextView(this).label(pal.textDim, 13f, bold = true).apply { text = "Add a website" },
            llp(MATCH, WRAP).apply { bottomMargin = dp(8) })
        val row = linear(this, false) { gravity = Gravity.CENTER_VERTICAL }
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
        row.addView(field, llp(0, dp(44), 1f))
        row.addView(overlays.button("Open in Chrome", true) { add() }, llp(WRAP, dp(44)).apply { marginStart = dp(10) })
        box.addView(row, llp(MATCH, WRAP))

        card = linear(this, true) {
            background = rounded(pal.accentSoft, dpf(12))
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        steps = TextView(this).label(pal.text, 14f, bold = true).apply { setLineSpacing(0f, 1.1f) }
        stepsMore = TextView(this).label(pal.textDim, 13f).apply { setLineSpacing(0f, 1.1f) }
        card.addView(steps, llp(MATCH, WRAP))
        card.addView(stepsMore, llp(MATCH, WRAP).apply { topMargin = dp(2) })
        box.addView(card, llp(MATCH, WRAP).apply { topMargin = dp(10) })
        return box
    }

    /** Chrome or not: what the card under the address says. */
    private fun showSteps() {
        val chrome = WebApps.chrome(this)
        getChrome?.let { card.removeView(it) }; getChrome = null
        if (chrome != null) {
            // Chrome's menu says "Add to Home screen" in older versions and "Install and create shortcut" in newer ones.
            steps.text = "In Chrome, tap ⋮ → Add to Home screen (or Install and create shortcut) → Install."
            stepsMore.text = "The new app shows up here by itself, signed in with Chrome. Chrome needs a Google " +
                "account on the tablet to make an app; without one, or for some sites, it makes a shortcut instead."
        } else {
            steps.text = "Only Chrome can make websites into apps, and it isn't installed."
            stepsMore.text = "Get Chrome from the Play Store, then come back here."
            getChrome = overlays.button("Get Chrome", false) {
                safeStart(Intent(Intent.ACTION_VIEW, Uri.parse(WebApps.GET_CHROME)))
            }.also { card.addView(it, llp(WRAP, dp(40)).apply { topMargin = dp(4) }) }
        }
    }

    private fun add() {
        val typed = field.text.toString().trim()
        if (typed.isEmpty()) { toast("Type a website first, like facebook.com"); field.requestFocus(); return }
        val url = WebApps.address(typed) ?: run { toast("That isn't a web address. Try something like facebook.com"); return }
        hideIme()
        if (!WebApps.openInChrome(this, url)) { showSteps(); toast("Chrome isn't installed") }
    }

    // ------------------------------------------------------------ the list

    private fun refresh() {
        showSteps()
        val out = ArrayList<Item>()
        val apps = WebApps.apps()
        out += Item.Header(if (apps.isEmpty()) "Apps" else "Apps (${apps.size})")
        if (apps.isEmpty()) out += Item.None("None yet. Add a website above.")
        apps.forEach { out += Item.App(it, WebApps.siteOf(this, it.pkg)) }
        val la = getSystemService(LauncherApps::class.java)
        val shortcuts = WebApps.shortcuts(this)
        if (shortcuts.isNotEmpty()) {
            out += Item.Header("Shortcuts (${shortcuts.size})")
            val dpi = resources.displayMetrics.densityDpi
            shortcuts.forEach { s -> out += Item.Short(s, try { la.getShortcutIconDrawable(s, dpi) } catch (_: Exception) { null }) }
        }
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

    private inner class RowView : LinearLayout(this@WebAppsActivity) {
        val img = ImageView(context)
        val name = TextView(context).label(pal.text, 15f, bold = true).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END }
        val info = TextView(context).label(pal.textDim, 12.5f).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END }
        val open = overlays.button("Open", false) { item?.let { openItem(it, inWindow = false) } }
        val remove = overlays.button("", false) { item?.let { removeItem(it) } }
        var item: Item? = null

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(60)
            setPadding(dp(10), dp(6), dp(6), dp(6))
            background = rippleBg(pal.ripple, dpf(12))
            addView(img, llp(dp(40), dp(40)))
            addView(linear(context, true) {
                addView(name, llp(MATCH, WRAP))
                addView(info, llp(MATCH, WRAP))
            }, llp(0, WRAP, 1f).apply { marginStart = dp(12); marginEnd = dp(8) })
            addView(open, llp(WRAP, dp(38)))
            addView(remove, llp(WRAP, dp(38)))
            setOnClickListener { item?.let { openItem(it, inWindow = false) } }
            setOnLongClickListener { item?.let { itemMenu(it, this) }; true }
        }

        fun bind(it: Item) {
            item = it
            when (it) {
                is Item.App -> {
                    img.setImageDrawable(BitmapDrawable(resources, it.app.icon))
                    name.text = it.app.label
                    info.text = listOfNotNull(it.site, "Installed by Chrome").joinToString("  ·  ")
                    remove.text = "Uninstall"
                }
                is Item.Short -> {
                    img.setImageDrawable(it.icon)
                    name.text = it.info.shortLabel ?: "Shortcut"
                    info.text = "A shortcut from Chrome: opens in Chrome"
                    remove.text = "Remove"
                }
                else -> {}
            }
        }
    }

    private fun openItem(it: Item, inWindow: Boolean) {
        val la = getSystemService(LauncherApps::class.java)
        val opts = if (inWindow && canFloat) floatingOptions() else null
        try {
            when (it) {
                is Item.App -> la.startMainActivity(it.app.component, it.app.user, null, opts)
                is Item.Short -> la.startShortcut(it.info, null, opts)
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
                toast("Removed ${it.info.shortLabel ?: "the shortcut"}")
                refresh()
            }
            else -> {}
        }
    }

    private fun itemMenu(it: Item, v: View) {
        val entries = ArrayList<MenuEntry>()
        entries += MenuEntry("Open", icon = SymbolDrawable(this, "open_in_new", pal.text)) { openItem(it, inWindow = false) }
        if (canFloat) entries += MenuEntry("Open in a window", G.RESTORE) { openItem(it, inWindow = true) }
        when (it) {
            is Item.App -> {
                entries += MenuEntry("App info", icon = SymbolDrawable(this, "info", pal.text)) {
                    safeStart(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${it.app.pkg}")))
                }
                entries += MenuEntry("Uninstall", G.TRASH) { removeItem(it) }
                overlays.menu(v.rectIn(rootView), entries, it.app.label)
            }
            is Item.Short -> {
                entries += MenuEntry("Remove", G.TRASH) { removeItem(it) }
                overlays.menu(v.rectIn(rootView), entries, it.info.shortLabel ?: "Shortcut")
            }
            else -> {}
        }
    }
}
