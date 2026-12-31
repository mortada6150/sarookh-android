package com.sarookh.app

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var lock: PowerManager.WakeLock
    private val cm by lazy { getSystemService(ConnectivityManager::class.java) }
    private val net = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(n: Network, c: NetworkCapabilities) = pump()
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sarookh:download")
        cm.registerDefaultNetworkCallback(net)
        scope.launch { while (true) { delay(1000); getSystemService(NotificationManager::class.java).notify(1, progress()); pump() } }
    }

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        ServiceCompat.startForeground(this, 1, progress(), if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        pump()
        return START_NOT_STICKY
    }

    // Android caps background transfers at six hours a day: leave the rest queued.
    override fun onTimeout(startId: Int, type: Int) { jobs.keys.forEach { stop(it, Status.QUEUED) }; stopSelf() }

    private fun allowed() = !Store.settings.value.wifiOnly ||
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true

    @Synchronized
    private fun pump() {
        val ok = allowed()
        val queued = Store.items.value.filter { it.status == Status.QUEUED }
        if (ok) for (it in queued.reversed()) {
            if (jobs.size >= Store.settings.value.parallel) break
            if (!jobs.containsKey(it.id)) begin(it)
        } else queued.filter { it.stage != WAIT }.forEach { q -> Store.change(q.id, save = false) { it.copy(stage = WAIT) } }
        if (jobs.isEmpty()) {
            if (lock.isHeld) lock.release()
            if (queued.isEmpty()) stopSelf()
        } else if (!lock.isHeld) lock.acquire(6 * 3600_000L)
    }

    private fun begin(item: Item) {
        Store.change(item.id) { it.copy(status = Status.ACTIVE, error = "", stage = "بيبدأ", speed = 0) }
        val job = App.scope.launch(start = CoroutineStart.LAZY) {
            try {
                Engine.download(Store.get(item.id) ?: return@launch)
                Store.get(item.id)?.let { finished(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Store.change(item.id) { it.copy(status = Status.ERROR, error = if (e is SarookhError) e.message!! else explain(e.message), stage = "", speed = 0) }
            }
        }
        jobs[item.id] = job
        job.invokeOnCompletion { jobs.remove(item.id, job); pump() }
        job.start()
    }

    private fun openApp() = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun progress(): Notification {
        val a = Store.items.value.filter { it.status == Status.ACTIVE }
        val one = a.singleOrNull()
        val pct = one?.fraction?.times(100)?.toInt() ?: 0
        return NotificationCompat.Builder(this, "run").setSmallIcon(R.drawable.ic_note).setColor(0xFF2347C5.toInt())
            .setContentTitle(one?.title ?: if (a.isEmpty()) "صاروخ" else "${a.size} تحميلات شغالة")
            .setContentText(listOf(if (pct > 0) "$pct%" else one?.stage.orEmpty(), bytes(a.sumOf { it.speed }).let { if (it.isEmpty()) "" else "\u200E$it/s" }).filter { it.isNotEmpty() }.joinToString("، "))
            .setProgress(100, pct, one == null || one.total <= 0).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(openApp()).build()
    }

    private fun finished(i: Item) {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        val view = PendingIntent.getActivity(this, i.id.hashCode(), viewIntent(i), PendingIntent.FLAG_IMMUTABLE)
        getSystemService(NotificationManager::class.java).notify(i.id.hashCode(), NotificationCompat.Builder(this, "done").setSmallIcon(R.drawable.ic_note)
            .setColor(0xFF2347C5.toInt()).setContentTitle("خلص التحميل").setContentText(i.title).setAutoCancel(true).setContentIntent(view).build())
    }

    override fun onDestroy() {
        cm.unregisterNetworkCallback(net)
        scope.cancel()
        if (lock.isHeld) lock.release()
        super.onDestroy()
    }

    companion object {
        const val WAIT = "مستني واي فاي"
        private val jobs = ConcurrentHashMap<String, Job>()

        fun kick() {
            if (Store.items.value.none { it.status == Status.QUEUED }) return
            // Refused only when the app isn't on screen; it resumes on next open.
            runCatching { ContextCompat.startForegroundService(App.app, Intent(App.app, DownloadService::class.java)) }
        }

        fun stop(id: String, to: Status = Status.PAUSED) {
            Store.change(id) { if (it.status == Status.ACTIVE || it.status == Status.QUEUED) it.copy(status = to, stage = "", speed = 0) else it }
            jobs[id]?.cancel()
        }

        fun resume(id: String) {
            Store.change(id) { it.copy(status = Status.QUEUED, error = "", stage = "") }
            kick()
        }
    }
}

fun viewIntent(i: Item): Intent = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(i.uri), i.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
fun shareIntent(i: Item): Intent = Intent.createChooser(Intent(Intent.ACTION_SEND).setType(i.mime).putExtra(Intent.EXTRA_STREAM, Uri.parse(i.uri)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)
