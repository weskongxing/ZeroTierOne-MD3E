package io.legado.app.feature.zerotier.vpn

import android.content.Context
import android.util.Log
import io.legado.app.feature.zerotier.data.ZeroTierStore
import com.zerotier.sdk.DataStoreGetListener
import com.zerotier.sdk.DataStorePutListener
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream

class ZeroTierDataStore(
    private val context: Context,
    private val store: ZeroTierStore
) : DataStoreGetListener, DataStorePutListener {

    companion object {
        private const val TAG = "ZeroTierDataStore"
        private const val FILE_PLANET = "planet"
    }

    private fun shouldHookPlanet(name: String): Boolean =
        name == FILE_PLANET &&
            store.currentState.settings.useCustomPlanet &&
            store.hasCustomPlanetFile()

    override fun onDataStorePut(name: String, buffer: ByteArray, secure: Boolean): Int {
        if (shouldHookPlanet(name)) {
            Log.d(TAG, "Custom planet active; preserving custom planet over core write")
            return 0
        }
        return try {
            val target = resolveFile(name, createParents = true)
            FileOutputStream(target).use { out ->
                out.write(buffer)
                out.flush()
            }
            0
        } catch (e: FileNotFoundException) {
            Log.e(TAG, "DataStore put not found: $name", e)
            -1
        } catch (e: Exception) {
            Log.e(TAG, "DataStore put failed: $name", e)
            -2
        }
    }

    override fun onDelete(name: String): Int {
        if (shouldHookPlanet(name)) return 0
        val target = resolveFile(name, createParents = false)
        val deleted = !target.exists() || target.delete()
        return if (deleted) 0 else 1
    }

    override fun onDataStoreGet(name: String, outBuffer: ByteArray): Long {
        val actualName = if (shouldHookPlanet(name)) ZeroTierStore.CUSTOM_PLANET_FILE_NAME else name
        return try {
            val target = resolveFile(actualName, createParents = false)
            if (!target.exists()) return -1L
            FileInputStream(target).use { input ->
                val read = input.read(outBuffer)
                if (read < 0) 0L else read.toLong()
            }
        } catch (e: FileNotFoundException) {
            -1L
        } catch (e: Exception) {
            Log.e(TAG, "DataStore get failed: $actualName", e)
            -2L
        }
    }

    private fun resolveFile(name: String, createParents: Boolean): File {
        val file = File(context.filesDir, name)
        if (createParents) {
            file.parentFile?.let { parent ->
                if (!parent.exists()) parent.mkdirs()
            }
        }
        return file
    }
}
