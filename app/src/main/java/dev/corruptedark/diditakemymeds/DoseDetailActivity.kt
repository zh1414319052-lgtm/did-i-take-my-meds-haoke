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

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.os.Bundle
import android.text.format.DateFormat
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.AppCompatImageButton
import androidx.appcompat.widget.AppCompatImageView
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.lifecycleScope
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textview.MaterialTextView
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class DoseDetailActivity : BaseLocalizedActivity() {

    companion object {
        private const val MAX_DECODE_DIMENSION = 1600
    }

    private var hourTaken: Int = -1
    private var minuteTaken: Int = -1
    private var dayTaken: Int = -1
    private var monthTaken: Int = -1
    private var yearTaken: Int = -1
    private var medId = Medication.INVALID_MED_ID
    private var doseTime = DoseRecord.INVALID_TIME
    private var closestDose = DoseRecord.NONE
    private var pickerIsOpen = false

    private lateinit var toolbar: MaterialToolbar
    private lateinit var doseDetailScroll: ScrollView
    private lateinit var timeTakenLabel: MaterialTextView
    private lateinit var startTakenTimeEditButton: AppCompatImageButton
    private lateinit var takenTimeEditLayout: LinearLayout
    private lateinit var takenTimeButton: MaterialButton
    private lateinit var takenDateButton: MaterialButton
    private lateinit var takenTimeConfirmButton: AppCompatImageButton
    private lateinit var takenTimeCancelButton: AppCompatImageButton
    private lateinit var closestDoseLabel: MaterialTextView
    private lateinit var doseNoteInput: TextInputEditText
    private lateinit var saveNoteButton: MaterialButton
    private lateinit var proofImageView: AppCompatImageView
    private lateinit var noImageLabel: MaterialTextView

    private lateinit var imageFolder: File
    private var yesterdayString = ""
    private var todayString = ""
    private var tomorrowString = ""
    private var dateFormat = ""
    private var systemIs24Hour = false
    private var timeFormat = ""
    private lateinit var locale: Locale

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_dose_detail)

        toolbar = findViewById(R.id.toolbar)
        doseDetailScroll = findViewById(R.id.dose_detail_scroll)
        timeTakenLabel = findViewById(R.id.dose_taken_time_label)
        startTakenTimeEditButton = findViewById(R.id.start_taken_time_edit_button)
        takenTimeEditLayout = findViewById(R.id.taken_time_edit_layout)
        takenTimeButton = findViewById(R.id.taken_time_button)
        takenDateButton = findViewById(R.id.taken_date_button)
        takenTimeConfirmButton = findViewById(R.id.taken_time_confirm_button)
        takenTimeCancelButton = findViewById(R.id.taken_time_cancel_button)
        closestDoseLabel = findViewById(R.id.closest_dose_time_label)
        doseNoteInput = findViewById(R.id.dose_note_input)
        saveNoteButton = findViewById(R.id.save_note_button)
        proofImageView = findViewById(R.id.proof_image_view)
        noImageLabel = findViewById(R.id.no_image_label)

        imageFolder = File(filesDir, getString(R.string.image_path))

        setSupportActionBar(toolbar)
        supportActionBar?.title = getString(R.string.dose_details)
        supportActionBar?.setDisplayShowHomeEnabled(true)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
        applyEdgeToEdgeInsets(toolbar, doseDetailScroll)

        medId = intent.getLongExtra(getString(R.string.med_id_key), Medication.INVALID_MED_ID)
        doseTime = intent.getLongExtra(getString(R.string.dose_time_key), DoseRecord.INVALID_TIME)
        closestDose = intent.getLongExtra(getString(R.string.time_taken_key), DoseRecord.NONE)

        yesterdayString = getString(R.string.yesterday)
        todayString = getString(R.string.today)
        tomorrowString = getString(R.string.tomorrow)
        dateFormat = getString(R.string.date_format)
        systemIs24Hour = DateFormat.is24HourFormat(this)
        timeFormat = if (systemIs24Hour) getString(R.string.time_24) else getString(R.string.time_12)
        locale = AppLanguageHelper.resolveSystemTargetLocale()

        syncEditFieldsFromDoseTime()
        renderTimestamps()

        startTakenTimeEditButton.setOnClickListener {
            if (takenTimeEditLayout.visibility == View.GONE) {
                syncEditFieldsFromDoseTime()
                takenTimeButton.text = Medication.formatTimeOnly(hourTaken, minuteTaken, timeFormat, locale)
                takenDateButton.text = Medication.formatDateOnly(yearTaken, monthTaken, dayTaken, dateFormat, locale)
                takenTimeEditLayout.visibility = View.VISIBLE
            } else {
                takenTimeEditLayout.visibility = View.GONE
            }
        }

        takenTimeButton.setOnClickListener { view -> openTimePicker(view) }
        takenDateButton.setOnClickListener { view -> openDatePicker(view) }

        takenTimeConfirmButton.setOnClickListener {
            val newMillis = buildEditedTimestampMillis()
            if (newMillis != doseTime) {
                MaterialAlertDialogBuilder(this)
                    .setTitle(getString(R.string.are_you_sure))
                    .setMessage(getString(R.string.dose_update_warning))
                    .setNegativeButton(getString(R.string.cancel)) { dialog, _ -> dialog.dismiss() }
                    .setPositiveButton(getString(R.string.confirm)) { dialog, _ ->
                        dialog.dismiss()
                        updateDose(newMillis)
                    }
                    .show()
            } else {
                takenTimeEditLayout.visibility = View.GONE
            }
        }

        takenTimeCancelButton.setOnClickListener {
            syncEditFieldsFromDoseTime()
            takenTimeEditLayout.visibility = View.GONE
        }

        saveNoteButton.setOnClickListener {
            saveNoteOnly()
        }

        loadDoseNoteAsync()
        loadProofImageAsync()
    }

    private fun loadDoseNoteAsync() {
        lifecycleScope.launch {
            val existingNote = withContext(Dispatchers.IO) {
                val med = medicationDao(applicationContext).get(medId) ?: return@withContext ""
                med.doseRecord.find { it.doseTime == doseTime }?.displayNote().orEmpty()
            }
            doseNoteInput.setText(existingNote)
        }
    }

    private fun saveNoteOnly() {
        val newNote = doseNoteInput.text?.toString()?.trim()?.ifBlank { null }
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) {
                val dao = medicationDao(applicationContext)
                val med = dao.get(medId) ?: return@withContext false
                val idx = med.doseRecord.indexOfFirst { it.doseTime == doseTime }
                if (idx < 0) return@withContext false
                val current = med.doseRecord[idx]
                med.doseRecord[idx] = current.copy(note = newNote)
                dao.updateMedications(med)
                AutoBackupManager.triggerIfEnabled(applicationContext)
                true
            }
            if (saved) {
                Toast.makeText(this@DoseDetailActivity, getString(R.string.note_saved), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun syncEditFieldsFromDoseTime() {
        val cal = Calendar.getInstance().apply { timeInMillis = doseTime }
        hourTaken = cal.get(Calendar.HOUR_OF_DAY)
        minuteTaken = cal.get(Calendar.MINUTE)
        dayTaken = cal.get(Calendar.DAY_OF_MONTH)
        monthTaken = cal.get(Calendar.MONTH)
        yearTaken = cal.get(Calendar.YEAR)
    }

    private fun buildEditedTimestampMillis(): Long {
        val original = Calendar.getInstance().apply { timeInMillis = doseTime }
        val updated = Calendar.getInstance().apply {
            clear()
            set(
                yearTaken,
                monthTaken,
                dayTaken,
                hourTaken,
                minuteTaken,
                original.get(Calendar.SECOND)
            )
            set(Calendar.MILLISECOND, original.get(Calendar.MILLISECOND))
        }
        return updated.timeInMillis
    }

    private fun renderTimestamps() {
        val doseTimeString = Medication.doseString(
            yesterdayString, todayString, tomorrowString, doseTime, dateFormat, timeFormat, locale
        )
        timeTakenLabel.text = getString(R.string.time_taken, doseTimeString)

        if (closestDose == DoseRecord.NONE) {
            closestDoseLabel.visibility = View.GONE
        } else {
            closestDoseLabel.visibility = View.VISIBLE
            closestDoseLabel.text = getString(
                R.string.closest_dose_label,
                Medication.doseString(
                    yesterdayString, todayString, tomorrowString, closestDose, dateFormat, timeFormat, locale
                )
            )
        }
    }

    private fun loadProofImageAsync() {
        lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                val proof = proofImageDao(applicationContext).get(medId, doseTime) ?: return@withContext null
                val imageFile = File(imageFolder, proof.filePath)
                if (!imageFile.exists() || !imageFile.canRead()) return@withContext null
                decodeSampledOrientedBitmap(imageFile, MAX_DECODE_DIMENSION)
            }
            if (bitmap != null) {
                proofImageView.setImageBitmap(bitmap)
                noImageLabel.visibility = View.GONE
                proofImageView.visibility = View.VISIBLE
            } else {
                proofImageView.setImageDrawable(null)
                proofImageView.visibility = View.GONE
                noImageLabel.visibility = View.VISIBLE
            }
        }
    }

    private fun decodeSampledOrientedBitmap(file: File, maxDim: Int): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var inSampleSize = 1
            while ((bounds.outWidth / inSampleSize) > maxDim || (bounds.outHeight / inSampleSize) > maxDim) {
                inSampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { this.inSampleSize = inSampleSize }
            val raw = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return null

            val exif = runCatching { ExifInterface(file.absolutePath) }.getOrNull()
            val orientation = exif?.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            ) ?: ExifInterface.ORIENTATION_NORMAL

            val rotationDegrees = when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            if (rotationDegrees == 0f) {
                raw
            } else {
                val matrix = Matrix().apply { postRotate(rotationDegrees) }
                val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
                if (rotated != raw) raw.recycle()
                rotated
            }
        }.getOrNull()
    }

    private fun updateDose(newDoseMillis: Long) {
        lifecycleScope.launch {
            val updatedClosest = withContext(Dispatchers.IO) {
                val proofDao = proofImageDao(applicationContext)
                proofDao.get(medId, doseTime)?.let { existingProof ->
                    existingProof.deleteImageFile(imageFolder)
                    proofDao.delete(existingProof)
                }

                val med = medicationDao(applicationContext).get(medId) ?: return@withContext null
                val oldRecord = med.doseRecord.find { it.doseTime == doseTime } ?: return@withContext null
                val preservedNote = doseNoteInput.text?.toString()?.trim()?.ifBlank { null } ?: oldRecord.note

                med.removeTakenDose(oldRecord, realDose = false)

                val recalculatedClosest = if (med.isAsNeeded() || med.isIntervalFromLastDose() || oldRecord.isAsNeeded()) {
                    DoseRecord.NONE
                } else {
                    med.calculateClosestDoseForTime(newDoseMillis, allowPreStart = true).timeInMillis
                }

                val newRecord = DoseRecord(newDoseMillis, recalculatedClosest, preservedNote)
                med.addNewTakenDose(newRecord)
                medicationDao(applicationContext).updateMedications(med)
                if (med.isIntervalFromLastDose()) {
                    AlarmIntentManager.syncMedicationAlarm(applicationContext, med)
                }
                AutoBackupManager.triggerIfEnabled(applicationContext)
                WidgetRefreshHelper.notifyAllWidgets(applicationContext)
                recalculatedClosest
            }

            if (updatedClosest != null) {
                doseTime = newDoseMillis
                closestDose = updatedClosest
                syncEditFieldsFromDoseTime()
                renderTimestamps()
                proofImageView.setImageDrawable(null)
                proofImageView.visibility = View.GONE
                noImageLabel.visibility = View.VISIBLE
                Toast.makeText(this@DoseDetailActivity, getString(R.string.dose_updated), Toast.LENGTH_SHORT).show()
            }
            takenTimeEditLayout.visibility = View.GONE
        }
    }

    private fun openTimePicker(view: View) {
        if (pickerIsOpen) return
        pickerIsOpen = true

        val calendar = Calendar.getInstance()
        val initialHour = if (hourTaken >= 0 && minuteTaken >= 0) hourTaken else calendar.get(Calendar.HOUR_OF_DAY)
        val initialMinute = if (hourTaken >= 0 && minuteTaken >= 0) minuteTaken else calendar.get(Calendar.MINUTE)
        val clockFormat = if (systemIs24Hour) TimeFormat.CLOCK_24H else TimeFormat.CLOCK_12H

        val timePicker = MaterialTimePicker.Builder()
            .setTimeFormat(clockFormat)
            .setHour(initialHour)
            .setMinute(initialMinute)
            .setTitleText(getString(R.string.select_a_time))
            .build()

        timePicker.addOnPositiveButtonClickListener {
            hourTaken = timePicker.hour
            minuteTaken = timePicker.minute
            (view as TextView).text = Medication.formatTimeOnly(hourTaken, minuteTaken, timeFormat, locale)
        }
        timePicker.addOnDismissListener { pickerIsOpen = false }
        timePicker.show(supportFragmentManager, getString(R.string.time_picker_tag))
    }

    private fun openDatePicker(view: View) {
        if (pickerIsOpen) return
        pickerIsOpen = true

        val utcCalendar = Calendar.getInstance(TimeZone.getTimeZone(getString(R.string.utc)))
        val initialSelection = if (dayTaken >= 0 && monthTaken >= 0 && yearTaken >= 0) {
            utcCalendar.clear()
            utcCalendar.set(yearTaken, monthTaken, dayTaken, 0, 0, 0)
            utcCalendar.timeInMillis
        } else {
            MaterialDatePicker.todayInUtcMilliseconds()
        }

        val datePicker = MaterialDatePicker.Builder.datePicker()
            .setSelection(initialSelection)
            .setTitleText(getString(R.string.select_a_start_date))
            .build()

        datePicker.addOnPositiveButtonClickListener { selection ->
            utcCalendar.timeInMillis = selection
            yearTaken = utcCalendar.get(Calendar.YEAR)
            monthTaken = utcCalendar.get(Calendar.MONTH)
            dayTaken = utcCalendar.get(Calendar.DAY_OF_MONTH)
            (view as TextView).text = Medication.formatDateOnly(yearTaken, monthTaken, dayTaken, dateFormat, locale)
        }
        datePicker.addOnDismissListener { pickerIsOpen = false }
        datePicker.show(supportFragmentManager, getString(R.string.date_picker_tag))
    }
}
