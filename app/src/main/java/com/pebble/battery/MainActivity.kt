package com.pebble.battery

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handle(intent)
        setContent {
            val s = Hub.settings
            PebbleTheme(s) {
                var splash by remember { mutableStateOf(!splashShown) }
                Box(Modifier.fillMaxSize()) {
                    AnimatedContent(s.setupDone, transitionSpec = { fadeIn(tween(450)) togetherWith fadeOut(tween(300)) }, label = "root") { done ->
                        if (done) Shell() else SetupScreen()
                    }
                    if (splash) SplashOverlay { splash = false; splashShown = true }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    /** A notification can ask for a page: the extra "page" holds its name. */
    private fun handle(i: Intent?) {
        val name = i?.getStringExtra("page") ?: return
        i.removeExtra("page")
        Ui.openByName(name)
    }

    override fun onResume() {
        super.onResume()
        Hub.refreshUsageAccess()
        // the recorder is a foreground service; bring it back if Android stopped it while the app was closed
        if (Hub.settings.setupDone && !Hub.running) Hub.startMonitor()
    }

    companion object { private var splashShown = false }
}
