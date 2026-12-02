package com.kdbroskii.fmodelmobile.ui

sealed class NavDestination(val route: String, val label: String) {
    object Home : NavDestination("home", "Home")
    object Connect : NavDestination("connect", "Connect")
    object Browser : NavDestination("browser", "Browse")
    object Games : NavDestination("games", "Games")
    object GameDetail : NavDestination("game", "Game")
    object AssetBrowser : NavDestination("assets", "Files")
    object Search : NavDestination("search", "Search")
    object Settings : NavDestination("settings", "Settings")

    companion object {
        val bottomBarItems = listOf(Home, Connect, Games, Search, Settings)
    }
}
