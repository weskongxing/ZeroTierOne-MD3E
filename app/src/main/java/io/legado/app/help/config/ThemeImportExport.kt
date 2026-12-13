package io.legado.app.help.config

import androidx.annotation.Keep
import io.legado.app.domain.model.settings.ThemeExportData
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
