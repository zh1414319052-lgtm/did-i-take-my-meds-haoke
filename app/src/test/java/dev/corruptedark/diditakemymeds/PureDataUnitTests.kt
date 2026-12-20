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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Calendar
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PureDataUnitTests {

    /**
     * Higher valued doses should be treated as lower in comparisons (newest first).
     */
    @Test
    fun doseRecordCompare_isCorrect() {
        val dose1 = DoseRecord(1L, 2L)
        val dose2 = DoseRecord(2L, 2L)

        assertEquals(1, dose1.compareTo(dose2))
        assertEquals(-1, dose2.compareTo(dose1))
        assertEquals(0, dose1.compareTo(dose1))
        assertEquals(0, dose2.compareTo(dose2))

        val dose3 = DoseRecord(1L)
        val dose4 = DoseRecord(2L)

        assertEquals(1, dose3.compareTo(dose4))
        assertEquals(-1, dose4.compareTo(dose3))
        assertEquals(0, dose3.compareTo(dose3))
        assertEquals(0, dose4.compareTo(dose4))

        val dose5 = DoseRecord(1L, 1L)
        val dose6 = DoseRecord(1L, 2L)

        assertEquals(1, dose5.compareTo(dose6))
        assertEquals(-1, dose6.compareTo(dose5))

        val dose7 = DoseRecord(1L, 1L)
        val dose8 = DoseRecord(2L, 2L)

        assertEquals(1, dose7.compareTo(dose8))
        assertEquals(-1, dose8.compareTo(dose7))

        val dose9 = DoseRecord(2L, 1L)
        val dose10 = DoseRecord(1L, 2L)

        assertEquals(1, dose9.compareTo(dose10))
        assertEquals(-1, dose10.compareTo(dose9))
    }

    @Test
    fun doseRecordCompare_mixedScheduledAndAsNeeded_sortsNewestFirst() {
        val olderScheduled = DoseRecord(doseTime = 1_000L, closestDose = 1_000L)
        val newerAsNeeded = DoseRecord(doseTime = 5_000L)
        val list = mutableListOf(olderScheduled, newerAsNeeded)
        list.sort()
        assertEquals(newerAsNeeded, list.first())
    }

    @Test
    fun doseRecordAsNeededAndNote_isCorrect() {
        val dose1 = DoseRecord(1L, DoseRecord.NONE, "  fever 38.5C  ")
        assertTrue(dose1.isAsNeeded())
        assertEquals("fever 38.5C", dose1.displayNote())

        val dose2 = DoseRecord(1L, 5L, null)
        assertFalse(dose2.isAsNeeded())
        assertEquals("", dose2.displayNote())
    }

    @Test
    fun primaryLanguageResolution_usesOnlyFirstPreferredLocale() {
        assertEquals(Locale.SIMPLIFIED_CHINESE, AppLanguageHelper.resolveTargetLocale(listOf(Locale.SIMPLIFIED_CHINESE)))
        assertEquals(Locale.SIMPLIFIED_CHINESE, AppLanguageHelper.resolveTargetLocale(listOf(Locale.TRADITIONAL_CHINESE, Locale.US)))
        assertEquals(Locale.SIMPLIFIED_CHINESE, AppLanguageHelper.resolveTargetLocale(listOf(Locale("zh", "HK"), Locale.ENGLISH)))
        assertEquals(Locale.ENGLISH, AppLanguageHelper.resolveTargetLocale(listOf(Locale.US, Locale.SIMPLIFIED_CHINESE)))
        assertEquals(Locale.ENGLISH, AppLanguageHelper.resolveTargetLocale(listOf(Locale.JAPAN, Locale.TRADITIONAL_CHINESE)))
        assertEquals(Locale.ENGLISH, AppLanguageHelper.resolveTargetLocale(emptyList()))
    }

    @Test
    fun medicationSchedule_preventsPhantomPreStartDoseAndZeroIntervalLoop() {
        val cal = Calendar.getInstance().apply {
            clear()
            set(2026, Calendar.FEBRUARY, 8, 12, 0, 0)
        }
        val med = Medication(
            name = "TestMed",
            hour = 12,
            minute = 0,
            description = "",
            startDay = 8,
            startMonth = Calendar.FEBRUARY,
            startYear = 2026,
            daysBetween = 1
        )
        val feb7Morning = Calendar.getInstance().apply {
            clear()
            set(2026, Calendar.FEBRUARY, 7, 10, 0, 0)
        }.timeInMillis

        val closest = med.calculateClosestDose(feb7Morning)
        assertEquals(cal.timeInMillis, closest.timeInMillis)

        val zeroIntervalMed = med.copy(daysBetween = 0, weeksBetween = 0, monthsBetween = 0, yearsBetween = 0)
        zeroIntervalMed.updateStartsToFuture(cal.timeInMillis + 86_400_000L)
        assertEquals(8, zeroIntervalMed.startDay)
    }

    @Test
    fun medicationWeekdayRecurrenceAndLowSupply_workAsExpected() {
        val monWedFriMask = RepeatSchedule.MASK_MONDAY or RepeatSchedule.MASK_WEDNESDAY or RepeatSchedule.MASK_FRIDAY
        val med = Medication(
            name = "Vitamin D",
            hour = 9,
            minute = 0,
            description = "",
            startDay = 1,
            startMonth = Calendar.JUNE,
            startYear = 2026,
            daysOfWeekMask = monWedFriMask,
            remainingDoses = 5,
            lowSupplyThreshold = 5
        )
        // 2026-06-01 is Monday, 2026-06-02 is Tuesday, 2026-06-03 is Wednesday.
        assertEquals(1, med.expectedDosesOnDate(2026, Calendar.JUNE, 1))
        assertEquals(0, med.expectedDosesOnDate(2026, Calendar.JUNE, 2))
        assertEquals(1, med.expectedDosesOnDate(2026, Calendar.JUNE, 3))
        assertTrue(med.isLowSupply())
        med.remainingDoses = 6
        assertFalse(med.isLowSupply())
    }

    @Test
    fun medicationExpectedDoses_ignoresDaysBeforeStartOrFirstDose() {
        val nowDec21 = Calendar.getInstance().apply {
            clear()
            set(2026, Calendar.DECEMBER, 21, 7, 10, 0)
        }.timeInMillis

        // Newly created daily med on Dec 21 07:07 already rolled forward to Dec 22 07:07.
        val rolledMed = Medication(
            name = "Vitamin D3",
            hour = 7,
            minute = 7,
            description = "",
            startDay = 22,
            startMonth = Calendar.DECEMBER,
            startYear = 2026,
            daysBetween = 1
        )
        assertEquals(0, rolledMed.expectedDosesOnDate(2026, Calendar.DECEMBER, 1, nowDec21))
        assertEquals(0, rolledMed.expectedDosesOnDate(2026, Calendar.DECEMBER, 20, nowDec21))
        assertEquals(1, rolledMed.expectedDosesOnDate(2026, Calendar.DECEMBER, 21, nowDec21))
        assertEquals(1, rolledMed.expectedDosesOnDate(2026, Calendar.DECEMBER, 22, nowDec21))

        // Future-scheduled med starting Dec 25 should not count Dec 21..24.
        val futureMed = rolledMed.copy(startDay = 25)
        assertEquals(0, futureMed.expectedDosesOnDate(2026, Calendar.DECEMBER, 21, nowDec21))
        assertEquals(0, futureMed.expectedDosesOnDate(2026, Calendar.DECEMBER, 24, nowDec21))
        assertEquals(1, futureMed.expectedDosesOnDate(2026, Calendar.DECEMBER, 25, nowDec21))

        // Med with earliest logged dose on Dec 17 should track Dec 17..21 and ignore Dec 16.
        val dec17Dose = Calendar.getInstance().apply {
            clear()
            set(2026, Calendar.DECEMBER, 17, 7, 15, 0)
        }.timeInMillis
        val historyMed = rolledMed.copy().apply {
            addNewTakenDose(DoseRecord(dec17Dose, dec17Dose), deductRemaining = false)
        }
        assertEquals(0, historyMed.expectedDosesOnDate(2026, Calendar.DECEMBER, 16, nowDec21))
        assertEquals(1, historyMed.expectedDosesOnDate(2026, Calendar.DECEMBER, 17, nowDec21))
        assertEquals(1, historyMed.expectedDosesOnDate(2026, Calendar.DECEMBER, 19, nowDec21))
        assertEquals(1, historyMed.expectedDosesOnDate(2026, Calendar.DECEMBER, 21, nowDec21))
    }

    @Test
    fun medicationIntervalFromLastDose_tracksCooldownCorrectly() {
        val med = Medication(
            name = "Ibuprofen",
            hour = -1,
            minute = -1,
            description = "",
            startDay = -1,
            startMonth = -1,
            startYear = -1,
            intervalFromLastDoseMinutes = 360 // 6h
        )
        val t0 = 1_700_000_000_000L
        assertTrue(med.isIntervalFromLastDose())
        assertFalse(med.isAsNeeded())
        assertFalse(med.isCooldownActive(t0))

        med.addNewTakenDose(DoseRecord(t0))
        assertTrue(med.isCooldownActive(t0 + 60_000L))
        assertEquals(359 * 60_000L, med.remainingCooldownMillis(t0 + 60_000L))
        assertFalse(med.isCooldownActive(t0 + 360 * 60_000L))
    }

    @Test
    fun zipFileManager_rejectsZipSlipAndHandlesLegacyLeadingSlash() {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("../evil.txt"))
            zos.write("bad".toByteArray())
            zos.closeEntry()
        }
        val tempOut = createTempDir("zip_slip_test")
        try {
            var threw = false
            try {
                ZipFileManager.streamZipToFolder(ByteArrayInputStream(baos.toByteArray()), tempOut)
            } catch (_: SecurityException) {
                threw = true
            }
            assertTrue(threw)
        } finally {
            tempOut.deleteRecursively()
        }

        val legacyBaos = ByteArrayOutputStream()
        ZipOutputStream(legacyBaos).use { zos ->
            zos.putNextEntry(ZipEntry("/medications"))
            zos.write("ok".toByteArray())
            zos.closeEntry()
        }
        val tempLegacy = createTempDir("zip_legacy_test")
        try {
            ZipFileManager.streamZipToFolder(ByteArrayInputStream(legacyBaos.toByteArray()), tempLegacy)
            assertTrue(File(tempLegacy, "medications").exists())
        } finally {
            tempLegacy.deleteRecursively()
        }
    }
}
