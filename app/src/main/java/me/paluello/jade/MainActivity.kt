package me.paluello.jade

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import me.paluello.jade.ui.DemoOptions
import me.paluello.jade.ui.JadeTheme
import me.paluello.jade.ui.RootView

class MainActivity : ComponentActivity() {
    private var wasStopped = false

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        val extras = intent.extras
        val isDemo = extras?.getBoolean("demo") == true
        val demo = if (isDemo) {
            DemoOptions(
                tab = extras?.getString("demoTab"),
                album = extras?.getBoolean("demoAlbum") == true,
                artist = extras?.getBoolean("demoArtist") == true,
                player = extras?.getBoolean("demoPlayer") == true,
                playerMode = extras?.getString("demoPlayerMode"),
                route = extras?.getString("demoRoute"),
                onboarding = extras?.getString("demoOnboarding"),
            )
        } else {
            DemoOptions()
        }
        if (isDemo) JadeApp.model.demoJam = extras?.getString("demoJam")
        JadeApp.model.start(isDemo, onboarding = demo.onboarding != null)

        // The playing song and download progress show as notifications (Android 13+ asks first).
        if (Build.VERSION.SDK_INT >= 33 && !isDemo &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent { JadeTheme { RootView(demo) } }
        if (savedInstanceState == null) handleLink(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLink(intent)
    }

    /** jade://pair?… and jade://jam?…: opened from a QR, a message or the server's page. */
    private fun handleLink(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        intent.dataString?.let { JadeApp.model.openLink(it) }
    }

    override fun onStart() {
        super.onStart()
        if (wasStopped) JadeApp.model.onForeground()
    }

    override fun onStop() {
        super.onStop()
        wasStopped = true
    }
}
