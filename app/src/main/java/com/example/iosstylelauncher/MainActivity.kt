package com.example.iosstylelauncher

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
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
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
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doOnTextChanged
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2

class MainActivity : ComponentActivity() {
    companion object { const val COLS = 4; const val ROWS = 6 }

    lateinit var repo: AppRepo
    private lateinit var pager: ViewPager2
    private lateinit var dots: DotsView
    private lateinit var dock: LinearLayout
    private var dlg: Dialog? = null
    private val backCb = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { pager.setCurrentItem(0, true) }
    }

    fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        repo = AppRepo(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        pager = ViewPager2(this)
        dots = DotsView(this)
        dock = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { cornerRadius = dp(30).toFloat(); setColor(0x40FFFFFF) }
        }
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
            override fun onPageSelected(position: Int) { dots.pageIndex = position; backCb.isEnabled = position != 0 }
        })
        onBackPressedDispatcher.addCallback(this, backCb)
        repo.registerCallback { refresh() }
        refresh()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_MAIN) { dlg?.dismiss(); pager.setCurrentItem(0, true) }
    }

    override fun onStop() { dlg?.dismiss(); super.onStop() }

    private fun refresh() {
        val cur = if (pager.adapter == null) 0 else pager.currentItem
        repo.load()
        val dockApps = defaultDock()
        val home = repo.apps.filter { a -> dockApps.none { it.component == a.component } }.chunked(COLS * ROWS)
        dock.removeAllViews()
        dockApps.forEach { dock.addView(cell(it, false), LinearLayout.LayoutParams(0, -1, 1f)) }
        pager.adapter = PagerAdapter(this, home)
        pager.setCurrentItem(minOf(cur, home.size), false)
        dots.pageCount = home.size + 1
        dots.pageIndex = pager.currentItem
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

    fun cell(app: AppItem, label: Boolean = true): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        if (label) minimumHeight = dp(100)
        addView(ImageView(context).apply { setImageBitmap(repo.icon(app)) }, LinearLayout.LayoutParams(dp(60), dp(60)))
        if (label) addView(TextView(context).apply {
            text = app.label; setTextColor(Color.WHITE); textSize = 11f; maxLines = 1
            ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER
            setShadowLayer(4f, 0f, 1f, 0x99000000.toInt())
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        setOnClickListener { repo.launch(app) }
        setOnLongClickListener { menu(this, app); true }
    }

    private fun menu(anchor: View, app: AppItem) {
        PopupMenu(this, anchor).apply {
            menu.add(0, 1, 0, "Info aplikasi")
            menu.add(0, 2, 1, "Copot pemasangan")
            setOnMenuItemClickListener {
                val u = Uri.parse("package:" + app.pkg)
                when (it.itemId) {
                    1 -> startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, u))
                    2 -> startActivity(Intent(Intent.ACTION_DELETE, u))
                }
                true
            }
            show()
        }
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

    // title == null berarti mode pencarian.
    fun showList(title: String?, apps: List<AppItem>) {
        val d = Dialog(this, android.R.style.Theme_Material_NoActionBar)
        val rv = RecyclerView(this).apply { layoutManager = GridLayoutManager(context, COLS) }
        fun fill(l: List<AppItem>) { rv.adapter = ViewAdapter(this@MainActivity, l.size, 0) { cell(l[it]) } }
        fill(apps)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(56), dp(16), 0) }
        if (title == null) col.addView(EditText(this).apply {
            hint = "Telusuri aplikasi"; setTextColor(Color.WHITE); setHintTextColor(0x99FFFFFF.toInt()); setSingleLine()
            doOnTextChanged { t, _, _, _ -> fill(apps.filter { it.label.contains(t.toString(), true) }) }
        }) else col.addView(TextView(this).apply { text = title; textSize = 24f; setTextColor(Color.WHITE) })
        col.addView(rv, LinearLayout.LayoutParams(-1, 0, 1f))
        d.setContentView(col)
        d.window?.apply {
            setLayout(-1, -1)
            setBackgroundDrawable(ColorDrawable(0xF0111114.toInt()))
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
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

class PagerAdapter(private val a: MainActivity, private val pages: List<List<AppItem>>) :
    RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private class H(v: View) : RecyclerView.ViewHolder(v)
    override fun getItemCount() = pages.size + 1
    override fun getItemViewType(position: Int) = if (position < pages.size) 0 else 1
    override fun onCreateViewHolder(parent: ViewGroup, type: Int): RecyclerView.ViewHolder {
        val v: View = if (type == 0) RecyclerView(a).apply {
            layoutManager = object : GridLayoutManager(a, MainActivity.COLS) { override fun canScrollVertically() = false }
            overScrollMode = View.OVER_SCROLL_NEVER
        } else a.libraryView()
        v.layoutParams = ViewGroup.LayoutParams(-1, -1)
        return H(v)
    }
    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
        if (position < pages.size) {
            (h.itemView as RecyclerView).adapter =
                ViewAdapter(a, pages[position].size, MainActivity.ROWS) { a.cell(pages[position][it]) }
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
