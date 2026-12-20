package com.example.iosstylelauncher

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.text.TextUtils
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doOnTextChanged
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2

class MainActivity : ComponentActivity() {
    companion object {
        const val ROWS = 6
        const val VERSION = "0.3"
    }

    lateinit var repo: AppRepo
    lateinit var store: HomeStore
    var editMode = false
        private set
    private lateinit var pager: ViewPager2
    private lateinit var dots: DotsView
    private lateinit var dock: LinearLayout
    private lateinit var editBar: LinearLayout
    private lateinit var gestures: GestureDetector
    private val selected = HashSet<String>()
    private var dlg: Dialog? = null
    private val backCb = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (editMode) setEdit(false) else pager.setCurrentItem(0, true)
        }
    }

    val cols: Int get() = store.cols
    val page: Int get() = store.cols * ROWS
    private val iconDp: Int get() = intArrayOf(52, 60, 68)[store.iconSize]

    fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        repo = AppRepo(this)
        store = HomeStore(this)
        repo.style = store.iconStyle
        repo.setIconDp(iconDp)
        repo.onLaunch = { store.bump(it.key) }

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        pager = ViewPager2(this)
        dots = DotsView(this)
        dock = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { cornerRadius = dp(30).toFloat(); setColor(0x40FFFFFF) }
        }
        editBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(dp(8), dp(8), dp(8), dp(4))
        }
        editBar.addView(pill("Buat folder") { makeFolder() }, pillLp())
        editBar.addView(pill("Pengaturan") { showSettings() }, pillLp())
        editBar.addView(pill("Selesai") { setEdit(false) }, pillLp())

        root.addView(editBar, LinearLayout.LayoutParams(-1, -2))
        root.addView(pager, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(dots, LinearLayout.LayoutParams(-1, dp(24)))
        root.addView(dock, LinearLayout.LayoutParams(-1, dp(92)).apply { setMargins(dp(12), 0, dp(12), dp(8)) })
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            insets
        }
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) { dots.pageIndex = position; updateBack() }
        })
        onBackPressedDispatcher.addCallback(this, backCb)

        // Gestur geser ke bawah di layar utama membuka pencarian (seperti Spotlight).
        gestures = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                val last = (pager.adapter?.itemCount ?: 1) - 1
                if (!editMode && e1 != null && pager.currentItem != last &&
                    vy > 900f && e2.y - e1.y > dp(100) && Math.abs(vy) > Math.abs(vx) * 1.5f
                ) {
                    showList(null, repo.apps)
                }
                return false
            }
        })

        repo.registerCallback { refresh() }
        refresh()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        gestures.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_MAIN) {
            dlg?.dismiss()
            if (editMode) setEdit(false) else pager.setCurrentItem(0, true)
        }
    }

    override fun onStop() { dlg?.dismiss(); super.onStop() }

    private fun updateBack() { backCb.isEnabled = editMode || pager.currentItem != 0 }

    private fun refresh() {
        repo.load()
        store.sync(repo.apps) { defaultDock() }
        buildDock()
        rebuild()
    }

    private fun rebuild() {
        val cur = if (pager.adapter == null) 0 else pager.currentItem
        val pages = (store.entries.size + page - 1) / page
        pager.adapter = PagerAdapter(this, pages)
        pager.setCurrentItem(minOf(cur, pages), false)
        dots.pageCount = pages + 1
        dots.pageIndex = pager.currentItem
        updateBack()
    }

    private fun buildDock() {
        dock.removeAllViews()
        for (a in store.dock) dock.addView(cell(a, false), LinearLayout.LayoutParams(0, -1, 1f))
    }

    // Simpan perubahan, tutup dialog, lalu gambar ulang.
    private fun commit() {
        store.save()
        dlg?.dismiss()
        buildDock()
        rebuild()
    }

    // Dock default: telepon, pesan, browser, kamera (aplikasi default yang terpasang).
    private fun defaultDock(): List<AppItem> {
        val intents = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")),
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        )
        val pkgs = intents.mapNotNull {
            packageManager.resolveActivity(it, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        }.distinct()
        return pkgs.mapNotNull { p -> repo.apps.firstOrNull { it.pkg == p && it.key == it.component.flattenToString() } }.take(4)
    }

    // ---------- Mode edit ----------

    private fun setEdit(on: Boolean) {
        dlg?.dismiss()
        editMode = on
        selected.clear()
        editBar.visibility = if (on) View.VISIBLE else View.GONE
        rebuild()
    }

    private fun pill(t: String, action: () -> Unit): TextView = TextView(this).apply {
        text = t
        setTextColor(Color.WHITE)
        textSize = 13f
        gravity = Gravity.CENTER
        setPadding(dp(8), dp(10), dp(8), dp(10))
        background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(0x55FFFFFF) }
        setOnClickListener { action() }
    }

    private fun pillLp() = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(4), 0, dp(4), 0) }

    private fun makeFolder() {
        val picked = store.entries.filterIsInstance<AppEntry>().filter { it.app.key in selected }
        if (picked.size < 2) {
            Toast.makeText(this, "Ketuk minimal 2 aplikasi dulu", Toast.LENGTH_SHORT).show()
            return
        }
        val at = store.entries.indexOf(picked[0])
        val g = groupName(picked[0].app)
        val folder = FolderEntry(if (g == "Lainnya") "Folder" else g, picked.map { it.app }.toMutableList())
        store.entries.removeAll(picked.toSet())
        store.entries.add(minOf(at, store.entries.size), folder)
        selected.clear()
        commit()
    }

    private fun ejectFromFolder(f: FolderEntry, app: AppItem) {
        val i = store.entries.indexOf(f)
        if (i < 0) return
        f.apps.remove(app)
        store.entries.add(i + 1, AppEntry(app))
        if (f.apps.size <= 1) {
            store.entries.removeAt(i)
            for (a in f.apps) store.entries.add(i, AppEntry(a))
        }
        commit()
    }

    private fun toggleDock(app: AppItem) {
        val i = store.dock.indexOfFirst { it.key == app.key }
        if (i >= 0) {
            store.dock.removeAt(i)
            store.entries.add(AppEntry(app))
        } else {
            if (store.dock.size >= 4) {
                Toast.makeText(this, "Dock penuh (maksimal 4)", Toast.LENGTH_SHORT).show()
                return
            }
            store.detach(app)
            store.hidden.remove(app.key)
            store.dock.add(app)
        }
        commit()
    }

    // Aplikasi bergoyang (jiggle) saat mode edit.
    private fun jiggle(v: View) {
        val a = ObjectAnimator.ofFloat(v, View.ROTATION, -1.5f, 1.5f)
        a.duration = 120
        a.repeatMode = ValueAnimator.REVERSE
        a.repeatCount = ValueAnimator.INFINITE
        a.startDelay = (0..100).random().toLong()
        v.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(x: View) { a.start() }
            override fun onViewDetachedFromWindow(x: View) { a.cancel(); x.rotation = 0f }
        })
    }

    // Satu halaman home: grid yang bisa diurutkan dengan tekan-tahan lalu geser (mode edit).
    fun pageView(): RecyclerView {
        val rv = RecyclerView(this)
        rv.layoutManager = object : GridLayoutManager(this, cols) {
            override fun canScrollVertically() = false
        }
        rv.overScrollMode = View.OVER_SCROLL_NEVER
        val helper = ItemTouchHelper(object : ItemTouchHelper.Callback() {
            override fun getMovementFlags(r: RecyclerView, vh: RecyclerView.ViewHolder): Int {
                if (!editMode) return 0
                val dirs = ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
                return ItemTouchHelper.Callback.makeMovementFlags(dirs, 0)
            }
            override fun isLongPressDragEnabled() = true
            override fun isItemViewSwipeEnabled() = false
            override fun onMove(r: RecyclerView, vh: RecyclerView.ViewHolder, t: RecyclerView.ViewHolder): Boolean {
                val pg = (r.tag as? Int) ?: return false
                val from = vh.bindingAdapterPosition
                val to = t.bindingAdapterPosition
                if (from < 0 || to < 0) return false
                val base = pg * page
                val list = store.entries
                if (base + from >= list.size || base + to >= list.size) return false
                val moved = list.removeAt(base + from)
                list.add(base + to, moved)
                r.adapter?.notifyItemMoved(from, to)
                return true
            }
            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {}
            override fun clearView(r: RecyclerView, vh: RecyclerView.ViewHolder) {
                super.clearView(r, vh)
                store.save()
            }
        })
        helper.attachToRecyclerView(rv)
        return rv
    }

    // ---------- Sel ikon ----------

    private fun labelView(t: String): TextView = TextView(this).apply {
        text = t
        setTextColor(Color.WHITE)
        textSize = 11f
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER
        setShadowLayer(4f, 0f, 1f, 0x99000000.toInt())
    }

    fun entryCell(e: Entry): View = when (e) {
        is AppEntry -> cell(e.app)
        is FolderEntry -> folderCell(e)
    }

    fun cell(app: AppItem, label: Boolean = true, folder: FolderEntry? = null): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        val selectable = editMode && label && folder == null
        val showText = label && (store.showLabels || folder != null)
        if (label) minimumHeight = dp(100)
        val sz = dp(iconDp)
        addView(ImageView(context).apply { setImageBitmap(repo.icon(app)) }, LinearLayout.LayoutParams(sz, sz))
        if (showText) addView(labelView(app.label), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        if (selectable) {
            alpha = if (app.key in selected) 0.4f else 1f
            jiggle(this)
        }
        setOnClickListener {
            if (selectable) {
                if (!selected.add(app.key)) selected.remove(app.key)
                alpha = if (app.key in selected) 0.4f else 1f
            } else {
                repo.launch(app, this)
            }
        }
        setOnLongClickListener {
            if (editMode) false else { showMenu(this, app, folder); true }
        }
    }

    private fun folderCell(f: FolderEntry): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        minimumHeight = dp(100)
        val sz = dp(iconDp)
        addView(ImageView(context).apply { setImageBitmap(repo.folderIcon(f.apps)) }, LinearLayout.LayoutParams(sz, sz))
        if (store.showLabels) addView(labelView(f.name), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        if (editMode) jiggle(this)
        setOnClickListener { openFolder(f) }
    }

    private fun showMenu(anchor: View, app: AppItem, folder: FolderEntry?) {
        val pm = PopupMenu(this, anchor)
        val inDock = store.dock.any { it.key == app.key }
        val isHidden = app.key in store.hidden
        pm.menu.add(0, 1, 0, "Edit layar utama")
        pm.menu.add(0, 2, 1, "Info aplikasi")
        pm.menu.add(0, 3, 2, "Copot pemasangan")
        pm.menu.add(0, 4, 3, if (inDock) "Hapus dari Dock" else "Tambah ke Dock")
        if (folder != null) pm.menu.add(0, 5, 4, "Keluarkan dari folder")
        if (isHidden) pm.menu.add(0, 6, 5, "Tampilkan di layar utama")
        else if (!inDock) pm.menu.add(0, 6, 5, "Sembunyikan dari layar utama")
        pm.menu.add(0, 7, 6, "Pengaturan launcher")
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> setEdit(true)
                2 -> repo.details(app)
                3 -> {
                    val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:" + app.pkg))
                    intent.putExtra(Intent.EXTRA_USER, app.info.user)
                    startActivity(intent)
                }
                4 -> toggleDock(app)
                5 -> if (folder != null) ejectFromFolder(folder, app)
                6 -> {
                    if (isHidden) store.unhide(app) else store.hide(app)
                    commit()
                }
                7 -> showSettings()
            }
            true
        }
        pm.show()
    }

    // ---------- Dialog ----------

    // Latar gelap tembus pandang + blur (Android 12+), mirip tampilan iOS.
    private fun styleDialog(d: Dialog) {
        val w = d.window ?: return
        w.setLayout(-1, -1)
        w.setBackgroundDrawable(ColorDrawable(0x88111114.toInt()))
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        if (store.blur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            val lp = w.attributes
            lp.blurBehindRadius = 50
            w.attributes = lp
        }
    }

    private fun newDialog(): Dialog = Dialog(this, android.R.style.Theme_Translucent_NoTitleBar)

    // Folder ala iPhone: nama di atas, panel membulat tembus pandang, 3x3 ikon per halaman.
    private fun openFolder(f: FolderEntry) {
        dlg?.dismiss()
        val d = newDialog()
        val pages = f.apps.chunked(9)
        val rowsOnPage = if (pages.size > 1) 3 else (f.apps.size + 2) / 3
        val vp = ViewPager2(this)
        vp.adapter = FolderPagerAdapter(this, f, pages)
        val fdots = DotsView(this)
        fdots.pageCount = pages.size
        vp.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) { fdots.pageIndex = position }
        })

        val name = EditText(this).apply {
            setText(f.name)
            setTextColor(Color.WHITE)
            textSize = 26f
            gravity = Gravity.CENTER
            setSingleLine()
            background = null
            setTypeface(typeface, Typeface.BOLD)
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(16), dp(12), dp(12))
            background = GradientDrawable().apply { cornerRadius = dp(38).toFloat(); setColor(0x66FFFFFF) }
            isClickable = true
        }
        panel.addView(vp, LinearLayout.LayoutParams(-1, rowsOnPage * dp(100)))
        if (pages.size > 1) panel.addView(fdots, LinearLayout.LayoutParams(-1, dp(20)))

        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(name, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        box.addView(panel, LinearLayout.LayoutParams(-1, -2))

        val root = FrameLayout(this)
        root.setOnClickListener { d.dismiss() }
        root.addView(box, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply {
            setMargins(dp(24), dp(60), dp(24), dp(60))
        })
        d.setContentView(root)
        styleDialog(d)
        d.setOnDismissListener {
            val n = name.text.toString().trim()
            if (n.isNotEmpty() && n != f.name && store.entries.contains(f)) {
                f.name = n
                store.save()
                rebuild()
            }
            if (dlg === d) dlg = null
        }
        dlg = d
        d.show()
        box.scaleX = 0.8f
        box.scaleY = 0.8f
        box.alpha = 0f
        box.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(220).start()
    }

    // ---------- Pustaka Aplikasi (ala iOS 18) ----------

    fun libraryView(): View {
        val sections = ArrayList<Pair<String, List<AppItem>>>()
        val top = store.topLaunched(repo.apps, 4)
        if (top.isNotEmpty()) sections.add(Pair("Disarankan", top))
        val recent = repo.apps.sortedByDescending { it.info.firstInstallTime }.take(4)
        if (recent.isNotEmpty()) sections.add(Pair("Baru Ditambahkan", recent))
        val groups = repo.apps.groupBy { groupName(it) }.entries
            .sortedWith(compareBy({ it.key == "Lainnya" }, { it.key }))
        for (g in groups) sections.add(Pair(g.key, g.value))

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), 0) }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val search = TextView(this).apply {
            text = "Pustaka Aplikasi"
            gravity = Gravity.CENTER
            textSize = 15f
            setTextColor(0xCCFFFFFF.toInt())
            setPadding(dp(16), dp(11), dp(16), dp(11))
            background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(0x40FFFFFF) }
            setOnClickListener { showAlphaList() }
        }
        val gear = TextView(this).apply {
            text = "\u2699"
            textSize = 24f
            setTextColor(Color.WHITE)
            setPadding(dp(14), 0, dp(4), 0)
            setOnClickListener { showSettings() }
        }
        head.addView(search, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(gear, LinearLayout.LayoutParams(-2, -2))
        col.addView(head, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        val rv = RecyclerView(this)
        rv.layoutManager = GridLayoutManager(this, 2)
        rv.adapter = ViewAdapter(this, sections.size, 0) { card(sections[it].first, sections[it].second) }
        col.addView(rv, LinearLayout.LayoutParams(-1, 0, 1f))
        return col
    }

    // Kartu kategori: 3 ikon penuh + 1 kelompok mini 2x2 (ketuk untuk membuka seluruh kategori).
    private fun card(title: String, apps: List<AppItem>): View {
        val itemW = (resources.displayMetrics.widthPixels - dp(32)) / 2
        val panelW = itemW - dp(16)
        val slot = (panelW - dp(20)) / 2
        val iconSz = slot - dp(10)

        val slots = ArrayList<View>()
        val lead = if (apps.size <= 4) apps else apps.take(3)
        for (a in lead) slots.add(iconSlot(a, slot, iconSz))
        if (apps.size > 4) slots.add(clusterSlot(apps.drop(3), slot, iconSz, title))

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(0x40FFFFFF) }
            setOnClickListener { showList(title, apps) }
        }
        for (r in 0 until 2) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in 0 until 2) {
                val i = r * 2 + c
                row.addView(if (i < slots.size) slots[i] else View(this), LinearLayout.LayoutParams(slot, slot))
            }
            panel.addView(row, LinearLayout.LayoutParams(-2, -2))
        }
        val tv = TextView(this).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 12f
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            addView(panel, LinearLayout.LayoutParams(panelW, -2))
            addView(tv, LinearLayout.LayoutParams(panelW, -2).apply { topMargin = dp(4) })
        }
    }

    private fun iconSlot(app: AppItem, slot: Int, iconSz: Int): View {
        val fl = FrameLayout(this)
        fl.addView(ImageView(this).apply { setImageBitmap(repo.icon(app)) }, FrameLayout.LayoutParams(iconSz, iconSz, Gravity.CENTER))
        fl.setOnClickListener { repo.launch(app, fl) }
        fl.setOnLongClickListener { showMenu(fl, app, null); true }
        return fl
    }

    private fun clusterSlot(apps: List<AppItem>, slot: Int, iconSz: Int, title: String): View {
        val fl = FrameLayout(this)
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val mini = iconSz / 2 - dp(2)
        val four = apps.take(4)
        for (r in 0 until 2) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in 0 until 2) {
                val i = r * 2 + c
                if (i < four.size) {
                    row.addView(ImageView(this).apply { setImageBitmap(repo.icon(four[i])) },
                        LinearLayout.LayoutParams(mini, mini).apply { setMargins(dp(1), dp(1), dp(1), dp(1)) })
                } else {
                    row.addView(View(this), LinearLayout.LayoutParams(mini, mini).apply { setMargins(dp(1), dp(1), dp(1), dp(1)) })
                }
            }
            grid.addView(row)
        }
        fl.addView(grid, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        fl.setOnClickListener { showList(title, apps) }
        return fl
    }

    // Pencarian Pustaka Aplikasi: daftar A-Z dengan ikon dan nama.
    private fun showAlphaList() {
        dlg?.dismiss()
        val d = newDialog()
        val rv = RecyclerView(this)
        rv.layoutManager = LinearLayoutManager(this)
        fun fill(q: String) {
            val items = ArrayList<Any>()
            var last = ""
            for (a in repo.apps) {
                if (q.isNotEmpty() && !a.label.contains(q, true)) continue
                val first = a.label.take(1).uppercase()
                val ch = if (first.isNotEmpty() && first[0].isLetter()) first else "#"
                if (ch != last) { items.add(ch); last = ch }
                items.add(a)
            }
            rv.adapter = ViewAdapter(this, items.size, 0) { i ->
                val x = items[i]
                if (x is AppItem) listRow(x) else headerRow(x.toString())
            }
        }
        fill("")
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(56), dp(16), 0) }
        col.addView(EditText(this).apply {
            hint = "Pustaka Aplikasi"
            setTextColor(Color.WHITE)
            setHintTextColor(0x99FFFFFF.toInt())
            setSingleLine()
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(0x40FFFFFF) }
            doOnTextChanged { t, _, _, _ -> fill(t.toString()) }
            requestFocus()
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        col.addView(rv, LinearLayout.LayoutParams(-1, 0, 1f))
        d.setContentView(col)
        styleDialog(d)
        d.window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
        )
        d.setOnDismissListener { if (dlg === d) dlg = null }
        dlg = d
        d.show()
    }

    private fun headerRow(t: String): View = TextView(this).apply {
        text = t
        textSize = 14f
        setTextColor(0x99FFFFFF.toInt())
        setPadding(dp(4), dp(14), dp(4), dp(4))
    }

    private fun listRow(app: AppItem): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(8), dp(4), dp(8))
        addView(ImageView(context).apply { setImageBitmap(repo.icon(app)) }, LinearLayout.LayoutParams(dp(44), dp(44)))
        addView(TextView(context).apply {
            text = app.label
            textSize = 17f
            setTextColor(Color.WHITE)
        }, LinearLayout.LayoutParams(-1, -2).apply { leftMargin = dp(14) })
        setOnClickListener { repo.launch(app, this) }
        setOnLongClickListener { showMenu(this, app, null); true }
    }

    // title == null berarti mode pencarian (Spotlight).
    fun showList(title: String?, apps: List<AppItem>) {
        dlg?.dismiss()
        val d = newDialog()
        val rv = RecyclerView(this)
        rv.layoutManager = GridLayoutManager(this, cols)
        fun fill(l: List<AppItem>) { rv.adapter = ViewAdapter(this@MainActivity, l.size, 0) { cell(l[it]) } }
        fill(apps)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(56), dp(16), 0) }
        if (title == null) {
            col.addView(EditText(this).apply {
                hint = "Telusuri aplikasi"
                setTextColor(Color.WHITE)
                setHintTextColor(0x99FFFFFF.toInt())
                setSingleLine()
                setPadding(dp(16), dp(10), dp(16), dp(10))
                background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(0x40FFFFFF) }
                doOnTextChanged { t, _, _, _ -> fill(apps.filter { it.label.contains(t.toString(), true) }) }
                requestFocus()
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        } else {
            col.addView(TextView(this).apply {
                text = title; textSize = 24f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
        col.addView(rv, LinearLayout.LayoutParams(-1, 0, 1f))
        d.setContentView(col)
        styleDialog(d)
        var mode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        if (title == null) mode = mode or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
        d.window?.setSoftInputMode(mode)
        d.setOnDismissListener { if (dlg === d) dlg = null }
        dlg = d
        d.show()
    }

    // ---------- Pengaturan ----------

    private fun applySettings() {
        repo.setIconDp(iconDp)
        repo.clearCache()
        buildDock()
        rebuild()
    }

    private fun showSettings() {
        dlg?.dismiss()
        val d = newDialog()
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        fun row(title: String, value: () -> String, tap: () -> Unit) {
            val t = TextView(this)
            t.text = title
            t.textSize = 16f
            t.setTextColor(Color.WHITE)
            val v = TextView(this)
            v.text = value()
            v.textSize = 15f
            v.setTextColor(0xCCFFFFFF.toInt())
            val r = LinearLayout(this)
            r.orientation = LinearLayout.HORIZONTAL
            r.gravity = Gravity.CENTER_VERTICAL
            r.setPadding(dp(8), dp(14), dp(8), dp(14))
            r.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(v, LinearLayout.LayoutParams(-2, -2))
            r.setOnClickListener { tap(); v.text = value() }
            list.addView(r, LinearLayout.LayoutParams(-1, -2))
        }

        row("Gaya ikon", { arrayOf("Normal", "Gelap", "Warna")[repo.style] }) {
            repo.style = (repo.style + 1) % 3
            store.iconStyle = repo.style
            applySettings()
        }
        row("Ukuran ikon", { arrayOf("Kecil", "Sedang", "Besar")[store.iconSize] }) {
            store.iconSize = (store.iconSize + 1) % 3
            applySettings()
        }
        row("Nama aplikasi", { if (store.showLabels) "Tampil" else "Sembunyi" }) {
            store.showLabels = !store.showLabels
            applySettings()
        }
        row("Kolom layar utama", { store.cols.toString() }) {
            store.cols = if (store.cols == 4) 5 else 4
            applySettings()
        }
        row("Aplikasi baru", { if (store.newToLibrary) "Pustaka saja" else "Layar utama" }) {
            store.newToLibrary = !store.newToLibrary
        }
        row("Blur latar", { if (store.blur) "Aktif" else "Mati" }) {
            store.blur = !store.blur
        }
        row("Atur ulang layar utama", { "\u203A" }) {
            AlertDialog.Builder(this)
                .setTitle("Atur ulang layar utama?")
                .setMessage("Folder, urutan ikon, dock, dan aplikasi tersembunyi akan dikembalikan ke awal.")
                .setPositiveButton("Atur ulang") { _, _ ->
                    store.reset()
                    d.dismiss()
                    refresh()
                }
                .setNegativeButton("Batal", null)
                .show()
        }
        row("Jadikan launcher default", { "\u203A" }) {
            try { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) } catch (e: Exception) { }
        }
        row("Versi", { VERSION }) { }

        val title = TextView(this).apply {
            text = "Pengaturan Launcher"
            textSize = 22f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(8), dp(4), dp(8), dp(8))
        }
        val scroll = ScrollView(this)
        scroll.addView(list)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(16), dp(14), dp(12))
            background = GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(0x66FFFFFF) }
            isClickable = true
        }
        panel.addView(title)
        panel.addView(scroll, LinearLayout.LayoutParams(-1, -2))
        val root = FrameLayout(this)
        root.setOnClickListener { d.dismiss() }
        root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply {
            setMargins(dp(20), dp(60), dp(20), dp(60))
        })
        d.setContentView(root)
        styleDialog(d)
        d.setOnDismissListener { if (dlg === d) dlg = null }
        dlg = d
        d.show()
    }
}

// rows > 0: tinggi baris = tinggi parent / rows (grid halaman home). rows == 0: wrap_content.
class ViewAdapter(private val ctx: Context, private val n: Int, private val rows: Int, private val make: (Int) -> View) :
    RecyclerView.Adapter<ViewAdapter.H>() {
    class H(v: FrameLayout) : RecyclerView.ViewHolder(v)
    override fun getItemCount() = n
    override fun onCreateViewHolder(p: ViewGroup, t: Int): H {
        val fallback = (100 * ctx.resources.displayMetrics.density).toInt()
        val h = if (rows == 0) -2 else if (p.height > 0) p.height / rows else fallback
        return H(FrameLayout(ctx).apply { layoutParams = RecyclerView.LayoutParams(-1, h) })
    }
    override fun onBindViewHolder(h: H, i: Int) {
        (h.itemView as FrameLayout).apply { removeAllViews(); addView(make(i)) }
    }
}

class PagerAdapter(private val a: MainActivity, private val pageCount: Int) :
    RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private class H(v: View) : RecyclerView.ViewHolder(v)
    override fun getItemCount() = pageCount + 1
    override fun getItemViewType(position: Int) = if (position < pageCount) 0 else 1
    override fun onCreateViewHolder(parent: ViewGroup, type: Int): RecyclerView.ViewHolder {
        val v: View = if (type == 0) a.pageView() else a.libraryView()
        v.layoutParams = ViewGroup.LayoutParams(-1, -1)
        return H(v)
    }
    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
        if (position < pageCount) {
            val rv = h.itemView as RecyclerView
            rv.tag = position
            val start = position * a.page
            val n = (a.store.entries.size - start).coerceIn(0, a.page)
            rv.adapter = ViewAdapter(a, n, MainActivity.ROWS) { a.entryCell(a.store.entries[start + it]) }
        }
    }
}

// Halaman-halaman isi folder (3 kolom, 9 ikon per halaman).
class FolderPagerAdapter(private val a: MainActivity, private val f: FolderEntry, private val pages: List<List<AppItem>>) :
    RecyclerView.Adapter<FolderPagerAdapter.FH>() {
    class FH(v: RecyclerView) : RecyclerView.ViewHolder(v)
    override fun getItemCount() = pages.size
    override fun onCreateViewHolder(p: ViewGroup, t: Int): FH {
        val rv = RecyclerView(a)
        rv.layoutManager = object : GridLayoutManager(a, 3) {
            override fun canScrollVertically() = false
        }
        rv.layoutParams = ViewGroup.LayoutParams(-1, -1)
        return FH(rv)
    }
    override fun onBindViewHolder(h: FH, i: Int) {
        val l = pages[i]
        (h.itemView as RecyclerView).adapter = ViewAdapter(a, l.size, 0) { a.cell(l[it], true, f) }
    }
}

class DotsView(c: Context) : View(c) {
    var pageCount = 0; set(v) { field = v; invalidate() }
    var pageIndex = 0; set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(canvas: Canvas) {
        val r = resources.displayMetrics.density * 3
        val gap = r * 5
        val x0 = (width - (pageCount - 1) * gap) / 2f
        for (i in 0 until pageCount) {
            p.color = if (i == pageIndex) Color.WHITE else 0x66FFFFFF
            canvas.drawCircle(x0 + i * gap, height / 2f, r, p)
        }
    }
}
