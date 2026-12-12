package io.legado.app.data.repository

import android.content.Context
import io.legado.app.domain.gateway.AppShellSettingsGateway
import io.legado.app.domain.gateway.ThemePackageSettingsGateway
import io.legado.app.domain.gateway.ThemeSettingsGateway
import io.legado.app.domain.model.settings.AppShellSettings
import io.legado.app.domain.model.settings.AppUiConfiguration
import io.legado.app.domain.model.settings.NavigationAnimationStyle
import io.legado.app.domain.model.settings.TextAnimationLevel
import io.legado.app.domain.model.settings.ThemeExportData
import io.legado.app.domain.model.settings.ThemeSettings
import io.legado.app.ui.main.MainDestination
import io.legado.app.utils.GSON
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class AppearanceStore(context: Context) : ThemePackageSettingsGateway {
    private val preferences = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val state = MutableStateFlow(
        runCatching { GSON.fromJson(preferences.getString("state", null), AppUiConfiguration::class.java) }
            .getOrNull() ?: AppUiConfiguration(),
    )
    val configuration = state.asStateFlow()

    val appShellSettings: AppShellSettingsGateway = object : AppShellSettingsGateway {
        override val currentSettings get() = state.value.appShell
        override val settings = state.map { it.appShell }.distinctUntilChanged()
        override suspend fun update(transform: (AppShellSettings) -> AppShellSettings) {
            mutate { it.copy(appShell = transform(it.appShell)) }
        }
    }

    val themeSettings: ThemeSettingsGateway = object : ThemeSettingsGateway {
        override val currentSettings get() = state.value.theme
        override val settings = state.map { it.theme }.distinctUntilChanged()
        override suspend fun update(transform: (ThemeSettings) -> ThemeSettings) {
            mutate { it.copy(theme = transform(it.theme)) }
        }
    }

    private suspend fun mutate(update: (AppUiConfiguration) -> AppUiConfiguration) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val newState = update(state.value)
            if (newState != state.value) {
                check(preferences.edit().putString("state", GSON.toJson(newState)).commit()) {
                    "Unable to save appearance settings"
                }
                state.value = newState
            }
        }
    }

    override fun exportCurrent(): ThemeExportData {
        val current = state.value
        return ThemeExportData(
            cPrimary = current.theme.customPrimary,
            cNPrimary = current.theme.customNightPrimary,
            isPredictiveBackEnabled = current.appShell.predictiveBackEnabled,
            bgImageLight = current.theme.backgroundImageLight,
            bgImageDark = current.theme.backgroundImageDark,
            bgImageBlurring = current.theme.backgroundImageBlurring,
            bgImageNBlurring = current.theme.backgroundImageDarkBlurring,
            appTheme = current.theme.appTheme,
            themeMode = current.appShell.themeMode,
            isPureBlack = current.theme.isPureBlack,
            composeEngine = current.appShell.composeEngine,
            paletteStyle = current.theme.paletteStyle,
            materialVersion = current.theme.materialVersion,
            customMode = current.theme.customMode,
            customContrast = current.theme.customContrast,
            fontScale = current.appShell.fontScale,
            enableDeepPersonalization = current.theme.enableDeepPersonalization,
            themeColor = current.theme.themeColor,
            secondaryThemeColor = current.theme.secondaryThemeColor,
            primaryTextColor = current.theme.primaryTextColor,
            secondaryTextColor = current.theme.secondaryTextColor,
            themeBackgroundColor = current.theme.themeBackgroundColor,
            labelContainerColor = current.theme.labelContainerColor,
            themeColorNight = current.theme.themeColorNight,
            secondaryThemeColorNight = current.theme.secondaryThemeColorNight,
            primaryTextColorNight = current.theme.primaryTextColorNight,
            secondaryTextColorNight = current.theme.secondaryTextColorNight,
            themeBackgroundColorNight = current.theme.themeBackgroundColorNight,
            labelContainerColorNight = current.theme.labelContainerColorNight,
            customInputColor = current.theme.customInputColor,
            containerOpacity = current.theme.containerOpacity,
            overrideBaseCardCornerRadius = current.theme.overrideBaseCardCornerRadius,
            baseCardCornerRadius = current.theme.baseCardCornerRadius,
            overrideBaseCardBorder = current.theme.overrideBaseCardBorder,
            baseCardBorderWidth = current.theme.baseCardBorderWidth,
            baseCardBorderColor = current.theme.baseCardBorderColor,
            baseCardBorderColorNight = current.theme.baseCardBorderColorNight,
            disableSplicedColumnGroupCornerRadius = current.theme.disableSplicedColumnGroupCornerRadius,
            enableItemDivider = current.theme.enableItemDivider,
            itemDividerWidth = current.theme.itemDividerWidth,
            itemDividerLength = current.theme.itemDividerLength,
            itemDividerColor = current.theme.itemDividerColor,
            enableBlur = current.theme.enableBlur,
            enableProgressiveBlur = current.theme.enableProgressiveBlur,
            topBarBlurRadius = current.theme.topBarBlurRadius,
            bottomBarBlurRadius = current.theme.bottomBarBlurRadius,
            topBarBlurAlpha = current.theme.topBarBlurAlpha,
            bottomBarBlurAlpha = current.theme.bottomBarBlurAlpha,
            bottomBarLensRadius = current.theme.bottomBarLensRadius,
            topBarOpacity = current.theme.topBarOpacity,
            bottomBarOpacity = current.theme.bottomBarOpacity,
            showStatusBar = current.appShell.showStatusBar,
            swipeAnimation = current.appShell.swipeAnimation,
            showBottomView = current.appShell.showBottomView,
            usePagerTopBar = current.appShell.usePagerTopBar,
            useFloatingBottomBar = current.appShell.useFloatingBottomBar,
            useFloatingBottomBarLiquidGlass = current.appShell.useFloatingBottomBarLiquidGlass,
            tabletInterface = current.appShell.tabletInterface,
            labelVisibilityMode = current.appShell.labelVisibilityMode,
            defaultHomePage = current.appShell.defaultHomePage,
            mainNavigationOrder = current.appShell.mainNavigationOrder,
            useMiuixMonet = current.theme.useMiuixMonet,
            useFlexibleTopAppBar = current.theme.useFlexibleTopAppBar,
            topBarButtonStyle = current.theme.topBarButtonStyle,
            mergeTopBarActions = current.theme.mergeTopBarActions,
            mochiTopBarLiquidGlass = current.theme.mochiTopBarLiquidGlass,
            mochiScrollEdgeBlurEnabled = current.theme.mochiScrollEdgeBlurEnabled,
            miuixTopBarLiquidGlass = current.theme.miuixTopBarLiquidGlass,
            useHyperOs4Components = current.theme.useHyperOs4Components,
            largeContainerBackgroundImageLight = current.theme.largeContainerBackgroundImageLight,
            largeContainerBackgroundImageDark = current.theme.largeContainerBackgroundImageDark,
            itemBackgroundImageLight = current.theme.itemBackgroundImageLight,
            itemBackgroundImageDark = current.theme.itemBackgroundImageDark,
            enableContainerBackgroundImage = current.theme.enableContainerBackgroundImage,
            appColumnBackgroundOpacity = current.theme.appColumnBackgroundOpacity,
            glassCardBackgroundOpacity = current.theme.glassCardBackgroundOpacity,
            appFontPath = current.theme.appFontPath,
        )
    }

    override suspend fun applyAndAwait(data: ThemeExportData) {
        mutate { current ->
            current.copy(
                appShell = current.appShell.copy(
                    predictiveBackEnabled = data.isPredictiveBackEnabled,
                    themeMode = data.themeMode,
                    composeEngine = data.composeEngine,
                    fontScale = data.fontScale,
                    showStatusBar = data.showStatusBar,
                    swipeAnimation = data.swipeAnimation,
                    showBottomView = data.showBottomView,
                    usePagerTopBar = data.usePagerTopBar,
                    useFloatingBottomBar = data.useFloatingBottomBar,
                    useFloatingBottomBarLiquidGlass = data.useFloatingBottomBarLiquidGlass,
                    tabletInterface = data.tabletInterface,
                    labelVisibilityMode = data.labelVisibilityMode,
                    defaultHomePage = MainDestination.normalizeRoute(data.defaultHomePage)
                        .takeIf { route -> MainDestination.mainDestinations.any { it.route == route } }
                        ?: MainDestination.Home.route,
                    mainNavigationOrder = MainDestination.ordered(data.mainNavigationOrder).joinToString(",") { it.route },
                ),
                theme = current.theme.copy(
                    customPrimary = data.cPrimary,
                    customNightPrimary = data.cNPrimary,
                    backgroundImageLight = data.bgImageLight,
                    backgroundImageDark = data.bgImageDark,
                    backgroundImageBlurring = data.bgImageBlurring,
                    backgroundImageDarkBlurring = data.bgImageNBlurring,
                    appTheme = data.appTheme,
                    isPureBlack = data.isPureBlack,
                    paletteStyle = data.paletteStyle,
                    materialVersion = data.materialVersion,
                    customMode = data.customMode ?: current.theme.customMode,
                    customContrast = data.customContrast,
                    enableDeepPersonalization = data.enableDeepPersonalization,
                    themeColor = data.themeColor,
                    secondaryThemeColor = data.secondaryThemeColor,
                    primaryTextColor = data.primaryTextColor,
                    secondaryTextColor = data.secondaryTextColor,
                    themeBackgroundColor = data.themeBackgroundColor,
                    labelContainerColor = data.labelContainerColor,
                    themeColorNight = data.themeColorNight,
                    secondaryThemeColorNight = data.secondaryThemeColorNight,
                    primaryTextColorNight = data.primaryTextColorNight,
                    secondaryTextColorNight = data.secondaryTextColorNight,
                    themeBackgroundColorNight = data.themeBackgroundColorNight,
                    labelContainerColorNight = data.labelContainerColorNight,
                    customInputColor = data.customInputColor,
                    containerOpacity = data.containerOpacity,
                    overrideBaseCardCornerRadius = data.overrideBaseCardCornerRadius,
                    baseCardCornerRadius = data.baseCardCornerRadius,
                    overrideBaseCardBorder = data.overrideBaseCardBorder,
                    baseCardBorderWidth = data.baseCardBorderWidth,
                    baseCardBorderColor = data.baseCardBorderColor,
                    baseCardBorderColorNight = data.baseCardBorderColorNight,
                    disableSplicedColumnGroupCornerRadius = data.disableSplicedColumnGroupCornerRadius,
                    enableItemDivider = data.enableItemDivider,
                    itemDividerWidth = data.itemDividerWidth,
                    itemDividerLength = data.itemDividerLength,
                    itemDividerColor = data.itemDividerColor,
                    enableBlur = data.enableBlur,
                    enableProgressiveBlur = data.enableProgressiveBlur,
                    topBarBlurRadius = data.topBarBlurRadius,
                    bottomBarBlurRadius = data.bottomBarBlurRadius,
                    topBarBlurAlpha = data.topBarBlurAlpha,
                    bottomBarBlurAlpha = data.bottomBarBlurAlpha,
                    bottomBarLensRadius = data.bottomBarLensRadius,
                    topBarOpacity = data.topBarOpacity,
                    bottomBarOpacity = data.bottomBarOpacity,
                    useMiuixMonet = data.useMiuixMonet,
                    useFlexibleTopAppBar = data.useFlexibleTopAppBar,
                    topBarButtonStyle = data.topBarButtonStyle,
                    mergeTopBarActions = data.mergeTopBarActions,
                    mochiTopBarLiquidGlass = data.mochiTopBarLiquidGlass,
                    mochiScrollEdgeBlurEnabled = data.mochiScrollEdgeBlurEnabled,
                    miuixTopBarLiquidGlass = data.miuixTopBarLiquidGlass,
                    useHyperOs4Components = data.useHyperOs4Components,
                    largeContainerBackgroundImageLight = data.largeContainerBackgroundImageLight,
                    largeContainerBackgroundImageDark = data.largeContainerBackgroundImageDark,
                    itemBackgroundImageLight = data.itemBackgroundImageLight,
                    itemBackgroundImageDark = data.itemBackgroundImageDark,
                    enableContainerBackgroundImage = data.enableContainerBackgroundImage,
                    appColumnBackgroundOpacity = data.appColumnBackgroundOpacity,
                    glassCardBackgroundOpacity = data.glassCardBackgroundOpacity,
                    appFontPath = data.appFontPath,
                ),
            )
        }
    }
}
