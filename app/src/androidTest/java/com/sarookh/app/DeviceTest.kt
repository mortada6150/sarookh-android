package com.sarookh.app

import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File

/** Real downloads on a real Android. Needs the network. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class DeviceTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val file = "https://github.com/yt-dlp/yt-dlp/releases/download/2025.11.12/yt-dlp.tar.gz"
    private val stream = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"

    private fun shot(name: String) {
        // The emulator's own launcher hangs and covers the screen with a warning.
        ins.uiAutomation.executeShellCommand("am force-stop com.google.android.apps.nexuslauncher").close()
        SystemClock.sleep(1500)
        val dir = File(App.app.getExternalFilesDir(null), "shots").apply { mkdirs() }
        ins.uiAutomation.takeScreenshot()?.let { b -> File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) } }
    }

    private fun home() = ActivityScenario.launch(MainActivity::class.java)

    private fun wait(id: String, ms: Long = 300_000): Item {
        val end = SystemClock.elapsedRealtime() + ms
        while (SystemClock.elapsedRealtime() < end) {
            val i = Store.get(id)!!
            if (i.status == Status.DONE || i.status == Status.ERROR) return i
            SystemClock.sleep(500)
        }
        return Store.get(id)!!
    }

    private fun size(i: Item) = App.app.contentResolver.openInputStream(android.net.Uri.parse(i.uri))!!.use { it.readBytes().size.toLong() }

    @Test fun a_home() { home().use { shot("1-home") } }

    @Test fun b_directFile_pauseAndResume() {
        home().use {
            val f = runBlocking { Engine.inspect(file) }
            assertEquals(file, f.direct); assertTrue(f.size > 1_000_000)
            Store.add(f.url, f.title, Choice(), f.direct)
            val id = Store.items.value[0].id
            SystemClock.sleep(400); DownloadService.stop(id); SystemClock.sleep(1200)
            DownloadService.resume(id)
            val i = wait(id)
            assertEquals(i.error, Status.DONE, i.status)
            assertEquals(f.size, size(i))
        }
    }

    @Test fun c_streamWithQuality() {
        home().use {
            val f = runBlocking { Engine.inspect(stream) }
            Log.i("Sarookh", "qualities ${f.qualities}")
            assertTrue(f.qualities.size > 1)
            Store.add(f.url, "test clip", Choice(false, f.qualities.last().height, "mp4"))
            val id = Store.items.value[0].id
                        val i = wait(id)
            assertEquals(i.error, Status.DONE, i.status)
            assertEquals("video/mp4", i.mime); assertTrue(size(i) > 500_000)
            shot("3-done")
        }
    }

    @Test fun c2_bestQualityByDefault() {
        home().use {
            Store.add(stream, "أعلى جودة", Choice())
            val id = Store.items.value[0].id
            val end = SystemClock.elapsedRealtime() + 60_000
            while (Store.get(id)!!.done < 3_000_000 && SystemClock.elapsedRealtime() < end) SystemClock.sleep(100)
            shot("2-downloading")
            val i = wait(id)
            assertEquals(i.error, Status.DONE, i.status)
            val h = android.media.MediaMetadataRetriever().run { setDataSource(App.app, android.net.Uri.parse(i.uri)); extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT) }
            assertEquals("1080", h)
        }
    }

    @Test fun d_mp3() {
        home().use {
            Store.add(stream, "test sound", Choice(true, 0, "mp3"))
            val i = wait(Store.items.value[0].id)
            assertEquals(i.error, Status.DONE, i.status); assertEquals("audio/mpeg", i.mime)
        }
    }

    @Test fun e_pageWithoutTool() = runBlocking {
        val h = PageSniffer.find("https://www.w3schools.com/html/html5_video.asp")
        Log.i("Sarookh", "sniffed $h"); assertNotNull(h)
    }

    @Test fun h_settings() {
        home().use {
            ins.uiAutomation.executeShellCommand("am force-stop com.google.android.apps.nexuslauncher").close()
            SystemClock.sleep(2500)
            val x = App.app.resources.displayMetrics
            ins.uiAutomation.executeShellCommand("input tap ${(x.widthPixels * .16f).toInt()} ${(x.density * 85).toInt()}").close()
            SystemClock.sleep(2500); shot("6-settings")
        }
    }

    @Test fun f_shareSheet() {
        val i = Intent(App.app, ShareActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "clip $stream").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        App.app.startActivity(i); SystemClock.sleep(2000); shot("4-share-reading"); SystemClock.sleep(18_000); shot("5-share-quality")
    }

    /** Social sites often refuse data centers, so this reports instead of failing. */
    @Test fun g_sites() {
        for (u in listOf("https://www.youtube.com/watch?v=aqz-KE-bpKQ", "https://x.com/NASA/status/1410624005669699587")) {
            val r = runCatching { runBlocking { Engine.inspect(u) } }
            Log.i("Sarookh", "$u -> ${r.getOrNull()?.let { "${it.title} ${it.qualities}" } ?: r.exceptionOrNull()?.message}")
        }
        Log.i("Sarookh", "tool ${runBlocking { Engine.toolVersion() }}")
    }
}
