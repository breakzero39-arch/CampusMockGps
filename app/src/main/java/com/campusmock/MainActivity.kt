package com.campusmock

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.campusmock.ui.CampusTheme
import com.campusmock.ui.MainScreen
import com.campusmock.ui.MainViewModel
import org.osmdroid.config.Configuration
import java.io.File

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // osmdroid: identify the app to the OSM tile server and keep the tile cache app-private.
        Configuration.getInstance().apply {
            userAgentValue =
                "CampusMockGps/${BuildConfig.VERSION_NAME} (+https://github.com/breakzero39-arch/CampusMockGps)"
            osmdroidBasePath = File(filesDir, "osmdroid")
            osmdroidTileCache = File(osmdroidBasePath, "tiles")
        }

        // The UI is always dark, so force light system-bar icons regardless of system theme.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            CampusTheme {
                MainScreen(viewModel)
            }
        }
    }
}
