package io.legado.app.help.config

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.Keep
import com.google.gson.JsonParser
import com.google.gson.annotations.SerializedName
import io.legado.app.R
import io.legado.app.domain.gateway.ThemePackageSettingsGateway
import io.legado.app.domain.model.settings.ThemeExportData
import io.legado.app.utils.GSON
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.URLEncoder
import kotlin.uuid.Uuid
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class ThemePackageManager(
    private val context: Context,
    private val themePackageSettingsGateway: ThemePackageSettingsGateway,
) {

    private val stateTransaction = ThemeStateTransaction(
        exportSettings = themePackageSettingsGateway::exportCurrent,
        applySettings = ::applyThemeSettings,
    )

    companion object {
        const val FILE_EXTENSION = "zip"
        private const val FORMAT_VERSION = 1
        private const val MANIFEST_PATH = "manifest.json"
        private const val SAVED_THEME_DIR = "saved_themes"
        private const val MAX_ENTRY_COUNT = 4_096
        private const val MAX_ENTRY_BYTES = 64L * 1024 * 1024
        private const val MAX_TOTAL_BYTES = 512L * 1024 * 1024

        private const val ASSET_BACKGROUND_LIGHT = "background.light"
        private const val ASSET_BACKGROUND_DARK = "background.dark"
        private const val ASSET_CONTAINER_LARGE_LIGHT = "container.large.light"
        private const val ASSET_CONTAINER_LARGE_DARK = "container.large.dark"
        private const val ASSET_CONTAINER_ITEM_LIGHT = "container.item.light"
        private const val ASSET_CONTAINER_ITEM_DARK = "container.item.dark"
        private const val ASSET_FONT = "font.app"
    }

    suspend fun exportPackage(
        uri: Uri,
        themeName: String? = null,
        themeData: ThemeExportData? = null,
        savedTheme: SavedTheme? = null,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runSuspendCatching {
            val savedRoot = savedTheme?.packageRootPath?.let(::File)
            if (savedRoot?.isDirectory == true && savedTheme.packageManifest != null) {
                exportSavedThemeFolder(uri, savedRoot)
                return@runSuspendCatching
            }

            val rawConfig = themeData ?: themePackageSettingsGateway.exportCurrent()
            context.contentResolver.openOutputStream(uri)?.use { output ->
                ZipOutputStream(BufferedOutputStream(output)).use { zip ->
                    val assetEntries = exportAssets(zip, rawConfig)
                    val manifest = ThemePackageManifest(
                        formatVersion = FORMAT_VERSION,
                        name = themeName,
                        config = rawConfig.toPortableConfig(),
                        assets = assetEntries,
                    )
                    zip.writeEntry(
                        MANIFEST_PATH,
                        GSON.toJson(manifest).byteInputStream(),
                    )
                }
            } ?: error("无法创建主题包")
        }
    }

    suspend fun importPackage(uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runSuspendCatching {
            val tempRoot = File(context.cacheDir, "theme_import/${Uuid.random()}")
            val copiedAssets = mutableListOf<File>()
            try {
                extractPackage(uri, tempRoot)
                val manifestFile = resolvePackageFile(tempRoot, MANIFEST_PATH)
                val manifestJson = manifestFile.readText()
                val manifestRoot = JsonParser.parseString(manifestJson).asJsonObject
                require(manifestRoot.has("formatVersion") && manifestRoot.has("config")) {
                    "主题包清单不完整"
                }
                val manifest = GSON.fromJson(manifestJson, ThemePackageManifest::class.java)
                require(manifest.formatVersion == FORMAT_VERSION) {
                    "不支持的主题包版本: ${manifest.formatVersion}"
                }

                val localAssets = importAssets(
                    root = tempRoot,
                    entries = manifest.assets,
                    copiedFiles = copiedAssets,
                )
                stateTransaction.run {
                    applyThemeSettings(
                        manifest.config.copy(
                            bgImageLight = localAssets[ASSET_BACKGROUND_LIGHT],
                            bgImageDark = localAssets[ASSET_BACKGROUND_DARK],
                            largeContainerBackgroundImageLight =
                                localAssets[ASSET_CONTAINER_LARGE_LIGHT],
                            largeContainerBackgroundImageDark =
                                localAssets[ASSET_CONTAINER_LARGE_DARK],
                            itemBackgroundImageLight = localAssets[ASSET_CONTAINER_ITEM_LIGHT],
                            itemBackgroundImageDark = localAssets[ASSET_CONTAINER_ITEM_DARK],
                            appFontPath = localAssets[ASSET_FONT],
                            assets = null,
                        )
                    )
                    saveTheme(uniqueSavedThemeName(importedThemeName(uri, manifest.name)))
                    Unit
                }
            } catch (error: Exception) {
                copiedAssets.forEach(File::delete)
                throw error
            } finally {
                tempRoot.deleteRecursively()
            }
        }
    }

    suspend fun importLegacyJson(uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runSuspendCatching {
            val json = context.contentResolver.openInputStream(uri)?.use {
                it.bufferedReader().readText()
            } ?: error("无法读取旧主题配置")
            val preparedTheme = ThemeImportExport.prepareLegacyJson(json)
                ?: error("旧主题配置格式无效或字段已被混淆")
            try {
                stateTransaction.run {
                    applyThemeSettings(preparedTheme.data)
                    saveTheme(uniqueSavedThemeName(importedThemeName(uri)))
                    Unit
                }
            } catch (error: Exception) {
                preparedTheme.appliedAssets.createdFiles.forEach(File::delete)
                throw error
            }
        }
    }

    suspend fun loadSavedThemes(): List<SavedTheme> = withContext(Dispatchers.IO) {
        savedThemesRoot.mkdirs()
        savedThemesRoot
            .listFiles()
            .orEmpty()
            .filter(File::isDirectory)
            .filterNot { it.name.endsWith(".tmp") }
            .mapNotNull(::readSavedThemeFolder)
    }

    suspend fun hasLegacySavedThemes(): Boolean = withContext(Dispatchers.IO) {
        savedThemesRoot.listFiles().orEmpty().any { it.isFile && it.extension == "json" }
    }

    suspend fun migrateLegacySavedThemes(): LegacyThemeMigrationResult =
        withContext(Dispatchers.IO) {
            var migratedCount = 0
            var failedCount = 0
            savedThemesRoot.listFiles().orEmpty()
                .filter { it.isFile && it.extension == "json" }
                .forEach { file ->
                    runCatching {
                        val data = ThemeImportExport.parseLegacyThemeData(file.readText())
                            ?: error("Unsupported legacy theme: ${file.name}")
                        saveTheme(
                            name = uniqueSavedThemeName(file.nameWithoutExtension),
                            data = data,
                        )
                        check(file.delete()) { "Unable to remove migrated theme: ${file.name}" }
                    }.onSuccess {
                        migratedCount++
                    }.onFailure {
                        failedCount++
                    }
                }
            LegacyThemeMigrationResult(migratedCount, failedCount)
        }

    suspend fun saveTheme(
        name: String,
        data: ThemeExportData? = null,
    ): SavedTheme = withContext(Dispatchers.IO) {
        saveThemeFolder(name, data ?: themePackageSettingsGateway.exportCurrent())
    }

    suspend fun deleteSavedTheme(theme: SavedTheme): Result<Unit> = withContext(Dispatchers.IO) {
        runSuspendCatching {
            val folder = theme.packageRootPath
                ?.let(::File)
                ?.takeIf(File::exists)
                ?: savedThemeDir(theme.name).takeIf(File::exists)
            if (folder != null && !folder.deleteRecursively()) {
                error("Failed to delete saved theme: ${theme.name}")
            }

        }
    }

    suspend fun applySavedTheme(theme: SavedTheme): Result<Unit> =
        withContext(Dispatchers.IO) {
            runSuspendCatching {
                val packageRoot = requireNotNull(theme.packageRootPath?.let(::File)) {
                    "Saved theme folder is missing: ${theme.name}"
                }
                val packageManifest = requireNotNull(theme.packageManifest) {
                    "Saved theme manifest is missing: ${theme.name}"
                }
                require(packageRoot.isDirectory) {
                    "Saved theme folder does not exist: ${theme.name}"
                }
                stateTransaction.run {
                    applySavedThemeFolder(packageRoot, packageManifest)
                }
            }
        }

    private val savedThemesRoot: File
        get() = File(context.filesDir, SAVED_THEME_DIR)

    private fun readSavedThemeFolder(root: File): SavedTheme? {
        return runCatching {
            val manifestFile = resolvePackageFile(root, MANIFEST_PATH)
            if (!manifestFile.isFile) return null
            val manifestJson = manifestFile.readText()
            val manifest = GSON.fromJson(manifestJson, ThemePackageManifest::class.java)
            require(manifest.formatVersion == FORMAT_VERSION) {
                "Unsupported saved theme version: ${manifest.formatVersion}"
            }
            val localAssets = resolveSavedAssets(root, manifest.assets)
            val data = manifest.config.copy(
                bgImageLight = localAssets[ASSET_BACKGROUND_LIGHT],
                bgImageDark = localAssets[ASSET_BACKGROUND_DARK],
                largeContainerBackgroundImageLight = localAssets[ASSET_CONTAINER_LARGE_LIGHT],
                largeContainerBackgroundImageDark = localAssets[ASSET_CONTAINER_LARGE_DARK],
                itemBackgroundImageLight = localAssets[ASSET_CONTAINER_ITEM_LIGHT],
                itemBackgroundImageDark = localAssets[ASSET_CONTAINER_ITEM_DARK],
                appFontPath = localAssets[ASSET_FONT],
                assets = null,
            )
            SavedTheme(
                name = manifest.name?.takeIf(String::isNotBlank) ?: root.name,
                data = data,
                packageRootPath = root.absolutePath,
                packageManifest = manifest,
            )
        }.getOrNull()
    }

    private fun saveThemeFolder(
        name: String,
        data: ThemeExportData,
    ): SavedTheme {
        savedThemesRoot.mkdirs()
        val targetRoot = savedThemeDir(name)
        val tempRoot = File(savedThemesRoot, "${targetRoot.name}_${Uuid.random()}.tmp")
        tempRoot.mkdirs()
        try {
            val assetEntries = copyAssetsToFolder(tempRoot, data)
            val manifest = ThemePackageManifest(
                formatVersion = FORMAT_VERSION,
                name = name,
                config = data.toSavedConfig(),
                assets = assetEntries,
            )
            writeSavedManifest(tempRoot, manifest)
            if (targetRoot.exists() && !targetRoot.deleteRecursively()) {
                error("Failed to replace saved theme: $name")
            }
            if (!tempRoot.renameTo(targetRoot)) {
                tempRoot.copyRecursively(targetRoot, overwrite = true)
                tempRoot.deleteRecursively()
            }
            File(savedThemesRoot, "$name.json").takeIf { it.canonicalFile.parentFile == savedThemesRoot.canonicalFile }?.delete()
            return readSavedThemeFolder(targetRoot) ?: SavedTheme(name = name, data = data)
        } catch (error: Exception) {
            tempRoot.deleteRecursively()
            throw error
        }
    }

    private fun exportSavedThemeFolder(
        uri: Uri,
        root: File,
    ) {
        context.contentResolver.openOutputStream(uri)?.use { output ->
            ZipOutputStream(BufferedOutputStream(output)).use { zip ->
                root.walkTopDown()
                    .filter(File::isFile)
                    .forEach { file ->
                        val entryPath = root.toPath()
                            .relativize(file.toPath())
                            .toString()
                            .replace(File.separatorChar, '/')
                        file.inputStream().use { input ->
                            zip.writeEntry(entryPath, input)
                        }
                    }
            }
        } ?: error("Unable to create theme package")
    }

    private suspend fun applySavedThemeFolder(
        root: File,
        manifest: ThemePackageManifest,
    ) {
        val copiedAssets = mutableListOf<File>()
        try {
            val localAssets = importAssets(root, manifest.assets, copiedAssets)
            applyThemeSettings(
                data = manifest.config.copy(
                    bgImageLight = localAssets[ASSET_BACKGROUND_LIGHT],
                    bgImageDark = localAssets[ASSET_BACKGROUND_DARK],
                    largeContainerBackgroundImageLight =
                        localAssets[ASSET_CONTAINER_LARGE_LIGHT],
                    largeContainerBackgroundImageDark =
                        localAssets[ASSET_CONTAINER_LARGE_DARK],
                    itemBackgroundImageLight = localAssets[ASSET_CONTAINER_ITEM_LIGHT],
                    itemBackgroundImageDark = localAssets[ASSET_CONTAINER_ITEM_DARK],
                    appFontPath = localAssets[ASSET_FONT],
                    assets = null,
                ),
            )
        } catch (error: Exception) {
            copiedAssets.forEach(File::delete)
            throw error
        }
    }

    private fun copyAssetsToFolder(
        root: File,
        config: ThemeExportData,
    ): Map<String, String> {
        val result = linkedMapOf<String, String>()
        assetSources(config).forEach { source ->
            val path = source.sourcePath?.takeIf(String::isNotBlank)
            if (path != null) {
                val extension = sourceExtension(path, source.key)
                val entryPath = "${source.entryBase}.$extension"
                val copied = runCatching {
                    openSource(path).use { input ->
                        input.copyToPackageFile(root, entryPath)
                    }
                }.isSuccess
                if (copied) {
                    result[source.key] = entryPath
                } else if (config.assets?.get(source.legacyAssetKey).isNullOrBlank()) {
                    error("无法读取主题资源: $path")
                }
            }
        }
        copyEmbeddedAssetsToFolder(root, config, result)
        return result
    }

    private fun copyEmbeddedAssetsToFolder(
        root: File,
        config: ThemeExportData,
        result: MutableMap<String, String>,
    ) {
        val sources = mapOf(
            "bgImageLight" to AssetSource(ASSET_BACKGROUND_LIGHT, null, "assets/background/light"),
            "bgImageDark" to AssetSource(ASSET_BACKGROUND_DARK, null, "assets/background/dark"),
            "largeContainerBackgroundImageLight" to AssetSource(
                ASSET_CONTAINER_LARGE_LIGHT,
                null,
                "assets/container/large/light",
            ),
            "largeContainerBackgroundImageDark" to AssetSource(
                ASSET_CONTAINER_LARGE_DARK,
                null,
                "assets/container/large/dark",
            ),
            "itemBackgroundImageLight" to AssetSource(
                ASSET_CONTAINER_ITEM_LIGHT,
                null,
                "assets/container/item/light",
            ),
            "itemBackgroundImageDark" to AssetSource(
                ASSET_CONTAINER_ITEM_DARK,
                null,
                "assets/container/item/dark",
            ),
            "appFontPath" to AssetSource(ASSET_FONT, null, "assets/fonts/app"),
        )
        config.assets.orEmpty().forEach { (legacyKey, base64) ->
            val source = sources[legacyKey] ?: return@forEach
            if (source.key in result || base64.isBlank()) return@forEach
            val extension = if (source.key == ASSET_FONT) "ttf" else "img"
            val entryPath = "${source.entryBase}.$extension"
            val target = resolvePackageFile(root, entryPath)
            target.parentFile?.mkdirs()
            FileOutputStream(target).use { output ->
                output.write(android.util.Base64.decode(base64, android.util.Base64.DEFAULT))
            }
            result[source.key] = entryPath
        }
    }

    private fun resolveSavedAssets(
        root: File,
        entries: Map<String, String>,
    ): Map<String, String> {
        return entries.mapNotNull { (key, entryPath) ->
            val source = resolvePackageFile(root, entryPath)
            if (source.isFile) key to source.absolutePath else null
        }.toMap()
    }

    private fun savedThemeDir(name: String): File {
        val encoded = URLEncoder.encode(name, Charsets.UTF_8.name())
            .ifBlank { "theme" }
        return File(savedThemesRoot, "theme_$encoded")
    }

    private fun writeSavedManifest(
        root: File,
        manifest: ThemePackageManifest,
    ) {
        val manifestFile = resolvePackageFile(root, MANIFEST_PATH)
        manifestFile.parentFile?.mkdirs()
        manifestFile.writeText(GSON.toJson(manifest))
    }

    private fun exportAssets(
        zip: ZipOutputStream,
        config: ThemeExportData,
    ): Map<String, String> {
        val result = linkedMapOf<String, String>()
        assetSources(config).forEach { source ->
            val path = source.sourcePath?.takeIf(String::isNotBlank) ?: return@forEach
            val extension = sourceExtension(path, source.key)
            val entryPath = "${source.entryBase}.$extension"
            openSource(path).use { input ->
                zip.writeEntry(entryPath, input)
            }
            result[source.key] = entryPath
        }
        return result
    }

    private fun importAssets(
        root: File,
        entries: Map<String, String>,
        copiedFiles: MutableList<File>,
    ): Map<String, String> {
        return entries.mapNotNull { (key, entryPath) ->
            val source = resolvePackageFile(root, entryPath)
            require(source.isFile) { "主题资源不存在: $entryPath" }
            val extension = sourceExtension(source.absolutePath, key)
            val targetDir = when (key) {
                ASSET_BACKGROUND_LIGHT, ASSET_BACKGROUND_DARK,
                ASSET_CONTAINER_LARGE_LIGHT, ASSET_CONTAINER_LARGE_DARK,
                ASSET_CONTAINER_ITEM_LIGHT, ASSET_CONTAINER_ITEM_DARK -> {
                    File(context.getExternalFilesDir(null) ?: context.filesDir, "theme_assets")
                }

                ASSET_FONT -> File(context.filesDir, "fonts")
                else -> return@mapNotNull null
            }.apply { mkdirs() }
            val target = File(
                targetDir,
                "theme_${key.substringAfterLast('.')}_${Uuid.random()}.$extension",
            )
            source.copyTo(target)
            copiedFiles += target
            key to target.absolutePath
        }.toMap()
    }

    private suspend fun applyThemeSettings(data: ThemeExportData) = themePackageSettingsGateway.applyAndAwait(data)

    private fun uniqueSavedThemeName(name: String): String {
        if (!savedThemeDir(name).exists()) return name
        var index = 2
        while (savedThemeDir("$name $index").exists()) index++
        return "$name $index"
    }

    private fun importedThemeName(
        uri: Uri,
        packageName: String? = null,
    ): String {
        val displayName = context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
        val rawName = packageName
            ?.takeIf(String::isNotBlank)
            ?: displayName?.substringBeforeLast('.')
            ?: uri.lastPathSegment?.substringBeforeLast('.')
            ?: context.getString(R.string.import_theme)
        return rawName
            .replace(Regex("""[\\/:*?"<>|]"""), "_")
            .trim()
            .trim('.')
            .ifBlank { context.getString(R.string.import_theme) }
    }

    private fun extractPackage(uri: Uri, root: File) {
        root.mkdirs()
        var entryCount = 0
        var totalBytes = 0L
        val entryNames = mutableSetOf<String>()
        val input = context.contentResolver.openInputStream(uri)
            ?: error("无法读取主题包")
        ZipInputStream(BufferedInputStream(input)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entryCount++
                require(entryCount <= MAX_ENTRY_COUNT) { "主题包文件数量过多" }
                require(entryNames.add(entry.name.removeSuffix("/"))) {
                    "主题包包含重复路径: ${entry.name}"
                }
                val target = resolvePackageFile(root, entry.name)
                if (entry.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { output ->
                        totalBytes += zip.copyLimitedTo(
                            output = output,
                            maxEntryBytes = MAX_ENTRY_BYTES,
                            currentTotalBytes = totalBytes,
                        )
                    }
                    require(totalBytes <= MAX_TOTAL_BYTES) { "主题包解压后体积过大" }
                }
                zip.closeEntry()
            }
        }
        require(entryCount > 0) { "主题包为空" }
    }

    private fun resolvePackageFile(root: File, relativePath: String): File {
        val normalizedPath = relativePath.removeSuffix("/")
        require(normalizedPath.isNotBlank()) { "主题包包含空路径" }
        require(!normalizedPath.startsWith("/") && '\\' !in normalizedPath) {
            "主题包路径无效: $relativePath"
        }
        require(normalizedPath.split('/').none { it.isBlank() || it == "." || it == ".." }) {
            "主题包路径无效: $relativePath"
        }
        val canonicalRoot = root.canonicalFile
        val target = File(canonicalRoot, normalizedPath).canonicalFile
        require(target.path.startsWith(canonicalRoot.path + File.separator)) {
            "主题包路径越界: $relativePath"
        }
        return target
    }

    private fun ThemeExportData.toPortableConfig() = copy(
        bgImageLight = null,
        bgImageDark = null,
        largeContainerBackgroundImageLight = null,
        largeContainerBackgroundImageDark = null,
        itemBackgroundImageLight = null,
        itemBackgroundImageDark = null,
        appFontPath = null,
        assets = null,
    )

    private fun ThemeExportData.toSavedConfig() = toPortableConfig()

    private fun assetSources(config: ThemeExportData) = listOf(
        AssetSource(ASSET_BACKGROUND_LIGHT, config.bgImageLight, "assets/background/light"),
        AssetSource(ASSET_BACKGROUND_DARK, config.bgImageDark, "assets/background/dark"),
        AssetSource(
            ASSET_CONTAINER_LARGE_LIGHT,
            config.largeContainerBackgroundImageLight,
            "assets/container/large/light",
        ),
        AssetSource(
            ASSET_CONTAINER_LARGE_DARK,
            config.largeContainerBackgroundImageDark,
            "assets/container/large/dark",
        ),
        AssetSource(
            ASSET_CONTAINER_ITEM_LIGHT,
            config.itemBackgroundImageLight,
            "assets/container/item/light",
        ),
        AssetSource(
            ASSET_CONTAINER_ITEM_DARK,
            config.itemBackgroundImageDark,
            "assets/container/item/dark",
        ),
        AssetSource(ASSET_FONT, config.appFontPath, "assets/fonts/app"),
    )

    private fun openSource(path: String): InputStream {
        return if (path.startsWith("content://")) {
            context.contentResolver.openInputStream(Uri.parse(path))
                ?: error("无法读取主题资源")
        } else {
            File(path).inputStream()
        }
    }

    private fun sourceExtension(path: String, key: String): String {
        val fileName = Uri.parse(path).lastPathSegment.orEmpty()
        if (fileName.endsWith(".9.png", ignoreCase = true)) return "9.png"
        val candidate = fileName.substringAfterLast('.', "")
            .lowercase()
            .takeIf { it.matches(Regex("[a-z0-9]{1,8}")) }
        return candidate ?: if (key == ASSET_FONT) "ttf" else "img"
    }

    private fun ZipOutputStream.writeEntry(path: String, input: InputStream) {
        putNextEntry(ZipEntry(path))
        input.use { it.copyTo(this) }
        closeEntry()
    }

    private fun InputStream.copyToPackageFile(root: File, path: String) {
        val target = resolvePackageFile(root, path)
        target.parentFile?.mkdirs()
        FileOutputStream(target).use { output ->
            use { input -> input.copyTo(output) }
        }
    }

    private fun InputStream.copyLimitedTo(
        output: OutputStream,
        maxEntryBytes: Long,
        currentTotalBytes: Long,
    ): Long {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var entryBytes = 0L
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            entryBytes += read
            require(entryBytes <= maxEntryBytes) { "主题包单个文件过大" }
            require(currentTotalBytes + entryBytes <= MAX_TOTAL_BYTES) {
                "主题包解压后体积过大"
            }
            output.write(buffer, 0, read)
        }
        return entryBytes
    }

    private suspend inline fun <T> runSuspendCatching(
        crossinline block: suspend () -> T,
    ): Result<T> {
        return try {
            Result.success(block())
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    private data class AssetSource(
        val key: String,
        val sourcePath: String?,
        val entryBase: String,
    ) {
        val legacyAssetKey: String
            get() = when (key) {
                ASSET_BACKGROUND_LIGHT -> "bgImageLight"
                ASSET_BACKGROUND_DARK -> "bgImageDark"
                ASSET_CONTAINER_LARGE_LIGHT -> "largeContainerBackgroundImageLight"
                ASSET_CONTAINER_LARGE_DARK -> "largeContainerBackgroundImageDark"
                ASSET_CONTAINER_ITEM_LIGHT -> "itemBackgroundImageLight"
                ASSET_CONTAINER_ITEM_DARK -> "itemBackgroundImageDark"
                ASSET_FONT -> "appFontPath"
                else -> key
            }
    }

}

internal class ThemeStateTransaction(
    private val exportSettings: () -> ThemeExportData,
    private val applySettings: suspend (ThemeExportData) -> Unit,
) {
    suspend fun <T> run(block: suspend () -> T): T {
        val previousSettings = exportSettings()
        return try {
            block()
        } catch (error: Exception) {
            withContext(NonCancellable) {
                runCatching { applySettings(previousSettings) }
                    .exceptionOrNull()
                    ?.let(error::addSuppressed)
            }
            throw error
        }
    }
}

data class LegacyThemeMigrationResult(
    val migratedCount: Int,
    val failedCount: Int,
)

@Keep
data class ThemePackageManifest(
    @SerializedName("formatVersion")
    val formatVersion: Int = 1,
    @SerializedName("name")
    val name: String? = null,
    @SerializedName("config")
    val config: ThemeExportData = ThemeExportData(),
    @SerializedName("assets")
    val assets: Map<String, String> = emptyMap(),
)
