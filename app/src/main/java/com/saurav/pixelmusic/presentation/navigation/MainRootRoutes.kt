package com.saurav.pixelmusic.presentation.navigation

internal fun isMainRootRoute(route: String?): Boolean = when (route) {
    Screen.Home.route,
    Screen.Search.route,
    Screen.Library.route -> true
    Screen.Explore.route -> !com.saurav.pixelmusic.BuildConfig.IS_OFFLINE_EDITION
    else -> false
}

internal fun mainRootRouteIndex(route: String?): Int? = if (com.saurav.pixelmusic.BuildConfig.IS_OFFLINE_EDITION) {
    when (route) {
        Screen.Home.route -> 0
        Screen.Search.route -> 1
        Screen.Library.route -> 2
        else -> null
    }
} else {
    when (route) {
        Screen.Home.route -> 0
        Screen.Explore.route -> 1
        Screen.Library.route -> 2
        Screen.Search.route -> 3
        else -> null
    }
}
