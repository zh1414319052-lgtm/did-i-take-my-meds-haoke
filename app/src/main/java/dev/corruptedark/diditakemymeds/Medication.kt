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

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

@Entity(tableName = MedicationDB.MED_TABLE)
data class Medication(
    var name: String,
    var hour: Int,
    var minute: Int,
    var description: String,
    var startDay: Int,
    var startMonth: Int,
    var startYear: Int,
    var daysBetween: Int = 1,
    var weeksBetween: Int = 0,
    var monthsBetween: Int = 0,
    var yearsBetween: Int = 0,
    var notify: Boolean = true,
    var requirePhotoProof: Boolean = false,
    var active: Boolean = true,
    var typeId: Long = DEFAULT_ID,
    var rxNumber: String = UNDEFINED,
    var pharmacy: String = UNDEFINED,
    var doseUnitId: Long = DEFAULT_ID,
    var amountPerDose: Double = UNDEFINED_AMOUNT,
    var remainingDoses: Int = UNDEFINED_REMAINING,
    var takeWithFood: Boolean = false,
    var daysOfWeekMask: Int = 0,
    var intervalFromLastDoseMinutes: Int = 0,
    var lowSupplyThreshold: Int = UNDEFINED_LOW_SUPPLY,
    var profileName: String = UNDEFINED,
    var stickyNotification: Boolean = false,
    var repeatRemindMinutes: Int = 0,
    var repeatRemindMaxCount: Int = 0,
    var snoozeMinutes: Int = DEFAULT_SNOOZE_MINUTES
) {

    @PrimaryKey(autoGenerate = true)
    var id: Long = 0

    @ColumnInfo(name = "dose_record")
    var doseRecord: ArrayList<DoseRecord> = ArrayList()

    var moreDosesPerDay: ArrayList<RepeatSchedule> = ArrayList()

    companion object {
        const val FALLBACK_TRANSITION_TIME = Long.MAX_VALUE
        const val INVALID_MED_ID = -1L
        const val UNDEFINED = ""
        const val DEFAULT_ID = 0L
        const val UNDEFINED_AMOUNT = -99.0
        const val UNDEFINED_REMAINING = -99
        const val UNDEFINED_LOW_SUPPLY = -1
        const val DEFAULT_SNOOZE_MINUTES = 15
        private const val MAX_SCHEDULE_STEPS = 100_000
        private const val MILLIS_PER_MINUTE = 60_000L

        fun doseString(
            yesterdayString: String,
            todayString: String,
            tomorrowString: String,
            doseTime: Long,
            dateFormat: String,
            timeFormat: String,
            locale: Locale
        ): String {
            val localizedDateFormatter = SimpleDateFormat(dateFormat, locale)
            val localizedTimeFormatter = SimpleDateFormat(timeFormat, locale)

            val calendar = Calendar.getInstance()
            val doseCal = Calendar.getInstance().apply { timeInMillis = doseTime }
            val today = calendar.clone() as Calendar
            calendar.add(Calendar.DATE, -1)
            val yesterday = calendar.clone() as Calendar
            calendar.add(Calendar.DATE, 2)
            val tomorrow = calendar.clone() as Calendar

            val dayString = when {
                isSameDay(doseCal, today) -> todayString
                isSameDay(doseCal, yesterday) -> yesterdayString
                isSameDay(doseCal, tomorrow) -> tomorrowString
                else -> localizedDateFormatter.format(doseCal.time)
            }

            val time = localizedTimeFormatter.format(doseCal.time)

            return if (locale.language.equals("zh", ignoreCase = true)) {
                "$dayString $time"
            } else {
                "$time $dayString"
            }
        }

        fun isSameDay(a: Calendar, b: Calendar): Boolean {
            return a.get(Calendar.DATE) == b.get(Calendar.DATE) &&
                a.get(Calendar.MONTH) == b.get(Calendar.MONTH) &&
                a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
        }

        fun isSameDayMillis(millisA: Long, millisB: Long): Boolean {
            val calA = Calendar.getInstance().apply { timeInMillis = millisA }
            val calB = Calendar.getInstance().apply { timeInMillis = millisB }
            return isSameDay(calA, calB)
        }

        fun formatDateOnly(year: Int, month: Int, day: Int, dateFormat: String, locale: Locale): String {
            val cal = Calendar.getInstance().apply {
                clear()
                set(year, month, day, 12, 0, 0)
            }
            return SimpleDateFormat(dateFormat, locale).format(cal.time)
        }

        fun formatTimeOnly(hour: Int, minute: Int, timeFormat: String, locale: Locale): String {
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            return SimpleDateFormat(timeFormat, locale).format(cal.time)
        }

        fun formatWeekdaysSummary(mask: Int, isChinese: Boolean): String {
            if (mask == 0) return ""
            val orderedDays = listOf(
                Calendar.MONDAY to (if (isChinese) "周一" else "Mon"),
                Calendar.TUESDAY to (if (isChinese) "周二" else "Tue"),
                Calendar.WEDNESDAY to (if (isChinese) "周三" else "Wed"),
                Calendar.THURSDAY to (if (isChinese) "周四" else "Thu"),
                Calendar.FRIDAY to (if (isChinese) "周五" else "Fri"),
                Calendar.SATURDAY to (if (isChinese) "周六" else "Sat"),
                Calendar.SUNDAY to (if (isChinese) "周日" else "Sun")
            )
            val selected = orderedDays.filter { (day, _) -> RepeatSchedule.matchesCalendarDay(mask, day) }
            if (selected.size == 7) {
                return if (isChinese) "每天" else "Every day"
            }
            return selected.joinToString(if (isChinese) "、" else ", ") { it.second }
        }

        fun compareByName(a: Medication, b: Medication): Int {
            val byActive = compareByActive(a, b)
            return if (byActive != 0) byActive else a.name.compareTo(b.name, ignoreCase = true)
        }

        fun compareByTime(a: Medication, b: Medication): Int {
            val byActive = compareByActive(a, b)
            if (byActive != 0) return byActive

            if (a.isAsNeeded() && !b.isAsNeeded()) return 1
            if (!a.isAsNeeded() && b.isAsNeeded()) return -1
            if (a.isAsNeeded() && b.isAsNeeded()) return compareByName(a, b)

            val aDose = a.calculateClosestDose().timeInMillis
            val bDose = b.calculateClosestDose().timeInMillis
            val cmp = aDose.compareTo(bDose)
            return if (cmp != 0) cmp else compareByName(a, b)
        }

        fun compareByClosestDoseTransition(a: Medication, b: Medication): Int {
            val byActive = compareByActive(a, b)
            return if (byActive != 0) byActive else a.closestDoseTransitionTime().compareTo(b.closestDoseTransitionTime())
        }

        fun compareByType(a: Medication, b: Medication): Int {
            val byActive = compareByActive(a, b)
            if (byActive != 0) return byActive

            val byType = a.typeId.compareTo(b.typeId)
            return if (byType != 0) byType else compareByName(a, b)
        }

        private fun compareByActive(a: Medication, b: Medication): Int {
            return when {
                a.active && !b.active -> -1
                b.active && !a.active -> 1
                else -> 0
            }
        }

        private fun hasPositiveInterval(
            daysBetween: Int,
            weeksBetween: Int,
            monthsBetween: Int,
            yearsBetween: Int
        ): Boolean {
            return daysBetween > 0 || weeksBetween > 0 || monthsBetween > 0 || yearsBetween > 0
        }

        private fun setScheduleCalendar(
            cal: Calendar,
            year: Int,
            month: Int,
            day: Int,
            hour: Int,
            minute: Int
        ) {
            cal.clear()
            cal.set(year, month, day, hour, minute, 0)
            cal.set(Calendar.MILLISECOND, 0)
        }

        private fun addInterval(
            cal: Calendar,
            daysBetween: Int,
            weeksBetween: Int,
            monthsBetween: Int,
            yearsBetween: Int,
            multiplier: Int = 1
        ) {
            if (daysBetween != 0) cal.add(Calendar.DATE, daysBetween * multiplier)
            if (weeksBetween != 0) cal.add(Calendar.WEEK_OF_YEAR, weeksBetween * multiplier)
            if (monthsBetween != 0) cal.add(Calendar.MONTH, monthsBetween * multiplier)
            if (yearsBetween != 0) cal.add(Calendar.YEAR, yearsBetween * multiplier)
        }

        private fun advanceToMatchingWeekday(cal: Calendar, mask: Int, nowMillis: Long) {
            var guard = 0
            while ((cal.timeInMillis <= nowMillis || !RepeatSchedule.matchesCalendarDay(mask, cal.get(Calendar.DAY_OF_WEEK))) &&
                guard < 4000
            ) {
                cal.add(Calendar.DATE, 1)
                guard++
            }
        }

        private fun findPreviousWeekdayMatch(baseCal: Calendar, mask: Int): Calendar? {
            val prev = baseCal.clone() as Calendar
            for (step in 1..7) {
                prev.add(Calendar.DATE, -1)
                if (RepeatSchedule.matchesCalendarDay(mask, prev.get(Calendar.DAY_OF_WEEK))) {
                    return prev
                }
            }
            return null
        }

        private fun findNextWeekdayMatch(baseCal: Calendar, mask: Int): Calendar? {
            val next = baseCal.clone() as Calendar
            for (step in 1..7) {
                next.add(Calendar.DATE, 1)
                if (RepeatSchedule.matchesCalendarDay(mask, next.get(Calendar.DAY_OF_WEEK))) {
                    return next
                }
            }
            return null
        }
    }

    fun primarySchedule(): RepeatSchedule {
        return RepeatSchedule(
            hour,
            minute,
            startDay,
            startMonth,
            startYear,
            daysBetween,
            weeksBetween,
            monthsBetween,
            yearsBetween,
            daysOfWeekMask
        )
    }

    fun isIntervalFromLastDose(): Boolean = intervalFromLastDoseMinutes > 0

    fun isAsNeeded(): Boolean {
        if (isIntervalFromLastDose()) return false
        return hour < 0 || minute < 0 || startDay < 0 || startMonth < 0 || startYear < 0
    }

    fun isLowSupply(): Boolean {
        return remainingDoses != UNDEFINED_REMAINING &&
            lowSupplyThreshold >= 0 &&
            remainingDoses <= lowSupplyThreshold
    }

    fun effectiveSnoozeMinutes(): Int {
        return if (snoozeMinutes > 0) snoozeMinutes else DEFAULT_SNOOZE_MINUTES
    }

    fun nextDoseTimeFromLastDose(nowMillis: Long = System.currentTimeMillis()): Long {
        val latestTaken = doseRecord.maxOfOrNull { it.doseTime } ?: return nowMillis
        return latestTaken + intervalFromLastDoseMinutes * MILLIS_PER_MINUTE
    }

    fun remainingCooldownMillis(nowMillis: Long = System.currentTimeMillis()): Long {
        if (!isIntervalFromLastDose() || doseRecord.isEmpty()) return 0L
        return (nextDoseTimeFromLastDose(nowMillis) - nowMillis).coerceAtLeast(0L)
    }

    fun isCooldownActive(nowMillis: Long = System.currentTimeMillis()): Boolean {
        return remainingCooldownMillis(nowMillis) > 0L
    }

    /**
     * Advances schedule start times that are in the past to the next upcoming future occurrence.
     * Supports both interval-based and specific-weekday schedules safely.
     */
    fun updateStartsToFuture(nowMillis: Long = System.currentTimeMillis()) {
        if (isAsNeeded() || isIntervalFromLastDose()) return

        val localCalendar = Calendar.getInstance()

        if (daysOfWeekMask != 0) {
            setScheduleCalendar(localCalendar, startYear, startMonth, startDay, hour, minute)
            if (nowMillis >= localCalendar.timeInMillis ||
                !RepeatSchedule.matchesCalendarDay(daysOfWeekMask, localCalendar.get(Calendar.DAY_OF_WEEK))
            ) {
                advanceToMatchingWeekday(localCalendar, daysOfWeekMask, nowMillis)
                startDay = localCalendar.get(Calendar.DAY_OF_MONTH)
                startMonth = localCalendar.get(Calendar.MONTH)
                startYear = localCalendar.get(Calendar.YEAR)
            }
        } else if (hasPositiveInterval(daysBetween, weeksBetween, monthsBetween, yearsBetween)) {
            setScheduleCalendar(localCalendar, startYear, startMonth, startDay, hour, minute)
            if (nowMillis >= localCalendar.timeInMillis) {
                var steps = 0
                while (nowMillis >= localCalendar.timeInMillis && steps < MAX_SCHEDULE_STEPS) {
                    addInterval(localCalendar, daysBetween, weeksBetween, monthsBetween, yearsBetween, 1)
                    steps++
                }
                startDay = localCalendar.get(Calendar.DAY_OF_MONTH)
                startMonth = localCalendar.get(Calendar.MONTH)
                startYear = localCalendar.get(Calendar.YEAR)
            }
        }

        moreDosesPerDay.forEach { schedule ->
            if (schedule.hour < 0 || schedule.minute < 0 ||
                schedule.startDay < 0 || schedule.startMonth < 0 || schedule.startYear < 0
            ) {
                return@forEach
            }
            setScheduleCalendar(
                localCalendar,
                schedule.startYear,
                schedule.startMonth,
                schedule.startDay,
                schedule.hour,
                schedule.minute
            )
            if (schedule.daysOfWeekMask != 0) {
                if (nowMillis >= localCalendar.timeInMillis ||
                    !RepeatSchedule.matchesCalendarDay(schedule.daysOfWeekMask, localCalendar.get(Calendar.DAY_OF_WEEK))
                ) {
                    advanceToMatchingWeekday(localCalendar, schedule.daysOfWeekMask, nowMillis)
                    schedule.startDay = localCalendar.get(Calendar.DAY_OF_MONTH)
                    schedule.startMonth = localCalendar.get(Calendar.MONTH)
                    schedule.startYear = localCalendar.get(Calendar.YEAR)
                }
            } else if (hasPositiveInterval(
                    schedule.daysBetween,
                    schedule.weeksBetween,
                    schedule.monthsBetween,
                    schedule.yearsBetween
                )
            ) {
                if (nowMillis >= localCalendar.timeInMillis) {
                    var steps = 0
                    while (nowMillis >= localCalendar.timeInMillis && steps < MAX_SCHEDULE_STEPS) {
                        addInterval(
                            localCalendar,
                            schedule.daysBetween,
                            schedule.weeksBetween,
                            schedule.monthsBetween,
                            schedule.yearsBetween,
                            1
                        )
                        steps++
                    }
                    schedule.startDay = localCalendar.get(Calendar.DAY_OF_MONTH)
                    schedule.startMonth = localCalendar.get(Calendar.MONTH)
                    schedule.startYear = localCalendar.get(Calendar.YEAR)
                }
            }
        }
    }

    fun calculateNextDose(nowMillis: Long = System.currentTimeMillis()): ScheduleSortTriple {
        if (isIntervalFromLastDose()) {
            val nextMillis = nextDoseTimeFromLastDose(nowMillis)
            val cal = Calendar.getInstance().apply { timeInMillis = nextMillis }
            val synthetic = RepeatSchedule(
                hour = cal.get(Calendar.HOUR_OF_DAY),
                minute = cal.get(Calendar.MINUTE),
                startDay = cal.get(Calendar.DAY_OF_MONTH),
                startMonth = cal.get(Calendar.MONTH),
                startYear = cal.get(Calendar.YEAR),
                daysBetween = 0
            )
            return ScheduleSortTriple(nextMillis, synthetic, -1)
        }

        val scheduleTripleList = ArrayList<ScheduleSortTriple>()
        val localCalendar = Calendar.getInstance()

        setScheduleCalendar(localCalendar, startYear, startMonth, startDay, hour, minute)
        val primaryTriple = ScheduleSortTriple(localCalendar.timeInMillis, primarySchedule(), -1)
        var nextDose = primaryTriple
        scheduleTripleList.add(primaryTriple)

        moreDosesPerDay.forEachIndexed { index, schedule ->
            setScheduleCalendar(
                localCalendar,
                schedule.startYear,
                schedule.startMonth,
                schedule.startDay,
                schedule.hour,
                schedule.minute
            )
            scheduleTripleList.add(ScheduleSortTriple(localCalendar.timeInMillis, schedule, index))
        }

        scheduleTripleList.sort()

        for (triple in scheduleTripleList) {
            if (triple.timeInMillis > nowMillis) {
                nextDose = triple
                break
            }
        }

        return nextDose
    }

    fun calculateClosestDose(nowMillis: Long = System.currentTimeMillis()): ScheduleSortTriple {
        if (isIntervalFromLastDose()) {
            return calculateNextDose(nowMillis)
        }
        return calculateClosestDoseForTime(nowMillis, allowPreStart = false)
    }

    fun calculateClosestDoseForTime(
        targetTimeMillis: Long,
        allowPreStart: Boolean = true
    ): ScheduleSortTriple {
        if (isIntervalFromLastDose()) {
            val cal = Calendar.getInstance().apply { timeInMillis = targetTimeMillis }
            return ScheduleSortTriple(
                targetTimeMillis,
                RepeatSchedule(
                    cal.get(Calendar.HOUR_OF_DAY),
                    cal.get(Calendar.MINUTE),
                    cal.get(Calendar.DAY_OF_MONTH),
                    cal.get(Calendar.MONTH),
                    cal.get(Calendar.YEAR),
                    0
                ),
                -1
            )
        }

        val candidates = ArrayList<ScheduleSortTriple>()
        val localCalendar = Calendar.getInstance()

        fun addCandidatesFor(schedule: RepeatSchedule, index: Int) {
            setScheduleCalendar(
                localCalendar,
                schedule.startYear,
                schedule.startMonth,
                schedule.startDay,
                schedule.hour,
                schedule.minute
            )
            val baseMillis = localCalendar.timeInMillis
            candidates.add(ScheduleSortTriple(baseMillis, schedule, index))

            if (schedule.daysOfWeekMask != 0) {
                if (allowPreStart) {
                    val targetCal = Calendar.getInstance().apply {
                        timeInMillis = targetTimeMillis
                        set(Calendar.HOUR_OF_DAY, schedule.hour)
                        set(Calendar.MINUTE, schedule.minute)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    for (offset in -7..7) {
                        val probe = (targetCal.clone() as Calendar).apply { add(Calendar.DATE, offset) }
                        if (RepeatSchedule.matchesCalendarDay(schedule.daysOfWeekMask, probe.get(Calendar.DAY_OF_WEEK))) {
                            candidates.add(ScheduleSortTriple(probe.timeInMillis, schedule, index))
                        }
                    }
                } else {
                    findPreviousWeekdayMatch(localCalendar, schedule.daysOfWeekMask)?.let { prev ->
                        if (prev.timeInMillis <= targetTimeMillis) {
                            candidates.add(ScheduleSortTriple(prev.timeInMillis, schedule, index))
                        }
                    }
                    findNextWeekdayMatch(localCalendar, schedule.daysOfWeekMask)?.let { next ->
                        candidates.add(ScheduleSortTriple(next.timeInMillis, schedule, index))
                    }
                }
                return
            }

            if (!hasPositiveInterval(
                    schedule.daysBetween,
                    schedule.weeksBetween,
                    schedule.monthsBetween,
                    schedule.yearsBetween
                )
            ) {
                return
            }

            if (allowPreStart) {
                val probe = localCalendar.clone() as Calendar
                var steps = 0
                if (targetTimeMillis < probe.timeInMillis) {
                    while (targetTimeMillis < probe.timeInMillis && steps < MAX_SCHEDULE_STEPS) {
                        addInterval(
                            probe,
                            schedule.daysBetween,
                            schedule.weeksBetween,
                            schedule.monthsBetween,
                            schedule.yearsBetween,
                            -1
                        )
                        steps++
                    }
                    candidates.add(ScheduleSortTriple(probe.timeInMillis, schedule, index))
                    addInterval(
                        probe,
                        schedule.daysBetween,
                        schedule.weeksBetween,
                        schedule.monthsBetween,
                        schedule.yearsBetween,
                        1
                    )
                    candidates.add(ScheduleSortTriple(probe.timeInMillis, schedule, index))
                } else {
                    while (targetTimeMillis > probe.timeInMillis && steps < MAX_SCHEDULE_STEPS) {
                        addInterval(
                            probe,
                            schedule.daysBetween,
                            schedule.weeksBetween,
                            schedule.monthsBetween,
                            schedule.yearsBetween,
                            1
                        )
                        steps++
                    }
                    candidates.add(ScheduleSortTriple(probe.timeInMillis, schedule, index))
                    addInterval(
                        probe,
                        schedule.daysBetween,
                        schedule.weeksBetween,
                        schedule.monthsBetween,
                        schedule.yearsBetween,
                        -1
                    )
                    candidates.add(ScheduleSortTriple(probe.timeInMillis, schedule, index))
                }
            } else {
                val prevCal = localCalendar.clone() as Calendar
                addInterval(
                    prevCal,
                    schedule.daysBetween,
                    schedule.weeksBetween,
                    schedule.monthsBetween,
                    schedule.yearsBetween,
                    -1
                )
                if (prevCal.timeInMillis <= targetTimeMillis) {
                    candidates.add(ScheduleSortTriple(prevCal.timeInMillis, schedule, index))
                }

                val nextCal = localCalendar.clone() as Calendar
                addInterval(
                    nextCal,
                    schedule.daysBetween,
                    schedule.weeksBetween,
                    schedule.monthsBetween,
                    schedule.yearsBetween,
                    1
                )
                candidates.add(ScheduleSortTriple(nextCal.timeInMillis, schedule, index))
            }
        }

        addCandidatesFor(primarySchedule(), -1)
        moreDosesPerDay.forEachIndexed { index, schedule ->
            addCandidatesFor(schedule, index)
        }

        return candidates.minWithOrNull { s1, s2 ->
            val d1 = abs(s1.timeInMillis - targetTimeMillis)
            val d2 = abs(s2.timeInMillis - targetTimeMillis)
            val diff = d1.compareTo(d2)
            if (diff != 0) diff else s1.timeInMillis.compareTo(s2.timeInMillis)
        } ?: ScheduleSortTriple(targetTimeMillis, primarySchedule(), -1)
    }

    fun closestDoseAlreadyTaken(nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (isAsNeeded() || doseRecord.isEmpty()) return false
        if (isIntervalFromLastDose()) {
            return isCooldownActive(nowMillis)
        }
        val closestDose = calculateClosestDose(nowMillis).timeInMillis
        return doseRecord.any { !it.isAsNeeded() && it.closestDose == closestDose }
    }

    /**
     * Returns true when this active medication has a dose relevant to today's checklist.
     */
    fun isRelevantForToday(nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (!active) return false
        if (isAsNeeded()) return false
        if (isIntervalFromLastDose()) return true
        val closest = calculateClosestDose(nowMillis).timeInMillis
        val next = calculateNextDose(nowMillis).timeInMillis
        if (isSameDayMillis(closest, nowMillis) || isSameDayMillis(next, nowMillis)) return true
        // Also surface overdue un-taken doses from earlier.
        return closest < nowMillis && !closestDoseAlreadyTaken(nowMillis)
    }

    /**
     * Checks whether this scheduled medication has an expected dose on the given calendar date.
     * Never counts dates strictly before the medication's earliest tracked day (earliest logged
     * dose or schedule start date; if today's dose was already rolled forward by one interval to
     * tomorrow, today itself remains tracked while earlier days remain neutral).
     */
    fun expectedDosesOnDate(
        year: Int,
        month: Int,
        day: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): Int {
        if (!active || isAsNeeded() || isIntervalFromLastDose()) return 0
        val dayStart = Calendar.getInstance().apply {
            clear()
            set(year, month, day, 0, 0, 0)
        }
        val earliestTracked = earliestTrackedDayStartMillis(nowMillis)
        if (earliestTracked != null && dayStart.timeInMillis < earliestTracked) {
            return 0
        }
        val dayEnd = (dayStart.clone() as Calendar).apply { add(Calendar.DATE, 1) }
        val dayOfWeek = dayStart.get(Calendar.DAY_OF_WEEK)
        var count = 0

        fun checkSchedule(schedule: RepeatSchedule) {
            if (schedule.hour < 0 || schedule.minute < 0 ||
                schedule.startDay < 0 || schedule.startMonth < 0 || schedule.startYear < 0
            ) return

            if (schedule.daysOfWeekMask != 0) {
                if (RepeatSchedule.matchesCalendarDay(schedule.daysOfWeekMask, dayOfWeek)) {
                    count++
                }
                return
            }

            if (!hasPositiveInterval(
                    schedule.daysBetween,
                    schedule.weeksBetween,
                    schedule.monthsBetween,
                    schedule.yearsBetween
                )
            ) return

            val probe = Calendar.getInstance()
            setScheduleCalendar(probe, schedule.startYear, schedule.startMonth, schedule.startDay, schedule.hour, schedule.minute)
            val startMillis = dayStart.timeInMillis
            val endMillis = dayEnd.timeInMillis
            var steps = 0

            if (probe.timeInMillis >= endMillis) {
                while (probe.timeInMillis >= endMillis && steps < MAX_SCHEDULE_STEPS) {
                    addInterval(probe, schedule.daysBetween, schedule.weeksBetween, schedule.monthsBetween, schedule.yearsBetween, -1)
                    steps++
                }
            } else if (probe.timeInMillis < startMillis) {
                while (probe.timeInMillis < startMillis && steps < MAX_SCHEDULE_STEPS) {
                    addInterval(probe, schedule.daysBetween, schedule.weeksBetween, schedule.monthsBetween, schedule.yearsBetween, 1)
                    steps++
                }
            }

            if (probe.timeInMillis in startMillis until endMillis) {
                count++
            }
        }

        checkSchedule(primarySchedule())
        moreDosesPerDay.forEach { checkSchedule(it) }
        return count
    }

    private fun earliestTrackedDayStartMillis(nowMillis: Long): Long? {
        var earliest: Long? = null
        fun consider(dayMidnightMillis: Long) {
            val cur = earliest
            if (cur == null || dayMidnightMillis < cur) {
                earliest = dayMidnightMillis
            }
        }

        val cal = Calendar.getInstance()
        doseRecord.minOfOrNull { it.doseTime }?.let { firstDose ->
            cal.timeInMillis = firstDose
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            consider(cal.timeInMillis)
        }

        val todayStart = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val todayEnd = Calendar.getInstance().apply {
            timeInMillis = todayStart
            add(Calendar.DATE, 1)
        }.timeInMillis

        fun considerSchedule(schedule: RepeatSchedule) {
            if (schedule.hour < 0 || schedule.minute < 0 ||
                schedule.startDay < 0 || schedule.startMonth < 0 || schedule.startYear < 0
            ) return

            cal.clear()
            cal.set(schedule.startYear, schedule.startMonth, schedule.startDay, 0, 0, 0)
            val schedDayMidnight = cal.timeInMillis
            consider(schedDayMidnight)

            // If updateStartsToFuture already advanced today's just-elapsed dose to the next
            // occurrence, stepping back 1 occurrence lands on today — keep today tracked while
            // never marking earlier pre-creation days as missed.
            if (schedDayMidnight >= todayEnd) {
                val probe = Calendar.getInstance()
                setScheduleCalendar(probe, schedule.startYear, schedule.startMonth, schedule.startDay, schedule.hour, schedule.minute)
                if (schedule.daysOfWeekMask != 0) {
                    val prev = findPreviousWeekdayMatch(probe, schedule.daysOfWeekMask)
                    if (prev != null && prev.timeInMillis in todayStart until todayEnd && prev.timeInMillis <= nowMillis) {
                        consider(todayStart)
                    }
                } else if (hasPositiveInterval(
                        schedule.daysBetween,
                        schedule.weeksBetween,
                        schedule.monthsBetween,
                        schedule.yearsBetween
                    )
                ) {
                    addInterval(probe, schedule.daysBetween, schedule.weeksBetween, schedule.monthsBetween, schedule.yearsBetween, -1)
                    if (probe.timeInMillis in todayStart until todayEnd && probe.timeInMillis <= nowMillis) {
                        consider(todayStart)
                    }
                }
            }
        }

        considerSchedule(primarySchedule())
        moreDosesPerDay.forEach { considerSchedule(it) }
        return earliest
    }

    fun closestDoseTransitionTime(nowMillis: Long = System.currentTimeMillis()): Long {
        if (isAsNeeded()) return FALLBACK_TRANSITION_TIME
        if (isIntervalFromLastDose()) {
            val next = nextDoseTimeFromLastDose(nowMillis)
            return if (next > nowMillis) next else FALLBACK_TRANSITION_TIME
        }
        updateStartsToFuture(nowMillis)
        val closest = calculateClosestDose(nowMillis).timeInMillis
        val next = calculateNextDose(nowMillis).timeInMillis
        val midpoint = ((closest.toBigInteger() + next.toBigInteger()) / 2L.toBigInteger()).toLong() + 1L
        return if (midpoint > nowMillis) midpoint else next
    }

    fun timeSinceLastTakenDose(nowMillis: Long = System.currentTimeMillis()): Long {
        val latestDoseTime = doseRecord.maxOfOrNull { it.doseTime } ?: return -1L
        return (nowMillis - latestDoseTime).coerceAtLeast(0L)
    }

    fun hasDoseRemaining(): Boolean {
        return remainingDoses > 0 || remainingDoses == UNDEFINED_REMAINING
    }

    fun addNewTakenDose(takenDose: DoseRecord, deductRemaining: Boolean = true) {
        doseRecord.add(takenDose)
        if (deductRemaining && remainingDoses > 0) {
            remainingDoses--
        }
        doseRecord.sort()
    }

    fun removeTakenDose(doseIndex: Int, realDose: Boolean) {
        if (doseIndex !in doseRecord.indices) return
        doseRecord.removeAt(doseIndex)
        if (!realDose && remainingDoses >= 0) {
            remainingDoses++
        }
    }

    fun removeTakenDose(takenDose: DoseRecord, realDose: Boolean) {
        if (doseRecord.remove(takenDose) && !realDose && remainingDoses >= 0) {
            remainingDoses++
        }
    }
}
