package com.kdbroskii.fmodelmobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.kdbroskii.fmodelmobile.data.AssetRepository
import com.kdbroskii.fmodelmobile.data.ContainerLoadState
import com.kdbroskii.fmodelmobile.data.ContainerRepository
import com.kdbroskii.fmodelmobile.data.DetectedGame
import com.kdbroskii.fmodelmobile.data.GameRepository
import com.kdbroskii.fmodelmobile.data.StaggeredAssetLoadScheduler
import com.kdbroskii.fmodelmobile.database.AppDatabase
import com.kdbroskii.fmodelmobile.ftp.FtpConnectionManager
import com.kdbroskii.fmodelmobile.ftp.FtpFileBrowser
import com.kdbroskii.fmodelmobile.parser.ParserDispatcher
import com.kdbroskii.fmodelmobile.scanner.GameScanner
import com.kdbroskii.fmodelmobile.ui.NavDestination
import com.kdbroskii.fmodelmobile.ui.screens.BrowserScreen
import com.kdbroskii.fmodelmobile.ui.screens.ConnectScreen
import com.kdbroskii.fmodelmobile.ui.screens.GameDetailScreen
import com.kdbroskii.fmodelmobile.ui.screens.GamesScreen
import com.kdbroskii.fmodelmobile.ui.screens.HomeScreen
import com.kdbroskii.fmodelmobile.ui.screens.SearchScreen
import com.kdbroskii.fmodelmobile.ui.theme.FModelMobileTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val connectionManager = FtpConnectionManager()
    private val browser by lazy { FtpFileBrowser(connectionManager) }
    private val scanner by lazy { GameScanner(browser) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val db = AppDatabase.getInstance(applicationContext)
        val gameRepository = GameRepository(scanner, db.scanDao(), db.assetDao())
        val containerRepository = ContainerRepository(db.assetDao())
        val assetRepository = AssetRepository(db.indexedAssetDao())
        val dispatcher = ParserDispatcher(assetRepository = assetRepository)

        setContent {
            FModelMobileTheme {
                AppRoot(
                    connectionManager = connectionManager,
                    browser = browser,
                    gameRepository = gameRepository,
                    containerRepository = containerRepository,
                    assetRepository = assetRepository,
                    dispatcher = dispatcher
                )
            }
        }
    }
}

@Composable
fun AppRoot(
    connectionManager: FtpConnectionManager,
    browser: FtpFileBrowser,
    gameRepository: GameRepository,
    containerRepository: ContainerRepository,
    assetRepository: AssetRepository,
    dispatcher: ParserDispatcher
) {
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()

    var isConnected by remember { mutableStateOf(false) }
    var games by remember { mutableStateOf<List<DetectedGame>>(emptyList()) }
    var scanProgress by remember { mutableStateOf<GameScanner.ScanProgress?>(null) }
    var selectedGame by remember { mutableStateOf<DetectedGame?>(null) }

    val scheduler = remember {
        StaggeredAssetLoadScheduler(
            scope = scope,
            containerProcessor = { container ->
                val result = dispatcher.process(container)
                containerRepository.recordState(container, result, modifiedTimestamp = null)
                result
            }
        )
    }

    Scaffold(
        bottomBar = {
            val backStackEntry by navController.currentBackStackEntryAsState()
            val currentRoute = backStackEntry?.destination?.route
            NavigationBar {
                NavDestination.bottomBarItems.forEach { destination ->
                    NavigationBarItem(
                        selected = currentRoute == destination.route,
                        onClick = {
                            navController.navigate(destination.route) {
                                launchSingleTop = true
                            }
                        },
                        icon = {
                            Icon(
                                when (destination) {
                                    NavDestination.Home -> Icons.Filled.Home
                                    NavDestination.Connect -> Icons.Filled.Wifi
                                    NavDestination.Games -> Icons.Filled.List
                                    NavDestination.Search -> Icons.Filled.Search
                                    NavDestination.Settings -> Icons.Filled.Settings
                                    else -> Icons.Filled.List
                                },
                                contentDescription = destination.label
                            )
                        },
                        label = { Text(destination.label) }
                    )
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = NavDestination.Home.route,
            modifier = Modifier.padding(padding)
        ) {
            composable(NavDestination.Home.route) {
                HomeScreen(isConnected = isConnected)
            }
            composable(NavDestination.Connect.route) {
                ConnectScreen(
                    connectionManager = connectionManager,
                    onConnected = {
                        isConnected = true
                        navController.navigate(NavDestination.Browser.route)
                    }
                )
            }
            composable(NavDestination.Browser.route) {
                BrowserScreen(
                    browser = browser,
                    onScanRequested = { path ->
                        scope.launch {
                            val result = gameRepository.scanAndCache(path) { progress ->
                                scanProgress = progress
                            }
                            games = result
                            val allContainers = result.flatMap { it.containers }
                            scheduler.enqueue(allContainers)
                            navController.navigate(NavDestination.Games.route)
                        }
                    }
                )
            }
            composable(NavDestination.Games.route) {
                GamesScreen(
                    games = games,
                    scanProgress = scanProgress,
                    onGameSelected = { game ->
                        selectedGame = game
                        navController.navigate(NavDestination.AssetBrowser.createRoute(game.folderPath))
                    }
                )
            }
            composable(NavDestination.AssetBrowser.route) {
                selectedGame?.let { game ->
                    GameDetailScreen(
                        game = game,
                        containerStates = scheduler.containerStates,
                        onContainerSelected = { containerPath ->
                            scope.launch { scheduler.prioritize(containerPath) }
                        }
                    )
                }
            }
            composable(NavDestination.Search.route) {
                SearchScreen(assetRepository = assetRepository)
            }
            composable(NavDestination.Exports.route) {
                androidx.compose.material3.Text(
                    "Exports happen from a game's asset list once indexing (Stage 2) is available.",
                    modifier = Modifier.padding(24.dp)
                )
            }
            composable(NavDestination.Settings.route) {
                androidx.compose.material3.Text(
                    "Settings: connection defaults, batch size, cache management (coming in a later pass).",
                    modifier = Modifier.padding(24.dp)
                )
            }
        }
    }
}
