package com.sarookh.app

import android.content.ContentValues
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.core.content.edit
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

const val UA = "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Mobile Safari/537.36"
const val REPO = "mortada6150/sarookh-android"
private const val TAG = "Sarookh"
private const val HOUR = 3600_000L
private const val WEEK = 7 * 24 * 3600_000L

object Engine {
    private val ready = Mutex()
    private var inited = false
    /** Page answers from the quality sheet, reused so the site isn't asked twice. */
    private val infos = ConcurrentHashMap<String, Pair<Long, String>>()

    private suspend fun prepare() = ready.withLock {
        if (!inited) withContext(Dispatchers.IO) {
            YoutubeDL.init(App.app)
            FFmpeg.init(App.app)
            inited = true
        }
    }

    suspend fun toolVersion(): String { prepare(); return YoutubeDL.versionName(App.app) ?: "" }

    /** Replacing the tool under a running download would break it. */
    private val gate = Mutex()
    private var running = 0

    suspend fun updateTool() = gate.withLock {
        if (running > 0) throw SarookhError("استنى التحميلات الشغالة تخلص وبعدين حدّث")
        prepare()
        withContext(Dispatchers.IO) { YoutubeDL.updateYoutubeDL(App.app, YoutubeDL.UpdateChannel._STABLE) }
        Store.prefs.edit { putLong("toolAt", System.currentTimeMillis()) }
    }

    /** Sites change often, and an old tool is the usual reason a video fails. */
    private var triedAt = 0L
    suspend fun autoUpdate() {
        val now = System.currentTimeMillis()
        if (now - Store.prefs.getLong("toolAt", 0) < WEEK || now - triedAt < HOUR) return
        triedAt = now
        runCatching { updateTool() }.onFailure { Log.w(TAG, "tool update", it) }
    }

    private suspend fun yt(args: List<Pair<String, String?>>, url: String?, id: String, onLine: (String) -> Unit = {}): String {
        prepare()
        val r = YoutubeDLRequest(listOfNotNull(url))
        args.forEach { (k, v) -> if (v == null) r.addOption(k) else r.addOption(k, v) }
        gate.withLock { running++ } // also waits for an update that is under way
        return try {
            coroutineScope {
                // The tool blocks its thread, so pausing means ending its process.
                val killer = launch(Dispatchers.Default) { try { awaitCancellation() } finally { YoutubeDL.destroyProcessById(id) } }
                val out = withContext(Dispatchers.IO) { YoutubeDL.execute(r, id) { _, _, line -> onLine(line) }.out }
                killer.cancel()
                out
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "tool failed: ${e.message?.takeLast(1500)}")
            throw SarookhError(explain(e.message))
        } finally {
            withContext(NonCancellable) { gate.withLock { running-- } }
        }
    }

    private val common = listOf("--ignore-config" to null, "--no-warnings" to null, "--socket-timeout" to "20")
    // A post can hold several clips; a playlist link should not bring hundreds.
    private fun scope(url: String) = listOf("--no-playlist" to null, "--playlist-items" to if (isHost(url, "x.com", "twitter.com", "instagram.com", "facebook.com")) "1:10" else "1")

    suspend fun inspect(url: String): Found {
        if (isHost(url, *THREADS)) return sniff(url) ?: throw SarookhError("مفيش فيديو ظاهر في البوست ده، أو صاحبه مخليه خاص")
        if (!isHost(url, *SOCIAL)) probe(url)?.let { return it }
        return try {
            val json = yt(common + scope(url) + ("-J" to null), url, "i" + UUID.randomUUID())
            val start = json.indexOf('{')
            if (start < 0) throw SarookhError(explain(null))
            val clean = json.substring(start)
            val multi = JSONObject(clean).optJSONArray("entries") != null
            if (!multi) infos[url] = System.currentTimeMillis() to clean
            parseInfo(url, clean)
        } catch (e: SarookhError) {
            (if (isHost(url, *SOCIAL)) null else sniff(url)) ?: throw e
        }
    }

    private suspend fun sniff(page: String): Found? {
        val hit = PageSniffer.find(page) ?: return null
        if (hit.stream) return Found(hit.url, hit.title, siteName(page), referer = page)
        val f = probe(hit.url, page) ?: return Found(hit.url, hit.title, siteName(page), direct = hit.url, referer = page)
        val ext = f.title.substringAfterLast('.', "mp4").takeIf { it.length <= 4 } ?: "mp4"
        return f.copy(url = page, title = cleanName(hit.title) + "." + ext, site = siteName(page), referer = page)
    }

    private fun open(url: String, referer: String?, range: String?): HttpURLConnection {
        var target = URL(url)
        repeat(8) {
            val c = target.openConnection() as HttpURLConnection
            c.connectTimeout = 15000; c.readTimeout = 25000; c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", UA)
            c.setRequestProperty("Accept-Encoding", "identity")
            referer?.let { r -> c.setRequestProperty("Referer", r) }
            range?.let { r -> c.setRequestProperty("Range", r) }
            if (c.responseCode !in listOf(301, 302, 303, 307, 308)) return c
            val next = URL(target, c.getHeaderField("Location") ?: throw IOException("redirect"))
            c.disconnect()
            if (next.protocol != "http" && next.protocol != "https") throw IOException("redirect")
            target = next
        }
        throw IOException("too many redirects")
    }

    private fun total(c: HttpURLConnection) =
        if (c.responseCode == 206) c.getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: 0 else maxOf(c.contentLengthLong, 0)

    /** A plain file, or null when the link is a page the video tool should read. */
    private suspend fun probe(url: String, referer: String? = null): Found? = withContext(Dispatchers.IO) {
        val c = try { open(url, referer, "bytes=0-0") } catch (e: IOException) { throw SarookhError(explain("connection")) }
        try {
            if (c.responseCode !in listOf(200, 206)) return@withContext null
            val type = c.contentType.orEmpty().substringBefore(';').trim().lowercase()
            val name = nameFrom(c.getHeaderField("Content-Disposition"), c.url.toString())
            val attached = c.getHeaderField("Content-Disposition")?.startsWith("attachment", true) == true
            if (!attached && (type.isEmpty() || "html" in type || "mpegurl" in type || "dash+xml" in type || name.endsWith(".m3u8") || name.endsWith(".mpd"))) return@withContext null
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(type)
            Found(url, if ('.' in name || ext == null) name else "$name.$ext", siteName(url), direct = url, referer = referer, size = total(c))
        } finally {
            c.disconnect()
        }
    }

    suspend fun download(item: Item) {
        val dir = Store.workDir(item.id).apply { mkdirs() }
        var it = item
        // Added without opening the sheet: find out what the link is first.
        if (it.direct == null && !infos.containsKey(it.url) && !isHost(it.url, *SOCIAL)) {
            stage(it.id, "بيقرا اللينك")
            val f = inspect(it.url)
            Store.change(it.id) { x -> x.copy(url = f.url, title = f.title, direct = f.direct, referer = f.referer ?: x.referer) }
            it = Store.get(it.id) ?: return
        }
        val files = if (it.direct != null) listOf(direct(it, dir)) else tool(it, dir)
        stage(it.id, "بيحفظ الملف")
        val saved = files.map { f -> publish(f) }
        val size = files.sumOf { f -> f.length() }
        dir.deleteRecursively()
        Store.change(it.id) { x -> x.copy(status = Status.DONE, stage = "", uri = saved[0].first.toString(), mime = saved[0].second, title = files[0].name, done = size, total = size, speed = 0, segs = emptyList()) }
    }

    private fun stage(id: String, s: String) = Store.change(id, save = false) { it.copy(stage = s) }

    private suspend fun tool(item: Item, dir: File): List<File> {
        val c = item.choice
        val args = common + scope(item.url) + listOf(
            "--newline" to null, "--continue" to null, "--no-mtime" to null, "--embed-metadata" to null,
            "-N" to "8", "--retries" to "10", "--fragment-retries" to "10",
            "--progress-template" to "download:SRK|%(progress.downloaded_bytes)s|%(progress.total_bytes)s|%(progress.total_bytes_estimate)s|%(progress.speed)s|%(info.vcodec)s",
            "-P" to dir.path, "-o" to "%(title).100B%(playlist_index& {}|)s.%(ext)s",
        ) + (item.referer?.let { listOf("--referer" to it) } ?: emptyList()) + if (c.audio) listOf(
            "-f" to if (c.format == "m4a") "ba[ext=m4a]/ba/b" else "ba/b", "-x" to null, "--audio-format" to c.format, "--audio-quality" to "0",
        ) else listOf(
            "-f" to "bv*+ba/b",
            "-S" to "res${if (c.height > 0) ":${c.height}" else ""},fps" + if (c.format == "mp4") ",vcodec:h264,acodec:aac" else "",
            "--merge-output-format" to c.format, "--remux-video" to c.format,
        )
        val onLine = { line: String ->
            if (line.startsWith("SRK|")) {
                val p = line.split('|')
                fun n(i: Int) = p.getOrNull(i)?.toDoubleOrNull()?.toLong() ?: 0L
                Store.change(item.id, save = false) {
                    it.copy(done = n(1), total = maxOf(n(2), n(3)), speed = n(4), stage = if (p.getOrNull(5) == "none" && !c.audio) "بينزل الصوت" else "بينزل")
                }
            } else if (line.startsWith("[Merger]") || line.startsWith("[ExtractAudio]") || line.startsWith("[VideoRemuxer]")) {
                stage(item.id, "بيجهز الملف النهائي")
            }
        }
        stage(item.id, "بيجهز الفيديو")
        val info = infos.remove(item.url)?.takeIf { System.currentTimeMillis() - it.first < 30 * 60_000 }
        var ok = false
        if (info != null) {
            val f = File(dir, "page.info.json").apply { writeText(info.second) }
            try {
                yt(args + ("--load-info-json" to f.path), null, item.id, onLine); ok = true
            } catch (e: SarookhError) { /* the saved addresses expired: read the page again */ }
            f.delete()
        }
        if (!ok) yt(args, item.url, item.id, onLine)
        val out = dir.listFiles()?.filter { it.isFile && it.length() > 0 && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") && !it.name.endsWith(".json") }?.sortedBy { it.name }.orEmpty()
        if (out.isEmpty()) throw SarookhError("مفيش فيديو أقدر أحمله في اللينك ده")
        return out.map { f ->
            val clean = File(dir, cleanName(f.nameWithoutExtension) + "." + f.extension)
            if (clean != f && !clean.exists() && f.renameTo(clean)) clean else f
        }
    }

    /** Plain files come over several connections, each resuming where it stopped. */
    private suspend fun direct(item: Item, dir: File): File = coroutineScope {
        val url = item.direct!!
        val part = File(dir, "file.part")
        val head = withContext(Dispatchers.IO) { runCatching { open(url, item.referer, "bytes=0-0") }.getOrElse { throw SarookhError(explain("connection")) } }
        val size = total(head)
        val ranged = head.responseCode == 206 && size > 0
        val code = head.responseCode
        head.disconnect()
        if (code !in listOf(200, 206)) throw SarookhError(explain(if (code == 403) "403" else if (code == 429) "429" else "404"))
        if (size > 0 && dir.usableSpace < size) throw SarookhError(explain("no space"))
        val segs = if (!ranged) listOf(longArrayOf(0, size, 0))
        else if (part.length() == size && item.total == size && item.segs.isNotEmpty()) item.segs.map { it.copyOf() }
        else split(size, 8)
        if (ranged) RandomAccessFile(part, "rw").use { it.setLength(size) } else part.delete()
        val reporter = async {
            var last = segs.sumOf { it[2] }; var t = System.nanoTime(); var n = 0
            while (true) {
                delay(500)
                val d = segs.sumOf { it[2] }; val now = System.nanoTime()
                val v = ((d - last) * 1e9 / (now - t)).toLong(); last = d; t = now
                Store.change(item.id, save = ++n % 10 == 0) { it.copy(done = d, total = size, speed = (it.speed * 7 + v * 3) / 10, stage = "بينزل", segs = segs.map { s -> s.copyOf() }) }
            }
        }
        try {
            segs.map { s -> async(Dispatchers.IO) { segment(url, item.referer, part, s, ranged, size) } }.awaitAll()
        } finally {
            reporter.cancel()
            Store.change(item.id) { it.copy(segs = if (ranged) segs.map { s -> s.copyOf() } else emptyList(), done = segs.sumOf { s -> s[2] }) }
        }
        val out = File(dir, cleanName(item.title))
        out.delete()
        if (!part.renameTo(out)) throw SarookhError(explain(null))
        out
    }

    fun split(size: Long, n: Int): List<LongArray> {
        val k = if (size < 2_000_000) 1 else n
        return List(k) { longArrayOf(size * it / k, size * (it + 1) / k, 0) }
    }

    private suspend fun segment(url: String, referer: String?, file: File, s: LongArray, ranged: Boolean, size: Long) {
        var fails = 0
        while (true) {
            if (ranged && s[0] + s[2] >= s[1]) return
            if (!ranged) s[2] = 0
            val before = s[2]
            try {
                val c = open(url, referer, if (ranged) "bytes=${s[0] + s[2]}-${s[1] - 1}" else null)
                try {
                    if (ranged && c.responseCode == 200) throw SarookhError("الملف اتغير على السيرفر، جرب تاني من الأول")
                    if (c.responseCode !in listOf(200, 206)) throw IOException("HTTP ${c.responseCode}")
                    RandomAccessFile(file, "rw").use { f ->
                        f.seek(s[0] + s[2])
                        c.inputStream.use { input ->
                            val buf = ByteArray(128 * 1024)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val want = if (ranged) minOf(buf.size.toLong(), s[1] - s[0] - s[2]).toInt() else buf.size
                                if (want == 0) return
                                val n = input.read(buf, 0, want)
                                if (n < 0) break
                                f.write(buf, 0, n); s[2] += n
                            }
                        }
                    }
                } finally {
                    c.disconnect()
                }
                if (!ranged && (size <= 0 || s[2] == size)) return
                if (ranged && s[0] + s[2] >= s[1]) return
                throw IOException("unexpected end")
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                if (s[2] > before) fails = 0
                if (++fails > 6) throw SarookhError(explain(e.message))
                delay(700L * fails)
            }
        }
    }

    /** Moves the finished file to where the gallery and file manager see it. */
    private suspend fun publish(f: File): Pair<Uri, String> = withContext(Dispatchers.IO) {
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "application/octet-stream"
        val kind = mime.substringBefore('/')
        val folder = when (kind) { "video" -> Environment.DIRECTORY_MOVIES; "audio" -> Environment.DIRECTORY_MUSIC; "image" -> Environment.DIRECTORY_PICTURES; else -> Environment.DIRECTORY_DOWNLOADS }
        val cr = App.app.contentResolver
        if (Build.VERSION.SDK_INT >= 29) {
            val v = MediaStore.VOLUME_EXTERNAL_PRIMARY
            val table = when (kind) { "video" -> MediaStore.Video.Media.getContentUri(v); "audio" -> MediaStore.Audio.Media.getContentUri(v); "image" -> MediaStore.Images.Media.getContentUri(v); else -> MediaStore.Downloads.getContentUri(v) }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, f.name); put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/Sarookh"); put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = cr.insert(table, values) ?: throw SarookhError("مقدرتش أحفظ الملف على التليفون")
            try {
                cr.openOutputStream(uri)!!.use { o -> f.inputStream().use { it.copyTo(o, 1 shl 18) } }
                cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                cr.delete(uri, null, null)
                throw if (e is IOException) SarookhError(explain("no space")) else e
            }
            uri to mime
        } else {
            @Suppress("DEPRECATION") val dir = File(Environment.getExternalStoragePublicDirectory(folder), "Sarookh").apply { mkdirs() }
            var out = File(dir, f.name); var i = 1
            while (out.exists()) out = File(dir, "${f.nameWithoutExtension} (${i++}).${f.extension}")
            try { f.copyTo(out) } catch (e: IOException) { throw SarookhError("مقدرتش أحفظ الملف. اسمح للتطبيق بالوصول للملفات") }
            val done = kotlinx.coroutines.CompletableDeferred<Uri>()
            MediaScannerConnection.scanFile(App.app, arrayOf(out.path), arrayOf(mime)) { _, u -> done.complete(u ?: Uri.EMPTY) }
            done.await() to mime
        }
    }

    /** Newest release on GitHub as (version, APK address), or null if this is it. */
    suspend fun appUpdate(): Pair<String, String>? = withContext(Dispatchers.IO) {
        val c = open("https://api.github.com/repos/$REPO/releases/latest", null, null)
        try {
            if (c.responseCode == 404) return@withContext null
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            val o = JSONObject(c.inputStream.bufferedReader().readText())
            val tag = o.getString("tag_name")
            if (!isNewer(tag, BuildConfig.VERSION_NAME)) return@withContext null
            val assets = o.getJSONArray("assets").let { a -> List(a.length()) { a.getJSONObject(it).getString("browser_download_url") } }
            val url = Build.SUPPORTED_ABIS.firstNotNullOfOrNull { abi -> assets.firstOrNull { it.endsWith("$abi.apk") } } ?: return@withContext null
            tag.trimStart('v') to url
        } finally { c.disconnect() }
    }
}
