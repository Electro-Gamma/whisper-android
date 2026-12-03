package com.whispercppdemo

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.whispercppdemo.overlay.OverlayService
import com.whispercppdemo.ui.library.LibraryViewModel
import com.whispercppdemo.ui.main.MainScreen
import com.whispercppdemo.ui.main.MainScreenViewModel
import com.whispercppdemo.ui.theme.WhisperCppDemoTheme

class MainActivity : ComponentActivity() {
    private val viewModel: MainScreenViewModel by viewModels { MainScreenViewModel.factory() }
    private val library: LibraryViewModel by viewModels { LibraryViewModel.factory() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            WhisperCppDemoTheme {
                MainScreen(viewModel, library)
            }
        }
        // A recreated activity (rotation) must not queue the same shared files again.
        if (savedInstanceState == null) {
            viewModel.handleIncoming(intent)
        }
    }

    /** Audio shared from another app while Whisper Live is already running (launchMode = singleTask). */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.handleIncoming(intent)
    }

    override fun onResume() {
        super.onResume()
        // Re-check file access / model folder (e.g. after returning from the system settings screen).
        viewModel.setMonitoring(true)
        viewModel.refresh()
        library.refreshOverlayState()
        // The activity is visible, so Android allows (re)starting the microphone service of the floating mic now.
        if (appGraph.settings.overlayEnabled && !OverlayService.running) {
            OverlayService.start(this)
        }
    }

    override fun onStop() {
        super.onStop()
        // Android blocks microphone capture and we should not sample sensors while hidden.
        viewModel.setMonitoring(false)
        viewModel.onAppBackground()
    }
}
