package io.legado.app.domain.gateway

import io.legado.app.domain.model.settings.ThemeSettings
import kotlinx.coroutines.flow.Flow

interface ThemeSettingsGateway {
    val currentSettings: ThemeSettings
    val settings: Flow<ThemeSettings>

    suspend fun update(transform: (ThemeSettings) -> ThemeSettings)
}
