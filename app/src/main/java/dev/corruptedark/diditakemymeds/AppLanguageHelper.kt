/*
 * Did I Take My Meds? is a FOSS app to keep track of medications
 * Did I Take My Meds? is designed to help prevent a user from skipping doses and/or overdosing
 *     Copyright (C) 2021  Noah Stanford <noahstandingford@gmail.com>
 *
 *     Did I Take My Meds? is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     Did I Take My Meds? is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package dev.corruptedark.diditakemymeds

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * Resolves display language strictly from index 0 of the system preferred language list:
 * - language subtag == "zh" (including zh-CN, zh-SG, zh-TW, zh-HK, zh-MO, zh-Hans, zh-Hant) -> Simplified Chinese
 * - "en", any other language, or unavailable -> English
 *
 * Secondary entries in the system locale list are never inspected.
 * Uses an empty Configuration override (leaving uiMode = 0) so DayNight follows the system dynamically.
 */
object AppLanguageHelper {

    fun getSystemPrimaryLocale(): Locale? {
        val sysConfig = Resources.getSystem().configuration
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val locales = sysConfig.locales
            if (!locales.isEmpty) {
                return locales[0]
            }
        }
        @Suppress("DEPRECATION")
        return sysConfig.locale
    }

    fun resolveTargetLocale(preferredLocales: List<Locale>?): Locale {
        if (preferredLocales.isNullOrEmpty()) {
            return Locale.ENGLISH
        }
        return resolveTargetLocale(preferredLocales[0])
    }

    fun resolveTargetLocale(primaryLocale: Locale?): Locale {
        val rawLang = primaryLocale?.language?.trim().orEmpty()
        if (rawLang.isEmpty()) {
            return Locale.ENGLISH
        }
        val normalized = rawLang.lowercase(Locale.ROOT).replace('_', '-').substringBefore('-')
        return if (normalized == "zh") {
            Locale.SIMPLIFIED_CHINESE
        } else {
            Locale.ENGLISH
        }
    }

    fun resolveSystemTargetLocale(): Locale {
        return resolveTargetLocale(getSystemPrimaryLocale())
    }

    fun resolveSystemTargetLanguageTag(): String {
        val target = resolveSystemTargetLocale()
        return if (target.language == "zh") "zh-CN" else "en"
    }

    fun isTargetChinese(): Boolean {
        return resolveSystemTargetLocale().language.equals("zh", ignoreCase = true)
    }

    fun wrap(base: Context): Context {
        val target = resolveSystemTargetLocale()
        val overrideConfig = Configuration()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            overrideConfig.setLocales(LocaleList(target))
        } else {
            @Suppress("DEPRECATION")
            overrideConfig.setLocale(target)
        }
        overrideConfig.setLayoutDirection(target)
        return base.createConfigurationContext(overrideConfig)
    }

    fun applyDefaultLocale() {
        Locale.setDefault(resolveSystemTargetLocale())
    }
}
