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

import android.content.pm.PackageManager
import android.os.Bundle
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.widget.LinearLayoutCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

class EditMedActivity : BaseLocalizedActivity() {

    companion object {
        private const val ONE_WEEK = 7
        private const val THREE_WEEKS = 21
        private const val NINE_WEEKS = 63
    }

    private lateinit var toolbar: MaterialToolbar
    private lateinit var formScroll: ScrollView
    private lateinit var nameInput: TextInputEditText
    private lateinit var profileInput: AutoCompleteTextView
    private lateinit var rxNumberInput: TextInputEditText
    private lateinit var typeInput: AutoCompleteTextView
    private lateinit var takeWithFoodSwitch: SwitchMaterial
    private lateinit var doseAmountInput: TextInputEditText
    private lateinit var doseUnitInput: AutoCompleteTextView
    private lateinit var remainingDosesInput: TextInputEditText
    private lateinit var lowSupplyThresholdInput: TextInputEditText
    private lateinit var asNeededSwitch: SwitchMaterial
    private lateinit var intervalFromLastSwitch: SwitchMaterial
    private lateinit var intervalFromLastPanel: MaterialCardView
    private lateinit var intervalHoursInput: TextInputEditText
    private lateinit var intervalMinutesInput: TextInputEditText
    private lateinit var requirePhotoProofSwitch: SwitchMaterial
    private lateinit var repeatScheduleButton: MaterialButton
    private lateinit var notificationSwitch: SwitchMaterial
    private lateinit var reminderOptionsCard: MaterialCardView
    private lateinit var snoozeChipGroup: ChipGroup
    private lateinit var stickyNotificationSwitch: SwitchMaterial
    private lateinit var repeatRemindSwitch: SwitchMaterial
    private lateinit var repeatRemindInputs: LinearLayout
    private lateinit var repeatIntervalInput: TextInputEditText
    private lateinit var repeatMaxCountInput: TextInputEditText
    private lateinit var pharmacyInput: TextInputEditText
    private lateinit var detailInput: TextInputEditText
    private lateinit var scheduleButtonsLayout: LinearLayoutCompat
    private lateinit var scheduleButtonsRows: ArrayList<LinearLayoutCompat>
    private lateinit var extraDoseButton: MaterialButton

    private var isSystem24Hour: Boolean = false
    private lateinit var schedulePicker: RepeatScheduleDialog
    private var schedulePickerCaller: View? = null
    private var repeatScheduleList: ArrayList<RepeatSchedule> = ArrayList()
    private var medication: Medication? = null

    @Volatile
    private var pickerIsOpen = false
    private var hour = -1
    private var minute = -1
    private var startDay = -1
    private var startMonth = -1
    private var startYear = -1
    private var daysBetween = 1
    private var weeksBetween = 0
    private var monthsBetween = 0
    private var yearsBetween = 0
    private var daysOfWeekMask = 0
    private var notify = true
    private var requirePhotoProof = false
    private var takeWithFood = false
    private var snoozeMinutes = Medication.DEFAULT_SNOOZE_MINUTES

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_add_or_edit_med)

        isSystem24Hour = DateFormat.is24HourFormat(this)
        nameInput = findViewById(R.id.med_name)
        profileInput = findViewById(R.id.profile_input)
        rxNumberInput = findViewById(R.id.rx_number_input)
        typeInput = findViewById(R.id.med_type_input)
        takeWithFoodSwitch = findViewById(R.id.take_with_food_switch)
        doseAmountInput = findViewById(R.id.dose_amount_input)
        doseUnitInput = findViewById(R.id.dose_unit_input)
        remainingDosesInput = findViewById(R.id.remaining_doses_input)
        lowSupplyThresholdInput = findViewById(R.id.low_supply_threshold_input)
        asNeededSwitch = findViewById(R.id.as_needed_switch)
        intervalFromLastSwitch = findViewById(R.id.interval_from_last_switch)
        intervalFromLastPanel = findViewById(R.id.interval_from_last_panel)
        intervalHoursInput = findViewById(R.id.interval_hours_input)
        intervalMinutesInput = findViewById(R.id.interval_minutes_input)
        requirePhotoProofSwitch = findViewById(R.id.require_photo_proof_switch)
        repeatScheduleButton = findViewById(R.id.repeat_schedule_button)
        notificationSwitch = findViewById(R.id.notification_switch)
        reminderOptionsCard = findViewById(R.id.reminder_options_card)
        snoozeChipGroup = findViewById(R.id.snooze_chip_group)
        stickyNotificationSwitch = findViewById(R.id.sticky_notification_switch)
        repeatRemindSwitch = findViewById(R.id.repeat_remind_switch)
        repeatRemindInputs = findViewById(R.id.repeat_remind_inputs)
        repeatIntervalInput = findViewById(R.id.repeat_interval_input)
        repeatMaxCountInput = findViewById(R.id.repeat_max_count_input)
        pharmacyInput = findViewById(R.id.pharmacy_input)
        detailInput = findViewById(R.id.med_detail)
        toolbar = findViewById(R.id.toolbar)
        formScroll = findViewById(R.id.form_scroll)
        scheduleButtonsLayout = findViewById(R.id.schedule_buttons_layout)
        scheduleButtonsRows = ArrayList()
        extraDoseButton = findViewById(R.id.extra_dose_button)
        extraDoseButton.visibility = View.GONE

        setSupportActionBar(toolbar)
        supportActionBar?.title = getString(R.string.edit_medication)
        supportActionBar?.setDisplayShowHomeEnabled(true)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
        applyEdgeToEdgeInsets(toolbar, formScroll)

        setupIntervalPresets()
        setupReminderOptionsBase()

        schedulePicker = RepeatScheduleDialog.newInstance(this)
        schedulePicker.addConfirmListener { handleScheduleConfirmed() }
        schedulePicker.addDismissListener {
            pickerIsOpen = false
            schedulePickerCaller = null
        }

        val medId = intent.getLongExtra(getString(R.string.med_id_key), Medication.INVALID_MED_ID)
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val med = medicationDao(applicationContext).get(medId) ?: return@withContext null
                med.updateStartsToFuture()
                val medType = medicationTypeDao(applicationContext).get(med.typeId)
                val allTypes = medicationTypeDao(applicationContext).getAllRaw()
                val doseUnit = doseUnitDao(applicationContext).get(med.doseUnitId)
                val allUnits = doseUnitDao(applicationContext).getAllRaw()
                LoadedEditData(med, medType, allTypes, doseUnit, allUnits)
            }

            if (loaded == null) {
                finish()
                return@launch
            }
            bindMedication(loaded)
        }
    }

    private fun setupIntervalPresets() {
        findViewById<Chip>(R.id.preset_4h).setOnClickListener {
            intervalHoursInput.setText("4")
            intervalMinutesInput.setText("0")
        }
        findViewById<Chip>(R.id.preset_6h).setOnClickListener {
            intervalHoursInput.setText("6")
            intervalMinutesInput.setText("0")
        }
        findViewById<Chip>(R.id.preset_8h).setOnClickListener {
            intervalHoursInput.setText("8")
            intervalMinutesInput.setText("0")
        }
        findViewById<Chip>(R.id.preset_12h).setOnClickListener {
            intervalHoursInput.setText("12")
            intervalMinutesInput.setText("0")
        }
    }

    private fun setupReminderOptionsBase() {
        findViewById<Chip>(R.id.snooze_10).text = getString(R.string.snooze_minutes_format, 10)
        findViewById<Chip>(R.id.snooze_15).text = getString(R.string.snooze_minutes_format, 15)
        findViewById<Chip>(R.id.snooze_30).text = getString(R.string.snooze_minutes_format, 30)
        findViewById<Chip>(R.id.snooze_60).text = getString(R.string.snooze_minutes_format, 60)

        snoozeChipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            snoozeMinutes = when (checkedIds.firstOrNull()) {
                R.id.snooze_10 -> 10
                R.id.snooze_30 -> 30
                R.id.snooze_60 -> 60
                else -> 15
            }
        }
        repeatRemindSwitch.setOnCheckedChangeListener { _, isChecked ->
            repeatRemindInputs.visibility = if (isChecked) View.VISIBLE else View.GONE
        }
    }

    private data class LoadedEditData(
        val med: Medication,
        val medType: MedicationType?,
        val allTypes: List<MedicationType>,
        val doseUnit: DoseUnit?,
        val allUnits: List<DoseUnit>
    )

    private fun bindMedication(data: LoadedEditData) {
        val med = data.med
        medication = med
        takeWithFood = med.takeWithFood

        val selfLabel = getString(R.string.profile_self)
        val profiles = listOf(selfLabel) + AppPreferences.getCustomProfiles(this)
        profileInput.setAdapter(ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, profiles))
        profileInput.setText(if (med.profileName.isBlank()) "" else med.profileName, false)

        val medTypeListAdapter = MedTypeListAdapter(this, data.allTypes)
        val doseUnitListAdapter = DoseUnitListAdapter(this, data.allUnits)

        nameInput.setText(med.name)
        rxNumberInput.setText(med.rxNumber)
        typeInput.setText(if (med.typeId == Medication.DEFAULT_ID) "" else data.medType?.name.orEmpty(), false)
        typeInput.setAdapter(medTypeListAdapter)
        typeInput.setOnItemClickListener { _, _, position, _ ->
            val selected = medTypeListAdapter.getItem(position)
            typeInput.setText(if (selected.id == Medication.DEFAULT_ID) "" else selected.name, false)
        }

        takeWithFoodSwitch.isChecked = takeWithFood
        takeWithFoodSwitch.setOnCheckedChangeListener { _, isChecked -> takeWithFood = isChecked }

        if (med.amountPerDose != Medication.UNDEFINED_AMOUNT) {
            doseAmountInput.setText(med.amountPerDose.toBigDecimal().stripTrailingZeros().toPlainString())
        }
        if (med.remainingDoses != Medication.UNDEFINED_REMAINING) {
            remainingDosesInput.setText(med.remainingDoses.toString())
        }
        if (med.lowSupplyThreshold != Medication.UNDEFINED_LOW_SUPPLY) {
            lowSupplyThresholdInput.setText(med.lowSupplyThreshold.toString())
        }

        doseUnitInput.setText(if (med.doseUnitId == Medication.DEFAULT_ID) "" else data.doseUnit?.unit.orEmpty(), false)
        doseUnitInput.setAdapter(doseUnitListAdapter)
        doseUnitInput.setOnItemClickListener { _, _, position, _ ->
            val selected = doseUnitListAdapter.getItem(position)
            doseUnitInput.setText(if (selected.id == Medication.DEFAULT_ID) "" else selected.unit, false)
        }

        pharmacyInput.setText(med.pharmacy)
        detailInput.setText(med.description)

        snoozeMinutes = med.effectiveSnoozeMinutes()
        when (snoozeMinutes) {
            10 -> snoozeChipGroup.check(R.id.snooze_10)
            30 -> snoozeChipGroup.check(R.id.snooze_30)
            60 -> snoozeChipGroup.check(R.id.snooze_60)
            else -> snoozeChipGroup.check(R.id.snooze_15)
        }
        stickyNotificationSwitch.isChecked = med.stickyNotification
        val hasRepeat = med.repeatRemindMinutes > 0 && med.repeatRemindMaxCount > 0
        repeatRemindSwitch.isChecked = hasRepeat
        repeatRemindInputs.visibility = if (hasRepeat) View.VISIBLE else View.GONE
        if (hasRepeat) {
            repeatIntervalInput.setText(med.repeatRemindMinutes.toString())
            repeatMaxCountInput.setText(med.repeatRemindMaxCount.toString())
        }

        when {
            med.isIntervalFromLastDose() -> {
                intervalFromLastSwitch.isChecked = true
                intervalFromLastPanel.visibility = View.VISIBLE
                intervalHoursInput.setText((med.intervalFromLastDoseMinutes / 60).toString())
                intervalMinutesInput.setText((med.intervalFromLastDoseMinutes % 60).toString())
                repeatScheduleButton.visibility = View.GONE
                extraDoseButton.visibility = View.GONE
                notify = med.notify
                notificationSwitch.visibility = View.VISIBLE
                notificationSwitch.isChecked = notify
                reminderOptionsCard.visibility = if (notify) View.VISIBLE else View.GONE
            }
            med.isAsNeeded() -> {
                asNeededSwitch.isChecked = true
                clearClockSchedules()
                notificationSwitch.isChecked = false
                notify = false
                notificationSwitch.visibility = View.GONE
                reminderOptionsCard.visibility = View.GONE
                repeatScheduleButton.visibility = View.GONE
            }
            else -> {
                notificationSwitch.visibility = View.VISIBLE
                repeatScheduleButton.visibility = View.VISIBLE
                extraDoseButton.visibility = View.VISIBLE

                hour = med.hour
                minute = med.minute
                startDay = med.startDay
                startMonth = med.startMonth
                startYear = med.startYear
                daysBetween = med.daysBetween
                weeksBetween = med.weeksBetween
                monthsBetween = med.monthsBetween
                yearsBetween = med.yearsBetween
                daysOfWeekMask = med.daysOfWeekMask
                notify = med.notify
                notificationSwitch.isChecked = notify
                reminderOptionsCard.visibility = if (notify) View.VISIBLE else View.GONE

                repeatScheduleButton.text = formatScheduleSummary(
                    hour, minute, startYear, startMonth, startDay,
                    daysBetween, weeksBetween, monthsBetween, yearsBetween, daysOfWeekMask
                )

                med.moreDosesPerDay.forEach { existing ->
                    val copy = existing.copy()
                    val summary = formatScheduleSummary(
                        copy.hour, copy.minute, copy.startYear, copy.startMonth, copy.startDay,
                        copy.daysBetween, copy.weeksBetween, copy.monthsBetween, copy.yearsBetween,
                        copy.daysOfWeekMask
                    )
                    addExtraScheduleRow(copy, summary)
                }
            }
        }

        asNeededSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                if (intervalFromLastSwitch.isChecked) intervalFromLastSwitch.isChecked = false
                clearClockSchedules()
                notificationSwitch.isChecked = false
                notify = false
                notificationSwitch.visibility = View.GONE
                reminderOptionsCard.visibility = View.GONE
                repeatScheduleButton.visibility = View.GONE
            } else if (!intervalFromLastSwitch.isChecked) {
                notificationSwitch.visibility = View.VISIBLE
                reminderOptionsCard.visibility = if (notify) View.VISIBLE else View.GONE
                repeatScheduleButton.visibility = View.VISIBLE
            }
        }

        intervalFromLastSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                if (asNeededSwitch.isChecked) asNeededSwitch.isChecked = false
                clearClockSchedules()
                repeatScheduleButton.visibility = View.GONE
                intervalFromLastPanel.visibility = View.VISIBLE
                notificationSwitch.visibility = View.VISIBLE
                reminderOptionsCard.visibility = if (notify) View.VISIBLE else View.GONE
            } else {
                intervalFromLastPanel.visibility = View.GONE
                if (!asNeededSwitch.isChecked) {
                    repeatScheduleButton.visibility = View.VISIBLE
                    notificationSwitch.visibility = View.VISIBLE
                    reminderOptionsCard.visibility = if (notify) View.VISIBLE else View.GONE
                }
            }
        }

        if (packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
            requirePhotoProofSwitch.visibility = View.VISIBLE
            requirePhotoProof = med.requirePhotoProof
            requirePhotoProofSwitch.isChecked = requirePhotoProof
        } else {
            requirePhotoProofSwitch.visibility = View.GONE
            requirePhotoProof = false
            requirePhotoProofSwitch.isChecked = false
        }
        requirePhotoProofSwitch.setOnCheckedChangeListener { _, isChecked -> requirePhotoProof = isChecked }

        repeatScheduleButton.setOnClickListener { view -> openSchedulePicker(view) }
        notificationSwitch.setOnCheckedChangeListener { _, isChecked ->
            notify = isChecked
            reminderOptionsCard.visibility = if (isChecked && !asNeededSwitch.isChecked) View.VISIBLE else View.GONE
        }
        extraDoseButton.setOnClickListener {
            addExtraScheduleRow(RepeatSchedule(-1, -1, -1, -1, -1), buttonText = null)
        }
    }

    private fun clearClockSchedules() {
        scheduleButtonsLayout.removeAllViews()
        scheduleButtonsRows.clear()
        repeatScheduleList.clear()
        extraDoseButton.visibility = View.GONE
        repeatScheduleButton.text = getText(R.string.schedule_dose)
        hour = -1
        minute = -1
        startDay = -1
        startMonth = -1
        startYear = -1
        daysBetween = 1
        weeksBetween = 0
        monthsBetween = 0
        yearsBetween = 0
        daysOfWeekMask = 0
    }

    private fun addExtraScheduleRow(schedule: RepeatSchedule, buttonText: String?) {
        val row = LayoutInflater.from(this)
            .inflate(R.layout.extra_dose_template, scheduleButtonsLayout, false) as LinearLayoutCompat
        repeatScheduleList.add(schedule)
        scheduleButtonsRows.add(row)
        scheduleButtonsLayout.addView(row)

        val selectButton: MaterialButton = row.findViewById(R.id.schedule_dose_button)
        val deleteButton: ImageButton = row.findViewById(R.id.delete_dose_button)

        if (buttonText != null) {
            selectButton.text = buttonText
        }

        selectButton.setOnClickListener { openSchedulePicker(it) }
        deleteButton.setOnClickListener {
            val callingIndex = scheduleButtonsRows.indexOf(row)
            if (callingIndex in repeatScheduleList.indices) {
                repeatScheduleList.removeAt(callingIndex)
            }
            scheduleButtonsRows.remove(row)
            scheduleButtonsLayout.removeView(row)
        }
    }

    private fun handleScheduleConfirmed() {
        if (schedulePicker.scheduleIsValid() && schedulePicker.birthControlSchedule != null) {
            addBirthControlSchedule()
        } else if (schedulePicker.scheduleIsValid()) {
            val caller = schedulePickerCaller ?: return
            if (caller == repeatScheduleButton) {
                hour = schedulePicker.hour
                minute = schedulePicker.minute
                startDay = schedulePicker.startDay
                startMonth = schedulePicker.startMonth
                startYear = schedulePicker.startYear
                daysBetween = schedulePicker.daysBetween
                weeksBetween = schedulePicker.weeksBetween
                monthsBetween = schedulePicker.monthsBetween
                yearsBetween = schedulePicker.yearsBetween
                daysOfWeekMask = schedulePicker.daysOfWeekMask
            } else {
                val callingIndex = scheduleButtonsRows.indexOf(caller.parent as? LinearLayoutCompat)
                if (callingIndex in repeatScheduleList.indices) {
                    repeatScheduleList[callingIndex].apply {
                        hour = schedulePicker.hour
                        minute = schedulePicker.minute
                        startDay = schedulePicker.startDay
                        startMonth = schedulePicker.startMonth
                        startYear = schedulePicker.startYear
                        daysBetween = schedulePicker.daysBetween
                        weeksBetween = schedulePicker.weeksBetween
                        monthsBetween = schedulePicker.monthsBetween
                        yearsBetween = schedulePicker.yearsBetween
                        daysOfWeekMask = schedulePicker.daysOfWeekMask
                    }
                }
            }

            (caller as? MaterialButton)?.text = formatScheduleSummary(
                schedulePicker.hour,
                schedulePicker.minute,
                schedulePicker.startYear,
                schedulePicker.startMonth,
                schedulePicker.startDay,
                schedulePicker.daysBetween,
                schedulePicker.weeksBetween,
                schedulePicker.monthsBetween,
                schedulePicker.yearsBetween,
                schedulePicker.daysOfWeekMask
            )
            extraDoseButton.visibility = View.VISIBLE
            pickerIsOpen = false
            schedulePicker.dismiss()
        } else {
            val msgRes = if (schedulePicker.isWeekdayModeSelected() && schedulePicker.daysOfWeekMask == 0) {
                R.string.select_weekdays_hint
            } else {
                R.string.fill_out_schedule
            }
            Toast.makeText(this, getString(msgRes), Toast.LENGTH_SHORT).show()
        }
    }

    private fun formatScheduleSummary(
        hour: Int,
        minute: Int,
        year: Int,
        month: Int,
        day: Int,
        daysBetween: Int,
        weeksBetween: Int,
        monthsBetween: Int,
        yearsBetween: Int,
        daysOfWeekMask: Int
    ): String {
        val locale = AppLanguageHelper.resolveSystemTargetLocale()
        val timeFormat = if (isSystem24Hour) getString(R.string.time_24) else getString(R.string.time_12)
        val formattedTime = Medication.formatTimeOnly(hour, minute, timeFormat, locale)
        if (daysOfWeekMask != 0) {
            val isChinese = locale.language.equals("zh", ignoreCase = true)
            val daysLabel = Medication.formatWeekdaysSummary(daysOfWeekMask, isChinese)
            return getString(R.string.weekday_schedule_format, formattedTime, daysLabel)
        }
        val formattedDate = Medication.formatDateOnly(year, month, day, getString(R.string.date_format), locale)
        return getString(
            R.string.schedule_format,
            formattedTime,
            formattedDate,
            daysBetween,
            weeksBetween,
            monthsBetween,
            yearsBetween
        )
    }

    private fun addBirthControlSchedule() {
        val activeDays = when (schedulePicker.birthControlSchedule) {
            R.id.radio_button_21_7 -> THREE_WEEKS
            R.id.radio_button_63_7 -> NINE_WEEKS
            else -> return
        }
        val cycleDays = activeDays + ONE_WEEK
        val caller = schedulePickerCaller ?: return

        if (caller == repeatScheduleButton) {
            hour = schedulePicker.hour
            minute = schedulePicker.minute
            startDay = schedulePicker.startDay
            startMonth = schedulePicker.startMonth
            startYear = schedulePicker.startYear
            daysBetween = cycleDays
            weeksBetween = 0
            monthsBetween = 0
            yearsBetween = 0
            daysOfWeekMask = 0
        } else {
            val callingIndex = scheduleButtonsRows.indexOf(caller.parent as? LinearLayoutCompat)
            if (callingIndex in repeatScheduleList.indices) {
                repeatScheduleList[callingIndex].apply {
                    hour = schedulePicker.hour
                    minute = schedulePicker.minute
                    startDay = schedulePicker.startDay
                    startMonth = schedulePicker.startMonth
                    startYear = schedulePicker.startYear
                    daysBetween = cycleDays
                    weeksBetween = 0
                    monthsBetween = 0
                    yearsBetween = 0
                    daysOfWeekMask = 0
                }
            }
        }

        (caller as? MaterialButton)?.text = formatScheduleSummary(
            schedulePicker.hour,
            schedulePicker.minute,
            schedulePicker.startYear,
            schedulePicker.startMonth,
            schedulePicker.startDay,
            cycleDays,
            0,
            0,
            0,
            0
        )

        val baseCalendar = Calendar.getInstance().apply {
            clear()
            set(schedulePicker.startYear, schedulePicker.startMonth, schedulePicker.startDay, schedulePicker.hour, schedulePicker.minute, 0)
        }
        for (i in 1 until activeDays) {
            val dayCal = (baseCalendar.clone() as Calendar).apply { add(Calendar.DATE, i) }
            val normalizedYear = dayCal.get(Calendar.YEAR)
            val normalizedMonth = dayCal.get(Calendar.MONTH)
            val normalizedDay = dayCal.get(Calendar.DAY_OF_MONTH)
            val schedule = RepeatSchedule(
                hour = schedulePicker.hour,
                minute = schedulePicker.minute,
                startDay = normalizedDay,
                startMonth = normalizedMonth,
                startYear = normalizedYear,
                daysBetween = cycleDays
            )
            val text = formatScheduleSummary(
                schedule.hour,
                schedule.minute,
                normalizedYear,
                normalizedMonth,
                normalizedDay,
                cycleDays,
                0,
                0,
                0,
                0
            )
            addExtraScheduleRow(schedule, text)
        }

        extraDoseButton.visibility = View.VISIBLE
        pickerIsOpen = false
        schedulePicker.dismiss()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.add_med_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.save -> {
                lifecycleScope.launch {
                    if (saveMedication()) {
                        finish()
                    }
                }
                true
            }
            R.id.cancel -> {
                Toast.makeText(this, getString(R.string.edit_cancelled), Toast.LENGTH_SHORT).show()
                finish()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private suspend fun saveMedication(): Boolean {
        val med = medication ?: return false
        val nameText = nameInput.text?.toString()?.trim().orEmpty()
        if (nameText.isEmpty()) {
            Toast.makeText(this, getString(R.string.fill_fields), Toast.LENGTH_SHORT).show()
            return false
        }

        val useIntervalFromLast = intervalFromLastSwitch.isChecked
        var intervalTotalMinutes = 0
        if (useIntervalFromLast) {
            val h = intervalHoursInput.text?.toString()?.trim()?.toIntOrNull() ?: 0
            val m = intervalMinutesInput.text?.toString()?.trim()?.toIntOrNull() ?: 0
            intervalTotalMinutes = h * 60 + m
            if (intervalTotalMinutes <= 0) {
                Toast.makeText(this, getString(R.string.interval_must_be_positive), Toast.LENGTH_SHORT).show()
                return false
            }
        } else if (!allSchedulesAreValid() && !asNeededSwitch.isChecked) {
            Toast.makeText(this, getString(R.string.fill_out_all_schedules), Toast.LENGTH_SHORT).show()
            return false
        }

        val rawProfile = profileInput.text?.toString()?.trim().orEmpty()
        val selfLabel = getString(R.string.profile_self)
        val normalizedProfile = if (rawProfile.equals(selfLabel, ignoreCase = true)) "" else rawProfile
        if (normalizedProfile.isNotEmpty()) {
            AppPreferences.addCustomProfile(this, normalizedProfile)
        }

        val typeText = typeInput.text?.toString()?.trim().orEmpty()
        val unitText = doseUnitInput.text?.toString()?.trim().orEmpty()
        val doseAmount = doseAmountInput.text?.toString()?.trim()?.toDoubleOrNull() ?: Medication.UNDEFINED_AMOUNT
        val remainingDoses = remainingDosesInput.text?.toString()?.trim()?.toIntOrNull() ?: Medication.UNDEFINED_REMAINING
        val lowSupplyThreshold = lowSupplyThresholdInput.text?.toString()?.trim()?.toIntOrNull()
            ?: Medication.UNDEFINED_LOW_SUPPLY
        val rxText = rxNumberInput.text?.toString()?.trim().orEmpty()
        val pharmacyText = pharmacyInput.text?.toString()?.trim().orEmpty()
        val descText = detailInput.text?.toString()?.trim().orEmpty()
        val undefinedText = getString(R.string.undefined)
        val schedulesCopy = ArrayList(repeatScheduleList)

        val stickyNotif = notify && stickyNotificationSwitch.isChecked
        val repeatInterval = if (notify && repeatRemindSwitch.isChecked) {
            (repeatIntervalInput.text?.toString()?.trim()?.toIntOrNull() ?: 10).coerceIn(1, 240)
        } else 0
        val repeatMax = if (notify && repeatRemindSwitch.isChecked) {
            (repeatMaxCountInput.text?.toString()?.trim()?.toIntOrNull() ?: 3).coerceIn(1, 20)
        } else 0

        withContext(Dispatchers.IO) {
            val typeDao = medicationTypeDao(applicationContext)
            med.typeId = if (typeText.isEmpty() || typeText == undefinedText) {
                Medication.DEFAULT_ID
            } else {
                typeDao.get(typeText)?.id ?: typeDao.insertAll(MedicationType(typeText)).first()
            }

            val unitDao = doseUnitDao(applicationContext)
            med.doseUnitId = if (unitText.isEmpty() || unitText == undefinedText) {
                Medication.DEFAULT_ID
            } else {
                unitDao.get(unitText)?.id ?: unitDao.insertAll(DoseUnit(unitText)).first()
            }

            med.name = nameText
            med.rxNumber = rxText
            med.amountPerDose = doseAmount
            med.remainingDoses = remainingDoses
            med.lowSupplyThreshold = lowSupplyThreshold
            med.hour = hour
            med.minute = minute
            med.pharmacy = pharmacyText
            med.description = descText
            med.startDay = startDay
            med.startMonth = startMonth
            med.startYear = startYear
            med.daysBetween = daysBetween
            med.weeksBetween = weeksBetween
            med.monthsBetween = monthsBetween
            med.yearsBetween = yearsBetween
            med.daysOfWeekMask = daysOfWeekMask
            med.intervalFromLastDoseMinutes = intervalTotalMinutes
            med.profileName = normalizedProfile
            med.notify = notify
            med.stickyNotification = stickyNotif
            med.repeatRemindMinutes = repeatInterval
            med.repeatRemindMaxCount = repeatMax
            med.snoozeMinutes = snoozeMinutes
            med.requirePhotoProof = requirePhotoProof
            med.moreDosesPerDay = schedulesCopy
            med.takeWithFood = takeWithFood

            med.updateStartsToFuture()
            medicationDao(applicationContext).updateMedications(med)
            AlarmIntentManager.syncMedicationAlarm(applicationContext, med)
            WidgetRefreshHelper.notifyAllWidgets(applicationContext)
        }

        Toast.makeText(this, getString(R.string.med_saved), Toast.LENGTH_SHORT).show()
        return true
    }

    private fun openSchedulePicker(view: View) {
        if (pickerIsOpen) return
        pickerIsOpen = true
        schedulePickerCaller = view

        if (view == repeatScheduleButton) {
            schedulePicker.hour = hour
            schedulePicker.minute = minute
            schedulePicker.startDay = startDay
            schedulePicker.startMonth = startMonth
            schedulePicker.startYear = startYear
            schedulePicker.daysBetween = daysBetween
            schedulePicker.weeksBetween = weeksBetween
            schedulePicker.monthsBetween = monthsBetween
            schedulePicker.yearsBetween = yearsBetween
            schedulePicker.daysOfWeekMask = daysOfWeekMask
        } else {
            val callingIndex = scheduleButtonsRows.indexOf(view.parent as? LinearLayoutCompat)
            if (callingIndex !in repeatScheduleList.indices) {
                pickerIsOpen = false
                return
            }
            val target = repeatScheduleList[callingIndex]
            schedulePicker.hour = target.hour
            schedulePicker.minute = target.minute
            schedulePicker.startDay = target.startDay
            schedulePicker.startMonth = target.startMonth
            schedulePicker.startYear = target.startYear
            schedulePicker.daysBetween = target.daysBetween
            schedulePicker.weeksBetween = target.weeksBetween
            schedulePicker.monthsBetween = target.monthsBetween
            schedulePicker.yearsBetween = target.yearsBetween
            schedulePicker.daysOfWeekMask = target.daysOfWeekMask
        }

        schedulePicker.show(supportFragmentManager, getString(R.string.schedule_picker_tag))
    }

    private fun allSchedulesAreValid(): Boolean {
        if (hour < 0 || minute < 0 || startDay < 0 || startMonth < 0 || startYear < 0) {
            return false
        }
        return repeatScheduleList.all { schedule ->
            schedule.hour >= 0 && schedule.minute >= 0 &&
                schedule.startDay >= 0 && schedule.startMonth >= 0 && schedule.startYear >= 0
        }
    }
}
