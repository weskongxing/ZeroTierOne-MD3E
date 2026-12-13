package io.legado.app.feature.template

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.BuildConfig
import io.legado.app.R
import io.legado.app.feature.zerotier.data.VpnConnectionState
import io.legado.app.feature.zerotier.data.ZeroTierStore
import io.legado.app.feature.zerotier.system.AppLanguageManager
import io.legado.app.feature.zerotier.system.BackgroundKeepAliveHelper
import io.legado.app.feature.zerotier.ui.ZeroTierViewModel
import io.legado.app.ui.main.LocalMainPageIndex
import io.legado.app.ui.main.LocalMainPagerTopBarHost
import io.legado.app.ui.main.MainPagerPageChromeEffect
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.adaptiveContentPadding
import io.legado.app.ui.widget.components.AppScaffold
import io.legado.app.ui.widget.components.SplicedColumnGroup
import io.legado.app.ui.widget.components.alert.AppAlertDialog
import io.legado.app.ui.widget.components.card.GlassCard
import io.legado.app.ui.widget.components.settingItem.ClickableSettingItem
import io.legado.app.ui.widget.components.settingItem.DropdownListSettingItem
import io.legado.app.ui.widget.components.settingItem.SwitchSettingItem
import io.legado.app.ui.widget.components.text.AppText
import io.legado.app.ui.widget.components.topbar.GlassMediumFlexibleTopAppBar
import io.legado.app.ui.widget.components.topbar.GlassTopAppBarDefaults
import io.legado.app.ui.widget.components.topbar.TopBarNavigationButton
import io.legado.app.utils.sendToClip
import io.legado.app.utils.toastOnUi

@Composable
internal fun SettingsTabScreen(
    padding: PaddingValues,
    viewModel: ZeroTierViewModel,
    onAppearance: () -> Unit,
    onQuickTiles: () -> Unit,
    onAbout: () -> Unit,
    onExit: () -> Unit,
) {
    val persisted by viewModel.persisted.collectAsStateWithLifecycle()
    val runtime by viewModel.runtime.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = remember(context) { AppLanguageManager.findActivity(context) }
    var showResetIdentityDialog by remember { mutableStateOf(false) }
    var ignoringBatteryOpt by remember {
        mutableStateOf(BackgroundKeepAliveHelper.isIgnoringBatteryOptimizations(context))
    }
    var selectedLanguage by remember {
        mutableStateOf(AppLanguageManager.getLanguageTag(context))
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        ignoringBatteryOpt = BackgroundKeepAliveHelper.isIgnoringBatteryOptimizations(context)
        selectedLanguage = AppLanguageManager.getLanguageTag(context)
    }

    val nodeId = runtime.nodeIdHex.ifBlank { persisted.settings.nodeIdHex }
    val topBarHost = LocalMainPagerTopBarHost.current
    val pageIndex = LocalMainPageIndex.current
    if (topBarHost != null) {
        MainPagerPageChromeEffect(
            host = topBarHost,
            pageIndex = pageIndex,
            subtitle = "ZeroTier One v${BuildConfig.VERSION_NAME}",
            actions = {},
        )
    }

    val vpnStateLabel = when (runtime.connectionState) {
        VpnConnectionState.CONNECTED -> stringResource(R.string.zt_vpn_connected)
        VpnConnectionState.CONNECTING -> stringResource(R.string.zt_vpn_connecting)
        VpnConnectionState.ERROR -> stringResource(R.string.zt_vpn_error)
        VpnConnectionState.DISCONNECTED -> stringResource(R.string.zt_vpn_disconnected)
    }

    PageContent(padding) {
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                if (nodeId.isNotBlank()) {
                    context.sendToClip(nodeId)
                    context.toastOnUi(context.getString(R.string.zt_copied_node_id, nodeId))
                }
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                AppText(
                    text = stringResource(R.string.zt_local_node_label),
                    style = LegadoTheme.typography.labelMedium,
                    color = LegadoTheme.colorScheme.onSurfaceVariant,
                )
                AppText(
                    text = nodeId.ifBlank { stringResource(R.string.zt_waiting_generate) },
                    style = LegadoTheme.typography.titleLarge,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = LegadoTheme.colorScheme.primary,
                )
                AppText(
                    text = stringResource(
                        R.string.zt_settings_node_meta,
                        runtime.coreVersion,
                        vpnStateLabel,
                        persisted.networks.size,
                    ),
                    style = LegadoTheme.typography.bodySmall,
                    color = LegadoTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        SplicedColumnGroup(title = stringResource(R.string.zt_section_app)) {
            ClickableSettingItem(
                title = stringResource(R.string.theme_setting),
                description = stringResource(R.string.zt_appearance_desc),
                onClick = onAppearance,
            )
            DropdownListSettingItem(
                title = stringResource(R.string.zt_language_title),
                selectedValue = selectedLanguage,
                displayEntries = arrayOf(
                    stringResource(R.string.zt_language_system),
                    "简体中文",
                    "繁體中文",
                    "English",
                ),
                entryValues = arrayOf(
                    AppLanguageManager.LANG_SYSTEM,
                    AppLanguageManager.LANG_ZH_CN,
                    AppLanguageManager.LANG_ZH_TW,
                    AppLanguageManager.LANG_EN,
                ),
                onValueChange = { tag ->
                    selectedLanguage = tag
                    AppLanguageManager.setLanguageTag(activity, context, tag)
                },
            )
            ClickableSettingItem(
                title = stringResource(R.string.zt_quick_tiles_title),
                description = stringResource(
                    R.string.zt_quick_tiles_summary,
                    persisted.tileSlots.size,
                    ZeroTierStore.MAX_TILE_SLOTS,
                ),
                onClick = onQuickTiles,
            )
        }

        SplicedColumnGroup(title = stringResource(R.string.zt_section_network_settings)) {
            SwitchSettingItem(
                title = stringResource(R.string.zt_use_cellular_title),
                description = stringResource(R.string.zt_use_cellular_desc),
                checked = persisted.settings.useCellularData,
                onCheckedChange = viewModel::setUseCellularData,
            )
            SwitchSettingItem(
                title = stringResource(R.string.zt_disable_ipv6_title),
                description = stringResource(R.string.zt_disable_ipv6_desc),
                checked = persisted.settings.disableIpv6,
                onCheckedChange = viewModel::setDisableIpv6,
            )
            SwitchSettingItem(
                title = stringResource(R.string.zt_disable_conn_check_title),
                description = stringResource(R.string.zt_disable_conn_check_desc),
                checked = persisted.settings.disableConnectivityCheck,
                onCheckedChange = viewModel::setDisableConnectivityCheck,
            )
            ClickableSettingItem(
                title = stringResource(R.string.zt_reset_identity_title),
                description = stringResource(R.string.zt_reset_identity_desc),
                onClick = { showResetIdentityDialog = true },
            )
        }

        SplicedColumnGroup(title = stringResource(R.string.zt_section_background)) {
            SwitchSettingItem(
                title = stringResource(R.string.zt_hide_recents_title),
                description = stringResource(R.string.zt_hide_recents_desc),
                checked = persisted.settings.hideFromRecents,
                onCheckedChange = { viewModel.setHideFromRecents(context, it) },
            )
            ClickableSettingItem(
                title = stringResource(R.string.zt_keep_alive_title),
                description = if (ignoringBatteryOpt) {
                    stringResource(R.string.zt_keep_alive_desc_ignoring)
                } else {
                    stringResource(R.string.zt_keep_alive_desc_default)
                },
                onClick = { BackgroundKeepAliveHelper.openAppKeepAliveSettings(context) },
            )
        }

        SplicedColumnGroup(title = stringResource(R.string.zt_section_other)) {
            ClickableSettingItem(
                title = stringResource(R.string.about),
                description = stringResource(R.string.zt_about_row_desc, BuildConfig.VERSION_NAME),
                onClick = onAbout,
            )
            ClickableSettingItem(title = stringResource(R.string.exit), onClick = onExit)
        }
    }

    AppAlertDialog(
        show = showResetIdentityDialog,
        onDismissRequest = { showResetIdentityDialog = false },
        title = stringResource(R.string.zt_reset_identity_title),
        text = stringResource(R.string.zt_reset_identity_dialog_msg),
        confirmText = stringResource(R.string.zt_reset_identity_confirm),
        onConfirm = {
            showResetIdentityDialog = false
            viewModel.resetNodeIdentity()
        },
        dismissText = stringResource(R.string.cancel),
        onDismiss = { showResetIdentityDialog = false },
    )
}

@Composable
internal fun AboutScreen(
    viewModel: ZeroTierViewModel,
    onBack: () -> Unit,
    onLicenses: () -> Unit,
) {
    val runtime by viewModel.runtime.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val appIconBitmap = remember(context) {
        runCatching {
            context.packageManager
                .getApplicationIcon(context.applicationInfo)
                .toBitmap(width = 192, height = 192)
                .asImageBitmap()
        }.getOrNull()
    }

    TemplatePage(stringResource(R.string.about), onBack) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (appIconBitmap != null) {
                    Image(
                        bitmap = appIconBitmap,
                        contentDescription = stringResource(R.string.app_name),
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(16.dp)),
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AppText(stringResource(R.string.app_name), style = LegadoTheme.typography.headlineSmall)
                    AppText(
                        text = "${stringResource(R.string.template_version, BuildConfig.VERSION_NAME)} · ${stringResource(R.string.zt_core_version, runtime.coreVersion)}",
                        style = LegadoTheme.typography.bodyMedium,
                        color = LegadoTheme.colorScheme.primary,
                    )
                }
            }
        }
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AppText(
                    text = stringResource(R.string.zt_about_attribution_title),
                    style = LegadoTheme.typography.titleSmall,
                    color = LegadoTheme.colorScheme.primary,
                )
                AppText(
                    text = stringResource(R.string.template_attribution),
                    style = LegadoTheme.typography.bodySmall,
                    color = LegadoTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        SplicedColumnGroup {
            ClickableSettingItem(title = stringResource(R.string.template_licenses), onClick = onLicenses)
        }
    }
}

@Composable
private fun TemplatePage(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    val scrollBehavior = GlassTopAppBarDefaults.defaultScrollBehavior()
    AppScaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            GlassMediumFlexibleTopAppBar(
                title = title,
                scrollBehavior = scrollBehavior,
                navigationIcon = { TopBarNavigationButton(onClick = onBack) },
            )
        },
    ) { padding -> PageContent(padding, content) }
}

@Composable
private fun PageContent(padding: PaddingValues, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                adaptiveContentPadding(
                    top = padding.calculateTopPadding(),
                    bottom = padding.calculateBottomPadding() + 16.dp,
                ),
            ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}
