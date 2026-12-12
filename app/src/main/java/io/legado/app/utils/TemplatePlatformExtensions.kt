package io.legado.app.utils

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import com.google.gson.Gson
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale

val GSON: Gson = Gson()
val Context.externalFiles: File get() = getExternalFilesDir(null) ?: filesDir
fun Context.getCompatDrawable(@DrawableRes id: Int) = ContextCompat.getDrawable(this, id)
fun Context.sendToClip(text: String) {
    getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(null, text))
}
fun Context.toastOnUi(message: Int) = toastOnUi(getString(message))
fun Context.toastOnUi(message: CharSequence) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
fun Uri.isContentScheme() = scheme == "content"
fun Uri.takePersistablePermissionSafely(context: Context, flags: Int) = runCatching {
    context.contentResolver.takePersistableUriPermission(this, flags)
}
fun Uri.inputStream(context: Context): Result<InputStream> = runCatching {
    if (scheme == "file") File(requireNotNull(path)).inputStream()
    else requireNotNull(context.contentResolver.openInputStream(this))
}
fun String.isHex(): Boolean = all { it.digitToIntOrNull(16) != null }
fun <T> MutableList<T>.move(fromIndex: Int, toIndex: Int) { add(toIndex, removeAt(fromIndex)) }

object MD5Utils {
    fun md5Encode(input: InputStream): String {
        val digest = MessageDigest.getInstance("MD5")
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val length = input.read(buffer)
            if (length < 0) break
            digest.update(buffer, 0, length)
        }
        return digest.digest().joinToString("") { String.format(Locale.ROOT, "%02x", it.toInt() and 0xff) }
    }
}
