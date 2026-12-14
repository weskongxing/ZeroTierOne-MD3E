package io.legado.app.feature.zerotier.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import io.legado.app.R
import io.legado.app.feature.zerotier.data.DnsMode
import io.legado.app.feature.zerotier.data.VpnConnectionState
import io.legado.app.feature.zerotier.data.ZeroTierValidators
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.adaptiveContentPadding
import io.legado.app.ui.widget.components.AppScaffold
import io.legado.app.ui.widget.components.AppTextField
import io.legado.app.ui.widget.components.EmptyMessage
import io.legado.app.ui.widget.components.SplicedColumnGroup
import io.legado.app.ui.widget.components.alert.AppAlertDialog
import io.legado.app.ui.widget.components.button.PrimaryButton
import io.legado.app.ui.widget.components.button.SecondaryButton
import io.legado.app.ui.widget.components.card.GlassCard
import io.legado.app.ui.widget.components.icon.AppIcons
import io.legado.app.ui.widget.components.settingItem.ClickableSettingItem
import io.legado.app.ui.widget.components.settingItem.DropdownListSettingItem
import io.legado.app.ui.widget.components.settingItem.SwitchSettingItem
import io.legado.app.ui.widget.components.text.AppText
import io.legado.app.ui.widget.components.topbar.GlassMediumFlexibleTopAppBar
import io.legado.app.ui.widget.components.topbar.GlassTopAppBarDefaults
import io.legado.app.ui.widget.components.topbar.TopBarActionButton
import io.legado.app.ui.widget.components.topbar.TopBarNavigationButton
import io.legado.app.utils.sendToClip
import io.legado.app.utils.toastOnUi

@Composable
internal fun NetworkDetailScreen(
    networkId: Long,
    viewModel: ZeroTierViewModel,
    onBack: () -> Unit,
) {
    val persisted by viewModel.persisted.collectAsStateWithLifecycle()
    val record = persisted.networks.firstOrNull { it.networkId == networkId }
    val scrollBehavior = GlassTopAppBarDefaults.defaultScrollBehavior()
    var showDeleteConfirm by remember { mutableStateOf(false) }

    AppScaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            GlassMediumFlexibleTopAppBar(
                title = record?.displayName ?: stringResource(R.string.zt_network_detail_title),
                subtitle = record?.networkIdHex,
                scrollBehavior = scrollBehavior,
                navigationIcon = { TopBarNavigationButton(onClick = onBack) },
                actions = {
                    if (record != null) {
                        TopBarActionButton(
                            onClick = { showDeleteConfirm = true },
                            imageVector = AppIcons.Delete,
                            contentDescription = stringResource(R.string.zt_delete_network),
                        )
                    }
                },
            )
        },
    ) { padding ->
        NetworkDetailContent(
            networkId = networkId,
            contentPadding = padding,
            viewModel = viewModel,
            onDeleted = onBack,
            showInlineHeader = false,
        )
    }

    AppAlertDialog(
        show = showDeleteConfirm,
        onDismissRequest = { showDeleteConfirm = false },
        title = stringResource(R.string.zt_delete_network),
        text = stringResource(R.string.zt_delete_network_confirm_msg, record?.displayName.orEmpty()),
        confirmText = stringResource(R.string.delete),
        onConfirm = {
            showDeleteConfirm = false
            viewModel.deleteNetwork(networkId)
            onBack()
        },
        dismissText = stringResource(R.string.cancel),
        onDismiss = { showDeleteConfirm = false },
    )
}

@Composable
internal fun NetworkDetailContent(
    networkId: Long,
    contentPadding: PaddingValues,
    viewModel: ZeroTierViewModel,
    onDeleted: () -> Unit,
    showInlineHeader: Boolean,
) {
    val persisted by viewModel.persisted.collectAsStateWithLifecycle()
    val runtime by viewModel.runtime.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val requestVpnConnect = LocalVpnConnectRequester.current

    val record = persisted.networks.firstOrNull { it.networkId == networkId }
    if (record == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            EmptyMessage(message = stringResource(R.string.zt_network_not_exist))
        }
        return
    }

    val isThisActive = runtime.activeNetworkId == networkId &&
        (runtime.connectionState == VpnConnectionState.CONNECTED ||
            runtime.connectionState == VpnConnectionState.CONNECTING)
    val isOtherActive = runtime.activeNetworkId != null &&
        runtime.activeNetworkId != networkId &&
        (runtime.connectionState == VpnConnectionState.CONNECTED ||
            runtime.connectionState == VpnConnectionState.CONNECTING)
    val liveDetail = runtime.liveNetworkDetail?.takeIf { it.networkId == networkId }
    val boundTile = persisted.tileSlots.firstOrNull { it.networkId == networkId }

    var routeViaZeroTier by remember(record.networkId) { mutableStateOf(record.routeViaZeroTier) }
    var dnsMode by remember(record.networkId) { mutableStateOf(record.dnsMode) }
    var dnsV4Primary by remember(record.networkId) { mutableStateOf(record.customDnsV4Primary) }
    var dnsV4Secondary by remember(record.networkId) { mutableStateOf(record.customDnsV4Secondary) }
    var dnsV6Primary by remember(record.networkId) { mutableStateOf(record.customDnsV6Primary) }
    var dnsV6Secondary by remember(record.networkId) { mutableStateOf(record.customDnsV6Secondary) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(record) {
        routeViaZeroTier = record.routeViaZeroTier
        dnsMode = record.dnsMode
        dnsV4Primary = record.customDnsV4Primary
        dnsV4Secondary = record.customDnsV4Secondary
        dnsV6Primary = record.customDnsV6Primary
        dnsV6Secondary = record.customDnsV6Secondary
    }

    fun copyInfo(label: String, value: String) {
        context.sendToClip(value)
        context.toastOnUi(context.getString(R.string.zt_copied_label_value, label, value))
    }

    val liveStatusText = liveDetail?.let { statusLabel(it.status) }
    val statusLabelTitle = stringResource(R.string.zt_telemetry_status)
    val typeLabelTitle = stringResource(R.string.zt_telemetry_type)
    val routesLabelTitle = stringResource(R.string.zt_telemetry_routes, liveDetail?.managedRoutes?.size ?: 0)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                adaptiveContentPadding(
                    top = contentPadding.calculateTopPadding(),
                    bottom = contentPadding.calculateBottomPadding() + 24.dp,
                ),
            ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (showInlineHeader) {
                            AppText(
                                text = record.displayName,
                                style = LegadoTheme.typography.headlineSmall,
                                fontFamily = if (record.name.isBlank()) FontFamily.Monospace else null,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        if (!showInlineHeader || record.name.isNotBlank()) {
                            AppText(
                                text = record.networkIdHex,
                                style = LegadoTheme.typography.titleMedium,
                                fontFamily = FontFamily.Monospace,
                                color = LegadoTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                AppText(
                    text = when {
                        isThisActive && runtime.connectionState == VpnConnectionState.CONNECTED && liveStatusText != null ->
                            stringResource(R.string.zt_detail_status_connected, liveStatusText)
                        isThisActive && liveStatusText != null -> liveStatusText
                        isThisActive -> stringResource(R.string.zt_detail_status_connecting)
                        isOtherActive -> stringResource(R.string.zt_detail_status_other_active)
                        else -> stringResource(R.string.zt_detail_status_disconnected)
                    },
                    style = LegadoTheme.typography.bodySmall,
                    color = LegadoTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (isThisActive) {
                        SecondaryButton(
                            onClick = viewModel::disconnectActiveNetwork,
                            text = stringResource(R.string.zt_disconnect),
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        PrimaryButton(
                            onClick = { requestVpnConnect(networkId) },
                            text = if (isOtherActive) {
                                stringResource(R.string.zt_switch_to_network)
                            } else {
                                stringResource(R.string.zt_connect_network)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (showInlineHeader) {
                        SecondaryButton(
                            onClick = { showDeleteConfirm = true },
                            text = stringResource(R.string.zt_delete_network),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        if (liveDetail != null && liveStatusText != null) {
            val enabledText = stringResource(R.string.zt_enabled)
            val disabledText = stringResource(R.string.zt_disabled)
            SplicedColumnGroup(title = stringResource(R.string.zt_section_telemetry)) {
                ClickableSettingItem(
                    title = statusLabelTitle,
                    description = liveStatusText,
                    onClick = { copyInfo(statusLabelTitle, liveStatusText) },
                )
                ClickableSettingItem(
                    title = typeLabelTitle,
                    description = liveDetail.type,
                    onClick = { copyInfo(typeLabelTitle, liveDetail.type) },
                )
                ClickableSettingItem(
                    title = stringResource(R.string.zt_telemetry_mac),
                    description = liveDetail.macAddress,
                    onClick = { copyInfo("MAC", liveDetail.macAddress) },
                )
                ClickableSettingItem(
                    title = stringResource(R.string.zt_telemetry_mtu_flags),
                    description = stringResource(
                        R.string.zt_telemetry_mtu_summary,
                        liveDetail.mtu,
                        if (liveDetail.broadcastEnabled) enabledText else disabledText,
                        if (liveDetail.bridgeEnabled) enabledText else disabledText,
                    ),
                    onClick = { copyInfo("MTU", liveDetail.mtu.toString()) },
                )
                ClickableSettingItem(
                    title = stringResource(R.string.zt_telemetry_assigned_ip),
                    description = liveDetail.assignedAddresses
                        .ifEmpty { listOf(stringResource(R.string.zt_waiting_controller_ip)) }
                        .joinToString("\n"),
                    onClick = {
                        if (liveDetail.assignedAddresses.isNotEmpty()) {
                            copyInfo("IP", liveDetail.assignedAddresses.joinToString(", "))
                        }
                    },
                )
                ClickableSettingItem(
                    title = routesLabelTitle,
                    description = liveDetail.managedRoutes
                        .ifEmpty { listOf(stringResource(R.string.zt_no_managed_routes)) }
                        .joinToString("\n"),
                    onClick = {
                        if (liveDetail.managedRoutes.isNotEmpty()) {
                            copyInfo(routesLabelTitle, liveDetail.managedRoutes.joinToString(", "))
                        }
                    },
                )
                if (liveDetail.dnsDomain.isNotBlank() || liveDetail.dnsServers.isNotEmpty()) {
                    val domainLine = if (liveDetail.dnsDomain.isNotBlank()) {
                        stringResource(R.string.zt_dns_search_domain, liveDetail.dnsDomain)
                    } else {
                        ""
                    }
                    ClickableSettingItem(
                        title = stringResource(R.string.zt_telemetry_network_dns),
                        description = buildString {
                            if (domainLine.isNotEmpty()) append(domainLine)
                            if (liveDetail.dnsServers.isNotEmpty()) {
                                if (isNotEmpty()) append("\n")
                                append(liveDetail.dnsServers.joinToString(", "))
                            }
                        },
                        onClick = {
                            copyInfo("DNS", liveDetail.dnsServers.joinToString(", "))
                        },
                    )
                }
            }
        }

        SplicedColumnGroup(title = stringResource(R.string.zt_section_network_config)) {
            SwitchSettingItem(
                title = stringResource(R.string.zt_default_route_title),
                description = stringResource(R.string.zt_default_route_detail_desc),
                checked = routeViaZeroTier,
                onCheckedChange = { routeViaZeroTier = it },
            )
            DropdownListSettingItem(
                title = stringResource(R.string.zt_dns_resolve_mode),
                selectedValue = dnsMode.name,
                displayEntries = arrayOf(
                    stringResource(R.string.zt_dns_mode_none),
                    stringResource(R.string.zt_dns_mode_network),
                    stringResource(R.string.zt_dns_mode_custom),
                ),
                entryValues = arrayOf(DnsMode.NO_DNS.name, DnsMode.NETWORK_DNS.name, DnsMode.CUSTOM_DNS.name),
                onValueChange = { dnsMode = runCatching { DnsMode.valueOf(it) }.getOrDefault(DnsMode.NO_DNS) },
            )
        }

        if (dnsMode == DnsMode.CUSTOM_DNS) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AppText(
                        text = stringResource(R.string.zt_custom_dns_title),
                        style = LegadoTheme.typography.titleSmall,
                        color = LegadoTheme.colorScheme.primary,
                    )
                    AppTextField(
                        value = dnsV4Primary,
                        onValueChange = { dnsV4Primary = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = stringResource(R.string.zt_dns_v4_primary),
                        placeholderText = "1.1.1.1",
                        singleLine = true,
                        isError = dnsV4Primary.isNotBlank() && !ZeroTierValidators.isValidIpv4(dnsV4Primary),
                    )
                    AppTextField(
                        value = dnsV4Secondary,
                        onValueChange = { dnsV4Secondary = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = stringResource(R.string.zt_dns_v4_secondary),
                        placeholderText = "8.8.8.8",
                        singleLine = true,
                        isError = dnsV4Secondary.isNotBlank() && !ZeroTierValidators.isValidIpv4(dnsV4Secondary),
                    )
                    AppTextField(
                        value = dnsV6Primary,
                        onValueChange = { dnsV6Primary = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = stringResource(R.string.zt_dns_v6_primary),
                        placeholderText = "2606:4700:4700::1111",
                        singleLine = true,
                        isError = dnsV6Primary.isNotBlank() && !ZeroTierValidators.isValidIpv6(dnsV6Primary),
                    )
                    AppTextField(
                        value = dnsV6Secondary,
                        onValueChange = { dnsV6Secondary = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = stringResource(R.string.zt_dns_v6_secondary),
                        placeholderText = "2001:4860:4860::8888",
                        singleLine = true,
                        isError = dnsV6Secondary.isNotBlank() && !ZeroTierValidators.isValidIpv6(dnsV6Secondary),
                    )
                }
            }
        }

        PrimaryButton(
            onClick = {
                viewModel.updateNetworkConfig(
                    networkId = networkId,
                    routeViaZeroTier = routeViaZeroTier,
                    dnsMode = dnsMode,
                    dnsV4Primary = dnsV4Primary,
                    dnsV4Secondary = dnsV4Secondary,
                    dnsV6Primary = dnsV6Primary,
                    dnsV6Secondary = dnsV6Secondary,
                )
            },
            text = stringResource(R.string.zt_save_network_config),
            modifier = Modifier.fillMaxWidth(),
        )

        SplicedColumnGroup(title = stringResource(R.string.zt_quick_tiles_title)) {
            if (boundTile != null) {
                ClickableSettingItem(
                    title = stringResource(R.string.zt_tile_bound_slot, boundTile.slotIndex),
                    description = stringResource(R.string.zt_tile_bound_desc),
                    onClick = { viewModel.requestAddExistingTile(context, boundTile) },
                )
            } else {
                ClickableSettingItem(
                    title = stringResource(R.string.zt_tile_create_title),
                    description = stringResource(R.string.zt_tile_create_desc),
                    onClick = {
                        viewModel.bindQuickTile(
                            context = context,
                            networkId = networkId,
                            customLabel = record.name,
                            requestSystemAdd = true,
                        )
                    },
                )
            }
        }

        NetworkQrCodeCard(
            networkIdHex = record.networkIdHex,
            onCopyNetworkId = { copyInfo("Network ID", record.networkIdHex) },
        )
    }

    AppAlertDialog(
        show = showDeleteConfirm,
        onDismissRequest = { showDeleteConfirm = false },
        title = stringResource(R.string.zt_delete_network),
        text = stringResource(R.string.zt_delete_network_confirm_msg, record.displayName),
        confirmText = stringResource(R.string.delete),
        onConfirm = {
            showDeleteConfirm = false
            viewModel.deleteNetwork(networkId)
            onDeleted()
        },
        dismissText = stringResource(R.string.cancel),
        onDismiss = { showDeleteConfirm = false },
    )
}

@Composable
private fun NetworkQrCodeCard(
    networkIdHex: String,
    onCopyNetworkId: () -> Unit,
) {
    val qrMatrix = remember(networkIdHex) {
        runCatching {
            val hints = mapOf(
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.MARGIN to 0,
            )
            QRCodeWriter().encode(networkIdHex, BarcodeFormat.QR_CODE, 0, 0, hints)
        }.getOrNull()
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AppText(
            text = stringResource(R.string.zt_section_qr_code),
            style = LegadoTheme.typography.titleSmall,
            color = LegadoTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
        )
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (qrMatrix != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White)
                            .clickable(onClick = onCopyNetworkId)
                            .padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(modifier = Modifier.size(188.dp)) {
                            val cols = qrMatrix.width
                            val rows = qrMatrix.height
                            if (cols <= 0 || rows <= 0) return@Canvas
                            val cellW = size.width / cols
                            val cellH = size.height / rows
                            // Overlap by 0.5px to prevent sub-pixel hairline gaps on fractional DPIs
                            val drawSize = Size(cellW + 0.5f, cellH + 0.5f)
                            for (y in 0 until rows) {
                                for (x in 0 until cols) {
                                    if (qrMatrix.get(x, y)) {
                                        drawRect(
                                            color = Color.Black,
                                            topLeft = Offset(x * cellW, y * cellH),
                                            size = drawSize,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                SelectionContainer {
                    AppText(
                        text = networkIdHex,
                        style = LegadoTheme.typography.titleSmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                        color = LegadoTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                }
                AppText(
                    text = stringResource(R.string.zt_qr_code_desc),
                    style = LegadoTheme.typography.bodySmall,
                    color = LegadoTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
