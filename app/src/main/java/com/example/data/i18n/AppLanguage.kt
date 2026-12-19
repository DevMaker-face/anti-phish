package com.example.data.i18n

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import java.util.Locale

enum class AppLanguage(val tag: String, val nativeLabel: String) {
    SYSTEM("", "Sistema / System"),
    ES("es", "Español"),
    EN("en", "English"),
    PT("pt", "Português");

    companion object {
        fun fromTag(tag: String?): AppLanguage {
            return entries.firstOrNull { it.tag.equals(tag.orEmpty().trim(), ignoreCase = true) }
                ?: SYSTEM
        }
    }
}

object AppLocaleHelper {

    fun effectiveCode(language: AppLanguage): String {
        return when (language) {
            AppLanguage.ES -> "es"
            AppLanguage.EN -> "en"
            AppLanguage.PT -> "pt"
            AppLanguage.SYSTEM -> {
                val sysLang = runCatching {
                    Resources.getSystem().configuration.locales.get(0)?.language
                }.getOrNull()?.lowercase().orEmpty()
                when (sysLang) {
                    "en" -> "en"
                    "pt" -> "pt"
                    else -> "es"
                }
            }
        }
    }

    fun createLocalizedContext(base: Context, language: AppLanguage): Context {
        val code = effectiveCode(language)
        val locale = Locale.forLanguageTag(code)
        val config = Configuration(base.resources.configuration).apply {
            setLocale(locale)
            setLayoutDirection(locale)
        }
        return base.createConfigurationContext(config)
    }

    fun syncWithSystemLocaleManager(context: Context, language: AppLanguage) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                val lm = context.getSystemService(LocaleManager::class.java) ?: return
                lm.applicationLocales = if (language == AppLanguage.SYSTEM) {
                    LocaleList.getEmptyLocaleList()
                } else {
                    LocaleList.forLanguageTags(language.tag)
                }
            }
        }
    }
}
