package com.voidstack.fitness

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.voidstack.fitness.healthconnect.HealthConnectForegroundSync
import com.voidstack.fitness.onboarding.OnboardingScreen
import com.voidstack.fitness.ui.VoidFitApp
import com.voidstack.fitness.ui.rememberRootViewModel
import com.voidstack.fitness.ui.theme.VoidFitTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * The single activity.
 *
 * The root gate is deliberately order-based: preferences first (is onboarding
 * done?), then the app. Rendering the dashboard for one frame before the wizard
 * appears would look like a bug, so an unloaded root paints the themed background
 * and nothing else.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var foregroundSync: HealthConnectForegroundSync

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Debounced foreground sync: a smart-scale reading should appear the
        // next time the app is resumed, without a manual "Sync now".
        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    foregroundSync.onAppResumed()
                }
            },
        )
        setContent {
            val rootViewModel = rememberRootViewModel()
            val root by rootViewModel.state.collectAsStateWithLifecycle()

            VoidFitTheme(preferences = root.theme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    RootGate(
                        loaded = root.loaded,
                        onboardingCompleted = root.onboardingCompleted,
                        onOnboardingFinished = rootViewModel::setOnboardingCompleted,
                    )
                }
            }
        }
    }
}

@Composable
private fun RootGate(
    loaded: Boolean,
    onboardingCompleted: Boolean,
    onOnboardingFinished: () -> Unit,
) {
    when {
        !loaded -> Box(Modifier.fillMaxSize())
        !onboardingCompleted -> OnboardingScreen(
            onFinished = {
                onOnboardingFinished()
            },
        )
        else -> VoidFitApp()
    }
}
