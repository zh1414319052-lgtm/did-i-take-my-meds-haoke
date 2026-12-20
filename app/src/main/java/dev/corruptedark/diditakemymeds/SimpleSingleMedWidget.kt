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

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class SimpleSingleMedWidget : AppWidgetProvider() {

    companion object {
        const val DAY_TO_HOURS = 24L
        const val HOUR_TO_MINUTES = 60L
        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun notifyWidgetsChanged(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val ids = manager.getAppWidgetIds(
                ComponentName(appContext, SimpleSingleMedWidget::class.java)
            )
            if (ids.isEmpty()) return
            widgetScope.launch {
                ids.forEach { appWidgetId ->
                    updateAppWidgetSync(appContext, manager, appWidgetId)
                }
            }
        }

        private fun pendingIntentFlags(): Int {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
        }

        internal fun updateAppWidgetSync(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val appContext = context.applicationContext
            val localizedContext = AppLanguageHelper.wrap(appContext)
            val medId = loadMedIdPref(appContext, appWidgetId)
            val views = RemoteViews(appContext.packageName, R.layout.simple_single_med_widget)

            val medication = if (medId != Medication.INVALID_MED_ID) {
                runCatching { medicationDao(appContext).get(medId) }.getOrNull()
            } else {
                null
            }

            if (medication == null) {
                views.setTextViewText(R.id.name_label, localizedContext.getString(R.string.widget_med_missing))
                views.setTextViewText(R.id.time_since_dose_label, "")
                views.setTextViewText(R.id.just_took_it_button, localizedContext.getString(R.string.app_name))
                val openAppIntent = Intent(appContext, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val openPendingIntent = PendingIntent.getActivity(
                    appContext,
                    appWidgetId,
                    openAppIntent,
                    pendingIntentFlags()
                )
                views.setOnClickPendingIntent(R.id.just_took_it_button, openPendingIntent)
                appWidgetManager.updateAppWidget(appWidgetId, views)
                return
            }

            val now = System.currentTimeMillis()
            medication.updateStartsToFuture(now)
            val timeSinceTakenDose = medication.timeSinceLastTakenDose(now)
            val timeSinceText = if (timeSinceTakenDose >= 0L) {
                val days = TimeUnit.MILLISECONDS.toDays(timeSinceTakenDose)
                val hours = TimeUnit.MILLISECONDS.toHours(timeSinceTakenDose) % DAY_TO_HOURS
                val minutes = TimeUnit.MILLISECONDS.toMinutes(timeSinceTakenDose) % HOUR_TO_MINUTES
                localizedContext.getString(R.string.time_since_dose_template, days, hours, minutes)
            } else {
                localizedContext.getString(R.string.no_dose_taken_yet)
            }

            val tookMedIntent = Intent(appContext, ActionReceiver::class.java).apply {
                action = ActionReceiver.TOOK_MED_ACTION
                putExtra(localizedContext.getString(R.string.med_id_key), medication.id)
            }
            val tookMedPendingIntent = PendingIntent.getBroadcast(
                appContext,
                medication.id.toInt(),
                tookMedIntent,
                pendingIntentFlags()
            )

            val buttonText = when {
                !medication.active -> localizedContext.getString(R.string.widget_med_inactive)
                !medication.isAsNeeded() && medication.closestDoseAlreadyTaken(now) ->
                    localizedContext.getString(R.string.took_this_already)
                else -> localizedContext.getString(R.string.i_just_took_it)
            }

            views.setTextViewText(R.id.name_label, medication.name)
            views.setTextViewText(R.id.time_since_dose_label, timeSinceText)
            views.setTextViewText(R.id.just_took_it_button, buttonText)
            views.setOnClickPendingIntent(R.id.just_took_it_button, tookMedPendingIntent)
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        widgetScope.launch {
            try {
                appWidgetIds.forEach { appWidgetId ->
                    updateAppWidgetSync(appContext, appWidgetManager, appWidgetId)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        for (appWidgetId in appWidgetIds) {
            deleteMedIdPref(context, appWidgetId)
        }
    }
}

internal fun updateAppWidget(
    context: Context,
    appWidgetManager: AppWidgetManager,
    appWidgetId: Int
) {
    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
        SimpleSingleMedWidget.updateAppWidgetSync(context, appWidgetManager, appWidgetId)
    }
}
