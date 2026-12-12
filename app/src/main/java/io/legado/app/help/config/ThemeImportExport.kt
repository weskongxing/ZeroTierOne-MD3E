package io.legado.app.help.config

import androidx.annotation.Keep
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import io.legado.app.domain.model.settings.ThemeExportData
import io.legado.app.utils.GSON
import splitties.init.appCtx
import java.io.File
import java.io.FileOutputStream
import kotlin.uuid.Uuid

/**
 * 轻量级主题导入导出系统
 * 将所有主题配置导出为JSON文件，方便分享和备份
 * 支持保存多个命名主题并在之间切换
 */
object ThemeImportExport {

    internal fun prepareForApply(
        data: ThemeExportData,
    ): PreparedTheme {
        val embeddedAssets = data.assets?.let { assets ->
            applyAssets(assets)
        } ?: AppliedThemeAssets()
        return PreparedTheme(
            data = data.copy(
                bgImageLight = embeddedAssets.paths["bgImageLight"] ?: data.bgImageLight,
                bgImageDark = embeddedAssets.paths["bgImageDark"] ?: data.bgImageDark,
                largeContainerBackgroundImageLight =
                    embeddedAssets.paths["largeContainerBackgroundImageLight"]
                        ?: data.largeContainerBackgroundImageLight,
                largeContainerBackgroundImageDark =
                    embeddedAssets.paths["largeContainerBackgroundImageDark"]
                        ?: data.largeContainerBackgroundImageDark,
                itemBackgroundImageLight = embeddedAssets.paths["itemBackgroundImageLight"]
                    ?: data.itemBackgroundImageLight,
                itemBackgroundImageDark = embeddedAssets.paths["itemBackgroundImageDark"]
                    ?: data.itemBackgroundImageDark,
                appFontPath = embeddedAssets.paths["appFontPath"] ?: data.appFontPath,
                assets = null,
            ),
            appliedAssets = embeddedAssets,
        )
    }

    private fun applyAssets(
        assets: Map<String, String>,
    ): AppliedThemeAssets {
        val allowedKeys = setOf(
            "bgImageLight", "bgImageDark", "largeContainerBackgroundImageLight", "largeContainerBackgroundImageDark",
            "itemBackgroundImageLight", "itemBackgroundImageDark", "appFontPath",
        )
        val paths = mutableMapOf<String, String>()
        val createdFiles = mutableListOf<File>()

        assets.forEach { (key, base64) ->
            if (key !in allowedKeys || base64.isBlank()) return@forEach
            try {
                val bytes = android.util.Base64.decode(base64, android.util.Base64.DEFAULT)
                val destFile = when {
                    key.startsWith("bgImage") -> {
                        val baseDir = appCtx.getExternalFilesDir(null) ?: appCtx.filesDir
                        val folder = File(baseDir, key)
                        folder.mkdirs()
                        File(folder, "theme_asset_${Uuid.random()}.jpg")
                    }

                    key.contains("BackgroundImage") -> {
                        val baseDir = appCtx.getExternalFilesDir(null) ?: appCtx.filesDir
                        val folder = File(baseDir, "container_background/$key")
                        folder.mkdirs()
                        File(folder, "theme_asset_${Uuid.random()}.png")
                    }

                    key == "appFontPath" -> {
                        val folder = File(appCtx.filesDir, "fonts")
                        folder.mkdirs()
                        File(folder, "theme_font_${Uuid.random()}.ttf")
                    }

                    else -> null
                }

                destFile?.let { file ->
                    createdFiles += file
                    FileOutputStream(file).use { it.write(bytes) }
                    paths[key] = file.absolutePath
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        return AppliedThemeAssets(
            paths = paths,
            createdFiles = createdFiles,
        )
    }

    internal fun prepareLegacyJson(json: String): PreparedTheme? {
        return try {
            val data = parseThemeData(json) ?: return null
            prepareForApply(data)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private fun parseThemeData(json: String): ThemeExportData? {
        val root = JsonParser.parseString(json).asJsonObject
        return when {
            root.has("appTheme") && root.has("themeMode") ->
                GSON.fromJson(root, ThemeExportData::class.java)

            root.has("a") && root.has("A") && root.has("y0") ->
                parseObfuscatedThemeV1(root)

            else -> null
        }
    }

    internal fun parseLegacyThemeData(json: String): ThemeExportData? = parseThemeData(json)

    /**
     * 兼容曾由 R8 混淆字段名导出的主题配置。
     * 该映射对应加入首页开关、但尚未加入导航顺序和日夜独立配色的旧格式。
     */
    private fun parseObfuscatedThemeV1(root: JsonObject): ThemeExportData {
        val assetsType = object : TypeToken<Map<String, String>>() {}.type
        return ThemeExportData(
            appTheme = root.string("a", "0"),
            themeMode = root.string("b", "0"),
            isPureBlack = root.boolean("c"),
            composeEngine = root.string("d", "material"),
            paletteStyle = root.string("e", "tonalSpot"),
            materialVersion = root.string("f", "material3"),
            customMode = root.nullableString("g"),
            customContrast = root.string("h", "Default"),
            isPredictiveBackEnabled = root.boolean("j", true),
            fontScale = root.int("k", 10),
            enableDeepPersonalization = root.boolean("l"),
            cPrimary = root.int("m"),
            cNPrimary = root.int("n"),
            themeColor = root.int("o"),
            secondaryThemeColor = root.int("p"),
            primaryTextColor = root.int("q"),
            secondaryTextColor = root.int("r"),
            themeBackgroundColor = root.int("s"),
            labelContainerColor = root.int("t"),
            containerOpacity = root.int("v", 100),
            enableItemDivider = root.boolean("w"),
            itemDividerWidth = root.float("x", 1f),
            itemDividerLength = root.float("y", 80f),
            itemDividerColor = root.int("z"),
            enableBlur = root.boolean("A"),
            enableProgressiveBlur = root.boolean("B"),
            topBarBlurRadius = root.int("C", 24),
            bottomBarBlurRadius = root.int("D", 8),
            topBarBlurAlpha = root.int("E", 73),
            bottomBarBlurAlpha = root.int("F", 40),
            bottomBarLensRadius = root.float("G", 24f),
            topBarOpacity = root.int("H", 100),
            bottomBarOpacity = root.int("I", 100),
            showStatusBar = root.boolean("O", true),
            swipeAnimation = root.boolean("P", true),
            showBottomView = root.boolean("Q", true),
            useFloatingBottomBar = root.boolean("R"),
            useFloatingBottomBarLiquidGlass = root.boolean("S"),
            tabletInterface = root.string("T", "auto"),
            labelVisibilityMode = root.string("U", "auto"),
            defaultHomePage = root.string("V", "home"),
            useMiuixMonet = root.boolean("b0"),
            useFlexibleTopAppBar = root.boolean("c0", true),
            bgImageLight = root.nullableString("d0"),
            bgImageDark = root.nullableString("e0"),
            bgImageBlurring = root.int("f0"),
            bgImageNBlurring = root.int("g0"),
            appFontPath = root.nullableString("h0"),
            assets = root.get("y0")?.takeUnless { it.isJsonNull }?.let {
                GSON.fromJson(it, assetsType)
            },
        )
    }

    private fun JsonObject.string(key: String, default: String = ""): String =
        get(key)?.takeUnless { it.isJsonNull }?.asString ?: default

    private fun JsonObject.nullableString(key: String): String? =
        get(key)?.takeUnless { it.isJsonNull }?.asString

    private fun JsonObject.boolean(key: String, default: Boolean = false): Boolean =
        get(key)?.takeUnless { it.isJsonNull }?.asBoolean ?: default

    private fun JsonObject.int(key: String, default: Int = 0): Int =
        get(key)?.takeUnless { it.isJsonNull }?.asInt ?: default

    private fun JsonObject.float(key: String, default: Float = 0f): Float =
        get(key)?.takeUnless { it.isJsonNull }?.asFloat ?: default

}

/**
 * 已保存的主题
 */
@Keep
data class SavedTheme(
    val name: String,
    val data: ThemeExportData,
    val packageRootPath: String? = null,
    val packageManifest: ThemePackageManifest? = null,
)

internal data class AppliedThemeAssets(
    val paths: Map<String, String> = emptyMap(),
    val createdFiles: List<File> = emptyList(),
)

internal data class PreparedTheme(
    val data: ThemeExportData,
    val appliedAssets: AppliedThemeAssets,
)
