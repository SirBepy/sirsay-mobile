package com.github.gafiatulin.parakeetflow

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Spellcheck
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.IntOffset
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.github.gafiatulin.parakeetflow.ui.screen.*
import com.github.gafiatulin.parakeetflow.ui.theme.ParakeetFlowTheme
import com.github.gafiatulin.parakeetflow.ui.theme.SirIndigo
import com.github.gafiatulin.parakeetflow.viewmodel.AppViewModel
import com.github.gafiatulin.parakeetflow.viewmodel.SettingsViewModel
import com.github.gafiatulin.parakeetflow.insertion.FixInPlace
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest

/** The bottom tabs, left to right. The app opens on the middle one. */
private enum class Tab(val label: String, val route: String, val icon: ImageVector) {
    WORDS("Words", "words", Icons.Default.Spellcheck),
    HISTORY("History", "history", Icons.Default.History),
    SETTINGS("Settings", "settings", Icons.Default.Settings)
}

private fun tabIndex(route: String?) = Tab.entries.indexOfFirst { it.route == route }

private fun NavHostController.openTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** 1 when the target sits to the right (a later tab or a deeper page), -1 otherwise. */
private fun direction(from: String?, to: String?): Int {
    val a = tabIndex(from)
    val b = tabIndex(to)
    return when {
        a >= 0 && b >= 0 -> if (b > a) 1 else -1
        else -> 1
    }
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    companion object {
        /** The History entry to open for correcting, set by the card's Fix button. */
        const val EXTRA_FIX_RECORD = "fix_record_id"
    }

    @Inject lateinit var fixInPlace: FixInPlace

    private val navigationEvents = MutableSharedFlow<String>(extraBufferCapacity = 1)

    // Held until the History screen has shown it, because the screen may not exist yet.
    private val fixRecord = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleNavigationIntent(intent)
        enableEdgeToEdge()
        setContent {
            ParakeetFlowTheme {
                val navController = rememberNavController()
                val current by navController.currentBackStackEntryAsState()
                val route = current?.destination?.route
                val fixRecordId by fixRecord.collectAsState()

                LaunchedEffect(Unit) {
                    navigationEvents.collectLatest { destination ->
                        if (tabIndex(destination) >= 0) navController.openTab(destination)
                        else navController.navigate(destination) { launchSingleTop = true }
                    }
                }

                // Activity-scoped: a model download must survive leaving its page.
                val appViewModel: AppViewModel = hiltViewModel()
                val settingsViewModel: SettingsViewModel = hiltViewModel()
                // A second tap during the exit animation must not pop the start screen too.
                val back: () -> Unit = {
                    if (navController.previousBackStackEntry != null) navController.popBackStack()
                }
                fun open(to: String) = navController.navigate(to) { launchSingleTop = true }
                val move = tween<IntOffset>(250, easing = LinearOutSlowInEasing)

                Scaffold(
                    // Each screen insets itself; this one only reserves room for the tabs.
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    bottomBar = {
                        AnimatedVisibility(
                            visible = route == null || tabIndex(route) >= 0,
                            enter = expandVertically(tween(250)) + fadeIn(tween(250)),
                            exit = shrinkVertically(tween(200)) + fadeOut(tween(150))
                        ) {
                            NavigationBar {
                                Tab.entries.forEach { tab ->
                                    NavigationBarItem(
                                        selected = route == tab.route,
                                        onClick = { navController.openTab(tab.route) },
                                        icon = { Icon(tab.icon, contentDescription = null) },
                                        label = { Text(tab.label) },
                                        colors = NavigationBarItemDefaults.colors(
                                            indicatorColor = SirIndigo,
                                            selectedIconColor = Color.White,
                                            selectedTextColor = MaterialTheme.colorScheme.onSurface
                                        )
                                    )
                                }
                            }
                        }
                    }
                ) { padding ->
                    val bottom = PaddingValues(bottom = padding.calculateBottomPadding())
                    NavHost(
                        navController = navController,
                        startDestination = Tab.HISTORY.route,
                        modifier = Modifier.fillMaxSize().padding(bottom).consumeWindowInsets(bottom),
                        enterTransition = {
                            val d = direction(initialState.destination.route, targetState.destination.route)
                            slideInHorizontally(move) { d * it / 4 } + fadeIn(tween(250))
                        },
                        exitTransition = {
                            val d = direction(initialState.destination.route, targetState.destination.route)
                            slideOutHorizontally(move) { -d * it / 8 } + fadeOut(tween(180))
                        },
                        popEnterTransition = {
                            val d = if (tabIndex(initialState.destination.route) >= 0) {
                                direction(initialState.destination.route, targetState.destination.route)
                            } else -1
                            slideInHorizontally(move) { d * it / 8 } + fadeIn(tween(250))
                        },
                        popExitTransition = {
                            val d = if (tabIndex(initialState.destination.route) >= 0) {
                                direction(initialState.destination.route, targetState.destination.route)
                            } else -1
                            slideOutHorizontally(move) { -d * it / 4 } + fadeOut(tween(180))
                        }
                    ) {
                        composable(Tab.HISTORY.route) {
                            HistoryScreen(
                                onNavigateToPermissions = { open(SettingsGroup.PERMISSIONS.route) },
                                onNavigateToModels = { open(SettingsGroup.MODELS.route) },
                                appViewModel = appViewModel,
                                fixRecordId = fixRecordId,
                                onFixShown = { fixRecord.value = null }
                            )
                        }
                        composable(Tab.WORDS.route) {
                            WordsScreen()
                        }
                        composable(SettingsGroup.LOOK.route) {
                            LookScreen(back, settingsViewModel)
                        }
                        composable(Tab.SETTINGS.route) {
                            SettingsScreen(
                                onNavigateToGroup = { open(it.route) },
                                appViewModel = appViewModel,
                                settingsViewModel = settingsViewModel
                            )
                        }
                        composable(SettingsGroup.MODELS.route) {
                            ModelsSettingsPage(back, appViewModel, settingsViewModel)
                        }
                        composable(SettingsGroup.PROCESSING.route) {
                            ProcessingSettingsPage(back, appViewModel, settingsViewModel)
                        }
                        composable(SettingsGroup.CLOUD.route) {
                            CloudSettingsPage(back, settingsViewModel)
                        }
                        composable(SettingsGroup.VOICE.route) {
                            VoiceSettingsPage(back, onOpenSnippets = { open("snippets") }, settingsViewModel)
                        }
                        composable("snippets") {
                            SnippetsScreen(back)
                        }
                        composable(SettingsGroup.EXPORT.route) {
                            ExportSettingsPage(back, settingsViewModel)
                        }
                        composable(SettingsGroup.FEEDBACK.route) {
                            FeedbackSettingsPage(back, settingsViewModel)
                        }
                        composable(SettingsGroup.PERMISSIONS.route) {
                            PermissionsScreen(onBack = back)
                        }
                        composable(SettingsGroup.ABOUT.route) {
                            AboutSettingsPage(back)
                        }
                        composable("onboarding") {
                            OnboardingScreen(onComplete = back)
                        }
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // Left for another app with a Fix still open: the field gets its text back as it was.
        if (!isChangingConfigurations) fixInPlace.abandon()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleNavigationIntent(intent)
    }

    private fun handleNavigationIntent(intent: Intent?) {
        intent?.getStringExtra(EXTRA_FIX_RECORD)?.let {
            fixRecord.value = it
            navigationEvents.tryEmit(Tab.HISTORY.route)
            // A later launch of the same intent (rotation, recents) must not open it again.
            intent.removeExtra(EXTRA_FIX_RECORD)
        }
        val destination = intent?.getStringExtra("navigate_to") ?: return
        navigationEvents.tryEmit(destination)
    }
}
