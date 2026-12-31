package com.sarookh.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.io.File
import java.util.UUID

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        app = this
        getSystemService(NotificationManager::class.java).run {
            createNotificationChannel(NotificationChannel("run", "التحميل الشغال", NotificationManager.IMPORTANCE_LOW))
            createNotificationChannel(NotificationChannel("done", "التحميل خلص", NotificationManager.IMPORTANCE_DEFAULT))
        }
        Store.load()
        scope.launch { Engine.autoUpdate() }
    }

    companion object {
        lateinit var app: App
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

data class Settings(
    val height: Int = 0,
    val ask: Boolean = true,
    val format: String = "mp4",
    val wifiOnly: Boolean = false,
    val parallel: Int = 3,
)

object Store {
    val items = MutableStateFlow<List<Item>>(emptyList())
    val settings = MutableStateFlow(Settings())
    private val file get() = File(App.app.filesDir, "items.json")
    val prefs get() = App.app.getSharedPreferences("settings", Context.MODE_PRIVATE)!!

    fun load() {
        items.value = runCatching { JSONArray(file.readText()).let { a -> List(a.length()) { Item.from(a.getJSONObject(it)) } } }.getOrDefault(emptyList())
        prefs.run {
            settings.value = Settings(getInt("height", 0), getBoolean("ask", true), getString("format", "mp4")!!, getBoolean("wifi", false), getInt("parallel", 3))
        }
        val keep = items.value.map { it.id }.toSet()
        workRoot().listFiles()?.filter { it.name !in keep }?.forEach { it.deleteRecursively() }
    }

    @Synchronized
    fun save() {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(JSONArray(items.value.map { it.toJson() }).toString())
        tmp.renameTo(file)
    }

    fun set(s: Settings) {
        settings.value = s
        prefs.edit { putInt("height", s.height); putBoolean("ask", s.ask); putString("format", s.format); putBoolean("wifi", s.wifiOnly); putInt("parallel", s.parallel) }
        DownloadService.kick()
    }

    fun change(id: String, save: Boolean = true, f: (Item) -> Item) {
        items.update { l -> l.map { if (it.id == id) f(it) else it } }
        if (save) save()
    }

    fun get(id: String) = items.value.firstOrNull { it.id == id }

    fun add(url: String, title: String, choice: Choice, direct: String? = null, referer: String? = null) {
        val it = Item(UUID.randomUUID().toString().take(12), url, title, choice, direct, referer)
        items.update { l -> listOf(it) + l }
        save()
        DownloadService.kick()
    }

    fun remove(id: String) {
        DownloadService.stop(id)
        items.update { l -> l.filter { it.id != id } }
        save()
        App.scope.launch { workDir(id).deleteRecursively() }
    }

    private fun workRoot() = File(App.app.getExternalFilesDir(null) ?: App.app.filesDir, "work")
    fun workDir(id: String) = File(workRoot(), id)
}
