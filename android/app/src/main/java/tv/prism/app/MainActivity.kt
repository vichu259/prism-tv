package tv.prism.app

import android.content.ComponentCallbacks2
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import java.io.File
import tv.prism.app.ui.AppViewModel
import tv.prism.app.ui.HomeScreen
import tv.prism.app.ui.PlayerScreen
import tv.prism.app.ui.PrismLaunchSplash
import tv.prism.app.ui.PrismTheme
import tv.prism.app.ui.Screen
import tv.prism.app.ui.SetupScreen
import tv.prism.app.ui.VodPlayerScreen

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureImageCache()
        // Live TV: never let the screensaver kick in mid-programme.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            PrismTheme {
                val state by vm.ui.collectAsStateWithLifecycle()
                var showSplash by rememberSaveable { mutableStateOf(true) }
                Box(Modifier.fillMaxSize()) {
                    when (state.screen) {
                        Screen.Setup -> SetupScreen(vm, state)
                        Screen.Home -> HomeScreen(vm, state)
                        Screen.Player -> PlayerScreen(vm, state)
                        Screen.VodPlayer -> VodPlayerScreen(vm, state)
                    }
                    if (showSplash) {
                        PrismLaunchSplash(onFinished = { showSplash = false })
                    }
                }
            }
        }
    }

    private fun configureImageCache() {
        val appCtx = applicationContext
        Coil.setImageLoader(
            ImageLoader.Builder(appCtx)
                // RGB_565 halves poster/logo bitmap RAM on TVs with no noticeable quality loss.
                .allowRgb565(true)
                .memoryCache {
                    MemoryCache.Builder(appCtx)
                        .maxSizePercent(0.12)
                        .build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(File(appCtx.cacheDir, "image_cache"))
                        .maxSizeBytes(30L * 1024 * 1024)
                        .build()
                }
                .build(),
        )
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            Coil.imageLoader(applicationContext).memoryCache?.clear()
        }
    }

    override fun onStop() {
        super.onStop()
        vm.saveVodPosition()
        // Release the stream, hardware video decoder, and decoded poster bitmaps while in the background.
        vm.player.suspend()
        Coil.imageLoader(applicationContext).memoryCache?.clear()
    }

    override fun onStart() {
        super.onStart()
        vm.player.resume()
    }
}
