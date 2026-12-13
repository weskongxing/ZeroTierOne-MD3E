@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.legado.app.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.WideNavigationRailValue
import androidx.compose.material3.rememberWideNavigationRailState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import com.itos.coui.backdrop.couiBackdrop
import com.itos.coui.backdrop.rememberCouiBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.legado.app.feature.template.SettingsTabScreen
import io.legado.app.feature.zerotier.ui.NetworksTabScreen
import io.legado.app.feature.zerotier.ui.PeersTopologyTabScreen
import io.legado.app.feature.zerotier.ui.ZeroTierViewModel
import io.legado.app.ui.theme.ComposeEngine
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.LocalAppUiConfiguration
import io.legado.app.ui.theme.LocalMiuixBarBackdrop
import io.legado.app.ui.theme.ThemeResolver
import io.legado.app.ui.widget.components.AppScaffold
import io.legado.app.ui.widget.components.FloatingBottomBar
import io.legado.app.ui.widget.components.FloatingBottomBarItem
import io.legado.app.ui.widget.components.GlassDefaults
import io.legado.app.ui.widget.components.coui.CouiFloatingNavigation
import io.legado.app.ui.widget.components.coui.LocalCouiFloatingNavigation
import io.legado.app.ui.widget.components.coui.rememberCouiCapsuleRenderer
import io.legado.app.ui.widget.components.icon.AppIcon
import io.legado.app.ui.widget.components.icon.AppIcons
import io.legado.app.ui.widget.components.mochi.AppMochiNavigationBar
import io.legado.app.ui.widget.components.navigation.AppNavigationBar
import io.legado.app.ui.widget.components.navigation.AppNavigationBarItem
import io.legado.app.ui.widget.components.navigation.shouldUseRail
import io.legado.app.ui.widget.components.text.AppText
import io.legado.app.ui.widget.components.topbar.GlassMediumFlexibleTopAppBar
import io.legado.app.ui.widget.components.topbar.GlassTopAppBarDefaults
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.NavigationRail as MiuixNavigationRail
import top.yukonga.miuix.kmp.basic.NavigationRailItem as MiuixNavigationRailItem
import top.yukonga.miuix.kmp.basic.rememberNavigationRailState
import top.yukonga.miuix.kmp.blur.layerBackdrop as miuixLayerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop as rememberMiuixBackdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import ui.feice.mochi.basic.MochiTabItem
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBackdrop

@Composable
internal fun useTemplateRail(): Boolean {
    val settings = LocalAppUiConfiguration.current.appShell
    val size = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current.density
    return shouldUseRail(settings.tabletInterface, WindowSizeClass(size.width / density, size.height / density), size)
}

@Composable
internal fun MainScreen(
    viewModel: ZeroTierViewModel,
    openHomeSignal: Int = 0,
    onOpenJoinNetwork: () -> Unit,
    onOpenNetworkDetail: (Long) -> Unit,
    onAppearance: () -> Unit,
    onQuickTiles: () -> Unit,
    onAbout: () -> Unit,
    onExit: () -> Unit,
) {
    val configuration = LocalAppUiConfiguration.current
    val shell = configuration.appShell
    val theme = configuration.theme
    val engine = LegadoTheme.composeEngine
    val tabs = remember(shell.mainNavigationOrder) { MainDestination.ordered(shell.mainNavigationOrder) }
    var currentRoute by rememberSaveable { mutableStateOf(shell.defaultHomePage) }
    val pager = rememberPagerState(tabs.indexOfFirst { it.route == currentRoute }.coerceAtLeast(0)) { tabs.size }
    val scope = rememberCoroutineScope()
    val select: (Int) -> Unit = { index ->
        scope.launch {
            if (shell.navigationAnimationEnabled && shell.swipeAnimation) pager.animateScrollToPage(index)
            else pager.scrollToPage(index)
        }
    }
    LaunchedEffect(openHomeSignal) {
        if (openHomeSignal > 0) {
            val homeIndex = tabs.indexOfFirst { it == MainDestination.Home }.coerceAtLeast(0)
            currentRoute = tabs[homeIndex].route
            if (pager.currentPage != homeIndex) {
                pager.scrollToPage(homeIndex)
            }
        }
    }

    LaunchedEffect(tabs, pager) {
        val restoredIndex = tabs.indexOfFirst { it.route == currentRoute }.coerceAtLeast(0)
        if (restoredIndex != pager.currentPage) pager.scrollToPage(restoredIndex)
        snapshotFlow { pager.settledPage }.collect { page ->
            currentRoute = tabs[page.coerceIn(tabs.indices)].route
        }
    }

    val selected = pager.targetPage.coerceIn(tabs.indices)
    val oxygenTop = engine == ComposeEngine.Oxygen && shell.usePagerTopBar
    val rail = shell.showBottomView && !oxygenTop && useTemplateRail()
    val floating = shell.showBottomView && !rail && !oxygenTop &&
        ThemeResolver.useFloatingBottomBar(engine, shell.useFloatingBottomBar)
    val glass = floating && engine != ComposeEngine.Oxygen && shell.useFloatingBottomBarLiquidGlass &&
        ThemeResolver.isBlurSupported()
    val showLabel = shell.labelVisibilityMode != "unlabeled"
    val alwaysShowLabel = shell.labelVisibilityMode == "labeled"
    val labels = tabs.map { stringResource(it.labelId) }
    val background = LegadoTheme.colorScheme.background
    val materialBackdrop = if (glass && engine == ComposeEngine.Material) rememberLayerBackdrop {
        drawRect(background)
        drawContent()
    } else null
    val mochiBackdrop = if (glass && engine == ComposeEngine.Mochi) rememberMochiBackdrop(background) else null
    val miuixBackdrop = if (glass && engine == ComposeEngine.Miuix) rememberMiuixBackdrop {
        drawRect(background)
        drawContent()
    } else null
    val couiNavigation = if (glass && engine == ComposeEngine.Coui && background.alpha == 1f) {
        val renderer = rememberCouiCapsuleRenderer()
        if (renderer == null) null else {
            val backdrop = rememberCouiBackdrop { drawRect(background); drawContent() }
            remember(backdrop, renderer) { CouiFloatingNavigation(backdrop, renderer) }
        }
    } else null
    val sampling = when {
        materialBackdrop != null -> Modifier.layerBackdrop(materialBackdrop)
        mochiBackdrop != null -> Modifier.mochiBackdropSource(mochiBackdrop)
        miuixBackdrop != null -> Modifier.miuixLayerBackdrop(miuixBackdrop)
        couiNavigation != null -> Modifier.couiBackdrop(couiNavigation.backdrop)
        else -> Modifier
    }
    val mochiTabs = if (engine == ComposeEngine.Mochi) tabs.mapIndexed { index, tab ->
        MochiTabItem(label = labels[index], icon = { TabIcon(tab, false, it) },
            selectedIcon = { TabIcon(tab, true, it) })
    }.toImmutableList() else null
    val header = remember { MainPagerTopBarHost() }
    val oxygenState = rememberMainPagerTopBarAppBarState(oxygenTop)
    val topBarScroll = GlassTopAppBarDefaults.defaultScrollBehavior()
    val scrollConnection = oxygenState?.nestedScrollConnection ?: topBarScroll.nestedScrollConnection
    val pageChrome = header.pages[selected]
    var footerHeight by remember { mutableStateOf(0.dp) }
    val docked: (@Composable () -> Unit)? = if (shell.showBottomView && !rail && !oxygenTop && !floating) {
        {
            if (mochiTabs != null) {
                AppMochiNavigationBar(mochiTabs, selected, select, showLabel = showLabel, alwaysShowLabel = alwaysShowLabel)
            } else {
                AppNavigationBar(showLabel = showLabel, alwaysShowLabel = alwaysShowLabel) {
                    tabs.forEachIndexed { index, tab ->
                        val active = index == selected
                        AppNavigationBarItem(
                            modifier = Modifier.semantics(mergeDescendants = true) {
                                role = Role.Tab
                                if (!showLabel || (!alwaysShowLabel && !active)) contentDescription = labels[index]
                            },
                            selected = active, onClick = { select(index) }, labelString = labels[index],
                            iconVector = AppIcons.mainDestination(tab, active),
                            m3Icon = { TabIcon(tab, active) },
                            m3IndicatorColor = GlassDefaults.glassColor(LegadoTheme.colorScheme.secondaryContainer, GlassDefaults.ThickBlurAlpha),
                            m3ShowLabel = showLabel, m3AlwaysShowLabel = alwaysShowLabel,
                            useCustomIcon = false,
                        )
                    }
                }
            }
        }
    } else null

    Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        if (rail && engine == ComposeEngine.Miuix) {
            val railState = rememberNavigationRailState()
            MiuixNavigationRail(state = railState) {
                tabs.forEachIndexed { index, tab ->
                    val active = selected == index
                    MiuixNavigationRailItem(
                        selected = active,
                        onClick = { select(index) },
                        icon = AppIcons.mainDestination(tab, active),
                        label = labels[index],
                    )
                }
            }
        } else if (rail) {
            val railState = rememberWideNavigationRailState(
                if (showLabel) WideNavigationRailValue.Expanded else WideNavigationRailValue.Collapsed,
            )
            WideNavigationRail(state = railState) {
                tabs.forEachIndexed { index, tab ->
                    WideNavigationRailItem(
                        selected = selected == index, onClick = { select(index) },
                        icon = { TabIcon(tab, selected == index) },
                        label = if (showLabel) ({ AppText(labels[index]) }) else null,
                        modifier = Modifier.semantics { if (!showLabel) contentDescription = labels[index] },
                        railExpanded = railState.targetValue == WideNavigationRailValue.Expanded,
                    )
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxSize()) {
            AppScaffold(
                modifier = Modifier.fillMaxSize().nestedScroll(scrollConnection).then(sampling),
                topBar = {
                    if (oxygenTop) MainPagerTopBar(pager, labels.toImmutableList(), header, oxygenState)
                    else GlassMediumFlexibleTopAppBar(
                        title = labels[selected],
                        subtitle = pageChrome?.subtitle,
                        scrollBehavior = topBarScroll,
                        actions = { pageChrome?.actions?.invoke(this) },
                        bottomContent = pageChrome?.bottomContent,
                    )
                },
                bottomBar = docked,
            ) { padding ->
                val contentPadding = PaddingValues(
                    top = padding.calculateTopPadding(),
                    bottom = if (floating) maxOf(padding.calculateBottomPadding(), footerHeight) else padding.calculateBottomPadding(),
                )
                HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), key = { tabs[it].route }) { index ->
                    CompositionLocalProvider(
                        LocalMainPagerTopBarHost provides header,
                        LocalMainPageIndex provides index,
                    ) {
                        when (tabs[index]) {
                            MainDestination.Home -> NetworksTabScreen(
                                contentPadding = contentPadding,
                                viewModel = viewModel,
                                onOpenJoinNetwork = onOpenJoinNetwork,
                                onOpenNetworkDetail = onOpenNetworkDetail,
                            )
                            MainDestination.Second -> PeersTopologyTabScreen(
                                contentPadding = contentPadding,
                                viewModel = viewModel,
                            )
                            MainDestination.My -> SettingsTabScreen(
                                padding = contentPadding,
                                viewModel = viewModel,
                                onAppearance = onAppearance,
                                onQuickTiles = onQuickTiles,
                                onAbout = onAbout,
                                onExit = onExit,
                            )
                        }
                    }
                }
            }
            if (floating) {
                CompositionLocalProvider(
                    LocalMochiBackdrop provides mochiBackdrop,
                    LocalMiuixBarBackdrop provides miuixBackdrop,
                    LocalCouiFloatingNavigation provides couiNavigation,
                ) {
                    FloatingNavigationContainer(Modifier.align(Alignment.BottomCenter), onHeightChanged = { footerHeight = it }) {
                        val width = ((if (engine == ComposeEngine.Coui) 78.dp else 76.dp) * tabs.size + 8.dp).coerceAtMost(maxWidth)
                        val bar = Modifier.align(Alignment.BottomCenter).width(width)
                        when {
                            mochiTabs != null -> AppMochiNavigationBar(
                                mochiTabs, selected, select, bar,
                                showLabel = showLabel, alwaysShowLabel = alwaysShowLabel, floating = true, glass = glass,
                            )
                            miuixBackdrop != null && theme.useHyperOs4Components -> GlassNavigationBar(
                                items = tabs.mapIndexed { index, tab ->
                                    GlassNavigationItem(
                                        icon = AppIcons.mainDestination(tab, index == selected),
                                        label = labels[index].takeIf { showLabel && (alwaysShowLabel || selected == index) },
                                        contentDescription = labels[index],
                                    )
                                },
                                selectedIndex = selected, onSelect = select, backdrop = miuixBackdrop,
                                modifier = bar, defaultWindowInsetsPadding = false, height = 64.dp,
                                alpha = theme.bottomBarBlurAlpha.coerceIn(0, 100) / 100f,
                                material = GlassNavigationBarDefaults.material().copy(blurRadius = theme.bottomBarBlurRadius.coerceAtLeast(0).dp),
                                selectedColor = LegadoTheme.colorScheme.primary,
                            )
                            else -> FloatingBottomBar(
                                bar, { pager.targetPage.coerceIn(tabs.indices) }, select, backdrop = materialBackdrop,
                                tabsCount = tabs.size, isBlurEnabled = glass, hasCustomIcons = false,
                            ) {
                                tabs.forEachIndexed { index, tab ->
                                    val active = selected == index
                                    FloatingBottomBarItem(
                                        selected = active, onClick = { select(index) },
                                        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = labels[index] },
                                    ) {
                                        TabIcon(tab, active)
                                        if (showLabel && (alwaysShowLabel || active)) {
                                            AppText(labels[index], style = LegadoTheme.typography.labelSmall, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TabIcon(tab: MainDestination, selected: Boolean, tint: Color = Color.Unspecified) {
    AppIcon(AppIcons.mainDestination(tab, selected), contentDescription = null, tint = tint)
}
