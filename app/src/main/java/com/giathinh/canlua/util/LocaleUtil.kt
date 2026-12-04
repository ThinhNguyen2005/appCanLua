package com.giathinh.canlua.util

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.giathinh.canlua.data.model.AppLanguage

object LocaleUtil {
    /**
     * Áp dụng ngôn ngữ cho toàn app.
     * Dùng AppCompatDelegate.setApplicationLocales thay cho updateConfiguration() deprecated.
     * - Android 13+: native per-app language (không cần restart Activity)
     * - Android < 13: AppCompat handle tự động qua resource configuration
     */
    fun applyLanguage(context: Context, language: AppLanguage) {
        val currentTags = AppCompatDelegate.getApplicationLocales().toLanguageTags()
        val localeList = LocaleListCompat.forLanguageTags(language.tag)
        if (currentTags.equals(language.tag, ignoreCase = true) ||
            currentTags == localeList.toLanguageTags()
        ) {
            return
        }
        AppCompatDelegate.setApplicationLocales(localeList)
    }
}
