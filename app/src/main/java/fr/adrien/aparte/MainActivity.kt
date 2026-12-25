package fr.adrien.aparte

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.IntentCompat
import fr.adrien.aparte.remind.Reminders
import fr.adrien.aparte.ui.App
import fr.adrien.aparte.ui.AppVm
import fr.adrien.aparte.ui.Incoming
import fr.adrien.aparte.ui.isDark

class MainActivity : ComponentActivity() {
    val vm: AppVm by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handle(intent)
        setContent {
            val d by vm.data.collectAsState()
            val dark = isDark(d.settings)
            LaunchedEffect(dark) {
                val c = android.graphics.Color.TRANSPARENT
                val st = if (dark) SystemBarStyle.dark(c) else SystemBarStyle.light(c, c)
                enableEdgeToEdge(st, st)
            }
            App(vm)
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); handle(intent) }

    private fun handle(i: Intent) {
        val conv = i.getLongExtra("conv", -1)
        if (conv >= 0 && vm.data.value.conv(conv) != null) {
            val msg = i.getLongExtra("msg", -1).takeIf { it >= 0 }
            vm.home(); vm.open(vm.data.value.message(msg)?.conv ?: conv, msg = msg)
            return
        }
        val uris = when (i.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return
        }.filter { it.scheme == "content" }
        val text = i.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        if (text.isNotBlank() || uris.isNotEmpty()) vm.incoming = Incoming(text, uris)
    }

    override fun onStart() { super.onStart(); Reminders.fire(application as AparteApp) }
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) { vm.parkVoice(); vm.player.stop() }
        vm.saveDrafts()
    }
}
