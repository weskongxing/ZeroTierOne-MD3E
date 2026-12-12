@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.legado.app.feature.zerotier.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.R
import io.legado.app.feature.zerotier.data.LivePeerInfo
import io.legado.app.feature.zerotier.data.LivePeerRole
import io.legado.app.feature.zerotier.data.MoonOrbitRecord
import io.legado.app.feature.zerotier.data.ZeroTierValidators
import io.legado.app.ui.main.LocalMainPageIndex
import io.legado.app.ui.main.LocalMainPagerTopBarHost
import io.legado.app.ui.main.MainPagerPageChromeEffect
import io.legado.app.ui.theme.ComposeEngine
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.adaptiveContentPadding
import io.legado.app.ui.widget.components.AppTextField
import io.legado.app.ui.widget.components.EmptyMessage
import io.legado.app.ui.widget.components.SplicedColumnGroup
import io.legado.app.ui.widget.components.alert.AppAlertDialog
import io.legado.app.ui.widget.components.button.AppIconButton
import io.legado.app.ui.widget.components.button.PrimaryButton
import io.legado.app.ui.widget.components.button.SecondaryButton
import io.legado.app.ui.widget.components.button.ToggleChip
import io.legado.app.ui.widget.components.card.GlassCard
import io.legado.app.ui.widget.components.icon.AppIcon
import io.legado.app.ui.widget.components.icon.AppIcons
import io.legado.app.ui.widget.components.settingItem.ClickableSettingItem
import io.legado.app.ui.widget.components.settingItem.SwitchSettingItem
import io.legado.app.ui.widget.components.tabRow.AppTabRow
import io.legado.app.ui.widget.components.text.AppText
import io.legado.app.ui.widget.components.topbar.TopBarActionButton
import io.legado.app.utils.sendToClip
import io.legado.app.utils.toastOnUi

@Composable
internal fun PeersTopologyTabScreen(
    contentPadding: PaddingValues,
    viewModel: ZeroTierViewModel,
) {
    val persisted by viewModel.persisted.collectAsStateWithLifecycle()
    val runtime by viewModel.runtime.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var subTabIndex by rememberSaveable { mutableIntStateOf(0) }
    var selectedRoleFilter by rememberSaveable { mutableStateOf<String?>(null) }

    var showOrbitMoonDialog by remember { mutableStateOf(false) }
    var moonWorldIdInput by remember { mutableStateOf("") }
    var moonSeedInput by remember { mutableStateOf("") }
    var moonLabelInput by remember { mutableStateOf("") }
    var moonPendingDelete by remember { mutableStateOf<MoonOrbitRecord?>(null) }

    var showPlanetUrlDialog by remember { mutableStateOf(false) }
    var planetUrlInput by remember { mutableStateOf("") }

    val moonFilePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.importMoonFromUri(context, uri)
    }

    val planetFilePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.importCustomPlanetFromUri(context, uri)
    }

    val onlinePeersLabel = stringResource(R.string.zt_peers_subtab_online)
    val refreshPeersCd = stringResource(R.string.zt_refresh_peers)
    val topBarHost = LocalMainPagerTopBarHost.current
    val pageIndex = LocalMainPageIndex.current
    if (topBarHost != null) {
        MainPagerPageChromeEffect(
            host = topBarHost,
            pageIndex = pageIndex,
            subtitle = "Peers ${runtime.peers.size} · Moon ${persisted.moons.size}",
            actions = {
                TopBarActionButton(
                    onClick = viewModel::refreshPeers,
                    imageVector = AppIcons.Replay,
                    contentDescription = refreshPeersCd,
                )
            },
            bottomContent = {
                AppTabRow(
                    tabTitles = listOf(onlinePeersLabel, "Moon", "Planet"),
                    selectedTabIndex = subTabIndex,
                    onTabSelected = { subTabIndex = it },
                    isScrollable = false,
                )
            },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = adaptiveContentPadding(
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (subTabIndex) {
            0 -> {
                item(key = "peer_filters") {
                    val allFilterLabel = stringResource(R.string.zt_filter_all, runtime.peers.size)
                    val roles = listOf<Pair<String?, String>>(
                        null to allFilterLabel,
                        LivePeerRole.PLANET.name to "PLANET (${runtime.peers.count { it.role == LivePeerRole.PLANET }})",
                        LivePeerRole.MOON.name to "MOON (${runtime.peers.count { it.role == LivePeerRole.MOON }})",
                        LivePeerRole.LEAF.name to "LEAF (${runtime.peers.count { it.role == LivePeerRole.LEAF }})",
                    )
                    if (LegadoTheme.composeEngine == ComposeEngine.Material) {
                        val weights = listOf(1f, 1.24f, 1.12f, 1.0f)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                        ) {
                            roles.forEachIndexed { index, (roleKey, label) ->
                                ToggleButton(
                                    checked = selectedRoleFilter == roleKey,
                                    onCheckedChange = { selectedRoleFilter = roleKey },
                                    modifier = Modifier
                                        .weight(weights[index])
                                        .semantics { role = Role.RadioButton },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                    shapes = when (index) {
                                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                        roles.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                                    },
                                ) {
                                    Text(
                                        text = label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    } else {
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(roles, key = { it.first ?: "ALL" }) { (roleKey, label) ->
                                ToggleChip(
                                    label = label,
                                    selected = selectedRoleFilter == roleKey,
                                    onToggle = { selectedRoleFilter = roleKey },
                                )
                            }
                        }
                    }
                }

                val filteredPeers = runtime.peers.filter { peer ->
                    selectedRoleFilter == null || peer.role.name == selectedRoleFilter
                }

                if (filteredPeers.isEmpty()) {
                    item(key = "peers_empty") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 28.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            EmptyMessage(
                                message = if (runtime.peers.isEmpty()) {
                                    stringResource(R.string.zt_peers_empty_no_active)
                                } else {
                                    stringResource(R.string.zt_peers_empty_filtered)
                                },
                            )
                        }
                    }
                } else {
                    items(filteredPeers, key = { it.addressHex }) { peer ->
                        PeerRowCard(
                            peer = peer,
                            onCopy = {
                                context.sendToClip(peer.addressHex)
                                context.toastOnUi(context.getString(R.string.zt_copied_peer_addr, peer.addressHex))
                            },
                        )
                    }
                }
            }

            1 -> {
                item(key = "moon_actions") {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            AppText(
                                text = stringResource(R.string.zt_moon_relay_title),
                                style = LegadoTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            AppText(
                                text = stringResource(R.string.zt_moon_relay_desc),
                                style = LegadoTheme.typography.bodySmall,
                                color = LegadoTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                PrimaryButton(
                                    onClick = {
                                        moonWorldIdInput = ""
                                        moonSeedInput = ""
                                        moonLabelInput = ""
                                        showOrbitMoonDialog = true
                                    },
                                    text = stringResource(R.string.zt_moon_add_manual),
                                    modifier = Modifier.weight(1f),
                                )
                                SecondaryButton(
                                    onClick = { moonFilePicker.launch(arrayOf("*/*")) },
                                    text = stringResource(R.string.zt_moon_import_file),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                if (persisted.moons.isEmpty()) {
                    item(key = "moons_empty") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            EmptyMessage(message = stringResource(R.string.zt_moon_empty))
                        }
                    }
                } else {
                    items(persisted.moons, key = { it.worldId }) { moon ->
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    AppText(
                                        text = moon.label.ifBlank { "Moon ${moon.worldIdHex}" },
                                        style = LegadoTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    AppText(
                                        text = "World ID: ${moon.worldIdHex} · Seed: ${moon.seedHex}",
                                        style = LegadoTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = LegadoTheme.colorScheme.onSurfaceVariant,
                                    )
                                    AppText(
                                        text = if (moon.fromFile) {
                                            stringResource(R.string.zt_moon_source_file)
                                        } else {
                                            stringResource(R.string.zt_moon_source_manual)
                                        },
                                        style = LegadoTheme.typography.labelSmall,
                                        color = LegadoTheme.colorScheme.primary,
                                    )
                                }
                                AppIconButton(onClick = { moonPendingDelete = moon }) {
                                    AppIcon(AppIcons.Delete, contentDescription = stringResource(R.string.zt_moon_remove_cd))
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                item(key = "planet_card") {
                    val settings = persisted.settings
                    SplicedColumnGroup(title = stringResource(R.string.zt_planet_config_section)) {
                        SwitchSettingItem(
                            title = stringResource(R.string.zt_planet_use_custom),
                            description = if (settings.useCustomPlanet) {
                                settings.customPlanetSource.ifBlank { stringResource(R.string.zt_planet_custom_enabled_fallback) }
                            } else {
                                stringResource(R.string.zt_planet_official_desc)
                            },
                            checked = settings.useCustomPlanet,
                            onCheckedChange = viewModel::setUseCustomPlanet,
                        )
                        ClickableSettingItem(
                            title = stringResource(R.string.zt_planet_import_local),
                            description = stringResource(R.string.zt_planet_import_local_desc),
                            onClick = { planetFilePicker.launch(arrayOf("*/*")) },
                        )
                        ClickableSettingItem(
                            title = stringResource(R.string.zt_planet_download_url),
                            description = stringResource(R.string.zt_planet_download_url_desc),
                            onClick = {
                                planetUrlInput = ""
                                showPlanetUrlDialog = true
                            },
                        )
                    }
                }
                item(key = "planet_tip") {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            AppText(
                                text = stringResource(R.string.zt_planet_tip_title),
                                style = LegadoTheme.typography.titleSmall,
                                color = LegadoTheme.colorScheme.primary,
                            )
                            AppText(
                                text = stringResource(R.string.zt_planet_tip_desc),
                                style = LegadoTheme.typography.bodySmall,
                                color = LegadoTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    AppAlertDialog(
        show = showOrbitMoonDialog,
        onDismissRequest = { showOrbitMoonDialog = false },
        title = stringResource(R.string.zt_moon_dialog_title),
        confirmText = stringResource(R.string.zt_add),
        confirmEnabled = ZeroTierValidators.isValidNodeOrMoonId(moonWorldIdInput),
        onConfirm = {
            viewModel.orbitMoonManual(moonWorldIdInput, moonSeedInput, moonLabelInput)
            showOrbitMoonDialog = false
        },
        dismissText = stringResource(R.string.cancel),
        onDismiss = { showOrbitMoonDialog = false },
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppTextField(
                    value = moonWorldIdInput,
                    onValueChange = { raw ->
                        moonWorldIdInput = raw.filter { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }.take(10).lowercase()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = stringResource(R.string.zt_moon_world_id_label),
                    placeholderText = stringResource(R.string.zt_moon_world_id_hint),
                    singleLine = true,
                )
                AppTextField(
                    value = moonSeedInput,
                    onValueChange = { raw ->
                        moonSeedInput = raw.filter { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }.take(10).lowercase()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = stringResource(R.string.zt_moon_seed_label),
                    placeholderText = stringResource(R.string.zt_moon_seed_hint),
                    singleLine = true,
                )
                AppTextField(
                    value = moonLabelInput,
                    onValueChange = { moonLabelInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = stringResource(R.string.zt_moon_remark_label),
                    placeholderText = stringResource(R.string.zt_moon_remark_hint),
                    singleLine = true,
                )
            }
        },
    )

    AppAlertDialog(
        data = moonPendingDelete,
        onDismissRequest = { moonPendingDelete = null },
        title = stringResource(R.string.zt_moon_remove_title),
        textProvider = { stringResource(R.string.zt_moon_remove_msg, this.worldIdHex) },
        confirmText = stringResource(R.string.zt_remove),
        onConfirm = { moon ->
            viewModel.removeMoon(moon)
            moonPendingDelete = null
        },
        dismissText = stringResource(R.string.cancel),
        onDismiss = { moonPendingDelete = null },
    )

    AppAlertDialog(
        show = showPlanetUrlDialog,
        onDismissRequest = { showPlanetUrlDialog = false },
        title = stringResource(R.string.zt_planet_url_dialog_title),
        confirmText = stringResource(R.string.zt_download_and_enable),
        confirmEnabled = planetUrlInput.trim().startsWith("http://") || planetUrlInput.trim().startsWith("https://"),
        onConfirm = {
            viewModel.downloadCustomPlanet(planetUrlInput)
            showPlanetUrlDialog = false
        },
        dismissText = stringResource(R.string.cancel),
        onDismiss = { showPlanetUrlDialog = false },
        content = {
            AppTextField(
                value = planetUrlInput,
                onValueChange = { planetUrlInput = it },
                modifier = Modifier.fillMaxWidth(),
                label = stringResource(R.string.zt_planet_url_label),
                placeholderText = "https://example.com/planet",
                singleLine = true,
            )
        },
    )
}

@Composable
private fun PeerRowCard(
    peer: LivePeerInfo,
    onCopy: () -> Unit,
) {
    val latencyLabel = if (peer.latencyMs >= 0) "${peer.latencyMs} ms" else stringResource(R.string.zt_latency_measuring)
    val pathTypeLabel = if (peer.isDirect) stringResource(R.string.zt_path_direct) else stringResource(R.string.zt_path_relay)
    val pathCountLabel = stringResource(R.string.zt_path_count, peer.pathCount)
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = onCopy,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppText(
                    text = peer.addressHex,
                    style = LegadoTheme.typography.titleMedium,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                )
                AppText(
                    text = "${peer.role.name} · $latencyLabel",
                    style = LegadoTheme.typography.labelMedium,
                    color = LegadoTheme.colorScheme.primary,
                )
            }
            AppText(
                text = buildString {
                    append(pathTypeLabel)
                    append(" ")
                    append(pathCountLabel)
                    if (peer.version.isNotBlank() && peer.version != "-") append(" · v${peer.version}")
                },
                style = LegadoTheme.typography.bodySmall,
                color = LegadoTheme.colorScheme.onSurfaceVariant,
            )
            if (peer.activePath.isNotBlank()) {
                AppText(
                    text = peer.activePath,
                    style = LegadoTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = LegadoTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
