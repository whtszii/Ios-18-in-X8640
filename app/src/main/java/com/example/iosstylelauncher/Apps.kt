package com.example.iosstylelauncher

import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Process
import android.os.UserHandle
import android.util.LruCache
import android.view.View

class AppItem(val label: String, val info: LauncherActivityInfo) {
    val component: ComponentName get() = info.componentName
    val pkg: String get() = info.componentName.packageName
    val category: Int get() = info.applicationInfo.category
}

fun catName(c: Int) = when (c) {
    ApplicationInfo.CATEGORY_SOCIAL -> "Sosial"
    ApplicationInfo.CATEGORY_GAME -> "Permainan"
    ApplicationInfo.CATEGORY_VIDEO, ApplicationInfo.CATEGORY_IMAGE -> "Foto & Video"
    ApplicationInfo.CATEGORY_AUDIO -> "Musik"
    ApplicationInfo.CATEGORY_NEWS -> "Berita"
    ApplicationInfo.CATEGORY_MAPS -> "Peta"
    ApplicationInfo.CATEGORY_PRODUCTIVITY -> "Produktivitas"
    else -> "Lainnya"
}

class AppRepo(private val ctx: Context) {
    private val la = ctx.getSystemService(LauncherApps::class.java)
    private val cache = LruCache<String, Bitmap>(150)
    private val px = (60 * ctx.resources.displayMetrics.density).toInt()
    var apps: List<AppItem> = emptyList()
        private set

    // 0 = normal, 1 = gelap, 2 = berwarna (tinted)
    var style = 0

    fun clearCache() = cache.evictAll()

    fun load() {
        apps = la.getActivityList(null, Process.myUserHandle())
            .filter { it.componentName.packageName != ctx.packageName }
            .map { AppItem(it.label.toString(), it) }
            .sortedBy { it.label.lowercase() }
        cache.evictAll()
    }

    // Jika src diberikan, aplikasi dibuka dengan animasi membesar dari ikon (seperti iOS).
    fun launch(app: AppItem, src: View? = null) {
        try {
            val opts = if (src != null && src.width > 0)
                ActivityOptions.makeScaleUpAnimation(src, 0, 0, src.width, src.height).toBundle()
            else null
            la.startMainActivity(app.component, app.info.user, null, opts)
        } catch (e: Exception) {
            // Aplikasi dinonaktifkan atau tidak bisa dibuka: abaikan.
        }
    }

    fun registerCallback(onChange: () -> Unit) {
        la.registerCallback(object : LauncherApps.Callback() {
            override fun onPackageRemoved(p: String, u: UserHandle) = onChange()
            override fun onPackageAdded(p: String, u: UserHandle) = onChange()
            override fun onPackageChanged(p: String, u: UserHandle) = onChange()
            override fun onPackagesAvailable(p: Array<out String>, u: UserHandle, r: Boolean) = onChange()
            override fun onPackagesUnavailable(p: Array<out String>, u: UserHandle, r: Boolean) = onChange()
        })
    }

    fun icon(app: AppItem): Bitmap {
        val key = app.component.flattenToString()
        return cache.get(key) ?: render(app).also { cache.put(key, it) }
    }

    // Ikon folder: kotak transparan berisi pratinjau 3x3 ikon di dalamnya.
    fun folderIcon(apps: List<AppItem>): Bitmap {
        val key = "folder:" + style + ":" + apps.joinToString(",") { it.component.flattenToString() }
        return cache.get(key) ?: renderFolder(apps).also { cache.put(key, it) }
    }

    // Ikon dipotong menjadi rounded-square (radius ~22,37% seperti gaya iOS).
    private fun render(app: AppItem): Bitmap {
        val d = app.info.getBadgedIcon(0)
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val r = px * 0.2237f
        c.clipPath(Path().apply { addRoundRect(0f, 0f, px.toFloat(), px.toFloat(), r, r, Path.Direction.CW) })
        if (d !is AdaptiveIconDrawable) c.drawColor(Color.WHITE)
        d.setBounds(0, 0, px, px)
        d.draw(c)
        return stylize(bmp)
    }

    private fun stylize(src: Bitmap): Bitmap {
        if (style == 0) return src
        val cm = ColorMatrix()
        if (style == 1) {
            cm.setScale(0.5f, 0.5f, 0.5f, 1f)
        } else {
            cm.setSaturation(0f)
            val tint = ColorMatrix()
            tint.setScale(0.55f, 0.75f, 1f, 1f)
            cm.postConcat(tint)
        }
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.colorFilter = ColorMatrixColorFilter(cm)
        Canvas(out).drawBitmap(src, 0f, 0f, p)
        return out
    }

    private fun renderFolder(apps: List<AppItem>): Bitmap {
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG)
        bg.color = 0x66FFFFFF
        val r = px * 0.2237f
        c.drawRoundRect(0f, 0f, px.toFloat(), px.toFloat(), r, r, bg)
        val pad = px * 0.10f
        val cell = (px - 2 * pad) / 3f
        val ip = cell * 0.82f
        val off = (cell - ip) / 2f
        val bp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        for ((i, a) in apps.take(9).withIndex()) {
            val x = pad + (i % 3) * cell + off
            val y = pad + (i / 3) * cell + off
            c.drawBitmap(icon(a), null, RectF(x, y, x + ip, y + ip), bp)
        }
        return bmp
    }
}
