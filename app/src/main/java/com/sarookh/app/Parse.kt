package com.sarookh.app

import org.json.JSONObject
import java.net.URLDecoder
import java.util.Locale

private val LINK = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)

/** Shared text is often "title + link", so the link is picked out of it. */
fun findLink(text: String?): String? {
    val t = text?.trim().orEmpty()
    LINK.find(t)?.let { return it.value.trimEnd('.', ',', ')', '،', '؟', '!') }
    return if (Regex("""^[\w-]+(\.[\w-]+)+(/\S*)?$""").matches(t)) "https://$t" else null
}

fun hostOf(url: String): String =
    url.substringAfter("://", "").takeWhile { it !in "/?#\\" }.substringAfterLast('@').substringBefore(':').lowercase().removePrefix("www.")

fun isHost(url: String, vararg names: String) = hostOf(url).let { h -> names.any { h == it || h.endsWith(".$it") } }

val SOCIAL = arrayOf("youtube.com", "youtu.be", "x.com", "twitter.com", "facebook.com", "fb.watch", "instagram.com", "tiktok.com")
val THREADS = arrayOf("threads.net", "threads.com")

fun siteName(url: String, extractor: String = ""): String = when {
    isHost(url, "youtube.com", "youtu.be") -> "يوتيوب"
    isHost(url, "x.com", "twitter.com") -> "إكس"
    isHost(url, "facebook.com", "fb.watch") -> "فيسبوك"
    isHost(url, "instagram.com") -> "إنستجرام"
    isHost(url, "tiktok.com") -> "تيك توك"
    isHost(url, *THREADS) -> "ثريدز"
    else -> hostOf(url).ifEmpty { extractor }
}

fun cleanName(s: String): String {
    val c = s.map { if (it.code < 32 || it.code in 0x202A..0x202E || it.code in 0x2066..0x2069 || it in "<>:\"/\\|?*") ' ' else it }
        .joinToString("").replace(Regex("\\s+"), " ").trim().trim('.')
    val e = c.substringAfterLast('.', "").takeIf { it.length in 1..5 && it.all(Char::isLetterOrDigit) }
    return when {
        c.isEmpty() -> "download"
        c.length <= 110 -> c
        e != null -> c.take(104).trim() + "." + e
        else -> c.take(110).trim()
    }
}

fun parseInfo(url: String, json: String): Found {
    val top = JSONObject(json)
    val o = top.optJSONArray("entries")?.let { if (it.length() > 0) it.optJSONObject(0) else null } ?: top
    val formats = o.optJSONArray("formats")
    var audio = 0L
    var hasVideo = false
    // Height to the size of its largest file, and whether that one still needs sound.
    val best = sortedMapOf<Int, Pair<Long, Boolean>>(compareByDescending { it })
    for (i in 0 until (formats?.length() ?: 0)) {
        val f = formats!!.getJSONObject(i)
        val v = f.optString("vcodec"); val a = f.optString("acodec")
        val size = maxOf(f.optDouble("filesize", 0.0).nz(), f.optDouble("filesize_approx", 0.0).nz()).toLong()
        if (v == "none") { if (a != "none") audio = maxOf(audio, size); continue }
        hasVideo = true
        // A tall clip is named after its short side, the way sites do it.
        val h = shortSide(f.optInt("width"), f.optInt("height"))
        if (h > 0 && size >= (best[h]?.first ?: -1)) best[h] = size to (a == "none")
    }
    val q = best.map { (h, s) -> Quality(h, if (s.first > 0 && s.second) s.first + audio else s.first) }
    val title = o.optString("title").ifEmpty { top.optString("title") }
    return Found(
        url, title.ifEmpty { siteName(url) }, siteName(url, o.optString("extractor_key")), o.optDouble("duration", 0.0).nz().toInt(),
        o.optString("thumbnail").takeIf { it.startsWith("http") }.orEmpty(), q, audio,
        audioOnly = (formats?.length() ?: 0) > 0 && !hasVideo,
    )
}

private fun Double.nz() = if (isNaN()) 0.0 else this
fun shortSide(w: Int, h: Int) = if (w in 1 until h) w else h

fun nameFrom(disposition: String?, url: String): String {
    disposition?.let { d ->
        Regex("filename\\*\\s*=\\s*utf-8'[^']*'([^;]+)", RegexOption.IGNORE_CASE).find(d)
            ?.let { return cleanName(decode(it.groupValues[1].trim('"', ' '))) }
        Regex("filename\\s*=\\s*\"?([^\";]+)", RegexOption.IGNORE_CASE).find(d)?.let { return cleanName(decode(it.groupValues[1])) }
    }
    return cleanName(decode(url.substringBefore('?').substringBefore('#').trimEnd('/').substringAfterLast('/')))
}

private fun decode(s: String) = runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)

fun isNewer(latest: String, current: String): Boolean {
    fun p(v: String) = v.trimStart('v', 'V').split('.').map { x -> x.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
    val a = p(latest); val b = p(current)
    for (i in 0 until maxOf(a.size, b.size)) {
        val d = (a.getOrElse(i) { 0 }).compareTo(b.getOrElse(i) { 0 })
        if (d != 0) return d > 0
    }
    return false
}

fun bytes(n: Long): String {
    if (n <= 0) return ""
    val u = arrayOf("B", "KB", "MB", "GB")
    var v = n.toDouble(); var i = 0
    while (v >= 1000 && i < 3) { v /= 1024; i++ }
    return if (i > 1 && v < 100) String.format(Locale.US, "%.1f %s", v, u[i]) else "${Math.round(v)} ${u[i]}"
}

fun clock(s: Int) = if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) else String.format(Locale.US, "%d:%02d", s / 60, s % 60)

/** The tool's English error, as something the person can act on. */
fun explain(raw: String?): String {
    val msg = raw.orEmpty().lines().lastOrNull { "ERROR:" in it }?.substringAfter("ERROR:")?.trim() ?: raw.orEmpty().trim()
    val l = msg.lowercase()
    fun has(vararg s: String) = s.any { it in l }
    return when {
        has("drm") -> "الفيديو ده محمي، والتطبيق مش بيحمل المحتوى المحمي"
        has("not a bot", "sign in", "log in", "login", "cookies", "registered users", "private", "empty media response") -> "الموقع طالب تسجيل دخول للفيديو ده، أو صاحبه مخليه خاص"
        has("unsupported url", "no video", "no media", "there is no") -> "مفيش فيديو أقدر أحمله في اللينك ده"
        has("not available in your country", "geo") -> "الفيديو مش متاح في بلدك"
        has("requested format") -> "الجودة دي مش متاحة، جرب جودة تانية"
        has("no space", "enospc") -> "مفيش مساحة كفاية على التليفون"
        has("unavailable", "removed", "404", "not found") -> "الفيديو مش متاح أو اتمسح"
        has("429", "too many") -> "الموقع بيقول الطلبات كتير، استنى شوية وجرب تاني"
        has("resolve", "getaddrinfo", "timed out", "timeout", "connection", "network", "unable to connect", "no address", "unexpected end", "reset") -> "الاتصال اتقطع. راجع النت وجرب تاني"
        has("403", "forbidden", "unable to extract", "signature", "nsig") -> "الموقع رفض الطلب. حدّث أداة الفيديو من الإعدادات وجرب تاني"
        msg.isEmpty() -> "حصلت مشكلة، جرب تاني"
        else -> msg.take(200)
    }
}
