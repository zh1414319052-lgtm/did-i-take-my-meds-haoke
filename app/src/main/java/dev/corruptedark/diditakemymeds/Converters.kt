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

import androidx.room.TypeConverter
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.lang.reflect.Type

class Converters {
    companion object {
        private val gson = Gson()
        private val doseListType: Type = object : TypeToken<ArrayList<DoseRecord>>() {}.type
        private val scheduleListType: Type = object : TypeToken<ArrayList<RepeatSchedule>>() {}.type

        @TypeConverter
        @JvmStatic
        fun toJson(list: ArrayList<DoseRecord>?): String {
            return gson.toJson(list ?: ArrayList<DoseRecord>())
        }

        @TypeConverter
        @JvmStatic
        fun fromJson(string: String?): ArrayList<DoseRecord> {
            if (string.isNullOrBlank()) return ArrayList()
            return runCatching {
                gson.fromJson<ArrayList<DoseRecord>>(string, doseListType) ?: ArrayList()
            }.getOrElse { ArrayList() }
        }

        @TypeConverter
        @JvmStatic
        fun timeOfDayListToJson(list: ArrayList<RepeatSchedule>?): String {
            return gson.toJson(list ?: ArrayList<RepeatSchedule>())
        }

        @TypeConverter
        @JvmStatic
        fun timeOfDayListFromJson(string: String?): ArrayList<RepeatSchedule> {
            if (string.isNullOrBlank()) return ArrayList()
            return runCatching {
                gson.fromJson<ArrayList<RepeatSchedule>>(string, scheduleListType) ?: ArrayList()
            }.getOrElse { ArrayList() }
        }
    }
}
