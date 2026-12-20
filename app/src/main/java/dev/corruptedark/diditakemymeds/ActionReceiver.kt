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

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

class ActionReceiver : BroadcastReceiver() {

    companion object {
        const val NOTIFY_ACTION = "NOTIFY"
        const val REPEAT_NOTIFY_ACTION = "REPEAT_NOTIFY"
        const val TOOK_MED_ACTION = "TOOK_MED"
        const val REMIND_ACTION = "REMIND"
        const val CANCEL_DELAY = 2000L // milliseconds

        private const val NO_ICON = 0
        private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        private fun pendingIntentFlags(): Int {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
        }

        private fun canPostNotifications(context: Context): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    return false
                }
            }
            return NotificationManagerCompat.from(context.applicationContext).areNotificationsEnabled()
        }

        private fun safeNotify(context: Context, id: Int, notification: android.app.Notification) {
            if (!canPostNotifications(context)) return
            try {
                NotificationManagerCompat.from(context.applicationContext).notify(id, notification)
            } catch (se: SecurityException) {
                se.printStackTrace()
            }
        }

        fun configureNotification(
            context: Context,
            medication: Medication,
            channelId: String? = null,
            repeatIndex: Int = 0
        ): NotificationCompat.Builder {
            val localizedContext = AppLanguageHelper.wrap(context)
            val appContext = context.applicationContext
            val hideName = AppPreferences.isPrivacyHideMedName(appContext)

            val actionIntent = Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(localizedContext.getString(R.string.med_id_key), medication.id)
            }

            val pendingIntent = PendingIntent.getActivity(
                appContext,
                medication.id.toInt(),
                actionIntent,
                pendingIntentFlags()
            )

            val locale = AppLanguageHelper.resolveSystemTargetLocale()
            val isSystem24Hour = DateFormat.is24HourFormat(appContext)
            val timeFormat = if (isSystem24Hour) {
                localizedContext.getString(R.string.time_24)
            } else {
                localizedContext.getString(R.string.time_12)
            }

            val formattedTime = if (!medication.isAsNeeded()) {
                val closestDose = medication.calculateClosestDose()
                Medication.formatTimeOnly(
                    closestDose.schedule.hour,
                    closestDose.schedule.minute,
                    timeFormat,
                    locale
                )
            } else {
                ""
            }

            val tookMedIntent = Intent(appContext, ActionReceiver::class.java).apply {
                action = TOOK_MED_ACTION
                putExtra(localizedContext.getString(R.string.med_id_key), medication.id)
            }
            val tookMedPendingIntent = PendingIntent.getBroadcast(
                appContext,
                medication.id.toInt(),
                tookMedIntent,
                pendingIntentFlags()
            )

            val remindIntent = Intent(appContext, ActionReceiver::class.java).apply {
                action = REMIND_ACTION
                putExtra(localizedContext.getString(R.string.med_id_key), medication.id)
            }
            val remindPendingIntent = PendingIntent.getBroadcast(
                appContext,
                medication.id.toInt(),
                remindIntent,
                pendingIntentFlags()
            )

            val resolvedChannelId = channelId ?: localizedContext.getString(R.string.channel_name)

            val title = if (hideName) {
                localizedContext.getString(R.string.app_name)
            } else {
                medication.name
            }

            val bodyBuilder = StringBuilder(localizedContext.getString(R.string.time_for_your_dose))
            if (repeatIndex > 0) {
                bodyBuilder.append(localizedContext.getString(R.string.repeat_notif_suffix, repeatIndex))
            }
            if (!hideName && medication.isLowSupply()) {
                bodyBuilder.append(
                    localizedContext.getString(R.string.low_supply_notif_suffix, medication.remainingDoses)
                )
            }

            val snoozeMins = medication.effectiveSnoozeMinutes()
            val remindActionLabel = localizedContext.getString(R.string.remind_in_minutes_format, snoozeMins)

            val notificationBuilder = NotificationCompat.Builder(appContext, resolvedChannelId)
                .setSmallIcon(R.drawable.ic_small_notification)
                .setColor(
                    ResourcesCompat.getColor(
                        localizedContext.resources,
                        R.color.notification_icon_color,
                        localizedContext.theme
                    )
                )
                .setContentTitle(title)
                .setContentText(bodyBuilder.toString())
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setVisibility(
                    if (hideName) NotificationCompat.VISIBILITY_PRIVATE
                    else NotificationCompat.VISIBILITY_PUBLIC
                )
                .setOngoing(medication.stickyNotification)
                .setContentIntent(pendingIntent)
                .setAutoCancel(false)

            if (formattedTime.isNotEmpty()) {
                notificationBuilder.setSubText(formattedTime)
            }

            if ((Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !medication.requirePhotoProof) &&
                medication.hasDoseRemaining()
            ) {
                notificationBuilder.addAction(
                    NO_ICON,
                    localizedContext.getString(R.string.took_it),
                    tookMedPendingIntent
                )
            }

            notificationBuilder.addAction(NO_ICON, remindActionLabel, remindPendingIntent)

            return notificationBuilder
        }
    }

    private fun scheduleFollowUpRepeatIfNeeded(
        appContext: Context,
        alarmManager: AlarmManager?,
        medication: Medication,
        doseKey: Long,
        currentRepeatIndex: Int
    ) {
        if (medication.repeatRemindMinutes <= 0 || medication.repeatRemindMaxCount <= 0) return
        if (currentRepeatIndex >= medication.repeatRemindMaxCount) return

        val nextCount = currentRepeatIndex + 1
        AppPreferences.setRepeatRemindCount(appContext, medication.id, doseKey, nextCount)
        val repeatCal = Calendar.getInstance().apply {
            add(Calendar.MINUTE, medication.repeatRemindMinutes)
        }
        val repeatIntent = AlarmIntentManager.buildRepeatNotificationAlarm(appContext, medication.id)
        AlarmIntentManager.setExact(alarmManager, repeatIntent, repeatCal.timeInMillis)
    }

    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        val localizedContext = AppLanguageHelper.wrap(appContext)
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        AlarmIntentManager.ensureNotificationChannels(appContext)

        val pendingResult = goAsync()
        receiverScope.launch {
            try {
                when (intent.action) {
                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_LOCKED_BOOT_COMPLETED,
                    Intent.ACTION_MY_PACKAGE_REPLACED,
                    Intent.ACTION_TIME_CHANGED,
                    Intent.ACTION_TIMEZONE_CHANGED,
                    AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> {
                        val dao = medicationDao(appContext)
                        val medications = dao.getAllRaw()
                        val now = System.currentTimeMillis()
                        medications.forEach { medication ->
                            medication.updateStartsToFuture(now)
                            if (medication.active && medication.notify && !medication.isAsNeeded()) {
                                AlarmIntentManager.syncMedicationAlarm(appContext, medication)
                                if ((intent.action == Intent.ACTION_BOOT_COMPLETED ||
                                        intent.action == Intent.ACTION_LOCKED_BOOT_COMPLETED) &&
                                    !medication.isIntervalFromLastDose()
                                ) {
                                    val closest = medication.calculateClosestDose(now).timeInMillis
                                    if (now > closest && !medication.closestDoseAlreadyTaken(now)) {
                                        val notification = configureNotification(appContext, medication).build()
                                        safeNotify(appContext, medication.id.toInt(), notification)
                                    }
                                }
                            } else {
                                AlarmIntentManager.cancelMedicationAlarm(appContext, medication.id)
                            }
                        }
                        if (medications.isNotEmpty()) {
                            dao.updateMedications(*medications.toTypedArray())
                        }
                        WidgetRefreshHelper.notifyAllWidgets(appContext)
                    }

                    NOTIFY_ACTION -> {
                        val medId = intent.getLongExtra(
                            localizedContext.getString(R.string.med_id_key),
                            Medication.INVALID_MED_ID
                        )
                        val medication = medicationDao(appContext).get(medId) ?: return@launch

                        val now = System.currentTimeMillis()
                        medication.updateStartsToFuture(now)
                        medicationDao(appContext).updateMedications(medication)

                        if (medication.active && medication.notify && !medication.isAsNeeded()) {
                            if (!medication.isIntervalFromLastDose()) {
                                val alarmIntent = AlarmIntentManager.buildNotificationAlarm(appContext, medication)
                                AlarmIntentManager.setExact(
                                    alarmManager,
                                    alarmIntent,
                                    medication.calculateNextDose(now).timeInMillis
                                )
                            }

                            val shouldNotify = if (medication.isIntervalFromLastDose()) {
                                !medication.isCooldownActive(now)
                            } else {
                                !medication.closestDoseAlreadyTaken(now)
                            }

                            if (shouldNotify) {
                                val doseKey = medication.calculateClosestDose(now).timeInMillis
                                AppPreferences.setRepeatRemindCount(appContext, medication.id, doseKey, 0)
                                val notification = configureNotification(appContext, medication, repeatIndex = 0).build()
                                safeNotify(appContext, medication.id.toInt(), notification)
                                scheduleFollowUpRepeatIfNeeded(appContext, alarmManager, medication, doseKey, 0)
                            }
                        } else {
                            AlarmIntentManager.cancelMedicationAlarm(appContext, medication.id)
                        }
                    }

                    REPEAT_NOTIFY_ACTION -> {
                        val medId = intent.getLongExtra(
                            localizedContext.getString(R.string.med_id_key),
                            Medication.INVALID_MED_ID
                        )
                        val medication = medicationDao(appContext).get(medId) ?: return@launch
                        val now = System.currentTimeMillis()
                        if (!medication.active || !medication.notify || medication.isAsNeeded()) {
                            AlarmIntentManager.cancelRepeatAlarm(appContext, medication.id)
                            return@launch
                        }
                        val alreadyTaken = if (medication.isIntervalFromLastDose()) {
                            medication.isCooldownActive(now)
                        } else {
                            medication.closestDoseAlreadyTaken(now)
                        }
                        if (alreadyTaken) {
                            AlarmIntentManager.cancelRepeatAlarm(appContext, medication.id)
                            return@launch
                        }

                        val doseKey = medication.calculateClosestDose(now).timeInMillis
                        val repeatCount = AppPreferences.getRepeatRemindCount(appContext, medication.id, doseKey)
                        if (repeatCount in 1..medication.repeatRemindMaxCount) {
                            val notification =
                                configureNotification(appContext, medication, repeatIndex = repeatCount).build()
                            safeNotify(appContext, medication.id.toInt(), notification)
                            scheduleFollowUpRepeatIfNeeded(appContext, alarmManager, medication, doseKey, repeatCount)
                        }
                    }

                    TOOK_MED_ACTION -> {
                        val medId = intent.getLongExtra(
                            localizedContext.getString(R.string.med_id_key),
                            Medication.INVALID_MED_ID
                        )
                        val medication = medicationDao(appContext).get(medId)

                        if (medication != null && medication.active) {
                            AlarmIntentManager.cancelRepeatAlarm(appContext, medication.id)
                            if (medication.requirePhotoProof) {
                                val takeMedIntent = Intent(appContext, MainActivity::class.java).apply {
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                                    putExtra(localizedContext.getString(R.string.med_id_key), medication.id)
                                    putExtra(localizedContext.getString(R.string.take_med_key), true)
                                }
                                runCatching { appContext.startActivity(takeMedIntent) }
                            } else {
                                val now = System.currentTimeMillis()
                                medication.updateStartsToFuture(now)
                                val canLog = when {
                                    medication.isAsNeeded() -> true
                                    medication.isIntervalFromLastDose() -> !medication.isCooldownActive(now)
                                    else -> !medication.closestDoseAlreadyTaken(now)
                                }
                                if (canLog && medication.hasDoseRemaining()) {
                                    val takenDose = if (medication.isAsNeeded() || medication.isIntervalFromLastDose()) {
                                        DoseRecord(now)
                                    } else {
                                        DoseRecord(now, medication.calculateClosestDose(now).timeInMillis)
                                    }
                                    medication.addNewTakenDose(takenDose)
                                    medicationDao(appContext).updateMedications(medication)
                                    if (medication.isIntervalFromLastDose() && medication.notify) {
                                        AlarmIntentManager.syncMedicationAlarm(appContext, medication)
                                    }
                                    AutoBackupManager.triggerIfEnabled(appContext)
                                    WidgetRefreshHelper.notifyAllWidgets(appContext)
                                }

                                val statusChannelId = localizedContext.getString(R.string.status_channel_id)
                                val notification = configureNotification(appContext, medication, statusChannelId)
                                    .setContentText(localizedContext.getString(R.string.taken))
                                    .setPriority(NotificationCompat.PRIORITY_LOW)
                                    .setOngoing(false)
                                    .setSilent(true)
                                    .clearActions()
                                    .build()

                                safeNotify(appContext, medication.id.toInt(), notification)
                                delay(CANCEL_DELAY)
                                NotificationManagerCompat.from(appContext).cancel(medication.id.toInt())
                            }
                        } else if (medId != Medication.INVALID_MED_ID) {
                            NotificationManagerCompat.from(appContext).cancel(medId.toInt())
                        }
                    }

                    REMIND_ACTION -> {
                        val medId = intent.getLongExtra(
                            localizedContext.getString(R.string.med_id_key),
                            Medication.INVALID_MED_ID
                        )
                        NotificationManagerCompat.from(appContext).cancel(medId.toInt())
                        AlarmIntentManager.cancelRepeatAlarm(appContext, medId)

                        val medication = medicationDao(appContext).get(medId) ?: return@launch
                        if (medication.active && !medication.isAsNeeded()) {
                            val snoozeMins = medication.effectiveSnoozeMinutes()
                            val calendar = Calendar.getInstance()
                            calendar.add(Calendar.MINUTE, snoozeMins)
                            val alarmIntent = AlarmIntentManager.buildNotificationAlarm(appContext, medication)
                            AlarmIntentManager.setExact(alarmManager, alarmIntent, calendar.timeInMillis)
                        }
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                pendingResult.finish()
            }
        }
    }
}
