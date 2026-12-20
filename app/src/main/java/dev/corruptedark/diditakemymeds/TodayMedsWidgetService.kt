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
import android.content.Intent
import android.os.Binder
import android.text.format.DateFormat
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.core.content.ContextCompat

class TodayMedsWidgetService : RemoteViewsService() {

    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return TodayMedsRemoteViewsFactory(applicationContext)
    }

    private class TodayMedsRemoteViewsFactory(
        private val appContext: Context
    ) : RemoteViewsFactory {

        private data class WidgetRow(
            val medId: Long,
            val name: String,
            val subtitle: String,
            val taken: Boolean
        )

        private var rows: List<WidgetRow> = emptyList()

        override fun onCreate() = Unit

        override fun onDataSetChanged() {
            val identityToken = Binder.clearCallingIdentity()
            try {
                val localized = AppLanguageHelper.wrap(appContext)
                val now = System.currentTimeMillis()
                val locale = AppLanguageHelper.resolveSystemTargetLocale()
                val is24Hour = DateFormat.is24HourFormat(appContext)
                val timeFormat = if (is24Hour) {
                    localized.getString(R.string.time_24)
                } else {
                    localized.getString(R.string.time_12)
                }
                val dateFormat = localized.getString(R.string.date_format)
                val yesterday = localized.getString(R.string.yesterday)
                val today = localized.getString(R.string.today)
                val tomorrow = localized.getString(R.string.tomorrow)

                val meds = runCatching { medicationDao(appContext).getAllRaw() }.getOrDefault(emptyList())
                val relevant = meds.map { med ->
                    med.updateStartsToFuture(now)
                    med
                }.filter { it.isRelevantForToday(now) }
                    .sortedWith { a, b ->
                        val aDone = a.closestDoseAlreadyTaken(now)
                        val bDone = b.closestDoseAlreadyTaken(now)
                        if (aDone != bDone) {
                            if (aDone) 1 else -1
                        } else {
                            Medication.compareByTime(a, b)
                        }
                    }

                rows = relevant.map { med ->
                    val taken = med.closestDoseAlreadyTaken(now)
                    val timePart = if (med.isIntervalFromLastDose()) {
                        val rem = med.remainingCooldownMillis(now)
                        if (rem > 0L) {
                            val mins = ((rem + 59_999L) / 60_000L).coerceAtLeast(1L)
                            localized.getString(R.string.interval_cooldown_format, mins / 60L, mins % 60L)
                        } else {
                            localized.getString(R.string.interval_ready_now)
                        }
                    } else {
                        Medication.doseString(
                            yesterday,
                            today,
                            tomorrow,
                            med.calculateClosestDose(now).timeInMillis,
                            dateFormat,
                            timeFormat,
                            locale
                        )
                    }
                    val subtitle = if (med.isLowSupply()) {
                        "$timePart · ${localized.getString(R.string.low_supply_badge_format, med.remainingDoses)}"
                    } else {
                        timePart
                    }
                    val displayName = if (med.profileName.isNotBlank()) {
                        "${med.name} (${med.profileName})"
                    } else {
                        med.name
                    }
                    WidgetRow(med.id, displayName, subtitle, taken)
                }
            } finally {
                Binder.restoreCallingIdentity(identityToken)
            }
        }

        override fun onDestroy() {
            rows = emptyList()
        }

        override fun getCount(): Int = rows.size

        override fun getViewAt(position: Int): RemoteViews {
            val localized = AppLanguageHelper.wrap(appContext)
            val views = RemoteViews(appContext.packageName, R.layout.today_meds_widget_item)
            if (position !in rows.indices) return views

            val row = rows[position]
            views.setTextViewText(R.id.widget_item_name, row.name)
            views.setTextViewText(R.id.widget_item_sub, row.subtitle)

            if (row.taken) {
                views.setInt(
                    R.id.widget_item_stripe,
                    "setBackgroundColor",
                    ContextCompat.getColor(localized, R.color.stripe_taken)
                )
                views.setInt(R.id.widget_item_action, "setBackgroundResource", R.drawable.bg_pill_taken)
                views.setTextViewText(R.id.widget_item_action, localized.getString(R.string.quick_taken_badge))
                views.setTextColor(
                    R.id.widget_item_action,
                    ContextCompat.getColor(localized, R.color.status_taken_text)
                )
            } else {
                views.setInt(
                    R.id.widget_item_stripe,
                    "setBackgroundColor",
                    ContextCompat.getColor(localized, R.color.stripe_pending)
                )
                views.setInt(R.id.widget_item_action, "setBackgroundResource", R.drawable.bg_widget_action_cobalt)
                views.setTextViewText(R.id.widget_item_action, localized.getString(R.string.quick_take))
                views.setTextColor(
                    R.id.widget_item_action,
                    ContextCompat.getColor(localized, R.color.text_on_primary)
                )
            }

            val fillInIntent = Intent().apply {
                putExtra(localized.getString(R.string.med_id_key), row.medId)
            }
            views.setOnClickFillInIntent(R.id.today_widget_item_root, fillInIntent)
            return views
        }

        override fun getLoadingView(): RemoteViews? = null

        override fun getViewTypeCount(): Int = 1

        override fun getItemId(position: Int): Long = rows.getOrNull(position)?.medId ?: position.toLong()

        override fun hasStableIds(): Boolean = true
    }
}
