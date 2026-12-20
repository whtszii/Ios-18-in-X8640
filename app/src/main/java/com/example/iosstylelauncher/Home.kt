package com.example.iosstylelauncher

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

sealed class Entry
class AppEntry(val app: AppItem) : Entry()
class FolderEntry(var name: String, val apps: MutableList<AppItem>) : Entry()

// Menyimpan susunan layar utama (urutan, folder, dock) dan gaya ikon di SharedPreferences.
class HomeStore(ctx: Context) {
    private val sp = ctx.getSharedPreferences("home_layout", Context.MODE_PRIVATE)
    val entries = mutableListOf<Entry>()
    val dock = mutableListOf<AppItem>()

    var iconStyle: Int
        get() = sp.getInt("style", 0)
        set(v) { sp.edit().putInt("style", v).apply() }

    private fun key(a: AppItem) = a.component.flattenToString()

    // Cocokkan susunan tersimpan dengan aplikasi yang terpasang saat ini.
    fun sync(all: List<AppItem>, defaultDock: () -> List<AppItem>) {
        val byKey = all.associateBy { key(it) }
        val used = HashSet<String>()
        entries.clear()
        dock.clear()

        fun grab(k: String): AppItem? {
            val a = byKey[k] ?: return null
            return if (used.add(k)) a else null
        }

        val savedDock = sp.getString("dock", null)
        if (savedDock != null) {
            try {
                val arr = JSONArray(savedDock)
                for (i in 0 until arr.length()) {
                    val a = grab(arr.getString(i))
                    if (a != null) dock.add(a)
                }
            } catch (e: Exception) {
                dock.clear(); used.clear()
            }
        } else {
            for (d in defaultDock()) {
                val a = grab(key(d))
                if (a != null) dock.add(a)
            }
        }
        val dockKeys = HashSet<String>(used)

        val saved = sp.getString("layout", null)
        if (saved != null) {
            try {
                val arr = JSONArray(saved)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    if (o.getString("t") == "a") {
                        val a = grab(o.getString("c"))
                        if (a != null) entries.add(AppEntry(a))
                    } else {
                        val ks = o.getJSONArray("c")
                        val list = mutableListOf<AppItem>()
                        for (j in 0 until ks.length()) {
                            val a = grab(ks.getString(j))
                            if (a != null) list.add(a)
                        }
                        if (list.size >= 2) entries.add(FolderEntry(o.optString("n", "Folder"), list))
                        else if (list.size == 1) entries.add(AppEntry(list[0]))
                    }
                }
            } catch (e: Exception) {
                entries.clear(); used.clear(); used.addAll(dockKeys)
            }
        }

        // Aplikasi baru (belum ada di susunan) ditaruh di akhir.
        for (a in all) {
            if (used.add(key(a))) entries.add(AppEntry(a))
        }
        save()
    }

    fun save() {
        val arr = JSONArray()
        for (e in entries) {
            val o = JSONObject()
            when (e) {
                is AppEntry -> { o.put("t", "a"); o.put("c", key(e.app)) }
                is FolderEntry -> {
                    o.put("t", "f"); o.put("n", e.name)
                    val ks = JSONArray()
                    for (a in e.apps) ks.put(key(a))
                    o.put("c", ks)
                }
            }
            arr.put(o)
        }
        val d = JSONArray()
        for (a in dock) d.put(key(a))
        sp.edit().putString("layout", arr.toString()).putString("dock", d.toString()).apply()
    }

    // Keluarkan aplikasi dari layar utama / folder (dipakai saat dipindah ke dock).
    fun detach(app: AppItem) {
        val it = entries.listIterator()
        while (it.hasNext()) {
            val e = it.next()
            if (e is AppEntry && e.app.component == app.component) {
                it.remove()
            } else if (e is FolderEntry && e.apps.any { a -> a.component == app.component }) {
                e.apps.removeAll { a -> a.component == app.component }
                if (e.apps.size <= 1) {
                    it.remove()
                    for (a in e.apps) it.add(AppEntry(a))
                }
            }
        }
    }
}
