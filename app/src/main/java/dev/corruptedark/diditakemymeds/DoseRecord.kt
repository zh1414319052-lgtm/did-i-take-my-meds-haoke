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

data class DoseRecord(
    val doseTime: Long,
    val closestDose: Long = NONE,
    val note: String? = null
) : Comparable<DoseRecord> {

    companion object {
        const val NONE = -1L
        const val INVALID_TIME = -2L
    }

    fun displayNote(): String = note?.trim().orEmpty()

    private fun effectiveTimestamp(): Long {
        return if (isAsNeeded()) doseTime else closestDose
    }

    override fun compareTo(other: DoseRecord): Int {
        val primaryCmp = other.effectiveTimestamp().compareTo(this.effectiveTimestamp())
        return if (primaryCmp != 0) {
            primaryCmp
        } else {
            other.doseTime.compareTo(this.doseTime)
        }
    }

    fun isAsNeeded(): Boolean {
        return closestDose == NONE
    }
}
