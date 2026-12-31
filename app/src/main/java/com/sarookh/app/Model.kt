package com.sarookh.app

import org.json.JSONArray
import org.json.JSONObject

enum class Status { QUEUED, ACTIVE, PAUSED, DONE, ERROR }

/** What to fetch. height 0 means the best the site has. */
data class Choice(val audio: Boolean = false, val height: Int = 0, val format: String = "mp4") {
    fun label() = when {
        audio -> format.uppercase()
        height > 0 -> "${height}p"
        else -> "أعلى جودة"
    }
}

data class Item(
    val id: String,
    val url: String,
    val title: String,
    val choice: Choice = Choice(),
    /** Address of the file itself when it isn't a page for the video tool. */
    val direct: String? = null,
    val referer: String? = null,
    val status: Status = Status.QUEUED,
    val stage: String = "",
    val error: String = "",
    val done: Long = 0,
    val total: Long = 0,
    val speed: Long = 0,
    val uri: String = "",
    val mime: String = "",
    val segs: List<LongArray> = emptyList(),
) {
    val fraction get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f

    fun toJson(): JSONObject = JSONObject().put("id", id).put("url", url).put("title", title)
        .put("audio", choice.audio).put("height", choice.height).put("format", choice.format)
        .put("direct", direct ?: "").put("referer", referer ?: "").put("status", status.name).put("error", error)
        .put("done", done).put("total", total).put("uri", uri).put("mime", mime)
        .put("segs", JSONArray(segs.map { JSONArray(it.toList()) }))

    companion object {
        fun from(o: JSONObject) = Item(
            o.getString("id"), o.getString("url"), o.optString("title"),
            Choice(o.optBoolean("audio"), o.optInt("height"), o.optString("format", "mp4")),
            o.optString("direct").ifEmpty { null }, o.optString("referer").ifEmpty { null },
            // Whatever was running when the app died starts again by itself.
            Status.valueOf(o.getString("status")).let { if (it == Status.ACTIVE) Status.QUEUED else it },
            "", o.optString("error"), o.optLong("done"), o.optLong("total"), 0, o.optString("uri"), o.optString("mime"),
            o.optJSONArray("segs")?.let { a -> List(a.length()) { i -> a.getJSONArray(i).let { s -> LongArray(3) { s.getLong(it) } } } } ?: emptyList(),
        )
    }
}

data class Quality(val height: Int, val size: Long)

/** What a link turned out to be, ready for the quality sheet. */
data class Found(
    val url: String,
    val title: String,
    val site: String = "",
    val seconds: Int = 0,
    val thumb: String = "",
    val qualities: List<Quality> = emptyList(),
    val audioSize: Long = 0,
    val audioOnly: Boolean = false,
    val direct: String? = null,
    val referer: String? = null,
    val size: Long = 0,
)

class SarookhError(message: String) : Exception(message)
