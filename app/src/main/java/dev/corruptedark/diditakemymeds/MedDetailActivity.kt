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

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.text.InputType
import android.text.format.DateFormat
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.TimeUnit

class MedDetailActivity : BaseLocalizedActivity() {

    private lateinit var toolbar: MaterialToolbar
    private lateinit var detailRecycler: RecyclerView
    private lateinit var detailAdapter: MedDetailAdapter

    private var medId: Long = Medication.INVALID_MED_ID
    private var medication: Medication? = null
    private var takeMed = false
    private var refreshJob: Job? = null

    private var currentPhotoFile: File? = null
    private var currentPhotoName: String? = null
    private lateinit var imageFolder: File

    companion object {
        private const val MAXIMUM_DELAY = 60_000L
        private const val MINIMUM_DELAY = 1_000L
        private const val DAY_TO_HOURS = 24L
        private const val HOUR_TO_MINUTES = 60L
        private const val IMAGE_NAME_SEPARATOR = "_"
        private const val IMAGE_EXTENSION = ".jpg"
    }

    private val editResultStarter =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            lifecycleScope.launch {
                refreshFromDatabase()
            }
        }

    private val photoResultStarter =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { pictureTaken ->
            val currentMed = medication
            val photoName = currentPhotoName
            val photoFile = currentPhotoFile
            currentPhotoFile = null
            currentPhotoName = null

            if (pictureTaken && currentMed != null && photoName != null && photoFile != null && photoFile.length() > 0L) {
                val dose = createDose(currentMed)
                val proofImage = ProofImage(currentMed.id, dose.doseTime, photoName)
                saveDose(currentMed, dose, proofImage)
            } else {
                if (photoFile != null && photoFile.exists()) {
                    photoFile.delete()
                }
                Toast.makeText(
                    this,
                    getString(if (pictureTaken) R.string.failed_to_get_proof else R.string.photo_capture_cancelled),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_med_detail)

        imageFolder = File(filesDir, getString(R.string.image_path))
        medId = intent.getLongExtra(getString(R.string.med_id_key), Medication.INVALID_MED_ID)
        takeMed = intent.getBooleanExtra(getString(R.string.take_med_key), false)

        toolbar = findViewById(R.id.toolbar)
        detailRecycler = findViewById(R.id.med_detail_recycler)

        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayShowHomeEnabled(true)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        detailAdapter = MedDetailAdapter(
            context = this,
            onJustTookItClick = { justTookItButtonPressed() },
            onRefillClick = { showRefillDialog() },
            onLogPastDoseClick = { showLogPastDoseDialog() },
            onActiveToggled = { isChecked -> toggleActiveState(isChecked) },
            onNotifyToggled = { isChecked -> toggleNotificationState(isChecked) },
            onDoseClick = { record -> openDoseDetail(record) },
            onDoseLongClick = { record -> confirmDeleteDose(record) }
        )

        detailRecycler.layoutManager = LinearLayoutManager(this)
        detailRecycler.adapter = detailAdapter
        detailRecycler.itemAnimator = null

        applyEdgeToEdgeInsets(toolbar, detailRecycler)

        medicationDao(applicationContext).getAll().observe(this) {
            lifecycleScope.launch {
                refreshFromDatabase()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            refreshFromDatabase()
            if (takeMed && medication != null) {
                takeMed = false
                justTookItButtonPressed()
            }
        }
        startRefresherLoop()
    }

    override fun onPause() {
        refreshJob?.cancel()
        refreshJob = null
        super.onPause()
    }

    private suspend fun refreshFromDatabase() {
        val loaded = withContext(Dispatchers.IO) {
            val med = medicationDao(applicationContext).get(medId) ?: return@withContext null
            val now = System.currentTimeMillis()
            val prevStart = Triple(med.startDay, med.startMonth, med.startYear)
            med.updateStartsToFuture(now)
            med.doseRecord.sort()
            if (Triple(med.startDay, med.startMonth, med.startYear) != prevStart) {
                medicationDao(applicationContext).updateMedications(med)
            }

            val typeObj = medicationTypeDao(applicationContext).get(med.typeId)
            val doseUnitObj = doseUnitDao(applicationContext).get(med.doseUnitId)
            Triple(med, typeObj, doseUnitObj)
        }

        if (loaded == null) {
            finish()
            return
        }

        val (med, typeObj, doseUnitObj) = loaded
        medication = med

        val now = System.currentTimeMillis()
        val yesterdayString = getString(R.string.yesterday)
        val todayString = getString(R.string.today)
        val tomorrowString = getString(R.string.tomorrow)
        val dateFormat = getString(R.string.date_format)
        val timeFormat = if (DateFormat.is24HourFormat(this)) {
            getString(R.string.time_24)
        } else {
            getString(R.string.time_12)
        }
        val locale = AppLanguageHelper.resolveSystemTargetLocale()
        val isChinese = AppLanguageHelper.isTargetChinese()

        val isInterval = med.isIntervalFromLastDose()
        val cooldownMillis = if (isInterval) med.remainingCooldownMillis(now) else 0L

        val scheduleSummaryText = when {
            isInterval -> {
                val h = med.intervalFromLastDoseMinutes / 60
                val m = med.intervalFromLastDoseMinutes % 60
                getString(R.string.interval_summary_format, h, m)
            }
            med.daysOfWeekMask != 0 -> {
                val timeStr = Medication.formatTimeOnly(med.hour, med.minute, timeFormat, locale)
                val daysStr = Medication.formatWeekdaysSummary(med.daysOfWeekMask, isChinese)
                getString(R.string.weekday_schedule_format, timeStr, daysStr)
            }
            else -> null
        }

        val nextDoseText = when {
            med.isAsNeeded() -> null
            isInterval -> {
                if (cooldownMillis > 0L) {
                    val totalMin = ((cooldownMillis + 59_999L) / 60_000L).coerceAtLeast(1L)
                    getString(R.string.interval_cooldown_format, totalMin / 60L, totalMin % 60L)
                } else {
                    getString(R.string.interval_ready_now)
                }
            }
            else -> {
                val nextDose = med.calculateNextDose(now).timeInMillis
                getString(
                    R.string.next_dose_label,
                    Medication.doseString(yesterdayString, todayString, tomorrowString, nextDose, dateFormat, timeFormat, locale)
                )
            }
        }

        val closestDoseText = when {
            med.isAsNeeded() -> null
            isInterval -> {
                if (cooldownMillis > 0L) {
                    val nextTime = med.nextDoseTimeFromLastDose(now)
                    getString(
                        R.string.next_dose_label,
                        Medication.doseString(yesterdayString, todayString, tomorrowString, nextTime, dateFormat, timeFormat, locale)
                    )
                } else {
                    null
                }
            }
            else -> {
                val closestDose = med.calculateClosestDose(now).timeInMillis
                getString(
                    R.string.closest_dose_label,
                    Medication.doseString(yesterdayString, todayString, tomorrowString, closestDose, dateFormat, timeFormat, locale)
                )
            }
        }

        val timeSinceMillis = med.timeSinceLastTakenDose(now)
        val timeSinceText = if (timeSinceMillis >= 0L) {
            val days = TimeUnit.MILLISECONDS.toDays(timeSinceMillis)
            val hours = TimeUnit.MILLISECONDS.toHours(timeSinceMillis) % DAY_TO_HOURS
            val minutes = TimeUnit.MILLISECONDS.toMinutes(timeSinceMillis) % HOUR_TO_MINUTES
            getString(R.string.time_since_dose_template, days, hours, minutes)
        } else {
            null
        }

        val doseAmountText = if (med.doseUnitId != Medication.DEFAULT_ID &&
            med.amountPerDose != Medication.UNDEFINED_AMOUNT &&
            doseUnitObj != null &&
            doseUnitObj.unit.isNotBlank()
        ) {
            val doseValueString = med.amountPerDose.toBigDecimal().stripTrailingZeros().toPlainString()
            getString(R.string.dose_amount_label_format, doseValueString, doseUnitObj.unit)
        } else {
            null
        }

        val remainingDosesText = if (med.remainingDoses != Medication.UNDEFINED_REMAINING) {
            getString(R.string.remaining_doses_label_format, med.remainingDoses)
        } else {
            null
        }

        val typeText = if (med.typeId != Medication.DEFAULT_ID && typeObj != null && typeObj.name.isNotBlank()) {
            getString(R.string.type_label_format, typeObj.name)
        } else {
            null
        }

        val rxText = if (med.rxNumber.isNotBlank()) {
            getString(R.string.rx_number_label_format, med.rxNumber)
        } else {
            null
        }

        val pharmacyText = if (med.pharmacy.isNotBlank()) {
            getString(R.string.pharmacy_label_format, med.pharmacy)
        } else {
            null
        }

        val headerState = MedDetailHeaderState(
            medId = med.id,
            name = med.name,
            profileName = med.profileName,
            isAsNeeded = med.isAsNeeded(),
            isIntervalMode = isInterval,
            isCooldownActive = cooldownMillis > 0L,
            active = med.active,
            notify = med.notify,
            scheduleSummaryText = scheduleSummaryText,
            nextDoseText = nextDoseText,
            closestDoseText = closestDoseText,
            timeSinceText = timeSinceText,
            closestDoseAlreadyTaken = med.closestDoseAlreadyTaken(now),
            isLowSupply = med.isLowSupply(),
            remainingDoses = med.remainingDoses,
            doseAmountText = doseAmountText,
            remainingDosesText = remainingDosesText,
            takeWithFood = med.takeWithFood,
            typeText = typeText,
            rxNumberText = rxText,
            pharmacyText = pharmacyText,
            description = med.description,
            historyCount = med.doseRecord.size,
            elderMode = AppPreferences.isElderMode(this)
        )

        val rows = ArrayList<MedDetailRow>(med.doseRecord.size + 2)
        rows.add(MedDetailRow.Header(headerState))
        if (med.doseRecord.isEmpty()) {
            rows.add(MedDetailRow.EmptyHistory)
        } else {
            med.doseRecord.forEachIndexed { index, record ->
                rows.add(MedDetailRow.DoseItem(record, index))
            }
        }
        detailAdapter.submitList(rows)
    }

    private fun showRefillDialog() {
        val currentMed = medication ?: return
        val dp = resources.displayMetrics.density
        val pad = (20 * dp).toInt()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (12 * dp).toInt(), pad, 0)
        }

        val inputLayout = TextInputLayout(this).apply {
            hint = getString(R.string.refill_custom_hint)
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
        }
        val quantityInput = TextInputEditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText("30")
            setSelection(text?.length ?: 0)
        }
        inputLayout.addView(quantityInput)

        val chipGroup = ChipGroup(this).apply {
            isSingleLine = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (12 * dp).toInt()
            }
        }
        listOf(7, 14, 30, 60).forEach { preset ->
            val chip = Chip(this).apply {
                text = "+$preset"
                isClickable = true
                setOnClickListener {
                    quantityInput.setText(preset.toString())
                    quantityInput.setSelection(quantityInput.text?.length ?: 0)
                }
            }
            chipGroup.addView(chip)
        }

        container.addView(chipGroup)
        container.addView(inputLayout)

        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.refill_dialog_title))
            .setView(container)
            .setNegativeButton(getString(R.string.cancel), null)
            .setPositiveButton(getString(R.string.confirm)) { _, _ ->
                val addQty = quantityInput.text?.toString()?.trim()?.toIntOrNull() ?: 0
                if (addQty <= 0) return@setPositiveButton
                lifecycleScope.launch {
                    val newRemaining = withContext(Dispatchers.IO) {
                        val dao = medicationDao(applicationContext)
                        val latest = dao.get(currentMed.id) ?: return@withContext null
                        latest.remainingDoses = if (latest.remainingDoses == Medication.UNDEFINED_REMAINING) {
                            addQty
                        } else {
                            (latest.remainingDoses.coerceAtLeast(0)) + addQty
                        }
                        dao.updateMedications(latest)
                        AutoBackupManager.triggerIfEnabled(applicationContext)
                        WidgetRefreshHelper.notifyAllWidgets(applicationContext)
                        latest.remainingDoses
                    } ?: return@launch
                    Toast.makeText(
                        this@MedDetailActivity,
                        getString(R.string.refill_added_toast, addQty, newRemaining),
                        Toast.LENGTH_SHORT
                    ).show()
                    refreshFromDatabase()
                }
            }
            .show()
    }

    private fun showLogPastDoseDialog() {
        val currentMed = medication ?: return
        val dp = resources.displayMetrics.density
        val pad = (20 * dp).toInt()
        val is24Hour = DateFormat.is24HourFormat(this)
        val timeFormat = if (is24Hour) getString(R.string.time_24) else getString(R.string.time_12)
        val dateFormat = getString(R.string.date_format)
        val locale = AppLanguageHelper.resolveSystemTargetLocale()

        val cal = Calendar.getInstance()
        var pickedYear = cal.get(Calendar.YEAR)
        var pickedMonth = cal.get(Calendar.MONTH)
        var pickedDay = cal.get(Calendar.DAY_OF_MONTH)
        var pickedHour = cal.get(Calendar.HOUR_OF_DAY)
        var pickedMinute = cal.get(Calendar.MINUTE)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (12 * dp).toInt(), pad, 0)
        }

        val buttonsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (12 * dp).toInt()
            }
        }

        val dateButton = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = Medication.formatDateOnly(pickedYear, pickedMonth, pickedDay, dateFormat, locale)
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.2f).apply {
                marginEnd = (6 * dp).toInt()
            }
        }

        val timeButton = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = Medication.formatTimeOnly(pickedHour, pickedMinute, timeFormat, locale)
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = (6 * dp).toInt()
            }
        }

        dateButton.setOnClickListener {
            val utcCal = Calendar.getInstance(TimeZone.getTimeZone(getString(R.string.utc))).apply {
                clear()
                set(pickedYear, pickedMonth, pickedDay, 0, 0, 0)
            }
            val picker = MaterialDatePicker.Builder.datePicker()
                .setSelection(utcCal.timeInMillis)
                .setTitleText(getString(R.string.log_past_dose))
                .build()
            picker.addOnPositiveButtonClickListener { selection ->
                utcCal.timeInMillis = selection
                pickedYear = utcCal.get(Calendar.YEAR)
                pickedMonth = utcCal.get(Calendar.MONTH)
                pickedDay = utcCal.get(Calendar.DAY_OF_MONTH)
                dateButton.text = Medication.formatDateOnly(pickedYear, pickedMonth, pickedDay, dateFormat, locale)
            }
            picker.show(supportFragmentManager, "past_dose_date_picker")
        }

        timeButton.setOnClickListener {
            val picker = MaterialTimePicker.Builder()
                .setTimeFormat(if (is24Hour) TimeFormat.CLOCK_24H else TimeFormat.CLOCK_12H)
                .setHour(pickedHour)
                .setMinute(pickedMinute)
                .setTitleText(getString(R.string.select_a_time))
                .build()
            picker.addOnPositiveButtonClickListener {
                pickedHour = picker.hour
                pickedMinute = picker.minute
                timeButton.text = Medication.formatTimeOnly(pickedHour, pickedMinute, timeFormat, locale)
            }
            picker.show(supportFragmentManager, "past_dose_time_picker")
        }

        buttonsRow.addView(dateButton)
        buttonsRow.addView(timeButton)

        val noteLayout = TextInputLayout(this).apply {
            hint = getString(R.string.dose_note_hint)
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
        }
        val noteInput = TextInputEditText(this).apply {
            maxLines = 3
        }
        noteLayout.addView(noteInput)

        val deductCheckBox = CheckBox(this).apply {
            text = getString(R.string.deduct_remaining_checkbox)
            isChecked = true
            visibility = if (currentMed.remainingDoses != Medication.UNDEFINED_REMAINING) {
                View.VISIBLE
            } else {
                View.GONE
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (8 * dp).toInt()
            }
        }

        container.addView(buttonsRow)
        container.addView(noteLayout)
        container.addView(deductCheckBox)

        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.log_past_dose))
            .setView(container)
            .setNegativeButton(getString(R.string.cancel), null)
            .setPositiveButton(getString(R.string.save)) { _, _ ->
                val targetCal = Calendar.getInstance().apply {
                    clear()
                    set(pickedYear, pickedMonth, pickedDay, pickedHour, pickedMinute, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                val noteText = noteInput.text?.toString()?.trim()?.ifBlank { null }
                val deduct = deductCheckBox.visibility == View.VISIBLE && deductCheckBox.isChecked
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        val dao = medicationDao(applicationContext)
                        val latest = dao.get(currentMed.id) ?: return@withContext
                        var timestamp = targetCal.timeInMillis
                        while (latest.doseRecord.any { it.doseTime == timestamp }) {
                            timestamp += 1L
                        }
                        val closest = if (latest.isAsNeeded() || latest.isIntervalFromLastDose()) {
                            DoseRecord.NONE
                        } else {
                            latest.calculateClosestDoseForTime(timestamp, allowPreStart = true).timeInMillis
                        }
                        latest.addNewTakenDose(DoseRecord(timestamp, closest, noteText), deductRemaining = deduct)
                        dao.updateMedications(latest)
                        if (latest.isIntervalFromLastDose()) {
                            AlarmIntentManager.syncMedicationAlarm(applicationContext, latest)
                        }
                        AutoBackupManager.triggerIfEnabled(applicationContext)
                        WidgetRefreshHelper.notifyAllWidgets(applicationContext)
                    }
                    Toast.makeText(this@MedDetailActivity, getString(R.string.past_dose_logged), Toast.LENGTH_SHORT).show()
                    refreshFromDatabase()
                }
            }
            .show()
    }

    private fun toggleActiveState(isChecked: Boolean) {
        val currentMed = medication ?: return
        if (currentMed.active == isChecked) return
        currentMed.active = isChecked
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                medicationDao(applicationContext).updateMedications(currentMed)
                AlarmIntentManager.syncMedicationAlarm(applicationContext, currentMed)
                WidgetRefreshHelper.notifyAllWidgets(applicationContext)
            }
            refreshFromDatabase()
        }
    }

    private fun toggleNotificationState(isChecked: Boolean) {
        val currentMed = medication ?: return
        if (currentMed.notify == isChecked) return
        currentMed.notify = isChecked
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                medicationDao(applicationContext).updateMedications(currentMed)
                AlarmIntentManager.syncMedicationAlarm(applicationContext, currentMed)
            }
            Toast.makeText(
                this@MedDetailActivity,
                getString(if (isChecked) R.string.notifications_enabled else R.string.notifications_disabled),
                Toast.LENGTH_SHORT
            ).show()
            refreshFromDatabase()
        }
    }

    private fun openDoseDetail(record: DoseRecord) {
        val currentMed = medication ?: return
        val detailIntent = Intent(this, DoseDetailActivity::class.java).apply {
            putExtra(getString(R.string.med_id_key), currentMed.id)
            putExtra(getString(R.string.dose_time_key), record.doseTime)
            putExtra(getString(R.string.time_taken_key), record.closestDose)
        }
        startActivity(detailIntent)
    }

    private fun confirmDeleteDose(record: DoseRecord) {
        val yesterdayString = getString(R.string.yesterday)
        val todayString = getString(R.string.today)
        val tomorrowString = getString(R.string.tomorrow)
        val dateFormat = getString(R.string.date_format)
        val timeFormat = if (DateFormat.is24HourFormat(this)) {
            getString(R.string.time_24)
        } else {
            getString(R.string.time_12)
        }
        val locale = AppLanguageHelper.resolveSystemTargetLocale()

        val formattedTime = Medication.doseString(
            yesterdayString,
            todayString,
            tomorrowString,
            record.doseTime,
            dateFormat,
            timeFormat,
            locale
        )

        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.are_you_sure))
            .setMessage("${getString(R.string.dose_record_delete_warning)}\n\n$formattedTime")
            .setNegativeButton(getString(R.string.cancel)) { dialog, _ -> dialog.dismiss() }
            .setPositiveButton(getString(R.string.confirm)) { _, _ ->
                MaterialAlertDialogBuilder(this)
                    .setTitle(getString(R.string.was_this_dose_really_taken))
                    .setMessage(getString(R.string.remaining_doses_correction_message))
                    .setPositiveButton(getString(R.string.yes)) { _, _ ->
                        deleteDoseRecord(record, realDose = true)
                    }
                    .setNegativeButton(getString(R.string.no)) { _, _ ->
                        deleteDoseRecord(record, realDose = false)
                    }
                    .show()
            }
            .show()
    }

    private fun deleteDoseRecord(record: DoseRecord, realDose: Boolean) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                val currentMed = medicationDao(applicationContext).get(medId) ?: return@withContext
                val proofDao = proofImageDao(applicationContext)
                proofDao.get(currentMed.id, record.doseTime)?.let { proof ->
                    proof.deleteImageFile(imageFolder)
                    proofDao.delete(proof)
                }
                currentMed.removeTakenDose(record, realDose)
                medicationDao(applicationContext).updateMedications(currentMed)
                if (currentMed.isIntervalFromLastDose()) {
                    AlarmIntentManager.syncMedicationAlarm(applicationContext, currentMed)
                }
                AutoBackupManager.triggerIfEnabled(applicationContext)
                WidgetRefreshHelper.notifyAllWidgets(applicationContext)
            }
            refreshFromDatabase()
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.med_detail_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.stats_calendar -> {
                val statsIntent = Intent(this, StatsAndCalendarActivity::class.java).apply {
                    putExtra(getString(R.string.med_id_key), medId)
                }
                startActivity(statsIntent)
                true
            }
            R.id.delete -> {
                confirmDeleteMedication()
                true
            }
            R.id.edit -> {
                val editIntent = Intent(this, EditMedActivity::class.java).apply {
                    putExtra(getString(R.string.med_id_key), medId)
                }
                editResultStarter.launch(editIntent)
                true
            }
            R.id.clear_history -> {
                showClearHistoryDialog()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun confirmDeleteMedication() {
        val currentMed = medication ?: return
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.are_you_sure))
            .setMessage(getString(R.string.medication_delete_warning))
            .setNegativeButton(getString(R.string.cancel)) { dialog, _ -> dialog.dismiss() }
            .setPositiveButton(getString(R.string.confirm)) { _, _ ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        AlarmIntentManager.cancelMedicationAlarm(applicationContext, currentMed.id)
                        NotificationManagerCompat.from(applicationContext).cancel(currentMed.id.toInt())
                        val db = MedicationDB.getInstance(applicationContext)
                        db.proofImageDao().getProofImagesByMedId(currentMed.id).forEach { proof ->
                            proof.deleteImageFile(imageFolder)
                            db.proofImageDao().delete(proof)
                        }
                        db.medicationDao().delete(currentMed)
                        AutoBackupManager.triggerIfEnabled(applicationContext)
                        WidgetRefreshHelper.notifyAllWidgets(applicationContext)
                    }
                    finish()
                }
            }
            .show()
    }

    private fun showClearHistoryDialog() {
        val options = arrayOf(
            getString(R.string.clear_history_older_30),
            getString(R.string.clear_history_older_90),
            getString(R.string.clear_history_all)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.clear_dose_history))
            .setItems(options) { _, which ->
                val cutoffMillis = when (which) {
                    0 -> System.currentTimeMillis() - TimeUnit.DAYS.toMillis(30)
                    1 -> System.currentTimeMillis() - TimeUnit.DAYS.toMillis(90)
                    else -> Long.MAX_VALUE
                }
                MaterialAlertDialogBuilder(this)
                    .setTitle(getString(R.string.are_you_sure))
                    .setMessage(getString(R.string.clear_history_confirm_message))
                    .setNegativeButton(getString(R.string.cancel)) { dialog, _ -> dialog.dismiss() }
                    .setPositiveButton(getString(R.string.confirm)) { _, _ ->
                        pruneDoseHistory(cutoffMillis)
                    }
                    .show()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun pruneDoseHistory(cutoffMillis: Long) {
        lifecycleScope.launch {
            val removedCount = withContext(Dispatchers.IO) {
                val currentMed = medicationDao(applicationContext).get(medId) ?: return@withContext 0
                val toRemove = currentMed.doseRecord.filter { it.doseTime < cutoffMillis }
                if (toRemove.isEmpty()) return@withContext 0

                val proofDao = proofImageDao(applicationContext)
                toRemove.forEach { record ->
                    proofDao.get(currentMed.id, record.doseTime)?.let { proof ->
                        proof.deleteImageFile(imageFolder)
                        proofDao.delete(proof)
                    }
                }
                currentMed.doseRecord.removeAll(toRemove.toSet())
                medicationDao(applicationContext).updateMedications(currentMed)
                if (currentMed.isIntervalFromLastDose()) {
                    AlarmIntentManager.syncMedicationAlarm(applicationContext, currentMed)
                }
                AutoBackupManager.triggerIfEnabled(applicationContext)
                WidgetRefreshHelper.notifyAllWidgets(applicationContext)
                toRemove.size
            }
            val msg = if (removedCount > 0) {
                getString(R.string.clear_history_done, removedCount)
            } else {
                getString(R.string.clear_history_none)
            }
            Toast.makeText(this@MedDetailActivity, msg, Toast.LENGTH_SHORT).show()
            refreshFromDatabase()
        }
    }

    @Throws(IOException::class)
    private fun createImageFile(medId: Long, doseTime: Long): File {
        if (!imageFolder.exists()) {
            imageFolder.mkdirs()
        }
        return File.createTempFile(
            "$medId$IMAGE_NAME_SEPARATOR$doseTime",
            IMAGE_EXTENSION,
            imageFolder
        )
    }

    private fun startTakePictureIntent(medId: Long, doseTime: Long) {
        lifecycleScope.launch {
            val takePictureIntent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
            if (takePictureIntent.resolveActivity(packageManager) == null) {
                Toast.makeText(this@MedDetailActivity, getString(R.string.camera_unavailable), Toast.LENGTH_LONG).show()
                return@launch
            }

            val photoFile = withContext(Dispatchers.IO) {
                runCatching { createImageFile(medId, doseTime) }.getOrNull()
            }
            if (photoFile == null) {
                Toast.makeText(this@MedDetailActivity, getString(R.string.failed_to_get_proof), Toast.LENGTH_SHORT).show()
                return@launch
            }

            currentPhotoFile = photoFile
            currentPhotoName = photoFile.name
            try {
                val photoUri: Uri = FileProvider.getUriForFile(
                    this@MedDetailActivity,
                    "${BuildConfig.APPLICATION_ID}.fileprovider",
                    photoFile
                )
                AppLockManager.suppressNextBackgroundLock()
                photoResultStarter.launch(photoUri)
            } catch (e: ActivityNotFoundException) {
                photoFile.delete()
                currentPhotoFile = null
                currentPhotoName = null
                Toast.makeText(this@MedDetailActivity, getString(R.string.camera_unavailable), Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                e.printStackTrace()
                photoFile.delete()
                currentPhotoFile = null
                currentPhotoName = null
                Toast.makeText(this@MedDetailActivity, getString(R.string.failed_to_get_proof), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun createDose(currentMed: Medication): DoseRecord {
        val now = System.currentTimeMillis()
        return if (currentMed.isAsNeeded() || currentMed.isIntervalFromLastDose()) {
            DoseRecord(now)
        } else {
            DoseRecord(now, currentMed.calculateClosestDose(now).timeInMillis)
        }
    }

    private fun saveDose(currentMed: Medication, newDose: DoseRecord, proofImage: ProofImage? = null) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                val latestMed = medicationDao(applicationContext).get(currentMed.id) ?: currentMed
                latestMed.addNewTakenDose(newDose)
                medicationDao(applicationContext).updateMedications(latestMed)
                if (proofImage != null) {
                    proofImageDao(applicationContext).insertAll(proofImage)
                }
                NotificationManagerCompat.from(applicationContext).cancel(latestMed.id.toInt())
                AlarmIntentManager.cancelRepeatAlarm(applicationContext, latestMed.id)
                if (latestMed.isIntervalFromLastDose()) {
                    AlarmIntentManager.syncMedicationAlarm(applicationContext, latestMed)
                }
                AutoBackupManager.triggerIfEnabled(applicationContext)
                WidgetRefreshHelper.notifyAllWidgets(applicationContext)
            }
            Toast.makeText(
                this@MedDetailActivity,
                getString(if (proofImage != null) R.string.dose_and_proof_saved else R.string.dose_recorded),
                Toast.LENGTH_SHORT
            ).show()
            refreshFromDatabase()
        }
    }

    private fun justTookItButtonPressed() {
        val currentMed = medication ?: return
        if (!currentMed.active) return

        val now = System.currentTimeMillis()
        currentMed.updateStartsToFuture(now)
        when {
            !currentMed.hasDoseRemaining() -> {
                Toast.makeText(this, getString(R.string.no_remaining_doses_message), Toast.LENGTH_LONG).show()
            }
            currentMed.isIntervalFromLastDose() && currentMed.isCooldownActive(now) -> {
                val remMillis = currentMed.remainingCooldownMillis(now)
                val totalMin = ((remMillis + 59_999L) / 60_000L).coerceAtLeast(1L)
                val hours = totalMin / 60L
                val minutes = totalMin % 60L
                MaterialAlertDialogBuilder(this)
                    .setTitle(getString(R.string.interval_cooldown_warning_title))
                    .setMessage(getString(R.string.interval_cooldown_warning_message, hours, minutes))
                    .setNegativeButton(getString(R.string.cancel), null)
                    .setPositiveButton(getString(R.string.confirm)) { _, _ ->
                        proceedToRecordDose(currentMed, System.currentTimeMillis())
                    }
                    .show()
            }
            !currentMed.isAsNeeded() && !currentMed.isIntervalFromLastDose() && currentMed.closestDoseAlreadyTaken(now) -> {
                Toast.makeText(this, getString(R.string.already_took_dose), Toast.LENGTH_SHORT).show()
            }
            else -> {
                proceedToRecordDose(currentMed, now)
            }
        }
    }

    private fun proceedToRecordDose(currentMed: Medication, now: Long) {
        if (currentMed.requirePhotoProof) {
            startTakePictureIntent(currentMed.id, now)
        } else {
            saveDose(currentMed, createDose(currentMed))
        }
    }

    private fun startRefresherLoop() {
        refreshJob?.cancel()
        refreshJob = lifecycleScope.launch {
            while (isActive) {
                val currentMed = medication
                val delayDuration = if (currentMed == null || currentMed.isAsNeeded()) {
                    MAXIMUM_DELAY
                } else if (currentMed.isIntervalFromLastDose()) {
                    MAXIMUM_DELAY
                } else {
                    val now = System.currentTimeMillis()
                    (currentMed.closestDoseTransitionTime(now) - now).coerceIn(MINIMUM_DELAY, MAXIMUM_DELAY)
                }
                delay(delayDuration)
                refreshFromDatabase()
            }
        }
    }
}
