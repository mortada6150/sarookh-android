package com.sarookh.app

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Slides over whatever app shared the link. */
class ShareActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val url = findLink(intent.getStringExtra(Intent.EXTRA_TEXT))
        if (url == null) { toast("مفيش لينك في اللي اتشارك"); finish(); return }
        val s = Store.settings.value
        if (!s.ask) {
            if (b == null) { Store.add(url, siteName(url), Choice(false, s.height, s.format)); toast("التحميل بدأ في صاروخ") }
            finish(); return
        }
        enableEdgeToEdge()
        setContent {
            SarookhTheme {
                Box(Modifier.fillMaxSize().background(Color(0x8C17213D)).clickable(remember { MutableInteractionSource() }, null, onClick = ::finish).statusBarsPadding(), Alignment.BottomCenter) {
                    Surface(Modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, null) {}, RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp), Color.White) {
                        Box(Modifier.verticalScroll(rememberScrollState())) { QualitySheet(url) { started -> if (started) toast("التحميل بدأ في صاروخ"); finish() } }
                    }
                }
            }
        }
    }

    private fun toast(s: String) = Toast.makeText(applicationContext, s, Toast.LENGTH_SHORT).show()
}
