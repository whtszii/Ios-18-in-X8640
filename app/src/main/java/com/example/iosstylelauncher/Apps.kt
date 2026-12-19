package com.example.iosstylelauncher

import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Process
import android.os.UserHandle
import android.util.LruCache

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

    fun load() {
        apps = la.getActivityList(null, Process.myUserHandle())
            .filter { it.componentName.packageName != ctx.packageName }
            .map { AppItem(it.label.toString(), it) }
            .sortedBy { it.label.lowercase() }
        cache.evictAll()
    }

    fun launch(app: AppItem) {
        la.startMainActivity(app.component, app.info.user, null, null)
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
        return bmp
    }
}
