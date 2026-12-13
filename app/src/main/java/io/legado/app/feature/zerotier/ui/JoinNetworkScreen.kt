package io.legado.app.feature.zerotier.ui

import android.app.Activity
import android.content.ClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.feature.zerotier.data.DnsMode
import io.legado.app.feature.zerotier.data.ZeroTierValidators
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.adaptiveContentPadding
import io.legado.app.ui.widget.components.AppScaffold
import io.legado.app.ui.widget.components.AppTextField
import io.legado.app.ui.widget.components.SplicedColumnGroup
import io.legado.app.ui.widget.components.button.ActionChip
import io.legado.app.ui.widget.components.button.AppIconButton
import io.legado.app.ui.widget.components.button.PrimaryButton
import io.legado.app.ui.widget.components.button.SecondaryButton
import io.legado.app.ui.widget.components.card.GlassCard
import io.legado.app.ui.widget.components.icon.AppIcon
import io.legado.app.ui.widget.components.settingItem.DropdownListSettingItem
import io.legado.app.ui.widget.components.settingItem.SwitchSettingItem
import io.legado.app.ui.widget.components.text.AppText
import io.legado.app.ui.widget.components.topbar.GlassMediumFlexibleTopAppBar
import io.legado.app.ui.widget.components.topbar.GlassTopAppBarDefaults
import io.legado.app.ui.widget.components.topbar.TopBarNavigationButton

@Composable
internal fun JoinNetworkScreen(
    viewModel: ZeroTierViewModel,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val requestVpnConnect = LocalVpnConnectRequester.current
    val scrollBehavior = GlassTopAppBarDefaults.defaultScrollBehavior()

    var networkIdInput by rememberSaveable { mutableStateOf("") }
    var routeViaZeroTier by rememberSaveable { mutableStateOf(false) }
    var connectImmediately by rememberSaveable { mutableStateOf(true) }
    var dnsModeName by rememberSaveable { mutableStateOf(DnsMode.NO_DNS.name) }
    var dnsV4Primary by rememberSaveable { mutableStateOf("") }
    var dnsV4Secondary by rememberSaveable { mutableStateOf("") }
    var dnsV6Primary by rememberSaveable { mutableStateOf("") }
    var dnsV6Secondary by rememberSaveable { mutableStateOf("") }

    val dnsMode = runCatching { DnsMode.valueOf(dnsModeName) }.getOrDefault(DnsMode.NO_DNS)
    val trimmedId = networkIdInput.trim()
    val idValid = ZeroTierValidators.isValidNetworkId(trimmedId)

    val qrScannerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val scannedId = result.data?.getStringExtra(QrScannerActivity.EXTRA_SCANNED_NETWORK_ID)
            ?.trim()
            ?.lowercase()
            .orEmpty()
        if (!ZeroTierValidators.isValidNetworkId(scannedId)) return@rememberLauncherForActivityResult
        networkIdInput = scannedId
        val currentDnsMode = runCatching { DnsMode.valueOf(dnsModeName) }.getOrDefault(DnsMode.NO_DNS)
        val canAutoJoin = currentDnsMode != DnsMode.CUSTOM_DNS ||
            listOf(dnsV4Primary, dnsV4Secondary, dnsV6Primary, dnsV6Secondary).any { it.isNotBlank() }
        if (canAutoJoin) {
            viewModel.joinNetwork(
                networkIdRaw = scannedId,
                routeViaZeroTier = routeViaZeroTier,
                dnsMode = currentDnsMode,
                dnsV4Primary = dnsV4Primary,
                dnsV4Secondary = dnsV4Secondary,
                dnsV6Primary = dnsV6Primary,
                dnsV6Secondary = dnsV6Secondary,
                onJoined = { joinedId ->
                    if (connectImmediately) {
                        requestVpnConnect(joinedId)
                    }
                    onBack()
                },
            )
        } else {
            viewModel.emitMessage(context.getString(R.string.zt_qr_scanned_id, scannedId))
        }
    }

    AppScaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            GlassMediumFlexibleTopAppBar(
                title = stringResource(R.string.zt_join_network),
                scrollBehavior = scrollBehavior,
                navigationIcon = { TopBarNavigationButton(onClick = onBack) },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(
                    adaptiveContentPadding(
                        top = padding.calculateTopPadding(),
                        bottom = padding.calculateBottomPadding() + 24.dp,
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppText(
                            text = "Network ID",
                            style = LegadoTheme.typography.titleSmall,
                            color = LegadoTheme.colorScheme.primary,
                        )
                        ActionChip(
                            label = stringResource(R.string.zt_scan_qr_short),
                            onClick = { qrScannerLauncher.launch(QrScannerActivity.createIntent(context)) },
                        )
                    }
                    AppTextField(
                        value = networkIdInput,
                        onValueChange = { raw ->
                            val cleaned = raw.filter { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }.take(16)
                            networkIdInput = cleaned.lowercase()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        placeholderText = stringResource(R.string.zt_network_id_hint),
                        singleLine = true,
                        isError = trimmedId.isNotEmpty() && !idValid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                        trailingIcon = {
                            AppIconButton(
                                onClick = {
                                    val cm = context.getSystemService(ClipboardManager::class.java)
                                    val clip = cm?.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                                    val hex = clip.filter { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
                                        .take(16)
                                        .lowercase()
                                    if (hex.isNotEmpty()) {
                                        networkIdInput = hex
                                    } else {
                                        viewModel.emitMessage(context.getString(R.string.zt_clipboard_no_hex))
                                    }
                                },
                                modifier = Modifier.size(44.dp),
                            ) {
                                AppIcon(
                                    imageVector = Icons.Outlined.ContentPaste,
                                    contentDescription = stringResource(R.string.zt_paste_from_clipboard),
                                    tint = LegadoTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                    )
                }
            }

            SplicedColumnGroup(title = stringResource(R.string.zt_section_connect_route)) {
                SwitchSettingItem(
                    title = stringResource(R.string.zt_connect_immediately_title),
                    description = stringResource(R.string.zt_connect_immediately_desc),
                    checked = connectImmediately,
                    onCheckedChange = { connectImmediately = it },
                )
                SwitchSettingItem(
                    title = stringResource(R.string.zt_default_route_title),
                    description = stringResource(R.string.zt_default_route_desc),
                    checked = routeViaZeroTier,
                    onCheckedChange = { routeViaZeroTier = it },
                )
            }

            SplicedColumnGroup(title = stringResource(R.string.zt_section_dns)) {
                DropdownListSettingItem(
                    title = stringResource(R.string.zt_dns_mode_title),
                    description = stringResource(R.string.zt_dns_mode_desc),
                    selectedValue = dnsMode.name,
                    displayEntries = arrayOf(
                        stringResource(R.string.zt_dns_mode_none),
                        stringResource(R.string.zt_dns_mode_network),
                        stringResource(R.string.zt_dns_mode_custom),
                    ),
                    entryValues = arrayOf(DnsMode.NO_DNS.name, DnsMode.NETWORK_DNS.name, DnsMode.CUSTOM_DNS.name),
                    onValueChange = { dnsModeName = it },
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
                            label = stringResource(R.string.zt_dns_v4_secondary_opt),
                            placeholderText = "8.8.8.8",
                            singleLine = true,
                            isError = dnsV4Secondary.isNotBlank() && !ZeroTierValidators.isValidIpv4(dnsV4Secondary),
                        )
                        AppTextField(
                            value = dnsV6Primary,
                            onValueChange = { dnsV6Primary = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = stringResource(R.string.zt_dns_v6_primary_opt),
                            placeholderText = "2606:4700:4700::1111",
                            singleLine = true,
                            isError = dnsV6Primary.isNotBlank() && !ZeroTierValidators.isValidIpv6(dnsV6Primary),
                        )
                        AppTextField(
                            value = dnsV6Secondary,
                            onValueChange = { dnsV6Secondary = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = stringResource(R.string.zt_dns_v6_secondary_opt),
                            placeholderText = "2001:4860:4860::8888",
                            singleLine = true,
                            isError = dnsV6Secondary.isNotBlank() && !ZeroTierValidators.isValidIpv6(dnsV6Secondary),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SecondaryButton(
                    onClick = onBack,
                    text = stringResource(R.string.cancel),
                    modifier = Modifier.weight(1f),
                )
                PrimaryButton(
                    onClick = {
                        viewModel.joinNetwork(
                            networkIdRaw = trimmedId,
                            routeViaZeroTier = routeViaZeroTier,
                            dnsMode = dnsMode,
                            dnsV4Primary = dnsV4Primary,
                            dnsV4Secondary = dnsV4Secondary,
                            dnsV6Primary = dnsV6Primary,
                            dnsV6Secondary = dnsV6Secondary,
                            onJoined = { joinedId ->
                                if (connectImmediately) {
                                    requestVpnConnect(joinedId)
                                }
                                onBack()
                            },
                        )
                    },
                    enabled = idValid,
                    text = if (connectImmediately) {
                        stringResource(R.string.zt_join_and_connect)
                    } else {
                        stringResource(R.string.zt_save_network)
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
