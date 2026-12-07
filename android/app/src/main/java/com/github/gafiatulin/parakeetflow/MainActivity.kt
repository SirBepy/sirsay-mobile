package com.github.gafiatulin.parakeetflow

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.github.gafiatulin.parakeetflow.ui.screen.*
import com.github.gafiatulin.parakeetflow.ui.theme.ParakeetFlowTheme
import com.github.gafiatulin.parakeetflow.viewmodel.AppViewModel
import com.github.gafiatulin.parakeetflow.viewmodel.SettingsViewModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val navigationEvents = MutableSharedFlow<String>(extraBufferCapacity = 1)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleNavigationIntent(intent)
        enableEdgeToEdge()
        setContent {
            ParakeetFlowTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val navController = rememberNavController()

                    LaunchedEffect(Unit) {
                        navigationEvents.collectLatest { destination ->
                            navController.navigate(destination) {
                                launchSingleTop = true
                            }
                        }
                    }

                    // Activity-scoped: a model download must survive leaving its page.
                    val appViewModel: AppViewModel = hiltViewModel()
                    val settingsViewModel: SettingsViewModel = hiltViewModel()
                    // A second tap during the exit animation must not pop the start screen too.
                    val back: () -> Unit = {
                        if (navController.previousBackStackEntry != null) navController.popBackStack()
                    }
                    val move = tween<androidx.compose.ui.unit.IntOffset>(250, easing = LinearOutSlowInEasing)

                    NavHost(
                        navController = navController,
                        startDestination = "settings",
                        enterTransition = { slideInHorizontally(move) { it / 4 } + fadeIn(tween(250)) },
                        exitTransition = { slideOutHorizontally(move) { -it / 8 } + fadeOut(tween(180)) },
                        popEnterTransition = { slideInHorizontally(move) { -it / 8 } + fadeIn(tween(250)) },
                        popExitTransition = { slideOutHorizontally(move) { it / 4 } + fadeOut(tween(180)) }
                    ) {
                        composable("settings") {
                            SettingsScreen(
                                onNavigateToHistory = { navController.navigate("history") },
                                onNavigateToPermissions = { navController.navigate("permissions") },
                                onNavigateToGroup = { group ->
                                    navController.navigate(group.route) { launchSingleTop = true }
                                },
                                appViewModel = appViewModel,
                                settingsViewModel = settingsViewModel
                            )
                        }
                        composable(SettingsGroup.MODELS.route) {
                            ModelsSettingsPage(back, appViewModel)
                        }
                        composable(SettingsGroup.PROCESSING.route) {
                            ProcessingSettingsPage(back, appViewModel, settingsViewModel)
                        }
                        composable(SettingsGroup.BUBBLE.route) {
                            BubbleSettingsPage(back, settingsViewModel)
                        }
                        composable(SettingsGroup.EXPORT.route) {
                            ExportSettingsPage(back, settingsViewModel)
                        }
                        composable(SettingsGroup.FEEDBACK.route) {
                            FeedbackSettingsPage(back, settingsViewModel)
                        }
                        composable(SettingsGroup.ABOUT.route) {
                            AboutSettingsPage(back)
                        }
                        composable("history") {
                            HistoryScreen(onBack = back)
                        }
                        composable("permissions") {
                            PermissionsScreen(onBack = back)
                        }
                        composable("onboarding") {
                            OnboardingScreen(
                                onComplete = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleNavigationIntent(intent)
    }

    private fun handleNavigationIntent(intent: Intent?) {
        val destination = intent?.getStringExtra("navigate_to") ?: return
        navigationEvents.tryEmit(destination)
    }
}
