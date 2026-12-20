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

import androidx.lifecycle.LiveData
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import dev.corruptedark.diditakemymeds.MedicationDB.Companion.MED_TABLE

@Dao
interface MedicationDao {
    @Insert
    fun insertAll(vararg medications: Medication): List<Long>

    @Update
    fun updateMedications(vararg medications: Medication)

    @Delete
    fun delete(medication: Medication)

    @Query("SELECT * FROM $MED_TABLE WHERE id = :medId LIMIT 1")
    fun get(medId: Long): Medication?

    @Query("SELECT * FROM $MED_TABLE")
    fun getAll(): LiveData<MutableList<Medication>>

    @Query("SELECT * FROM $MED_TABLE")
    fun getAllRaw(): MutableList<Medication>

    @Query("SELECT COUNT(*) FROM $MED_TABLE")
    fun count(): Int

    @Query("SELECT EXISTS(SELECT * FROM $MED_TABLE WHERE id = :medId)")
    fun medicationExists(medId: Long): Boolean
}
