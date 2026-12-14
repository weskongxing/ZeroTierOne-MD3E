package io.legado.app.feature.zerotier.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.core.layout.WindowSizeClass
import io.legado.app.R
import io.legado.app.feature.zerotier.data.DnsMode
import io.legado.app.feature.zerotier.data.LiveNetworkStatus
import io.legado.app.feature.zerotier.data.NetworkRecord
import io.legado.app.feature.zerotier.data.VpnConnectionState
import io.legado.app.feature.zerotier.data.ZeroTierRuntimeSnapshot
import io.legado.app.ui.main.LocalMainPageIndex
import io.legado.app.ui.main.LocalMainPagerTopBarHost
import io.legado.app.ui.main.MainPagerPageChromeEffect
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.LocalAppUiConfiguration
import io.legado.app.ui.theme.adaptiveContentPadding
import io.legado.app.ui.widget.components.AdaptiveSwitch
import io.legado.app.ui.widget.components.EmptyMessage
import io.legado.app.ui.widget.components.button.ActionChip
import io.legado.app.ui.widget.components.button.PrimaryButton
import io.legado.app.ui.widget.components.button.SecondaryButton
import io.legado.app.ui.widget.components.card.GlassCard
import io.legado.app.ui.widget.components.navigation.shouldUseListDetail
import io.legado.app.ui.widget.components.text.AppText
import io.legado.app.utils.sendToClip
import io.legado.app.utils.toastOnUi

@Composable
internal fun NetworksTabScreen(
    contentPadding: PaddingValues,
    viewModel: ZeroTierViewModel,
    onOpenJoinNetwork: () -> Unit,
    onOpenNetworkDetail: (Long) -> Unit,
) {
    val persisted by viewModel.persisted.collectAsStateWithLifecycle()
    val runtime by viewModel.runtime.collectAsStateWithLifecycle()
    val requestVpnConnect = LocalVpnConnectRequester.current
    val context = LocalContext.current

    val shell = LocalAppUiConfiguration.current.appShell
    val windowSize = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current.density
    val useTwoPane = shouldUseListDetail(
        multiPaneMode = shell.multiPaneMode,
        windowSizeClass = WindowSizeClass(windowSize.width / density, windowSize.height / density),
        windowSize = windowSize,
    )

    var selectedNetworkId by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(persisted.networks, runtime.activeNetworkId) {
        val currentIds = persisted.networks.map { it.networkId }.toSet()
        if (selectedNetworkId == null || selectedNetworkId !in currentIds) {
            selectedNetworkId = runtime.activeNetworkId?.takeIf { it in currentIds }
                ?: persisted.networks.firstOrNull()?.networkId
        }
    }

    val topBarHost = LocalMainPagerTopBarHost.current
    val pageIndex = LocalMainPageIndex.current
    val rawNodeId = runtime.nodeIdHex.ifBlank { persisted.settings.nodeIdHex }
    val nodePrefixText = if (rawNodeId.isNotBlank()) {
        stringResource(R.string.zt_node_prefix, rawNodeId)
    } else {
        stringResource(R.string.zt_node_initializing)
    }
    val nodeStateText = when (runtime.connectionState) {
        VpnConnectionState.CONNECTED -> stringResource(R.string.zt_state_online)
        VpnConnectionState.CONNECTING -> stringResource(R.string.zt_state_connecting)
        VpnConnectionState.ERROR -> stringResource(R.string.zt_state_error)
        VpnConnectionState.DISCONNECTED -> if (runtime.nodeOnline) {
            stringResource(R.string.zt_state_ready)
        } else {
            stringResource(R.string.zt_state_offline)
        }
    }
    val nodeSubtitle = "$nodePrefixText · $nodeStateText"
    if (topBarHost != null) {
        MainPagerPageChromeEffect(
            host = topBarHost,
            pageIndex = pageIndex,
            subtitle = nodeSubtitle,
            actions = {},
        )
    }

    val listPane: @Composable (Modifier) -> Unit = { paneModifier ->
        LazyColumn(
            modifier = paneModifier.fillMaxSize(),
            contentPadding = adaptiveContentPadding(
                top = contentPadding.calculateTopPadding(),
                bottom = contentPadding.calculateBottomPadding() + 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "node_hero") {
                NodeStatusHeroCard(
                    runtime = runtime,
                    fallbackNodeId = persisted.settings.nodeIdHex,
                    useCustomPlanet = persisted.settings.useCustomPlanet,
                    onCopyNodeId = { id ->
                        context.sendToClip(id)
                        context.toastOnUi(context.getString(R.string.zt_copied_node_id, id))
                    },
                    onDisconnect = viewModel::disconnectActiveNetwork,
                    onJoinNetwork = onOpenJoinNetwork,
                )
            }

            if (persisted.networks.isEmpty()) {
                item(key = "empty_networks") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        EmptyMessage(
                            message = stringResource(R.string.zt_networks_empty_msg),
                        )
                    }
                }
            } else {
                item(key = "networks_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppText(
                            text = stringResource(R.string.zt_joined_networks_header, persisted.networks.size),
                            style = LegadoTheme.typography.titleSmall,
                            color = LegadoTheme.colorScheme.primary,
                        )
                    }
                }

                items(persisted.networks, key = { it.networkId }) { network ->
                    val isThisActive = runtime.activeNetworkId == network.networkId &&
                        (runtime.connectionState == VpnConnectionState.CONNECTED ||
                            runtime.connectionState == VpnConnectionState.CONNECTING)
                    val isThisConnecting = runtime.activeNetworkId == network.networkId &&
                        runtime.connectionState == VpnConnectionState.CONNECTING
                    val liveDetail = runtime.liveNetworkDetail?.takeIf { it.networkId == network.networkId }
                    val tileSlot = persisted.tileSlots.firstOrNull { it.networkId == network.networkId }
                    val isSelectedInSplit = useTwoPane && selectedNetworkId == network.networkId

                    NetworkRowCard(
                        network = network,
                        isActive = isThisActive,
                        isConnecting = isThisConnecting,
                        liveStatus = liveDetail?.status,
                        assignedIp = liveDetail?.assignedAddresses?.firstOrNull(),
                        tileSlotIndex = tileSlot?.slotIndex,
                        highlighted = isSelectedInSplit,
                        onOpenDetail = {
                            if (useTwoPane) {
                                selectedNetworkId = network.networkId
                            } else {
                                onOpenNetworkDetail(network.networkId)
                            }
                        },
                        onToggleConnect = { checked ->
                            if (checked) {
                                requestVpnConnect(network.networkId)
                            } else if (runtime.activeNetworkId == network.networkId) {
                                viewModel.disconnectActiveNetwork()
                            }
                        },
                    )
                }
            }
        }
    }

    if (!useTwoPane) {
        listPane(Modifier)
    } else {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listPane(Modifier.weight(0.45f).fillMaxHeight())
            Box(
                modifier = Modifier
                    .weight(0.55f)
                    .fillMaxHeight(),
            ) {
                val targetId = selectedNetworkId
                val selectedRecord = persisted.networks.firstOrNull { it.networkId == targetId }
                if (selectedRecord != null) {
                    NetworkDetailContent(
                        networkId = selectedRecord.networkId,
                        contentPadding = contentPadding,
                        viewModel = viewModel,
                        onDeleted = { selectedNetworkId = null },
                        showInlineHeader = true,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                adaptiveContentPadding(
                                    top = contentPadding.calculateTopPadding(),
                                    bottom = contentPadding.calculateBottomPadding() + 16.dp,
                                ),
                            ),
                        contentAlignment = Alignment.TopStart,
                    ) {
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                AppText(
                                    text = stringResource(R.string.zt_detail_placeholder_title),
                                    style = LegadoTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                AppText(
                                    text = stringResource(R.string.zt_detail_placeholder_desc),
                                    style = LegadoTheme.typography.bodySmall,
                                    color = LegadoTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NodeStatusHeroCard(
    runtime: ZeroTierRuntimeSnapshot,
    fallbackNodeId: String,
    useCustomPlanet: Boolean,
    onCopyNodeId: (String) -> Unit,
    onDisconnect: () -> Unit,
    onJoinNetwork: () -> Unit,
) {
    val nodeId = runtime.nodeIdHex.ifBlank { fallbackNodeId }.ifBlank { stringResource(R.string.zt_waiting_generate) }
    val liveStatus = runtime.liveNetworkDetail?.takeIf { it.networkId == runtime.activeNetworkId }?.status
    val statusText = when (runtime.connectionState) {
        VpnConnectionState.CONNECTED -> stringResource(R.string.zt_hero_connected)
        VpnConnectionState.CONNECTING -> when (liveStatus) {
            LiveNetworkStatus.ACCESS_DENIED,
            LiveNetworkStatus.NOT_FOUND,
            LiveNetworkStatus.AUTHENTICATION_REQUIRED,
            LiveNetworkStatus.PORT_ERROR,
            LiveNetworkStatus.CLIENT_TOO_OLD -> statusLabel(liveStatus)
            else -> stringResource(R.string.zt_hero_connecting)
        }
        VpnConnectionState.ERROR -> stringResource(R.string.zt_hero_error)
        VpnConnectionState.DISCONNECTED -> stringResource(R.string.zt_hero_disconnected)
    }
    val statusDotColor = when (runtime.connectionState) {
        VpnConnectionState.CONNECTED -> LegadoTheme.colorScheme.primary
        VpnConnectionState.CONNECTING -> LegadoTheme.colorScheme.tertiary
        VpnConnectionState.ERROR -> LegadoTheme.colorScheme.error
        VpnConnectionState.DISCONNECTED -> LegadoTheme.colorScheme.outline
    }

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        border = if (runtime.connectionState == VpnConnectionState.CONNECTED) {
            BorderStroke(1.dp, LegadoTheme.colorScheme.primary.copy(alpha = 0.45f))
        } else {
            null
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(statusDotColor),
                    )
                    AppText(
                        text = statusText,
                        style = LegadoTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                AppText(
                    text = "Core v${runtime.coreVersion}",
                    style = LegadoTheme.typography.labelSmall,
                    color = LegadoTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    AppText(
                        text = stringResource(R.string.zt_local_node_id),
                        style = LegadoTheme.typography.labelSmall,
                        color = LegadoTheme.colorScheme.onSurfaceVariant,
                    )
                    AppText(
                        text = nodeId,
                        style = LegadoTheme.typography.titleLarge,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = LegadoTheme.colorScheme.primary,
                    )
                }
                if (runtime.nodeIdHex.isNotBlank() || fallbackNodeId.isNotBlank()) {
                    ActionChip(
                        label = stringResource(R.string.zt_copy_id),
                        onClick = { onCopyNodeId(nodeId) },
                    )
                }
            }

            val peersMeta = stringResource(R.string.zt_peers_count_meta, runtime.peers.size)
            val planetMeta = if (useCustomPlanet) {
                stringResource(R.string.zt_planet_custom)
            } else {
                stringResource(R.string.zt_planet_official)
            }
            val metaParts = buildList {
                add(peersMeta)
                add(planetMeta)
                runtime.liveNetworkDetail?.assignedAddresses?.firstOrNull()?.let { add("IP $it") }
            }
            AppText(
                text = metaParts.joinToString(" · "),
                style = LegadoTheme.typography.bodySmall,
                color = LegadoTheme.colorScheme.onSurfaceVariant,
            )

            runtime.lastError?.takeIf { it.isNotBlank() }?.let { err ->
                AppText(
                    text = err,
                    style = LegadoTheme.typography.bodySmall,
                    color = LegadoTheme.colorScheme.error,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PrimaryButton(
                    onClick = onJoinNetwork,
                    text = stringResource(R.string.zt_join_network),
                    modifier = Modifier.weight(1f),
                )
                if (runtime.connectionState == VpnConnectionState.CONNECTED ||
                    runtime.connectionState == VpnConnectionState.CONNECTING
                ) {
                    SecondaryButton(
                        onClick = onDisconnect,
                        text = stringResource(R.string.zt_disconnect),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun NetworkRowCard(
    network: NetworkRecord,
    isActive: Boolean,
    isConnecting: Boolean,
    liveStatus: LiveNetworkStatus?,
    assignedIp: String?,
    tileSlotIndex: Int?,
    highlighted: Boolean,
    onOpenDetail: () -> Unit,
    onToggleConnect: (Boolean) -> Unit,
) {
    val border = when {
        highlighted -> BorderStroke(1.5.dp, LegadoTheme.colorScheme.primary)
        isActive -> BorderStroke(1.dp, LegadoTheme.colorScheme.primary.copy(alpha = 0.55f))
        else -> null
    }
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = onOpenDetail,
        border = border,
        forcedBorderColor = if (highlighted) LegadoTheme.colorScheme.primary else null,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isConnecting -> LegadoTheme.colorScheme.tertiary
                                    isActive -> LegadoTheme.colorScheme.primary
                                    else -> LegadoTheme.colorScheme.outlineVariant
                                },
                            ),
                    )
                    AppText(
                        text = network.displayName,
                        style = LegadoTheme.typography.titleMedium,
                        fontFamily = if (network.name.isBlank()) FontFamily.Monospace else null,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (network.name.isNotBlank()) {
                    AppText(
                        text = network.networkIdHex,
                        style = LegadoTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = LegadoTheme.colorScheme.onSurfaceVariant,
                    )
                }

                val stateTag = when {
                    isActive && liveStatus != null && liveStatus != LiveNetworkStatus.OK -> statusLabel(liveStatus)
                    isConnecting -> stringResource(R.string.zt_connecting_ellipsis)
                    liveStatus != null -> statusLabel(liveStatus)
                    isActive -> stringResource(R.string.zt_connected)
                    else -> stringResource(R.string.zt_disconnected)
                }
                val defaultRouteTag = if (network.routeViaZeroTier) stringResource(R.string.zt_tag_default_route) else null
                val dnsTag = when (network.dnsMode) {
                    DnsMode.NETWORK_DNS -> stringResource(R.string.zt_tag_network_dns)
                    DnsMode.CUSTOM_DNS -> stringResource(R.string.zt_tag_custom_dns)
                    DnsMode.NO_DNS -> null
                }
                val tileTag = tileSlotIndex?.let { stringResource(R.string.zt_tag_quick_tile, it) }
                val tags = buildList {
                    add(stateTag)
                    if (assignedIp != null) add(assignedIp)
                    if (defaultRouteTag != null) add(defaultRouteTag)
                    if (dnsTag != null) add(dnsTag)
                    if (tileTag != null) add(tileTag)
                }
                AppText(
                    text = tags.joinToString(" · "),
                    style = LegadoTheme.typography.labelSmall,
                    color = if (isActive) LegadoTheme.colorScheme.primary else LegadoTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.width(4.dp))
            AdaptiveSwitch(
                checked = isActive,
                onCheckedChange = onToggleConnect,
            )
        }
    }
}

@Composable
internal fun statusLabel(status: LiveNetworkStatus): String = when (status) {
    LiveNetworkStatus.OK -> stringResource(R.string.zt_status_ok)
    LiveNetworkStatus.REQUESTING_CONFIGURATION -> stringResource(R.string.zt_status_requesting_config)
    LiveNetworkStatus.ACCESS_DENIED -> stringResource(R.string.zt_status_access_denied)
    LiveNetworkStatus.NOT_FOUND -> stringResource(R.string.zt_status_not_found)
    LiveNetworkStatus.PORT_ERROR -> stringResource(R.string.zt_status_port_error)
    LiveNetworkStatus.CLIENT_TOO_OLD -> stringResource(R.string.zt_status_client_too_old)
    LiveNetworkStatus.AUTHENTICATION_REQUIRED -> stringResource(R.string.zt_status_auth_required)
    LiveNetworkStatus.UNKNOWN -> stringResource(R.string.zt_status_unknown)
}
