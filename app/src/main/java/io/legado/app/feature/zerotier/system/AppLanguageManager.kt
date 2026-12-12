package io.legado.app.feature.zerotier.system

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import io.legado.app.feature.zerotier.tiles.TileSlotManager
import java.util.Locale

object AppLanguageManager {

    const val LANG_SYSTEM = "system"
    const val LANG_ZH_CN = "zh-CN"
    const val LANG_ZH_TW = "zh-TW"
    const val LANG_EN = "en"

    private const val PREFS_NAME = "app_language_prefs"
    private const val KEY_LANGUAGE = "app_language"

    fun getLanguageTag(context: Context): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val locales = context.getSystemService(LocaleManager::class.java)?.applicationLocales
            if (locales != null) {
                if (locales.isEmpty) return LANG_SYSTEM
                return normalizeTag(locales[0].toLanguageTag())
            }
        }
        val stored = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LANGUAGE, LANG_SYSTEM)
        return normalizeTag(stored)
    }

    fun setLanguageTag(activity: Activity?, context: Context, rawTag: String) {
        val tag = normalizeTag(rawTag)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LANGUAGE, tag)
            .apply()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val localeManager = context.getSystemService(LocaleManager::class.java)
            if (localeManager != null) {
                val targetList = if (tag == LANG_SYSTEM) {
                    LocaleList.getEmptyLocaleList()
                } else {
                    LocaleList.forLanguageTags(tag)
                }
                if (localeManager.applicationLocales != targetList) {
                    localeManager.applicationLocales = targetList
                }
                TileSlotManager.requestRefreshAll(context)
                return
            }
        }

        applyLegacyDefaultLocale(tag)
        TileSlotManager.requestRefreshAll(context)
        activity?.recreate()
    }

    fun wrapContext(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return base
        }
        val tag = base.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LANGUAGE, LANG_SYSTEM)
            ?.let(::normalizeTag)
            ?: LANG_SYSTEM
        if (tag == LANG_SYSTEM) return base
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration).apply {
            setLocale(locale)
            setLocales(LocaleList(locale))
        }
        return base.createConfigurationContext(config)
    }

    fun localizedContext(context: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val locales = context.getSystemService(LocaleManager::class.java)?.applicationLocales
            if (locales != null && !locales.isEmpty) {
                val config = Configuration(context.resources.configuration).apply {
                    setLocales(locales)
                }
                return context.createConfigurationContext(config)
            }
            return context
        }
        return wrapContext(context)
    }

    fun findActivity(context: Context): Activity? {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return null
    }

    private fun applyLegacyDefaultLocale(tag: String) {
        val locale = if (tag == LANG_SYSTEM) {
            LocaleList.getDefault().takeIf { !it.isEmpty }?.get(0) ?: Locale.getDefault()
        } else {
            Locale.forLanguageTag(tag)
        }
        Locale.setDefault(locale)
    }

    private fun normalizeTag(tag: String?): String {
        if (tag.isNullOrBlank() || tag.equals(LANG_SYSTEM, ignoreCase = true)) return LANG_SYSTEM
        val lower = tag.lowercase(Locale.ROOT)
        return when {
            lower.startsWith("zh-tw") || lower.startsWith("zh-hk") || lower.startsWith("zh-hant") -> LANG_ZH_TW
            lower.startsWith("zh") -> LANG_ZH_CN
            lower.startsWith("en") -> LANG_EN
            else -> LANG_SYSTEM
        }
    }
}
