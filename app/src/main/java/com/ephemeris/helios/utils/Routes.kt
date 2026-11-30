package com.ephemeris.helios.utils

sealed class Routes(val route: String) {
    data object Home : Routes("home")
    data object Sun : Routes("sun")
    data object Moon : Routes("moon")
    data object Space : Routes("space")
    data object Photo : Routes("photo")
    data object Exposure : Routes("exposure")
}