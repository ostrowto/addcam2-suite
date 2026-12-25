package com.example.addcam2

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

enum class AppLang(val code: String) {
    EN("EN"),
    DE("DE"),
    PL("PL");

    companion object {
        fun fromCode(code: String?): AppLang = when (code?.uppercase(Locale.ROOT)) {
            "DE" -> DE
            "PL" -> PL
            "EN" -> EN
            else -> detectSystem()
        }

        fun detectSystem(): AppLang = when (Locale.getDefault().language.lowercase(Locale.ROOT)) {
            "pl" -> PL
            "de" -> DE
            else -> EN
        }
    }
}

object AddCamI18n {
    var currentLang by mutableStateOf(AppLang.EN)
        private set

    fun init(context: Context) {
        currentLang = AddCamPrefs.getAppLang(context)
    }

    fun setLanguage(context: Context, lang: AppLang) {
        currentLang = lang
        AddCamPrefs.setAppLang(context, lang)
    }

    fun tr(en: String, de: String, pl: String): String = when (currentLang) {
        AppLang.EN -> en
        AppLang.DE -> de
        AppLang.PL -> pl
    }
}

fun tr(en: String, de: String, pl: String): String = AddCamI18n.tr(en, de, pl)
