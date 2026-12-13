package io.legado.app.ui.main

import androidx.activity.compose.BackHandler
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.legado.app.feature.about.ThirdPartyLicensesScreen
import io.legado.app.feature.template.AboutScreen
import io.legado.app.feature.zerotier.ui.JoinNetworkScreen
import io.legado.app.feature.zerotier.ui.NetworkDetailScreen
import io.legado.app.feature.zerotier.ui.QuickTilesScreen
import io.legado.app.feature.zerotier.ui.ZeroTierViewModel
import io.legado.app.ui.config.customTheme.CustomThemeRouteScreen
import io.legado.app.ui.config.themeConfig.ThemeConfigRouteScreen
import io.legado.app.ui.config.themeManage.ThemeManageRouteScreen
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.LocalAppUiConfiguration
import io.legado.app.utils.toastOnUi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Serializable private data object Tabs : NavKey
@Serializable private data object JoinNetwork : NavKey
@Serializable private data class NetworkDetail(val networkId: Long) : NavKey
@Serializable private data object QuickTiles : NavKey
@Serializable private data object Appearance : NavKey
@Serializable private data object CustomColors : NavKey
@Serializable private data object ThemePackages : NavKey
@Serializable private data object About : NavKey
@Serializable private data object Licenses : NavKey

@Composable
internal fun TemplateNavigation(
    openHomeSignal: Int = 0,
    onExit: () -> Unit,
) {
    val shell = LocalAppUiConfiguration.current.appShell
    val context = LocalContext.current
    val zeroTierViewModel: ZeroTierViewModel = koinViewModel()
    val backStack = rememberNavBackStack(Tabs)
    val layoutDirection = LocalLayoutDirection.current
    val displayLeft = remember { mutableFloatStateOf(0f) }
    val transitionTracker = remember { NavigationTransitionTracker() }
    val decorators = remember(displayLeft, transitionTracker) {
        listOf(NavigationPageSceneDecorator(displayLeft, transitionTracker))
    }
    var pendingPopKey by remember { mutableStateOf<NavKey?>(null) }

    fun popFrom(expectedKey: NavKey?) {
        if (backStack.size <= 1) return
        val topKey = backStack.lastOrNull() ?: return
        if (expectedKey != null && topKey != expectedKey) return
        if (shell.navigationAnimationEnabled && transitionTracker.isForwardRunning) {
            // Coalesce rapid back during an in-flight forward push so NavDisplay does not hit
            // its SeekableTransitionState currentState==scene reversal & zIndex swap bug.
            pendingPopKey = topKey
        } else {
            pendingPopKey = null
            backStack.removeAt(backStack.lastIndex)
        }
    }

    fun push(key: NavKey) {
        pendingPopKey = null
        if (backStack.lastOrNull() != key) {
            transitionTracker.onPushStarted(shell.navigationAnimationEnabled)
            backStack.add(key)
        }
    }

    // Drain any rapid back queued while a forward push was in flight as soon as the push settles.
    LaunchedEffect(pendingPopKey) {
        val target = pendingPopKey ?: return@LaunchedEffect
        withTimeoutOrNull(380L) {
            snapshotFlow { transitionTracker.isForwardRunning }.first { !it }
        }
        transitionTracker.clearForward()
        if (pendingPopKey == target) {
            pendingPopKey = null
            if (backStack.size > 1 && backStack.lastOrNull() == target) {
                backStack.removeAt(backStack.lastIndex)
            }
        }
    }

    LaunchedEffect(openHomeSignal) {
        if (openHomeSignal > 0) {
            pendingPopKey = null
            transitionTracker.clearForward()
            while (backStack.size > 1) {
                backStack.removeAt(backStack.lastIndex)
            }
        }
    }

    LaunchedEffect(zeroTierViewModel) {
        zeroTierViewModel.messages.collect { message ->
            context.toastOnUi(message)
        }
    }

    NavDisplay(
        modifier = Modifier
            .fillMaxSize()
            .background(LegadoTheme.colorScheme.background)
            .onGloballyPositioned { displayLeft.floatValue = it.positionInRoot().x },
        backStack = backStack,
        onBack = { popFrom(backStack.lastOrNull()) },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        sceneDecoratorStrategies = decorators,
        transitionSpec = {
            navigationPreset(
                style = shell.navigationAnimationStyle,
                forward = true,
                layoutDirection = layoutDirection,
                enabled = shell.navigationAnimationEnabled,
            )
        },
        popTransitionSpec = {
            navigationPreset(
                style = shell.navigationAnimationStyle,
                forward = false,
                layoutDirection = layoutDirection,
                enabled = shell.navigationAnimationEnabled,
            )
        },
        predictivePopTransitionSpec = { edge ->
            if (shell.predictiveBackEnabled) {
                navigationPreset(
                    style = shell.navigationAnimationStyle,
                    forward = false,
                    layoutDirection = layoutDirection,
                    swipeEdge = edge,
                    enabled = shell.navigationAnimationEnabled,
                )
            } else {
                EnterTransition.None togetherWith ExitTransition.None
            }
        },
        entryProvider = entryProvider {
            entry<Tabs> {
                MainScreen(
                    viewModel = zeroTierViewModel,
                    openHomeSignal = openHomeSignal,
                    onOpenJoinNetwork = { push(JoinNetwork) },
                    onOpenNetworkDetail = { id -> push(NetworkDetail(id)) },
                    onAppearance = { push(Appearance) },
                    onQuickTiles = { push(QuickTiles) },
                    onAbout = { push(About) },
                    onExit = onExit,
                )
            }
            entry<JoinNetwork> {
                JoinNetworkScreen(viewModel = zeroTierViewModel, onBack = { popFrom(JoinNetwork) })
            }
            entry<NetworkDetail> { key ->
                NetworkDetailScreen(
                    networkId = key.networkId,
                    viewModel = zeroTierViewModel,
                    onBack = { popFrom(key) },
                )
            }
            entry<QuickTiles> {
                QuickTilesScreen(
                    viewModel = zeroTierViewModel,
                    onBack = { popFrom(QuickTiles) },
                    onOpenJoinNetwork = { push(JoinNetwork) },
                )
            }
            entry<Appearance> {
                ThemeConfigRouteScreen(
                    onBackClick = { popFrom(Appearance) },
                    onNavigateToCustomTheme = { push(CustomColors) },
                    onNavigateToThemeManage = { push(ThemePackages) },
                    useNavigationRail = useTemplateRail(),
                )
            }
            entry<CustomColors> { CustomThemeRouteScreen(onBackClick = { popFrom(CustomColors) }) }
            entry<ThemePackages> { ThemeManageRouteScreen(onBackClick = { popFrom(ThemePackages) }) }
            entry<About> {
                AboutScreen(
                    viewModel = zeroTierViewModel,
                    onBack = { popFrom(About) },
                    onLicenses = { push(Licenses) },
                )
            }
            entry<Licenses> { ThirdPartyLicensesScreen { popFrom(Licenses) } }
        },
    )
    // Intercept rapid system back / edge-swipe while a forward push is in flight so NavDisplay
    // cannot invoke SeekableTransitionState.seekTo(progress, previousScene) against currentState.
    BackHandler(
        enabled = backStack.size > 1 && (!shell.predictiveBackEnabled || transitionTracker.isForwardRunning),
    ) {
        popFrom(backStack.lastOrNull())
    }
}
