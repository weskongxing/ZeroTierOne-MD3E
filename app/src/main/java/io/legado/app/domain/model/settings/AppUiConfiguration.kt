package io.legado.app.domain.model.settings

import androidx.annotation.Keep

@Keep
data class AppUiConfiguration(
    val appShell: AppShellSettings = AppShellSettings(),
    val theme: ThemeSettings = ThemeSettings(),
    val isSystemDarkTheme: Boolean = false,
) {
    val isDarkTheme: Boolean
        get() = when (appShell.themeMode) {
            "1" -> false
            "2" -> true
            else -> isSystemDarkTheme
        }

    fun applyRuntimeOverrides(): AppUiConfiguration {
        if (!appShell.eInkGlobalMode) return this
        return copy(
            appShell = appShell.copy(
                navigationAnimationEnabled = false,
                textAnimationLevel = TextAnimationLevel.Off,
                predictiveBackEnabled = false,
                swipeAnimation = false,
                useFloatingBottomBarLiquidGlass = false,
            ),
            theme = theme.copy(
                appTheme = "4",
                enableBlur = false,
                enableProgressiveBlur = false,
                mochiTopBarLiquidGlass = false,
                mochiScrollEdgeBlurEnabled = false,
                miuixTopBarLiquidGlass = false,
            ),
        )
    }
}
