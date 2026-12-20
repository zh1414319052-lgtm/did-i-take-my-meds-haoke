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

import java.util.Calendar

data class RepeatSchedule(
    var hour: Int,
    var minute: Int,
    var startDay: Int,
    var startMonth: Int,
    var startYear: Int,
    var daysBetween: Int = 1,
    var weeksBetween: Int = 0,
    var monthsBetween: Int = 0,
    var yearsBetween: Int = 0,
    var daysOfWeekMask: Int = 0
) {
    companion object {
        const val MASK_SUNDAY = 1 shl (Calendar.SUNDAY - 1)
        const val MASK_MONDAY = 1 shl (Calendar.MONDAY - 1)
        const val MASK_TUESDAY = 1 shl (Calendar.TUESDAY - 1)
        const val MASK_WEDNESDAY = 1 shl (Calendar.WEDNESDAY - 1)
        const val MASK_THURSDAY = 1 shl (Calendar.THURSDAY - 1)
        const val MASK_FRIDAY = 1 shl (Calendar.FRIDAY - 1)
        const val MASK_SATURDAY = 1 shl (Calendar.SATURDAY - 1)
        const val MASK_ALL_DAYS = 0b1111111

        fun bitForCalendarDay(dayOfWeek: Int): Int {
            return if (dayOfWeek in Calendar.SUNDAY..Calendar.SATURDAY) {
                1 shl (dayOfWeek - 1)
            } else {
                0
            }
        }

        fun matchesCalendarDay(mask: Int, dayOfWeek: Int): Boolean {
            return (mask and bitForCalendarDay(dayOfWeek)) != 0
        }
    }
}
