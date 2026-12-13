package io.legado.app.feature.zerotier.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class ZeroTierStore(private val context: Context) {

    companion object {
        private const val TAG = "ZeroTierStore"
        private const val STATE_FILE_NAME = "zt_md3e_state.json"
        const val CUSTOM_PLANET_FILE_NAME = "planet.custom"
        const val MAX_TILE_SLOTS = 8
    }

    private val json = Json {
        prettyPrint = false
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val stateFile = File(context.filesDir, STATE_FILE_NAME)
    private val writeLock = Any()
    private val ioMutex = Mutex()

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<PersistedState> = _state.asStateFlow()

    val currentState: PersistedState
        get() = _state.value

    private fun loadInitialState(): PersistedState {
        if (!stateFile.exists()) return PersistedState()
        return runCatching {
            val bytes = AtomicFile(stateFile).readFully()
            json.decodeFromString<PersistedState>(bytes.decodeToString())
        }.onFailure {
            Log.e(TAG, "Failed to read state file, falling back to default", it)
        }.getOrDefault(PersistedState())
    }

    private fun persist(newState: PersistedState) {
        synchronized(writeLock) {
            _state.value = newState
            val atomic = AtomicFile(stateFile)
            var stream: java.io.FileOutputStream? = null
            try {
                stream = atomic.startWrite()
                stream.write(json.encodeToString(PersistedState.serializer(), newState).encodeToByteArray())
                atomic.finishWrite(stream)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to persist state", e)
                if (stream != null) atomic.failWrite(stream)
            }
        }
    }

    fun updateState(transform: (PersistedState) -> PersistedState): PersistedState {
        synchronized(writeLock) {
            val updated = transform(_state.value)
            persist(updated)
            return updated
        }
    }

    fun upsertNetwork(record: NetworkRecord) {
        updateState { s ->
            val existingIndex = s.networks.indexOfFirst { it.networkId == record.networkId }
            val nextList = if (existingIndex >= 0) {
                s.networks.toMutableList().apply { set(existingIndex, record) }
            } else {
                s.networks + record
            }
            s.copy(networks = nextList)
        }
    }

    fun updateNetworkName(networkId: Long, name: String) {
        if (name.isBlank()) return
        updateState { s ->
            val nextList = s.networks.map {
                if (it.networkId == networkId && it.name != name) it.copy(name = name) else it
            }
            s.copy(networks = nextList)
        }
    }

    fun markNetworkConnected(networkId: Long) {
        val now = System.currentTimeMillis()
        updateState { s ->
            val nextList = s.networks.map {
                if (it.networkId == networkId) it.copy(lastConnectedAt = now) else it
            }
            s.copy(networks = nextList)
        }
    }

    fun deleteNetwork(networkId: Long): List<Int> {
        val freedSlots = mutableListOf<Int>()
        updateState { s ->
            s.tileSlots.filter { it.networkId == networkId }.forEach { freedSlots.add(it.slotIndex) }
            s.copy(
                networks = s.networks.filterNot { it.networkId == networkId },
                tileSlots = s.tileSlots.filterNot { it.networkId == networkId }
            )
        }
        return freedSlots
    }

    fun findNetwork(networkId: Long): NetworkRecord? =
        _state.value.networks.firstOrNull { it.networkId == networkId }

    fun upsertMoon(moon: MoonOrbitRecord) {
        updateState { s ->
            val filtered = s.moons.filterNot { it.worldId == moon.worldId }
            s.copy(moons = filtered + moon)
        }
    }

    fun removeMoon(worldId: Long) {
        updateState { s ->
            val moon = s.moons.firstOrNull { it.worldId == worldId }
            if (moon != null) {
                val moonFile = File(context.filesDir, "moons.d/${moon.worldIdHex.padStart(16, '0')}.moon")
                if (moonFile.exists()) moonFile.delete()
            }
            s.copy(moons = s.moons.filterNot { it.worldId == worldId })
        }
    }

    fun importMoonBytes(fileName: String, bytes: ByteArray): Result<MoonOrbitRecord> {
        if (bytes.size < 16) return Result.failure(IllegalArgumentException("Moon 文件内容过短"))
        val hexPrefix = fileName.substringBeforeLast('.').lowercase().filter { it in '0'..'9' || it in 'a'..'f' }
        val worldHex = when {
            hexPrefix.length >= 10 -> hexPrefix.takeLast(10)
            else -> return Result.failure(IllegalArgumentException("文件名需包含 10 位或 16 位十六进制 World ID (如 000000xxxxxxxxxx.moon)"))
        }
        val worldId = ZeroTierValidators.parseNodeOrMoonId(worldHex)
            ?: return Result.failure(IllegalArgumentException("无法解析 Moon World ID: $worldHex"))
        val moonsDir = File(context.filesDir, "moons.d").apply { mkdirs() }
        val targetFile = File(moonsDir, "${worldHex.padStart(16, '0')}.moon")
        targetFile.writeBytes(bytes)
        val record = MoonOrbitRecord(
            worldId = worldId,
            worldIdHex = worldHex,
            seed = worldId,
            seedHex = worldHex,
            label = fileName,
            fromFile = true
        )
        upsertMoon(record)
        return Result.success(record)
    }

    fun allocateTileSlot(networkId: Long, customLabel: String = ""): Result<QuickTileSlot> {
        val current = _state.value
        val network = current.networks.firstOrNull { it.networkId == networkId }
            ?: return Result.failure(IllegalArgumentException("网络不存在"))
        val existing = current.tileSlots.firstOrNull { it.networkId == networkId }
        if (existing != null) {
            val updated = existing.copy(customLabel = customLabel.trim())
            updateState { s ->
                s.copy(tileSlots = s.tileSlots.map { if (it.slotIndex == existing.slotIndex) updated else it })
            }
            return Result.success(updated)
        }
        val usedSlots = current.tileSlots.map { it.slotIndex }.toSet()
        val freeSlot = (1..MAX_TILE_SLOTS).firstOrNull { it !in usedSlots }
            ?: return Result.failure(IllegalStateException("已达到最大快捷开关槽位上限 ($MAX_TILE_SLOTS 个)"))
        val slot = QuickTileSlot(
            slotIndex = freeSlot,
            networkId = network.networkId,
            networkIdHex = network.networkIdHex,
            customLabel = customLabel.trim()
        )
        updateState { s ->
            s.copy(tileSlots = (s.tileSlots + slot).sortedBy { it.slotIndex })
        }
        return Result.success(slot)
    }

    fun updateTileSlotLabel(slotIndex: Int, customLabel: String) {
        updateState { s ->
            s.copy(
                tileSlots = s.tileSlots.map {
                    if (it.slotIndex == slotIndex) it.copy(customLabel = customLabel.trim()) else it
                }
            )
        }
    }

    fun removeTileSlot(slotIndex: Int) {
        updateState { s ->
            s.copy(tileSlots = s.tileSlots.filterNot { it.slotIndex == slotIndex })
        }
    }

    fun getTileSlot(slotIndex: Int): QuickTileSlot? =
        _state.value.tileSlots.firstOrNull { it.slotIndex == slotIndex }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        updateState { s -> s.copy(settings = transform(s.settings)) }
    }

    fun updateAppearance(transform: (AppearanceSettings) -> AppearanceSettings) {
        updateState { s ->
            s.copy(settings = s.settings.copy(appearance = transform(s.settings.appearance)))
        }
    }

    fun saveCustomPlanetBytes(bytes: ByteArray, sourceLabel: String): Result<Unit> {
        if (bytes.size < 64) {
            return Result.failure(IllegalArgumentException("Planet 文件大小异常 (${bytes.size} bytes)"))
        }
        return runCatching {
            val target = File(context.filesDir, CUSTOM_PLANET_FILE_NAME)
            target.writeBytes(bytes)
            updateSettings {
                it.copy(useCustomPlanet = true, customPlanetSource = sourceLabel)
            }
        }
    }

    fun hasCustomPlanetFile(): Boolean {
        val f = File(context.filesDir, CUSTOM_PLANET_FILE_NAME)
        return f.exists() && f.length() >= 64
    }

    suspend fun downloadCustomPlanet(urlStr: String): Result<Unit> = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            runCatching {
                val url = URL(urlStr.trim())
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = 15_000
                    requestMethod = "GET"
                }
                try {
                    if (conn.responseCode !in 200..299) {
                        error("HTTP ${conn.responseCode}: 下载 Planet 文件失败")
                    }
                    val bytes = conn.inputStream.use { it.readBytes() }
                    saveCustomPlanetBytes(bytes, urlStr.trim()).getOrThrow()
                } finally {
                    conn.disconnect()
                }
            }
        }
    }

    fun resetIdentityFiles() {
        val targets = listOf("identity.public", "identity.secret")
        targets.forEach { name ->
            val f = File(context.filesDir, name)
            if (f.exists()) f.delete()
        }
        updateSettings { it.copy(nodeIdHex = "") }
    }
}
