package com.kdbroskii.fmodelmobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.List
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.kdbroskii.fmodelmobile.data.DetectedGame
import com.kdbroskii.fmodelmobile.scanner.GameScanner
import com.kdbroskii.fmodelmobile.ui.NavDestination
import com.kdbroskii.fmodelmobile.ui.screens.AssetBrowserScreen
import com.kdbroskii.fmodelmobile.ui.screens.BrowserScreen
import com.kdbroskii.fmodelmobile.ui.screens.ConnectScreen
import com.kdbroskii.fmodelmobile.ui.screens.GameDetailScreen
import com.kdbroskii.fmodelmobile.ui.screens.GamesScreen
import com.kdbroskii.fmodelmobile.ui.screens.HomeScreen
import com.kdbroskii.fmodelmobile.ui.screens.SearchScreen
import com.kdbroskii.fmodelmobile.ui.screens.SettingsScreen
import com.kdbroskii.fmodelmobile.ui.theme.FModelMobileTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = (application as FModelMobileApp).container
        setContent {
            FModelMobileTheme {
                AppRoot(app)
            }
        }
    }
}

@Composable
fun AppRoot(app: AppContainer) {
    val nav = rememberNavController()
    val scope = rememberCoroutineScope()

    var isConnected by remember { mutableStateOf(app.ftp.isConnected) }
    var games by remember { mutableStateOf<List<DetectedGame>>(emptyList()) }
    var selectedGame by remember { mutableStateOf<DetectedGame?>(null) }
    var scanProgress by remember { mutableStateOf<GameScanner.ScanProgress?>(null) }
    var scanJob by remember { mutableStateOf<Job?>(null) }

    // Load saved games once. Indexing is resumed only after FTP reconnects successfully.
    // Starting it before connecting would mark every saved container as failed.
    LaunchedEffect(Unit) {
        games = app.gameRepository.getSavedGames()
    }

    fun startScan(path: String) {
        scanJob = scope.launch {
            try {
                val found = app.gameRepository.scan(path) { scanProgress = it }
                games = found
                app.scheduler.enqueue(found.flatMap { it.containers })
                nav.navigate(NavDestination.Games.route) { launchSingleTop = true }
            } catch (e: CancellationException) {
                scanProgress = GameScanner.ScanProgress.Cancelled
                throw e
            }
        }
    }

    Scaffold(
        bottomBar = {
            val entry by nav.currentBackStackEntryAsState()
            val current = entry?.destination?.route
            NavigationBar {
                NavDestination.bottomBarItems.forEach { dest ->
                    NavigationBarItem(
                        selected = current == dest.route,
                        onClick = {
                            nav.navigate(dest.route) {
                                launchSingleTop = true
                            }
                        },
                        icon = {
                            Icon(
                                when (dest) {
                                    NavDestination.Home -> Icons.Rounded.Home
                                    NavDestination.Connect -> Icons.Rounded.Wifi
                                    NavDestination.Games -> Icons.Rounded.List
                                    NavDestination.Search -> Icons.Rounded.Search
                                    else -> Icons.Rounded.Settings
                                },
                                contentDescription = dest.label
                            )
                        },
                        label = { Text(dest.label) }
                    )
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = NavDestination.Home.route,
            modifier = Modifier.padding(padding)
        ) {
            composable(NavDestination.Home.route) {
                HomeScreen(
                    app = app,
                    isConnected = isConnected,
                    gameCount = games.size,
                    onConnect = { nav.navigate(NavDestination.Connect.route) }
                )
            }
            composable(NavDestination.Connect.route) {
                ConnectScreen(
                    app = app,
                    isConnected = isConnected,
                    onConnected = {
                        isConnected = true
                        app.scheduler.enqueue(games.flatMap { it.containers })
                        nav.navigate(NavDestination.Browser.route) { launchSingleTop = true }
                    },
                    onDisconnected = { isConnected = false }
                )
            }
            composable(NavDestination.Browser.route) {
                BrowserScreen(app = app, onScan = { path -> startScan(path) })
            }
            composable(NavDestination.Games.route) {
                GamesScreen(
                    app = app,
                    games = games,
                    scanProgress = scanProgress,
                    onOpenGame = { game ->
                        app.scheduler.prioritizeGame(game.folderPath)
                        selectedGame = game
                        nav.navigate(NavDestination.GameDetail.route) { launchSingleTop = true }
                    },
                    onCancelScan = { scanJob?.cancel() }
                )
            }
            composable(NavDestination.GameDetail.route) {
                selectedGame?.let { game ->
                    GameDetailScreen(
                        app = app,
                        game = game,
                        onBrowseAssets = { nav.navigate(NavDestination.AssetBrowser.route) }
                    )
                }
            }
            composable(NavDestination.AssetBrowser.route) {
                selectedGame?.let { game -> AssetBrowserScreen(app = app, game = game) }
            }
            composable(NavDestination.Search.route) {
                SearchScreen(app = app)
            }
            composable(NavDestination.Settings.route) {
                SettingsScreen(app = app, onDataCleared = {
                    games = emptyList()
                    selectedGame = null
                })
            }
        }
    }
}
