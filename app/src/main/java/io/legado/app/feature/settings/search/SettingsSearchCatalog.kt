package io.legado.app.feature.settings.search

import androidx.annotation.StringRes
import androidx.compose.runtime.Stable
import io.legado.app.R

enum class SettingsSearchPage(val key: String, @param:StringRes val titleRes: Int) {
    Theme("theme", R.string.theme_setting),
    CustomTheme("custom", R.string.custom_theme_colors),
    ThemeManage("themes", R.string.theme_pack),
}

@Stable
data class SettingsSearchItem(
    val id: String,
    val page: SettingsSearchPage,
    @param:StringRes val titleRes: Int,
    val groupIndex: Int = 0,
    @param:StringRes val groupTitleRes: Int? = null,
    @param:StringRes val descriptionRes: Int? = null,
    val parentId: String? = null,
) {
    val isCategory: Boolean get() = id == "settings.${page.key}"
}

/** Fixed presentation metadata. Never indexes user-entered values, provider names or credentials. */
object SettingsSearchCatalog {
    val categories: List<SettingsSearchItem> = SettingsSearchPage.entries.map { page ->
        SettingsSearchItem("settings.${page.key}", page, page.titleRes)
    }

    val items: List<SettingsSearchItem> = listOf(
        SettingsSearchItem("theme.compose_engine", SettingsSearchPage.Theme, R.string.compose_engine, groupIndex = 0),
        SettingsSearchItem(
            "theme.eink_global_mode", SettingsSearchPage.Theme, R.string.eink_global_mode_title,
            groupIndex = 0, descriptionRes = R.string.eink_global_mode_summary,
        ),
        SettingsSearchItem(
            "theme.hyper_os4_components", SettingsSearchPage.Theme, R.string.hyper_os4_components,
            groupIndex = 0, descriptionRes = R.string.hyper_os4_components_summary,
            parentId = "theme.compose_engine",
        ),
        SettingsSearchItem("theme.theme_mode", SettingsSearchPage.Theme, R.string.theme_mode, groupIndex = 0),
        SettingsSearchItem("theme.miuix_monet", SettingsSearchPage.Theme, R.string.miuix_monet, groupIndex = 0, descriptionRes = R.string.miuix_monet_summary, parentId = "theme.compose_engine"),
        SettingsSearchItem("theme.theme", SettingsSearchPage.Theme, R.string.theme, groupIndex = 0, parentId = "theme.miuix_monet"),
        SettingsSearchItem("theme.custom_theme_colors", SettingsSearchPage.Theme, R.string.custom_theme_colors, groupIndex = 0, parentId = "theme.theme"),
        SettingsSearchItem("theme.pure_black", SettingsSearchPage.Theme, R.string.pure_black, groupIndex = 0, parentId = "theme.compose_engine"),
        SettingsSearchItem("theme.theme_pack", SettingsSearchPage.Theme, R.string.theme_pack, groupIndex = 0, descriptionRes = R.string.theme_pack_s),
        SettingsSearchItem("theme.font_setting", SettingsSearchPage.Theme, R.string.font_setting, groupIndex = 1, groupTitleRes = R.string.theme_fonts_and_background),
        SettingsSearchItem("theme.font_scale", SettingsSearchPage.Theme, R.string.font_scale, groupIndex = 1, groupTitleRes = R.string.theme_fonts_and_background),
        SettingsSearchItem("theme.background_image", SettingsSearchPage.Theme, R.string.background_image, groupIndex = 1, groupTitleRes = R.string.theme_fonts_and_background, descriptionRes = R.string.theme_app_background_summary),
        SettingsSearchItem("theme.use_flexible_top_bar", SettingsSearchPage.Theme, R.string.use_flexible_top_bar, groupIndex = 2, groupTitleRes = R.string.theme_top_bar_group, parentId = "theme.compose_engine"),
        SettingsSearchItem("theme.top_bar_button_style", SettingsSearchPage.Theme, R.string.top_bar_button_style, groupIndex = 2, groupTitleRes = R.string.theme_top_bar_group, parentId = "theme.compose_engine"),
        SettingsSearchItem("theme.merge_top_bar_actions", SettingsSearchPage.Theme, R.string.merge_top_bar_actions, groupIndex = 2, groupTitleRes = R.string.theme_top_bar_group, parentId = "theme.top_bar_button_style"),
        SettingsSearchItem("theme.top_bar_button_liquid_glass", SettingsSearchPage.Theme, R.string.top_bar_button_liquid_glass, groupIndex = 2, groupTitleRes = R.string.theme_top_bar_group, descriptionRes = R.string.top_bar_button_liquid_glass_summary, parentId = "theme.compose_engine"),
        SettingsSearchItem("theme.is_blur_enable", SettingsSearchPage.Theme, R.string.is_blur_enable, groupIndex = 2, groupTitleRes = R.string.theme_top_bar_group, parentId = "theme.compose_engine"),
        SettingsSearchItem("theme.is_blur_progressive_enable", SettingsSearchPage.Theme, R.string.is_blur_progressive_enable, groupIndex = 2, groupTitleRes = R.string.theme_top_bar_group, parentId = "theme.is_blur_enable"),
        SettingsSearchItem("theme.theme_manage_top_bar_blur_radius", SettingsSearchPage.Theme, R.string.theme_manage_top_bar_blur_radius, groupIndex = 2, groupTitleRes = R.string.theme_top_bar_group, parentId = "theme.is_blur_enable"),
        SettingsSearchItem("theme.theme_manage_top_bar_blur_opacity", SettingsSearchPage.Theme, R.string.theme_manage_top_bar_blur_opacity, groupIndex = 2, groupTitleRes = R.string.theme_top_bar_group, parentId = "theme.is_blur_enable"),
        SettingsSearchItem("theme.top_bar_opacity", SettingsSearchPage.Theme, R.string.top_bar_opacity, groupIndex = 2, groupTitleRes = R.string.theme_top_bar_group, descriptionRes = R.string.top_bar_opacity_summary),
        SettingsSearchItem("theme.default_home_page", SettingsSearchPage.Theme, R.string.default_home_page, groupIndex = 3, groupTitleRes = R.string.main_navigation_settings),
        SettingsSearchItem("theme.main_navigation_settings", SettingsSearchPage.Theme, R.string.theme_main_navigation_order, groupIndex = 3, groupTitleRes = R.string.main_navigation_settings, descriptionRes = R.string.a11y_long_press_reorder),
        SettingsSearchItem("theme.use_pager_top_bar", SettingsSearchPage.Theme, R.string.use_pager_top_bar, groupIndex = 3, groupTitleRes = R.string.main_navigation_settings, descriptionRes = R.string.use_pager_top_bar_summary, parentId = "theme.compose_engine"),
        SettingsSearchItem("theme.show_bottom_nav", SettingsSearchPage.Theme, R.string.show_bottom_nav, groupIndex = 3, groupTitleRes = R.string.main_navigation_settings, parentId = "theme.use_pager_top_bar"),
        SettingsSearchItem("theme.floating_bottom_bar", SettingsSearchPage.Theme, R.string.floating_bottom_bar, groupIndex = 3, groupTitleRes = R.string.main_navigation_settings, descriptionRes = R.string.floating_bottom_bar_summary, parentId = "theme.show_bottom_nav"),
        SettingsSearchItem("theme.nav_label_mode", SettingsSearchPage.Theme, R.string.nav_label_mode, groupIndex = 3, groupTitleRes = R.string.main_navigation_settings, parentId = "theme.show_bottom_nav"),
        SettingsSearchItem("theme.floating_bottom_bar_liquid_glass", SettingsSearchPage.Theme, R.string.floating_bottom_bar_liquid_glass, groupIndex = 3, groupTitleRes = R.string.main_navigation_settings, descriptionRes = R.string.floating_bottom_bar_liquid_glass_summary, parentId = "theme.floating_bottom_bar"),
        SettingsSearchItem("theme.theme_config_bottom_bar_lens_radius", SettingsSearchPage.Theme, R.string.theme_config_bottom_bar_lens_radius, groupIndex = 3, groupTitleRes = R.string.main_navigation_settings, descriptionRes = R.string.theme_config_bottom_bar_lens_radius_summary, parentId = "theme.floating_bottom_bar_liquid_glass"),
        SettingsSearchItem("theme.theme_manage_bottom_bar_blur_radius", SettingsSearchPage.Theme, R.string.theme_manage_bottom_bar_blur_radius, groupIndex = 3, groupTitleRes = R.string.main_navigation_settings, parentId = "theme.floating_bottom_bar_liquid_glass"),
        SettingsSearchItem("theme.theme_manage_bottom_bar_blur_opacity", SettingsSearchPage.Theme, R.string.theme_manage_bottom_bar_blur_opacity, groupIndex = 3, groupTitleRes = R.string.main_navigation_settings, parentId = "theme.floating_bottom_bar_liquid_glass"),
        SettingsSearchItem("theme.bottom_bar_opacity", SettingsSearchPage.Theme, R.string.bottom_bar_opacity, groupIndex = 3, groupTitleRes = R.string.main_navigation_settings, parentId = "theme.show_bottom_nav"),
        SettingsSearchItem("theme.show_status", SettingsSearchPage.Theme, R.string.show_status, groupIndex = 4, groupTitleRes = R.string.theme_layout_and_motion),
        SettingsSearchItem("theme.tabletInterface", SettingsSearchPage.Theme, R.string.tabletInterface, groupIndex = 4, groupTitleRes = R.string.theme_layout_and_motion),
        SettingsSearchItem("theme.multi_pane_layout", SettingsSearchPage.Theme, R.string.multi_pane_layout, groupIndex = 4, groupTitleRes = R.string.theme_layout_and_motion),
        SettingsSearchItem("theme.navigation_animation", SettingsSearchPage.Theme, R.string.navigation_animation, groupIndex = 4, groupTitleRes = R.string.theme_layout_and_motion),
        SettingsSearchItem("theme.predictive_back", SettingsSearchPage.Theme, R.string.predictive_back, groupIndex = 4, groupTitleRes = R.string.theme_layout_and_motion, descriptionRes = R.string.predictive_back_summary),
        SettingsSearchItem("theme.text_animation_level", SettingsSearchPage.Theme, R.string.text_animation_level, groupIndex = 4, groupTitleRes = R.string.theme_layout_and_motion),
        SettingsSearchItem("theme.settings_search_container_background", SettingsSearchPage.Theme, R.string.settings_search_container_background, groupIndex = 5, groupTitleRes = R.string.theme_cards_and_lists),
        SettingsSearchItem("theme.settings_search_large_background", SettingsSearchPage.Theme, R.string.settings_search_large_background, groupIndex = 5, groupTitleRes = R.string.theme_cards_and_lists, parentId = "theme.settings_search_container_background"),
        SettingsSearchItem("theme.settings_search_item_background", SettingsSearchPage.Theme, R.string.settings_search_item_background, groupIndex = 5, groupTitleRes = R.string.theme_cards_and_lists, parentId = "theme.settings_search_container_background"),
        SettingsSearchItem("theme.container_opacity", SettingsSearchPage.Theme, R.string.container_opacity, groupIndex = 5, groupTitleRes = R.string.theme_cards_and_lists),
        SettingsSearchItem("theme.disable_spliced_group_corner_radius", SettingsSearchPage.Theme, R.string.disable_spliced_group_corner_radius, groupIndex = 5, groupTitleRes = R.string.theme_cards_and_lists, descriptionRes = R.string.disable_spliced_group_corner_radius_summary),
        SettingsSearchItem("theme.base_card_corner_radius_override", SettingsSearchPage.Theme, R.string.base_card_corner_radius_override, groupIndex = 5, groupTitleRes = R.string.theme_cards_and_lists, descriptionRes = R.string.base_card_override_summary),
        SettingsSearchItem("theme.base_card_corner_radius", SettingsSearchPage.Theme, R.string.base_card_corner_radius, groupIndex = 5, groupTitleRes = R.string.theme_cards_and_lists, parentId = "theme.base_card_corner_radius_override"),
        SettingsSearchItem("theme.base_card_border_override", SettingsSearchPage.Theme, R.string.base_card_border_override, groupIndex = 5, groupTitleRes = R.string.theme_cards_and_lists, descriptionRes = R.string.base_card_override_summary),
        SettingsSearchItem("theme.border_width", SettingsSearchPage.Theme, R.string.border_width, groupIndex = 5, groupTitleRes = R.string.theme_cards_and_lists, parentId = "theme.base_card_border_override"),
        SettingsSearchItem("theme.base_card_border_color_day", SettingsSearchPage.Theme, R.string.base_card_border_color_day, groupIndex = 5, groupTitleRes = R.string.theme_cards_and_lists, parentId = "theme.base_card_border_override"),
        SettingsSearchItem("theme.base_card_border_color_night", SettingsSearchPage.Theme, R.string.base_card_border_color_night, groupIndex = 5, groupTitleRes = R.string.theme_cards_and_lists, parentId = "theme.base_card_border_override"),
        SettingsSearchItem("theme.show_divider_line", SettingsSearchPage.Theme, R.string.show_divider_line, groupIndex = 5, groupTitleRes = R.string.theme_cards_and_lists),
        SettingsSearchItem("theme.theme_config_divider_width", SettingsSearchPage.Theme, R.string.theme_config_divider_width, groupIndex = 5, groupTitleRes = R.string.theme_cards_and_lists, parentId = "theme.show_divider_line"),
        SettingsSearchItem("theme.theme_config_divider_length", SettingsSearchPage.Theme, R.string.theme_config_divider_length, groupIndex = 5, groupTitleRes = R.string.theme_cards_and_lists, parentId = "theme.show_divider_line"),
        SettingsSearchItem("theme.tip_divider_color", SettingsSearchPage.Theme, R.string.tip_divider_color, groupIndex = 5, groupTitleRes = R.string.theme_cards_and_lists, parentId = "theme.show_divider_line"),
        SettingsSearchItem("theme.theme_config_reset_defaults", SettingsSearchPage.Theme, R.string.theme_config_reset_defaults, groupIndex = 6, descriptionRes = R.string.theme_config_reset_defaults_summary),
        SettingsSearchItem("custom.theme_manage_use_palette_colors", SettingsSearchPage.CustomTheme, R.string.theme_manage_use_palette_colors, groupIndex = 0),
        SettingsSearchItem("custom.seed_color.day", SettingsSearchPage.CustomTheme, R.string.seed_color, groupIndex = 3, groupTitleRes = R.string.custom_theme_colors, descriptionRes = R.string.day, parentId = "custom.theme_manage_use_palette_colors"),
        SettingsSearchItem("custom.seed_color.night", SettingsSearchPage.CustomTheme, R.string.seed_color, groupIndex = 3, groupTitleRes = R.string.custom_theme_colors, descriptionRes = R.string.night, parentId = "custom.theme_manage_use_palette_colors"),
        SettingsSearchItem("custom.palette_style", SettingsSearchPage.CustomTheme, R.string.palette_style, groupIndex = 3, groupTitleRes = R.string.custom_theme_colors, parentId = "custom.theme_manage_use_palette_colors"),
        SettingsSearchItem("custom.preferred_contrast", SettingsSearchPage.CustomTheme, R.string.preferred_contrast, groupIndex = 3, groupTitleRes = R.string.custom_theme_colors, parentId = "custom.theme_manage_use_palette_colors"),
        SettingsSearchItem("custom.material_version", SettingsSearchPage.CustomTheme, R.string.material_version, groupIndex = 3, groupTitleRes = R.string.custom_theme_colors, parentId = "custom.theme_manage_use_palette_colors"),
    )

    private val byId = (categories + items).associateBy { it.id }
    fun find(id: String): SettingsSearchItem? = byId[id]
}
