package com.clawwatch

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.clawwatch.ui.navigation.NavGraph
import com.clawwatch.ui.theme.ClawWatchTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        setContent {
            ClawWatchTheme {
                NavGraph()
            }
        }
    }
}
