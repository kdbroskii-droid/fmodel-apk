package com.kdbroskii.fmodelmobile.ui

sealed class NavDestination(val route: String, val label: String) {
    object Home : NavDestination("home", "Home")
    object Connect : NavDestination("connect", "Connect")
    object Browser : NavDestination("browser", "Browse")
    object Games : NavDestination("games", "Games")
    object AssetBrowser : NavDestination("assets/{gamePath}", "Assets") {
        fun createRoute(gamePath: String) = "assets/${android.net.Uri.encode(gamePath)}"
    }
    object Search : NavDestination("search", "Search")
    object Exports : NavDestination("exports", "Exports")
    object Settings : NavDestination("settings", "Settings")

    companion object {
        val bottomBarItems = listOf(Home, Connect, Games, Search, Exports, Settings)
    }
}
