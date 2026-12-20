package com.example.iosstylelauncher

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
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
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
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
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2

class MainActivity : ComponentActivity() {
    companion object {
        const val COLS = 4
        const val ROWS = 6
        const val PAGE = COLS * ROWS
    }

    lateinit var repo: AppRepo
    lateinit var store: HomeStore
    var editMode = false
        private set
    private lateinit var pager: ViewPager2
    private lateinit var dots: DotsView
    private lateinit var dock: LinearLayout
    private lateinit var editBar: LinearLayout
    private lateinit var styleBtn: TextView
    private lateinit var gestures: GestureDetector
    private val selected = HashSet<String>()
    private var dlg: Dialog? = null
    private val backCb = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (editMode) setEdit(false) else pager.setCurrentItem(0, true)
        }
    }

    fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        repo = AppRepo(this)
        store = HomeStore(this)
        repo.style = store.iconStyle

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
        styleBtn = pill("") { cycleStyle() }
        editBar.addView(styleBtn, pillLp())
        editBar.addView(pill("Buat folder") { makeFolder() }, pillLp())
        editBar.addView(pill("Selesai") { setEdit(false) }, pillLp())
        updateStyleLabel()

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
        val pages = (store.entries.size + PAGE - 1) / PAGE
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
        return pkgs.mapNotNull { p -> repo.apps.firstOrNull { it.pkg == p } }.take(4)
    }

    // ---------- Mode edit ----------

    private fun setEdit(on: Boolean) {
        dlg?.dismiss()
        editMode = on
        selected.clear()
        editBar.visibility = if (on) View.VISIBLE else View.GONE
        updateStyleLabel()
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

    private fun updateStyleLabel() {
        val names = arrayOf("Normal", "Gelap", "Warna")
        styleBtn.text = "Ikon: " + names[repo.style]
    }

    private fun cycleStyle() {
        repo.style = (repo.style + 1) % 3
        store.iconStyle = repo.style
        repo.clearCache()
        updateStyleLabel()
        buildDock()
        rebuild()
    }

    private fun makeFolder() {
        val picked = store.entries.filterIsInstance<AppEntry>()
            .filter { it.app.component.flattenToString() in selected }
        if (picked.size < 2) {
            Toast.makeText(this, "Ketuk minimal 2 aplikasi dulu", Toast.LENGTH_SHORT).show()
            return
        }
        val at = store.entries.indexOf(picked[0])
        val cat = catName(picked[0].app.category)
        val folder = FolderEntry(if (cat == "Lainnya") "Folder" else cat, picked.map { it.app }.toMutableList())
        store.entries.removeAll(picked.toSet())
        store.entries.add(minOf(at, store.entries.size), folder)
        selected.clear()
        store.save()
        rebuild()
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
        store.save()
        dlg?.dismiss()
        rebuild()
    }

    private fun toggleDock(app: AppItem) {
        val i = store.dock.indexOfFirst { it.component == app.component }
        if (i >= 0) {
            store.dock.removeAt(i)
            store.entries.add(AppEntry(app))
        } else {
            if (store.dock.size >= 4) {
                Toast.makeText(this, "Dock penuh (maksimal 4)", Toast.LENGTH_SHORT).show()
                return
            }
            store.detach(app)
            store.dock.add(app)
        }
        store.save()
        dlg?.dismiss()
        buildDock()
        rebuild()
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
        rv.layoutManager = object : GridLayoutManager(this, COLS) {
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
                val page = (r.tag as? Int) ?: return false
                val from = vh.bindingAdapterPosition
                val to = t.bindingAdapterPosition
                if (from < 0 || to < 0) return false
                val base = page * PAGE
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
        val key = app.component.flattenToString()
        val selectable = editMode && label && folder == null
        if (label) minimumHeight = dp(100)
        addView(ImageView(context).apply { setImageBitmap(repo.icon(app)) }, LinearLayout.LayoutParams(dp(60), dp(60)))
        if (label) addView(labelView(app.label), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        if (selectable) {
            alpha = if (key in selected) 0.4f else 1f
            jiggle(this)
        }
        setOnClickListener {
            if (selectable) {
                if (!selected.add(key)) selected.remove(key)
                alpha = if (key in selected) 0.4f else 1f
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
        addView(ImageView(context).apply { setImageBitmap(repo.folderIcon(f.apps)) }, LinearLayout.LayoutParams(dp(60), dp(60)))
        addView(labelView(f.name), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        if (editMode) jiggle(this)
        setOnClickListener { openFolder(f) }
    }

    private fun showMenu(anchor: View, app: AppItem, folder: FolderEntry?) {
        val pm = PopupMenu(this, anchor)
        val inDock = store.dock.any { it.component == app.component }
        pm.menu.add(0, 1, 0, "Edit layar utama")
        pm.menu.add(0, 2, 1, "Info aplikasi")
        pm.menu.add(0, 3, 2, "Copot pemasangan")
        pm.menu.add(0, 4, 3, if (inDock) "Hapus dari Dock" else "Tambah ke Dock")
        if (folder != null) pm.menu.add(0, 5, 4, "Keluarkan dari folder")
        pm.setOnMenuItemClickListener { item ->
            val u = Uri.parse("package:" + app.pkg)
            when (item.itemId) {
                1 -> setEdit(true)
                2 -> startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, u))
                3 -> startActivity(Intent(Intent.ACTION_DELETE, u))
                4 -> toggleDock(app)
                5 -> if (folder != null) ejectFromFolder(folder, app)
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            val lp = w.attributes
            lp.blurBehindRadius = 50
            w.attributes = lp
        }
    }

    private fun openFolder(f: FolderEntry) {
        dlg?.dismiss()
        val d = Dialog(this, android.R.style.Theme_Translucent_NoTitleBar)
        val rows = (f.apps.size + COLS - 1) / COLS
        val rv = RecyclerView(this)
        rv.layoutManager = GridLayoutManager(this, COLS)
        rv.adapter = ViewAdapter(this, f.apps.size, 0) { cell(f.apps[it], true, f) }
        val name = EditText(this).apply {
            setText(f.name)
            setTextColor(Color.WHITE)
            textSize = 22f
            gravity = Gravity.CENTER
            setSingleLine()
            background = null
            setTypeface(typeface, Typeface.BOLD)
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(16))
            background = GradientDrawable().apply { cornerRadius = dp(32).toFloat(); setColor(0x55FFFFFF) }
            isClickable = true
        }
        panel.addView(name, LinearLayout.LayoutParams(-1, -2))
        panel.addView(rv, LinearLayout.LayoutParams(-1, minOf(rows * dp(100), dp(420))))
        val root = FrameLayout(this)
        root.setOnClickListener { d.dismiss() }
        root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply {
            setMargins(dp(20), dp(60), dp(20), dp(60))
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
    }

    // Halaman terakhir: Pustaka Aplikasi (dikelompokkan per kategori).
    fun libraryView(): View {
        val groups = repo.apps.groupBy { catName(it.category) }.entries
            .sortedWith(compareBy({ it.key == "Lainnya" }, { it.key }))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), 0) }
        col.addView(TextView(this).apply {
            text = "Pustaka Aplikasi"; textSize = 26f; setTextColor(Color.WHITE); setTypeface(typeface, Typeface.BOLD)
        })
        col.addView(TextView(this).apply {
            text = "Telusuri aplikasi"; setTextColor(0xCCFFFFFF.toInt()); setPadding(dp(16), dp(10), dp(16), dp(10))
            background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(0x40FFFFFF) }
            setOnClickListener { showList(null, repo.apps) }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12); bottomMargin = dp(8) })
        col.addView(RecyclerView(this).apply {
            layoutManager = GridLayoutManager(context, 2)
            adapter = ViewAdapter(this@MainActivity, groups.size, 0) { card(groups[it].key, groups[it].value) }
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        return col
    }

    private fun card(title: String, apps: List<AppItem>): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(8), dp(8), dp(8), dp(8))
        addView(GridLayout(context).apply {
            columnCount = 2
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(0x40FFFFFF) }
            apps.take(4).forEach {
                addView(ImageView(context).apply { setImageBitmap(repo.icon(it)) }, GridLayout.LayoutParams().apply {
                    width = dp(44); height = dp(44); setMargins(dp(5), dp(5), dp(5), dp(5))
                })
            }
        })
        addView(TextView(context).apply { text = title; setTextColor(Color.WHITE); textSize = 12f; gravity = Gravity.CENTER })
        setOnClickListener { showList(title, apps) }
    }

    // title == null berarti mode pencarian (Spotlight).
    fun showList(title: String?, apps: List<AppItem>) {
        dlg?.dismiss()
        val d = Dialog(this, android.R.style.Theme_Translucent_NoTitleBar)
        val rv = RecyclerView(this)
        rv.layoutManager = GridLayoutManager(this, COLS)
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
            col.addView(TextView(this).apply { text = title; textSize = 24f; setTextColor(Color.WHITE) })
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
            val start = position * MainActivity.PAGE
            val n = (a.store.entries.size - start).coerceIn(0, MainActivity.PAGE)
            rv.adapter = ViewAdapter(a, n, MainActivity.ROWS) { a.entryCell(a.store.entries[start + it]) }
        }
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
