package io.legado.app.domain.model.settings

import androidx.annotation.Keep

@Keep
data class AppShellSettings(
    val themeMode: String = "0",
    val fontScale: Int = 10,
    val fontSort: Int = 0,
    val fontFolder: String = "",
    val composeEngine: String = "material",
    val showStatusBar: Boolean = true,
    val swipeAnimation: Boolean = true,
    val predictiveBackEnabled: Boolean = true,
    val showBottomView: Boolean = true,
    /** Oxygen 引擎下用主页面的横划顶栏代替底栏导航与各页顶栏。 */
    val usePagerTopBar: Boolean = false,
    val useFloatingBottomBar: Boolean = false,
    val useFloatingBottomBarLiquidGlass: Boolean = true,
    val tabletInterface: String = "auto",
    /** Reserved for features that connect a list/detail scene to the navigation graph. */
    val multiPaneMode: String = "auto",
    val labelVisibilityMode: String = "auto",
    val defaultHomePage: String = "home",
    val mainNavigationOrder: String = "home,second,my",
    val navExtended: Boolean = false,
    val navigationAnimationStyle: NavigationAnimationStyle = NavigationAnimationStyle.Default,
    /** 运行时导航动画总开关，仅由 `AppUiConfiguration.applyRuntimeOverrides()` 控制，不落库。 */
    val navigationAnimationEnabled: Boolean = true,
    val textAnimationLevel: TextAnimationLevel = TextAnimationLevel.Slide,
    val eInkGlobalMode: Boolean = false,
)

enum class TextAnimationLevel(val storedValue: String) {
    Slide("slide"),
    Off("off"),
    Subtle("subtle"),
    Standard("standard"),
    Strong("strong");

    companion object {
        fun fromStoredValue(value: String?): TextAnimationLevel =
            entries.firstOrNull { it.storedValue == value } ?: Slide
    }
}

enum class NavigationAnimationStyle(val storedValue: String) {
    Default("default"),
    Miuix("miuix"),
    Scale("scale");

    companion object {
        fun fromStoredValue(value: String?): NavigationAnimationStyle = when (value) {
            "mochi" -> Miuix
            "aosp" -> Scale
            else -> entries.firstOrNull { it.storedValue == value } ?: Default
        }
    }
}
