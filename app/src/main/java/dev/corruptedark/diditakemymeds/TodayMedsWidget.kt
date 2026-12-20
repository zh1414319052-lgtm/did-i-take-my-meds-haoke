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
import android.net.Uri
import android.os.Build
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class TodayMedsWidget : AppWidgetProvider() {

    companion object {
        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        private fun immutableFlags(): Int {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
        }

        private fun mutableTemplateFlags(): Int {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
        }

        fun notifyWidgetsChanged(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val ids = manager.getAppWidgetIds(ComponentName(appContext, TodayMedsWidget::class.java))
            if (ids.isEmpty()) return
            widgetScope.launch {
                ids.forEach { widgetId ->
                    updateWidgetSync(appContext, manager, widgetId)
                }
                @Suppress("DEPRECATION")
                manager.notifyAppWidgetViewDataChanged(ids, R.id.today_widget_list)
            }
        }

        internal fun updateWidgetSync(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val appContext = context.applicationContext
            val localized = AppLanguageHelper.wrap(appContext)
            val views = RemoteViews(appContext.packageName, R.layout.today_meds_widget)

            val now = System.currentTimeMillis()
            val meds = runCatching { medicationDao(appContext).getAllRaw() }.getOrDefault(emptyList())
            val relevant = meds.map {
                it.updateStartsToFuture(now)
                it
            }.filter { it.isRelevantForToday(now) }
            val takenCount = relevant.count { it.closestDoseAlreadyTaken(now) }

            views.setTextViewText(R.id.today_widget_title, localized.getString(R.string.today_widget_title))
            views.setTextViewText(R.id.today_widget_progress, "$takenCount / ${relevant.size}")
            views.setTextViewText(R.id.today_widget_empty, localized.getString(R.string.today_widget_empty))

            val openAppIntent = Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPending = PendingIntent.getActivity(
                appContext,
                appWidgetId,
                openAppIntent,
                immutableFlags()
            )
            views.setOnClickPendingIntent(R.id.today_widget_header, openAppPending)

            val serviceIntent = Intent(appContext, TodayMedsWidgetService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            @Suppress("DEPRECATION")
            views.setRemoteAdapter(R.id.today_widget_list, serviceIntent)
            views.setEmptyView(R.id.today_widget_list, R.id.today_widget_empty)

            // Explicit component intent with FLAG_MUTABLE so Android 12–15 allows fill-in med_id extras.
            val templateIntent = Intent(appContext, ActionReceiver::class.java).apply {
                action = ActionReceiver.TOOK_MED_ACTION
            }
            val templatePending = PendingIntent.getBroadcast(
                appContext,
                appWidgetId + 50_000,
                templateIntent,
                mutableTemplateFlags()
            )
            views.setPendingIntentTemplate(R.id.today_widget_list, templatePending)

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
                appWidgetIds.forEach { widgetId ->
                    updateWidgetSync(appContext, appWidgetManager, widgetId)
                }
                @Suppress("DEPRECATION")
                appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.today_widget_list)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
