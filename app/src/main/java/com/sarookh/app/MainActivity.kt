package com.sarookh.app

import android.Manifest
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Size
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val ask = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge()
        val need = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else if (Build.VERSION.SDK_INT <= 28) Manifest.permission.WRITE_EXTERNAL_STORAGE else null
        if (b == null && need != null && checkSelfPermission(need) != PackageManager.PERMISSION_GRANTED) ask.launch(need)
        setContent {
            SarookhTheme {
                var settings by rememberSaveable { mutableStateOf(false) }
                BackHandler(settings) { settings = false }
                Box(Modifier.fillMaxSize().background(Ground).safeDrawingPadding()) {
                    if (settings) SettingsScreen { settings = false } else Home { settings = true }
                }
            }
        }
    }

    override fun onStart() { super.onStart(); DownloadService.kick() }
}

private fun android.content.Context.tell(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
private fun android.content.Context.go(i: Intent, fail: String) { runCatching { startActivity(i) }.onFailure { tell(fail) } }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Home(openSettings: () -> Unit) {
    val ctx = LocalContext.current
    val list by Store.items.collectAsState()
    var text by rememberSaveable { mutableStateOf("") }
    var link by rememberSaveable { mutableStateOf<String?>(null) }
    var update by remember { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(Unit) { update = runCatching { Engine.appUpdate() }.getOrNull() }
    fun submit() { val u = findLink(text); if (u == null) ctx.tell("الصق لينك يبدأ بـ http أو https") else link = u }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp, 14.dp, 20.dp, 28.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Mark(); T("صاروخ", 23.sp, 800, modifier = Modifier.weight(1f)); Small("الإعدادات", onClick = openSettings)
            }
        }
        update?.let { u ->
            item {
                Row(Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Tint).padding(14.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    T("نسخة جديدة ${ltr(u.first)}", 15.sp, 700); Small("نزّلها", strong = true) { ctx.go(Intent(Intent.ACTION_VIEW, Uri.parse(u.second)), "مفيش متصفح على التليفون") }
                }
            }
        }
        item {
            Column(Modifier.padding(vertical = 16.dp).clip(RoundedCornerShape(18.dp)).background(Color.White).padding(14.dp), Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { T("الصق اللينك هنا", 14.sp, color = Dim) }, singleLine = true, shape = RoundedCornerShape(12.dp),
                    textStyle = LocalTextStyle.current.merge(TextStyle(textDirection = TextDirection.Ltr)),
                    trailingIcon = {
                        TextButton({
                            if (text.isNotEmpty()) text = ""
                            else text = findLink(ctx.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()) ?: "".also { ctx.tell("مفيش لينك منسوخ") }
                        }) { T(if (text.isEmpty()) "لصق" else "امسح", 14.sp, 700, Blue) }
                    },
                    colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Edge, focusedBorderColor = Blue),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { submit() }))
                Main("حمّل", onClick = ::submit)
            }
        }
        if (list.isEmpty()) item {
            T("لسه مفيش تحميلات", 18.sp, 700, modifier = Modifier.padding(horizontal = 6.dp))
            T("الصق لينك فوق. أو من أي تطبيق اضغط مشاركة واختار صاروخ.", color = Dim, modifier = Modifier.padding(horizontal = 6.dp))
        } else {
            item { T("التحميلات", 17.sp, 700, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)).background(Color.White).padding(14.dp, 12.dp, 14.dp, 2.dp)) }
            items(list, { it.id }) { i -> Box(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 14.dp)) { Row(i) } }
            item { Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp)).background(Color.White)) }
            item { T("ومن أي تطبيق: اضغط مشاركة واختار صاروخ.", 14.sp, color = Dim, modifier = Modifier.padding(6.dp, 14.dp)) }
        }
    }
    link?.let { u ->
        ModalBottomSheet({ link = null }, sheetState = rememberModalBottomSheetState(true), containerColor = Color.White) {
            Box(Modifier.verticalScroll(rememberScrollState())) { QualitySheet(u) { if (it) text = ""; link = null } }
        }
    }
}

@Composable
private fun Row(i: Item) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val open = { ctx.go(viewIntent(i), "الملف اتمسح أو مفيش تطبيق يفتحه") }
    Column(Modifier.fillMaxWidth().clickable(i.status == Status.DONE, onClick = open).padding(vertical = 10.dp), Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            if (i.status == Status.DONE) Thumb({ savedThumb(ctx, i) }, i.uri, i.title.substringAfterLast('.', "").take(4).uppercase(), Modifier.size(76.dp, 52.dp))
            Column(Modifier.weight(1f)) {
                T(i.title, 15.sp, 600, lines = 2)
                when (i.status) {
                    Status.DONE -> T(listOf(ltr(if (i.direct == null) i.choice.label() else ""), ltr(bytes(i.total))).filter { it.isNotEmpty() }.joinToString("، "), 13.sp, color = Dim)
                    Status.ERROR -> T(i.error, 13.sp, color = Bad)
                    Status.PAUSED -> T("واقف" + if (i.fraction > 0) " عند ${(i.fraction * 100).toInt()}%" else "", 13.sp, color = Dim)
                    Status.QUEUED -> T(i.stage.ifEmpty { "مستني دوره" }, 13.sp, color = Dim)
                    Status.ACTIVE -> T(listOf(i.stage, if (i.total > 0) "${(i.fraction * 100).toInt()}%" else "").filter { it.isNotEmpty() }.joinToString("، "), 13.sp, color = Dim)
                }
            }
            when (i.status) {
                Status.ACTIVE, Status.QUEUED -> Small("وقّف") { DownloadService.stop(i.id) }
                Status.PAUSED -> Small("كمّل") { DownloadService.resume(i.id) }
                Status.ERROR -> Small("جرب تاني") { DownloadService.resume(i.id) }
                Status.DONE -> Small(if (i.mime.startsWith("video") || i.mime.startsWith("audio")) "شغّل" else "افتح", onClick = open)
            }
            Box {
                Box(Modifier.size(36.dp, 44.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "المزيد", role = Role.Button) { menu = true }, Alignment.Center) { T("⋮", 20.sp, 800, Soft) }
                DropdownMenu(menu, { menu = false }) {
                    @Composable fun go(t: String, f: () -> Unit) = DropdownMenuItem({ T(t) }, { menu = false; f() })
                    if (i.status == Status.DONE) go("مشاركة الملف") { ctx.go(shareIntent(i), "مقدرتش أشارك الملف") }
                    go("نسخ اللينك") { ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("link", i.url)) }
                    go("شيل من القايمة") { Store.remove(i.id) }
                }
            }
        }
        if (i.status == Status.ACTIVE) {
            Segments(i)
            if (i.done > 0) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                T(ltr(if (i.total > 0) "${bytes(i.done)} / ${bytes(i.total)}" else bytes(i.done)), 13.sp, color = Dim); T(if (i.speed > 0) ltr(bytes(i.speed) + "/s") else "", 13.sp, 600)
            }
        }
        HorizontalDivider(color = Line)
    }
}

private fun savedThumb(c: android.content.Context, i: Item): Bitmap? =
    if (Build.VERSION.SDK_INT >= 29 && i.mime.substringBefore('/') in listOf("video", "image", "audio")) c.contentResolver.loadThumbnail(Uri.parse(i.uri), Size(320, 220), null) else null

@Composable
fun SettingsScreen(back: () -> Unit) {
    val ctx = LocalContext.current
    val s by Store.settings.collectAsState()
    val scope = rememberCoroutineScope()
    var tool by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf("") }
    LaunchedEffect(busy) { if (busy.isEmpty()) tool = runCatching { Engine.toolVersion() }.getOrDefault("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp, 14.dp, 20.dp, 28.dp), Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { T("الإعدادات", 22.sp, 800); Small("رجوع", onClick = back) }
        Card("الجودة") {
            val hs = listOf(0, 2160, 1440, 1080, 720, 480, 360)
            Pick("الجودة الأساسية", "بتتحدد لوحدها مع كل لينك", hs.map { if (it == 0) "أعلى جودة" else "${it}p" }, hs.indexOf(s.height)) { Store.set(s.copy(height = hs[it])) }
            Toggle("اسألني قبل كل تحميل", "لو مقفول، اللينك اللي تشاركه بينزل على طول", s.ask) { Store.set(s.copy(ask = it)) }
            Pick("صيغة الفيديو", "", listOf("MP4", "MKV"), if (s.format == "mkv") 1 else 0) { Store.set(s.copy(format = if (it == 1) "mkv" else "mp4")) }
        }
        Card("التحميل") {
            Toggle("واي فاي بس", "عشان متخلصش باقة النت", s.wifiOnly) { Store.set(s.copy(wifiOnly = it)) }
            Pick("كام تحميل مع بعض", "", (1..5).map { "$it" }, s.parallel - 1) { Store.set(s.copy(parallel = it + 1)) }
            Entry("مكان الحفظ", "الفيديو في Movies، والصوت في Music، والباقي في Download، جوه فولدر Sarookh") {}
        }
        Card("التحديثات") {
            Entry("أداة الفيديو", (if (tool.isEmpty()) "" else "النسخة ${ltr(tool)}. ") + "حدّثها لو موقع وقف فجأة") {
                Small(if (busy == "tool") "بيحدّث" else "حدّث") {
                    if (busy.isEmpty()) scope.launch { busy = "tool"; ctx.tell(runCatching { Engine.updateTool() }.fold({ "أداة الفيديو اتحدثت" }, { (it as? SarookhError)?.message ?: "التحديث متمش. راجع النت وجرب تاني" })); busy = "" }
                }
            }
            Entry("تحديث التطبيق", "النسخة ${ltr(BuildConfig.VERSION_NAME)}") {
                Small(if (busy == "app") "بيدوّر" else "دوّر على جديد") {
                    if (busy.isEmpty()) scope.launch {
                        busy = "app"
                        runCatching { Engine.appUpdate() }.fold({ u -> if (u == null) ctx.tell("معاك آخر نسخة") else ctx.go(Intent(Intent.ACTION_VIEW, Uri.parse(u.second)), "مفيش متصفح على التليفون") }, { ctx.tell("مقدرتش أوصل لجيت هاب. جرب تاني") })
                        busy = ""
                    }
                }
            }
        }
    }
}

@Composable
private fun Card(title: String, content: @Composable ColumnScope.() -> Unit) = Column {
    T(title, 15.sp, 700, Soft, Modifier.padding(6.dp, 0.dp, 6.dp, 6.dp))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White).padding(horizontal = 16.dp, vertical = 4.dp), content = content)
}

@Composable
private fun Entry(t: String, s: String, modifier: Modifier = Modifier, end: @Composable () -> Unit) =
    Row(modifier.fillMaxWidth().heightIn(min = 62.dp).padding(vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { T(t, 15.sp, 600); if (s.isNotEmpty()) T(s, 13.sp, color = Dim) }
        end()
    }

@Composable
private fun Toggle(t: String, s: String, on: Boolean, set: (Boolean) -> Unit) =
    Entry(t, s, Modifier.toggleable(on, role = Role.Switch, onValueChange = set)) { Switch(on, null) }

@Composable
private fun Pick(t: String, s: String, opts: List<String>, at: Int, set: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Entry(t, s, Modifier.clickable(role = Role.DropdownList) { open = true }) {
        Box {
            T(opts.getOrElse(at) { opts[0] }, 14.sp, 700, Blue)
            DropdownMenu(open, { open = false }) { opts.forEachIndexed { n, o -> DropdownMenuItem({ T(o, w = if (n == at) 700 else 400) }, { open = false; set(n) }) } }
        }
    }
}
