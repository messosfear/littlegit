package io.github.messosfear.littlegit

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.messosfear.littlegit.data.AppSettings
import io.github.messosfear.littlegit.ui.LittleGitNavHost
import io.github.messosfear.littlegit.ui.theme.LittleGitTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as LittleGitApp).container
        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle(
                initialValue = AppSettings(),
            )
            LittleGitTheme(settings.themeMode) {
                LittleGitNavHost(container)
            }
        }
    }
}
