package io.legado.app.ui.main

import androidx.annotation.StringRes
import io.legado.app.R
import kotlinx.collections.immutable.persistentListOf

sealed class MainDestination(
    val route: String,
    @StringRes val labelId: Int,
) {
    object Home : MainDestination(
        route = "home",
        labelId = R.string.zt_tab_networks,
    )

    object Second : MainDestination(
        route = "second",
        labelId = R.string.zt_tab_peers,
    )

    object My : MainDestination(
        route = "my",
        labelId = R.string.setting,
    )

    companion object {
        val mainDestinations = persistentListOf<MainDestination>(Home, Second, My)

        fun normalizeRoute(route: String): String = when (route.trim()) {
            "bookshelf" -> Second.route
            else -> route.trim()
        }

        fun ordered(order: String): List<MainDestination> {
            val byRoute = mainDestinations.associateBy { it.route }
            val ordered = order
                .split(',')
                .map(::normalizeRoute)
                .distinct()
                .mapNotNull(byRoute::get)
            return ordered + mainDestinations.filterNot { it in ordered }
        }
    }
}
