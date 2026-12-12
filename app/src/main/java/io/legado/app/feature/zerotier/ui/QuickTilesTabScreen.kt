package io.legado.app.feature.zerotier.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.R
import io.legado.app.feature.zerotier.data.QuickTileSlot
import io.legado.app.feature.zerotier.data.VpnConnectionState
import io.legado.app.feature.zerotier.data.ZeroTierStore
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.adaptiveContentPadding
import io.legado.app.ui.widget.components.AppScaffold
import io.legado.app.ui.widget.components.AppTextField
import io.legado.app.ui.widget.components.EmptyMessage
import io.legado.app.ui.widget.components.alert.AppAlertDialog
import io.legado.app.ui.widget.components.button.AppIconButton
import io.legado.app.ui.widget.components.button.PrimaryButton
import io.legado.app.ui.widget.components.button.SecondaryButton
import io.legado.app.ui.widget.components.button.ToggleChip
import io.legado.app.ui.widget.components.card.GlassCard
import io.legado.app.ui.widget.components.icon.AppIcon
import io.legado.app.ui.widget.components.icon.AppIcons
import io.legado.app.ui.widget.components.text.AppText
import io.legado.app.ui.widget.components.topbar.GlassMediumFlexibleTopAppBar
import io.legado.app.ui.widget.components.topbar.GlassTopAppBarDefaults
import io.legado.app.ui.widget.components.topbar.TopBarActionButton
import io.legado.app.ui.widget.components.topbar.TopBarNavigationButton

@Composable
internal fun QuickTilesScreen(
    viewModel: ZeroTierViewModel,
    onBack: () -> Unit,
    onOpenJoinNetwork: () -> Unit,
) {
    val persisted by viewModel.persisted.collectAsStateWithLifecycle()
    val runtime by viewModel.runtime.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scrollBehavior = GlassTopAppBarDefaults.defaultScrollBehavior()

    var showBindDialog by remember { mutableStateOf(false) }
    var selectedNetIdForBind by remember { mutableStateOf<Long?>(null) }
    var bindLabelInput by remember { mutableStateOf("") }

    var slotPendingRename by remember { mutableStateOf<QuickTileSlot?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var slotPendingDelete by remember { mutableStateOf<QuickTileSlot?>(null) }

    val unboundNetworks = persisted.networks.filter { net ->
        persisted.tileSlots.none { it.networkId == net.networkId }
    }

    AppScaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            GlassMediumFlexibleTopAppBar(
                title = stringResource(R.string.zt_quick_tiles_title),
                subtitle = stringResource(R.string.zt_tiles_subtitle, persisted.tileSlots.size, ZeroTierStore.MAX_TILE_SLOTS),
                scrollBehavior = scrollBehavior,
                navigationIcon = { TopBarNavigationButton(onClick = onBack) },
                actions = {
                    TopBarActionButton(
                        onClick = {
                            if (persisted.networks.isEmpty()) {
                                viewModel.emitMessage(context.getString(R.string.zt_tiles_need_network))
                                onOpenJoinNetwork()
                            } else if (unboundNetworks.isEmpty()) {
                                viewModel.emitMessage(context.getString(R.string.zt_tiles_all_bound))
                            } else if (persisted.tileSlots.size >= ZeroTierStore.MAX_TILE_SLOTS) {
                                viewModel.emitMessage(context.getString(R.string.zt_tiles_max_reached, ZeroTierStore.MAX_TILE_SLOTS))
                            } else {
                                selectedNetIdForBind = unboundNetworks.first().networkId
                                bindLabelInput = unboundNetworks.first().name
                                showBindDialog = true
                            }
                        },
                        imageVector = AppIcons.Add,
                        contentDescription = stringResource(R.string.zt_tiles_add_cd),
                    )
                },
            )
        },
    ) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = adaptiveContentPadding(
                top = contentPadding.calculateTopPadding(),
                bottom = contentPadding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "tiles_intro") {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AppText(
                            text = stringResource(R.string.zt_tiles_intro_title),
                            style = LegadoTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        AppText(
                            text = stringResource(R.string.zt_tiles_intro_desc, ZeroTierStore.MAX_TILE_SLOTS),
                            style = LegadoTheme.typography.bodySmall,
                            color = LegadoTheme.colorScheme.onSurfaceVariant,
                        )
                        if (unboundNetworks.isNotEmpty() && persisted.tileSlots.size < ZeroTierStore.MAX_TILE_SLOTS) {
                            PrimaryButton(
                                onClick = {
                                    selectedNetIdForBind = unboundNetworks.first().networkId
                                    bindLabelInput = unboundNetworks.first().name
                                    showBindDialog = true
                                },
                                text = stringResource(R.string.zt_tiles_create_new),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            if (persisted.tileSlots.isEmpty()) {
                item(key = "tiles_empty") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        EmptyMessage(
                            message = if (persisted.networks.isEmpty()) {
                                stringResource(R.string.zt_tiles_empty_no_net)
                            } else {
                                stringResource(R.string.zt_tiles_empty_none)
                            },
                            buttonText = if (persisted.networks.isEmpty()) {
                                stringResource(R.string.zt_tiles_go_join)
                            } else {
                                stringResource(R.string.zt_tiles_bind_btn)
                            },
                            buttonImageVector = AppIcons.Add,
                            onButtonClick = {
                                if (persisted.networks.isEmpty()) {
                                    onOpenJoinNetwork()
                                } else if (unboundNetworks.isNotEmpty()) {
                                    selectedNetIdForBind = unboundNetworks.first().networkId
                                    bindLabelInput = unboundNetworks.first().name
                                    showBindDialog = true
                                }
                            },
                        )
                    }
                }
            } else {
                items(persisted.tileSlots, key = { it.slotIndex }) { slot ->
                    val network = persisted.networks.firstOrNull { it.networkId == slot.networkId }
                    val label = slot.customLabel.ifBlank { network?.displayName ?: slot.networkIdHex.take(10) }
                    val isActive = runtime.activeNetworkId == slot.networkId &&
                        (runtime.connectionState == VpnConnectionState.CONNECTED ||
                            runtime.connectionState == VpnConnectionState.CONNECTING)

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
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    AppText(
                                        text = stringResource(R.string.zt_tiles_slot_header, slot.slotIndex, label),
                                        style = LegadoTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    AppText(
                                        text = slot.networkIdHex,
                                        style = LegadoTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = LegadoTheme.colorScheme.onSurfaceVariant,
                                    )
                                    AppText(
                                        text = if (isActive) {
                                            stringResource(R.string.zt_tiles_slot_active)
                                        } else {
                                            stringResource(R.string.zt_tiles_slot_standby)
                                        },
                                        style = LegadoTheme.typography.labelSmall,
                                        color = if (isActive) LegadoTheme.colorScheme.primary else LegadoTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    AppIconButton(
                                        onClick = {
                                            renameInput = slot.customLabel
                                            slotPendingRename = slot
                                        },
                                    ) {
                                        AppIcon(AppIcons.Edit, contentDescription = stringResource(R.string.zt_tiles_edit_name_cd))
                                    }
                                    AppIconButton(onClick = { slotPendingDelete = slot }) {
                                        AppIcon(AppIcons.Delete, contentDescription = stringResource(R.string.zt_tiles_delete_cd))
                                    }
                                }
                            }

                            SecondaryButton(
                                onClick = { viewModel.requestAddExistingTile(context, slot) },
                                text = stringResource(R.string.zt_tiles_add_to_qs),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }

    AppAlertDialog(
        show = showBindDialog,
        onDismissRequest = { showBindDialog = false },
        title = stringResource(R.string.zt_tiles_bind_dialog_title),
        confirmText = stringResource(R.string.zt_tiles_bind_confirm),
        confirmEnabled = selectedNetIdForBind != null,
        onConfirm = {
            val targetId = selectedNetIdForBind
            if (targetId != null) {
                viewModel.bindQuickTile(
                    context = context,
                    networkId = targetId,
                    customLabel = bindLabelInput,
                    requestSystemAdd = true,
                )
            }
            showBindDialog = false
        },
        dismissText = stringResource(R.string.cancel),
        onDismiss = { showBindDialog = false },
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppText(
                    text = stringResource(R.string.zt_tiles_select_network),
                    style = LegadoTheme.typography.labelMedium,
                    color = LegadoTheme.colorScheme.onSurfaceVariant,
                )
                unboundNetworks.forEach { net ->
                    ToggleChip(
                        label = "${net.displayName} (${net.networkIdHex.take(8)})",
                        selected = selectedNetIdForBind == net.networkId,
                        onToggle = {
                            selectedNetIdForBind = net.networkId
                            bindLabelInput = net.name
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                AppTextField(
                    value = bindLabelInput,
                    onValueChange = { bindLabelInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = stringResource(R.string.zt_tiles_label_optional),
                    placeholderText = stringResource(R.string.zt_tiles_label_hint),
                    singleLine = true,
                )
            }
        },
    )

    AppAlertDialog(
        data = slotPendingRename,
        onDismissRequest = { slotPendingRename = null },
        title = stringResource(R.string.zt_tiles_rename_title),
        confirmText = stringResource(R.string.save),
        onConfirm = { slot ->
            viewModel.updateQuickTileLabel(slot.slotIndex, renameInput)
            slotPendingRename = null
        },
        dismissText = stringResource(R.string.cancel),
        onDismiss = { slotPendingRename = null },
        content = {
            AppTextField(
                value = renameInput,
                onValueChange = { renameInput = it },
                modifier = Modifier.fillMaxWidth(),
                label = stringResource(R.string.zt_tiles_rename_label),
                placeholderText = stringResource(R.string.zt_tiles_rename_hint),
                singleLine = true,
            )
        },
    )

    AppAlertDialog(
        data = slotPendingDelete,
        onDismissRequest = { slotPendingDelete = null },
        title = stringResource(R.string.zt_tiles_remove_title),
        textProvider = { stringResource(R.string.zt_tiles_remove_msg, this.slotIndex) },
        confirmText = stringResource(R.string.zt_remove),
        onConfirm = { slot ->
            viewModel.removeQuickTile(slot)
            slotPendingDelete = null
        },
        dismissText = stringResource(R.string.cancel),
        onDismiss = { slotPendingDelete = null },
    )
}
