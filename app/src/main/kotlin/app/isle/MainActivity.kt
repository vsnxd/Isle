package app.isle

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.isle.settings.ui.SettingsApp

/** Introduction and settings. The island itself does not need this activity to be open. */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { SettingsApp(isleGraph) }
    }

    override fun onStart() {
        super.onStart()
        // Back already, with or without having switched anything on.
        isleGraph.errand = null
    }
}
