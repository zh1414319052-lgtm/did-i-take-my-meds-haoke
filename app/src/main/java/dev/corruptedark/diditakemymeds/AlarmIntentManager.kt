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

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

object AlarmIntentManager {

    private const val REPEAT_REQUEST_CODE_OFFSET = 100_000

    private fun immutableUpdateFlags(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
    }

    fun ensureNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val localizedContext = AppLanguageHelper.wrap(context)
            val notificationManager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

            val reminderChannelId = localizedContext.getString(R.string.channel_name)
            val reminderChannel = NotificationChannel(
                reminderChannelId,
                localizedContext.getString(R.string.channel_display_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = localizedContext.getString(R.string.channel_description)
            }
            notificationManager.createNotificationChannel(reminderChannel)

            val statusChannelId = localizedContext.getString(R.string.status_channel_id)
            val statusChannel = NotificationChannel(
                statusChannelId,
                localizedContext.getString(R.string.status_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = localizedContext.getString(R.string.status_channel_description)
                setSound(null, null)
                enableVibration(false)
            }
            notificationManager.createNotificationChannel(statusChannel)
        }
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return alarmManager.canScheduleExactAlarms()
    }

    fun buildNotificationAlarm(context: Context, medication: Medication): PendingIntent {
        return buildNotificationAlarm(context, medication.id)
    }

    fun buildNotificationAlarm(context: Context, medId: Long): PendingIntent {
        val innerIntent = Intent(context.applicationContext, ActionReceiver::class.java).apply {
            action = ActionReceiver.NOTIFY_ACTION
            putExtra(context.getString(R.string.med_id_key), medId)
        }
        return PendingIntent.getBroadcast(
            context.applicationContext,
            medId.toInt(),
            innerIntent,
            immutableUpdateFlags()
        )
    }

    fun buildRepeatNotificationAlarm(context: Context, medId: Long): PendingIntent {
        val innerIntent = Intent(context.applicationContext, ActionReceiver::class.java).apply {
            action = ActionReceiver.REPEAT_NOTIFY_ACTION
            putExtra(context.getString(R.string.med_id_key), medId)
        }
        return PendingIntent.getBroadcast(
            context.applicationContext,
            REPEAT_REQUEST_CODE_OFFSET + medId.toInt(),
            innerIntent,
            immutableUpdateFlags()
        )
    }

    fun setExact(
        alarmManager: AlarmManager?,
        alarmIntent: PendingIntent,
        timeInMillis: Long
    ) {
        val manager = alarmManager ?: return
        val triggerAt = timeInMillis.coerceAtLeast(System.currentTimeMillis() + 1000L)
        try {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                    if (manager.canScheduleExactAlarms()) {
                        manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, alarmIntent)
                    } else {
                        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, alarmIntent)
                    }
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M -> {
                    manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, alarmIntent)
                }
                else -> {
                    manager.setExact(AlarmManager.RTC_WAKEUP, triggerAt, alarmIntent)
                }
            }
        } catch (se: SecurityException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, alarmIntent)
            } else {
                manager.set(AlarmManager.RTC_WAKEUP, triggerAt, alarmIntent)
            }
        }
    }

    fun enableActionReceiver(context: Context) {
        runCatching {
            val receiver = ComponentName(context.applicationContext, ActionReceiver::class.java)
            context.applicationContext.packageManager.setComponentEnabledSetting(
                receiver,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
        }
    }

    fun syncMedicationAlarm(context: Context, medication: Medication) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val alarmIntent = buildNotificationAlarm(appContext, medication)
        alarmManager.cancel(alarmIntent)

        if (medication.active && medication.notify && !medication.isAsNeeded()) {
            val now = System.currentTimeMillis()
            if (medication.isIntervalFromLastDose()) {
                val nextTrigger = medication.nextDoseTimeFromLastDose(now)
                if (medication.doseRecord.isNotEmpty() && nextTrigger > now) {
                    enableActionReceiver(appContext)
                    setExact(alarmManager, alarmIntent, nextTrigger)
                }
            } else {
                medication.updateStartsToFuture(now)
                enableActionReceiver(appContext)
                setExact(alarmManager, alarmIntent, medication.calculateNextDose(now).timeInMillis)
            }
        } else {
            cancelRepeatAlarm(appContext, medication.id)
        }
    }

    fun cancelRepeatAlarm(context: Context, medId: Long) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        alarmManager.cancel(buildRepeatNotificationAlarm(appContext, medId))
        AppPreferences.resetRepeatRemindCount(appContext, medId)
    }

    fun cancelMedicationAlarm(context: Context, medId: Long) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        alarmManager.cancel(buildNotificationAlarm(appContext, medId))
        cancelRepeatAlarm(appContext, medId)
    }

    fun rescheduleAllAlarms(context: Context): Int {
        val appContext = context.applicationContext
        ensureNotificationChannels(appContext)
        val dao = medicationDao(appContext)
        val medications = dao.getAllRaw()
        var scheduledCount = 0

        medications.forEach { medication ->
            medication.updateStartsToFuture()
            if (medication.active && medication.notify && !medication.isAsNeeded()) {
                syncMedicationAlarm(appContext, medication)
                if (!medication.isIntervalFromLastDose() || medication.isCooldownActive()) {
                    scheduledCount++
                }
            } else {
                cancelMedicationAlarm(appContext, medication.id)
            }
        }

        if (medications.isNotEmpty()) {
            dao.updateMedications(*medications.toTypedArray())
        }
        return scheduledCount
    }
}
