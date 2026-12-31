@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package com.sarookh.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

val Blue = Color(0xFF2347C5)
val Tint = Color(0xFFE4EAFA)
val Track = Color(0xFFDCE4F7)
val Ink = Color(0xFF17213D)
val Soft = Color(0xFF3D4868)
val Dim = Color(0xFF56617F)
val Line = Color(0xFFE1E7F4)
val Edge = Color(0xFFC9D3EA)
val Ground = Color(0xFFF3F6FC)
val Bad = Color(0xFFB3261E)

private val Cairo = FontFamily(listOf(400, 500, 600, 700, 800).map { w ->
    Font(R.font.cairo, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
})

@Composable
fun SarookhTheme(content: @Composable () -> Unit) {
    val t = Typography().bodyLarge.copy(fontFamily = Cairo, color = Ink, fontSize = 15.sp, lineHeight = 24.sp)
    MaterialTheme(lightColorScheme(primary = Blue, onPrimary = Color.White, surface = Color.White, onSurface = Ink, background = Ground, secondaryContainer = Tint, surfaceContainer = Color.White), typography = Typography(bodyLarge = t, bodyMedium = t, labelLarge = t.copy(fontWeight = FontWeight.SemiBold))) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl, LocalTextStyle provides t, LocalContentColor provides Ink, content = content)
    }
}

@Composable
fun T(s: String, size: TextUnit = 15.sp, w: Int = 400, color: Color = Ink, modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE, align: TextAlign? = null) =
    Text(s, modifier, color = color, fontSize = size, lineHeight = size * 1.55f, fontWeight = FontWeight(w), maxLines = lines, overflow = TextOverflow.Ellipsis, textAlign = align)

/** Sizes and speeds stay left-to-right inside Arabic lines. */
fun ltr(s: String) = if (s.isEmpty()) "" else "\u2066$s\u2069"

@Composable
fun Main(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, modifier.heightIn(min = 52.dp).fillMaxWidth(), enabled, RoundedCornerShape(14.dp), contentPadding = PaddingValues(12.dp, 6.dp)) { T(text, 17.sp, 700, Color.White, align = TextAlign.Center) }

@Composable
fun Small(text: String, modifier: Modifier = Modifier, strong: Boolean = false, onClick: () -> Unit) =
    Box(modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).background(if (strong) Blue else Tint).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp), Alignment.Center) {
        T(text, 14.sp, 700, if (strong) Color.White else Blue)
    }

@Composable
fun Mark(modifier: Modifier = Modifier) = Canvas(modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(Blue)) {
    val k = size.width / 72f
    fun x(v: Float) = (v - 18) * k
    val p = Path().apply {
        moveTo(x(54f), x(80f)); lineTo(x(30f), x(55f)); lineTo(x(42.5f), x(55f)); lineTo(x(42.5f), x(39f))
        cubicTo(x(42.5f), x(32f), x(47.5f), x(26f), x(54f), x(26f)); cubicTo(x(60.5f), x(26f), x(65.5f), x(32f), x(65.5f), x(39f))
        lineTo(x(65.5f), x(55f)); lineTo(x(78f), x(55f)); close()
    }
    drawPath(p, Color.White)
    drawPath(Path().apply { moveTo(x(50f), x(35.5f)); lineTo(x(59.5f), x(41.5f)); lineTo(x(50f), x(47.5f)); close() }, Blue)
}

/** One block per connection, filling as its part arrives. */
@Composable
fun Segments(i: Item, modifier: Modifier = Modifier) = CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    if (i.total <= 0) LinearProgressIndicator(modifier.fillMaxWidth().height(9.dp), Blue, Track)
    else Canvas(modifier.fillMaxWidth().height(9.dp)) {
        val parts = i.segs.takeIf { it.size > 1 }?.map { s -> if (s[1] > s[0]) s[2].toFloat() / (s[1] - s[0]) else 1f } ?: listOf(i.fraction)
        val gap = 3.dp.toPx(); val w = (size.width - gap * (parts.size - 1)) / parts.size
        val r = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx())
        parts.forEachIndexed { n, f ->
            val x = n * (w + gap)
            drawRoundRect(Track, Offset(x, 0f), Size(w, size.height), r)
            if (f > 0) drawRoundRect(Blue, Offset(x, 0f), Size(w * f.coerceAtMost(1f), size.height), r)
        }
    }
}

@Composable
fun Thumb(load: suspend () -> Bitmap?, key: String, letter: String, modifier: Modifier) {
    val img by produceState<Bitmap?>(null, key) { value = withContext(Dispatchers.IO) { runCatching { load() }.getOrNull() } }
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(Track), Alignment.Center) {
        img?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: T(letter, 13.sp, 700, Blue)
    }
}

fun webImage(u: String): Bitmap? {
    if (!u.startsWith("http")) return null
    val c = URL(u).openConnection() as HttpURLConnection
    c.connectTimeout = 10000; c.readTimeout = 10000
    val b = c.inputStream.use { it.readBytes() }
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(b, 0, b.size, o)
    var s = 1; while (o.outWidth / s > 700) s *= 2
    return BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = s })
}

/** Reads the link, offers the qualities, and starts with the best unless told otherwise. */
@Composable
fun QualitySheet(url: String, onDone: (started: Boolean) -> Unit) {
    val set by Store.settings.collectAsState()
    var found by remember(url) { mutableStateOf<Found?>(null) }
    var error by remember(url) { mutableStateOf("") }
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(url, tries) {
        error = ""; found = null
        try { found = Engine.inspect(url) } catch (e: SarookhError) { error = e.message!! }
    }
    var audio by remember { mutableStateOf(false) }
    var height by remember { mutableIntStateOf(set.height) }
    var audioFormat by remember { mutableStateOf("m4a") }
    val f = found
    LaunchedEffect(f) { if (f != null) { audio = f.audioOnly; if (height > 0 && f.qualities.none { it.height == height }) height = f.qualities.firstOrNull { it.height < height }?.height ?: 0 } }
    fun start(d: Found?) {
        if (d?.direct != null) Store.add(d.url, d.title, Choice(), d.direct, d.referer)
        else Store.add(d?.url ?: url, d?.title ?: siteName(url), if (audio) Choice(true, 0, audioFormat) else Choice(false, height, set.format), null, d?.referer)
        onDone(true)
    }
    Column(Modifier.fillMaxWidth().padding(20.dp, 20.dp, 20.dp, 16.dp).navigationBarsPadding(), Arrangement.spacedBy(14.dp)) {
        if (error.isNotEmpty()) {
            T("اللينك ده متحملش", 18.sp, 700); T(error, color = Dim)
            Main("جرب تاني") { tries++ }
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Thumb({ webImage(f?.thumb.orEmpty()) }, f?.thumb.orEmpty(), if (f?.direct != null) f.title.substringAfterLast('.', "").take(4).uppercase() else "", Modifier.size(96.dp, 64.dp))
            Column(Modifier.weight(1f)) {
                T(f?.title ?: "بيقرا اللينك", 16.sp, 700, lines = 2)
                T(if (f == null) siteName(url) else listOf(f.site, if (f.seconds > 0) ltr(clock(f.seconds)) else "", ltr(bytes(f.size))).filter { it.isNotEmpty() }.joinToString("، "), 13.sp, color = Dim)
            }
        }
        if (f == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), Blue, Track)
            // Nobody has to wait for the list when the best is what they want.
            Main("حمّل بأعلى جودة على طول") { height = 0; audio = false; start(null) }
            return@Column
        }
        if (f.direct == null) {
            if (!f.audioOnly) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFFEDF1FA)).padding(4.dp).selectableGroup()) {
                listOf(false to "فيديو", true to "صوت بس").forEach { (v, t) ->
                    Box(Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(9.dp)).background(if (audio == v) Color.White else Color.Transparent).selectable(audio == v, role = Role.Tab) { audio = v }, Alignment.Center) { T(t, 15.sp, 700, if (audio == v) Blue else Soft) }
                }
            }
            Column(Modifier.selectableGroup()) {
                if (audio) {
                    Choose("أعلى جودة", "M4A", bytes(f.audioSize), audioFormat == "m4a") { audioFormat = "m4a" }
                    Choose("MP3", "بيشتغل على أي جهاز", "", audioFormat == "mp3") { audioFormat = "mp3" }
                } else {
                    val top = f.qualities.firstOrNull()
                    Choose("أعلى جودة", top?.let { "${it.height}p" }.orEmpty(), bytes(top?.size ?: 0), height == 0) { height = 0 }
                    f.qualities.drop(1).take(6).forEach { q -> Choose("${q.height}p", "", bytes(q.size), height == q.height) { height = q.height } }
                }
            }
        }
        val s = when { f.direct != null -> f.size; audio -> if (audioFormat == "m4a") f.audioSize else 0; height == 0 -> f.qualities.firstOrNull()?.size ?: 0; else -> f.qualities.firstOrNull { it.height == height }?.size ?: 0 }
        Main("حمّل " + (if (f.direct != null) "الملف" else if (audio) "الصوت" else "الفيديو") + if (s > 0) " (${ltr(bytes(s))})" else "") { start(f) }
    }
}

@Composable
private fun Choose(name: String, note: String, size: String, on: Boolean, pick: () -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).clip(RoundedCornerShape(12.dp)).background(if (on) Tint else Color.Transparent).selectable(on, role = Role.RadioButton, onClick = pick).padding(horizontal = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.size(20.dp).border(if (on) 6.dp else 2.dp, if (on) Blue else Color(0xFF8C97B5), CircleShape))
        T(name, 15.sp, 700); T(note, 13.sp, color = Dim, modifier = Modifier.weight(1f)); T(ltr(size), 14.sp, color = Dim)
    }
