package com.sarookh.app

import org.junit.Assert.*
import org.junit.Test

class ParseTest {
    @Test fun links() {
        assertEquals("https://youtu.be/abc?si=1", findLink("شوف ده https://youtu.be/abc?si=1"))
        assertEquals("https://x.com/a/status/1", findLink("Post\nhttps://x.com/a/status/1."))
        assertEquals("https://example.com/v", findLink("example.com/v"))
        assertNull(findLink("مفيش لينك هنا"))
        assertNull(findLink(null)); assertNull(findLink("file:///etc/hosts"))
    }
    @Test fun hosts() {
        assertTrue(isHost("https://m.youtube.com/watch?v=1", *SOCIAL))
        assertTrue(isHost("https://www.threads.com/@a/post/1|x", *THREADS))
        assertFalse(isHost("https://notx.com/1", "x.com"))
        assertEquals("إنستجرام", siteName("https://www.instagram.com/reel/1/"))
    }
    @Test fun names() {
        assertEquals("a b c.mp4", cleanName("a/b:c.mp4"))
        assertEquals("تقرير شهر.pdf", nameFrom("attachment; filename*=UTF-8''%D8%AA%D9%82%D8%B1%D9%8A%D8%B1%20%D8%B4%D9%87%D8%B1.pdf", "http://a/b"))
        assertEquals("x+1.zip", nameFrom(null, "http://a/x+1.zip?k=1"))
        assertTrue(cleanName("ب".repeat(300) + ".mp4").let { it.length <= 110 && it.endsWith(".mp4") })
        assertEquals("download", cleanName(".."))
    }
    @Test fun info() {
        val f = parseInfo("https://youtu.be/a", """{"title":"T","duration":61.4,"extractor_key":"Youtube","formats":[
          {"vcodec":"none","acodec":"none","height":90,"width":160},{"vcodec":"none","acodec":"mp4a","filesize":100},
          {"vcodec":"avc1","acodec":"none","height":1080,"width":1920,"filesize":900},{"vcodec":"vp9","acodec":"none","height":2160,"width":3840,"filesize_approx":5000.5},
          {"vcodec":"avc1","acodec":"mp4a","height":1280,"width":720,"filesize":300}]}""")
        assertEquals(listOf(Quality(2160, 5100), Quality(1080, 1000), Quality(720, 300)), f.qualities)
        assertEquals(100L, f.audioSize); assertFalse(f.audioOnly); assertEquals(61, f.seconds)
        assertEquals("E", parseInfo("https://x.com/a", """{"_type":"playlist","title":"P","entries":[{"title":"E","formats":[]}]}""").title)
    }
    @Test fun versions() {
        assertTrue(isNewer("v1.0.10", "1.0.9")); assertFalse(isNewer("v1.0.0", "1.0.0")); assertFalse(isNewer("0.9", "1.0.0")); assertTrue(isNewer("1.1", "1.0.9"))
    }
    @Test fun splits() {
        val s = Engine.split(10_000_001, 8)
        assertEquals(8, s.size); assertEquals(10_000_001L, s.last()[1]); s.zipWithNext { a, b -> assertEquals(a[1], b[0]) }
        assertEquals(1, Engine.split(5, 8).size)
    }
    @Test fun saved() {
        val i = Item("1", "u", "t", Choice(true, 0, "mp3"), "d", null, Status.ACTIVE, done = 5, total = 9, segs = listOf(longArrayOf(0, 9, 5)))
        val b = Item.from(i.toJson()); assertEquals(Status.QUEUED, b.status); assertEquals(i.choice, b.choice); assertEquals(5L, b.segs[0][2]); assertNull(b.referer)
    }
    @Test fun errors() {
        assertTrue("تسجيل دخول" in explain("ERROR: [Instagram] abc: Requested content is not available, rate-limit reached or login required"))
        assertTrue("الاتصال" in explain("ERROR: Unable to download webpage: <urlopen error timed out>"))
    }
}
