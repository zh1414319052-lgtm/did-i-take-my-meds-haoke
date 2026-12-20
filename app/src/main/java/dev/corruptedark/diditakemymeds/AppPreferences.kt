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
import android.content.SharedPreferences

object AppPreferences {
    private const val PREFS_NAME = "did_i_take_my_meds_prefs"
    private const val KEY_ELDER_MODE = "elder_mode"
    private const val KEY_PRIVACY_HIDE_MED_NAME = "privacy_hide_med_name"
    private const val KEY_APP_LOCK_ENABLED = "app_lock_enabled"
    private const val KEY_AUTO_BACKUP_ENABLED = "auto_backup_enabled"
    private const val KEY_AUTO_BACKUP_TREE_URI = "auto_backup_tree_uri"
    private const val KEY_LAST_AUTO_BACKUP_MILLIS = "last_auto_backup_millis"
    private const val KEY_SELECTED_PROFILE = "selected_profile"
    private const val KEY_CUSTOM_PROFILES = "custom_profiles"
    private const val KEY_HOME_TAB = "home_tab"
    private const val PREFIX_REPEAT_COUNT = "repeat_count_"
    private const val PREFIX_REPEAT_DOSE = "repeat_dose_"

    const val HOME_TAB_TODAY = 0
    const val HOME_TAB_ALL = 1
    const val PROFILE_ALL = "__ALL__"
    const val PROFILE_SELF = ""

    private fun prefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun isElderMode(context: Context): Boolean = prefs(context).getBoolean(KEY_ELDER_MODE, false)

    fun setElderMode(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ELDER_MODE, enabled).apply()
    }

    fun isPrivacyHideMedName(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PRIVACY_HIDE_MED_NAME, false)

    fun setPrivacyHideMedName(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_PRIVACY_HIDE_MED_NAME, enabled).apply()
    }

    fun isAppLockEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_APP_LOCK_ENABLED, false)

    fun setAppLockEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_APP_LOCK_ENABLED, enabled).apply()
    }

    fun isAutoBackupEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_BACKUP_ENABLED, false)

    fun setAutoBackupEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_BACKUP_ENABLED, enabled).apply()
    }

    fun getAutoBackupTreeUri(context: Context): String? =
        prefs(context).getString(KEY_AUTO_BACKUP_TREE_URI, null)

    fun setAutoBackupTreeUri(context: Context, uriString: String?) {
        prefs(context).edit().putString(KEY_AUTO_BACKUP_TREE_URI, uriString).apply()
    }

    fun getLastAutoBackupMillis(context: Context): Long =
        prefs(context).getLong(KEY_LAST_AUTO_BACKUP_MILLIS, 0L)

    fun setLastAutoBackupMillis(context: Context, millis: Long) {
        prefs(context).edit().putLong(KEY_LAST_AUTO_BACKUP_MILLIS, millis).apply()
    }

    fun getSelectedProfile(context: Context): String =
        prefs(context).getString(KEY_SELECTED_PROFILE, PROFILE_ALL) ?: PROFILE_ALL

    fun setSelectedProfile(context: Context, profile: String) {
        prefs(context).edit().putString(KEY_SELECTED_PROFILE, profile).apply()
    }

    fun getHomeTab(context: Context): Int =
        prefs(context).getInt(KEY_HOME_TAB, HOME_TAB_TODAY)

    fun setHomeTab(context: Context, tab: Int) {
        prefs(context).edit().putInt(KEY_HOME_TAB, tab).apply()
    }

    fun getCustomProfiles(context: Context): List<String> {
        val raw = prefs(context).getStringSet(KEY_CUSTOM_PROFILES, emptySet()) ?: emptySet()
        return raw.map { it.trim() }.filter { it.isNotEmpty() }.sorted()
    }

    fun addCustomProfile(context: Context, name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        val updated = getCustomProfiles(context).toMutableSet()
        updated.add(clean)
        prefs(context).edit().putStringSet(KEY_CUSTOM_PROFILES, updated).apply()
    }

    fun removeCustomProfile(context: Context, name: String) {
        val updated = getCustomProfiles(context).toMutableSet()
        updated.remove(name.trim())
        prefs(context).edit().putStringSet(KEY_CUSTOM_PROFILES, updated).apply()
        if (getSelectedProfile(context) == name.trim()) {
            setSelectedProfile(context, PROFILE_ALL)
        }
    }

    fun getRepeatRemindCount(context: Context, medId: Long, doseKey: Long): Int {
        val p = prefs(context)
        val storedDose = p.getLong(PREFIX_REPEAT_DOSE + medId, -1L)
        return if (storedDose == doseKey) p.getInt(PREFIX_REPEAT_COUNT + medId, 0) else 0
    }

    fun setRepeatRemindCount(context: Context, medId: Long, doseKey: Long, count: Int) {
        prefs(context).edit()
            .putLong(PREFIX_REPEAT_DOSE + medId, doseKey)
            .putInt(PREFIX_REPEAT_COUNT + medId, count)
            .apply()
    }

    fun resetRepeatRemindCount(context: Context, medId: Long) {
        prefs(context).edit()
            .remove(PREFIX_REPEAT_DOSE + medId)
            .remove(PREFIX_REPEAT_COUNT + medId)
            .apply()
    }
}
