package io.legado.app.feature.zerotier.system

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.util.Log

object RecentsCardController {
    private const val TAG = "RecentsCardController"

    fun apply(context: Context, hideFromRecents: Boolean) {
        val am = context.getSystemService(ActivityManager::class.java) ?: return
        runCatching {
            val tasks = am.appTasks
            if (tasks.isNotEmpty()) {
                tasks.forEach { task ->
                    task.setExcludeFromRecents(hideFromRecents)
                }
            } else if (context is Activity) {
                am.appTasks.firstOrNull()?.setExcludeFromRecents(hideFromRecents)
            }
        }.onFailure {
            Log.w(TAG, "Failed to update excludeFromRecents=$hideFromRecents", it)
        }
    }
}
