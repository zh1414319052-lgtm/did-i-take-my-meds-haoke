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

import android.content.Context
import android.content.DialogInterface
import android.content.res.Resources
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.TextView
import androidx.fragment.app.DialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import java.util.Calendar
import java.util.TimeZone

class RepeatScheduleDialog : DialogFragment() {

    private lateinit var timePickerButton: MaterialButton
    private lateinit var startDateButton: MaterialButton
    private lateinit var scheduleModeGroup: RadioGroup
    private lateinit var weekdaysPanel: LinearLayout
    private lateinit var birthControlGroup: RadioGroup
    private lateinit var timeBetweenPickers: LinearLayout
    private lateinit var daysInput: EditText
    private lateinit var weeksInput: EditText
    private lateinit var monthsInput: EditText
    private lateinit var yearsInput: EditText
    private lateinit var cancelButton: MaterialButton
    private var confirmButton: MaterialButton? = null
    private var confirmListener: View.OnClickListener? = null
    private var dismissListener: DialogInterface.OnDismissListener? = null

    private lateinit var weekdayChips: List<Pair<Chip, Int>>

    @Volatile
    private var pickerIsOpen = false

    var hour = -1
    var minute = -1
    var startDay = -1
    var startMonth = -1
    var startYear = -1
    var daysBetween = 1
    var weeksBetween = 0
    var monthsBetween = 0
    var yearsBetween = 0
    var daysOfWeekMask = 0
    var birthControlSchedule: Int? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val view = inflater.inflate(R.layout.fragment_repeat_schedule_dialog, container, false)
        timePickerButton = view.findViewById(R.id.time_picker_button)
        startDateButton = view.findViewById(R.id.start_date_button)
        scheduleModeGroup = view.findViewById(R.id.schedule_mode_group)
        weekdaysPanel = view.findViewById(R.id.weekdays_panel)
        birthControlGroup = view.findViewById(R.id.birth_control_group)
        timeBetweenPickers = view.findViewById(R.id.time_between_pickers)
        daysInput = view.findViewById(R.id.days_between_input)
        weeksInput = view.findViewById(R.id.weeks_between_input)
        monthsInput = view.findViewById(R.id.months_between_input)
        yearsInput = view.findViewById(R.id.years_between_input)
        cancelButton = view.findViewById(R.id.cancel_button)
        confirmButton = view.findViewById(R.id.confirm_button)

        weekdayChips = listOf(
            view.findViewById<Chip>(R.id.chip_mon) to RepeatSchedule.MASK_MONDAY,
            view.findViewById<Chip>(R.id.chip_tue) to RepeatSchedule.MASK_TUESDAY,
            view.findViewById<Chip>(R.id.chip_wed) to RepeatSchedule.MASK_WEDNESDAY,
            view.findViewById<Chip>(R.id.chip_thu) to RepeatSchedule.MASK_THURSDAY,
            view.findViewById<Chip>(R.id.chip_fri) to RepeatSchedule.MASK_FRIDAY,
            view.findViewById<Chip>(R.id.chip_sat) to RepeatSchedule.MASK_SATURDAY,
            view.findViewById<Chip>(R.id.chip_sun) to RepeatSchedule.MASK_SUNDAY
        )

        weekdayChips.forEach { (chip, bit) ->
            chip.isChecked = (daysOfWeekMask and bit) != 0
            chip.setOnCheckedChangeListener { _, isChecked ->
                daysOfWeekMask = if (isChecked) {
                    daysOfWeekMask or bit
                } else {
                    daysOfWeekMask and bit.inv()
                }
            }
        }

        bindStepper(
            input = daysInput,
            minus = view.findViewById(R.id.days_minus_button),
            plus = view.findViewById(R.id.days_plus_button),
            maxValue = 365,
            initial = daysBetween.coerceIn(0, 365)
        ) { daysBetween = it }

        bindStepper(
            input = weeksInput,
            minus = view.findViewById(R.id.weeks_minus_button),
            plus = view.findViewById(R.id.weeks_plus_button),
            maxValue = 52,
            initial = weeksBetween.coerceIn(0, 52)
        ) { weeksBetween = it }

        bindStepper(
            input = monthsInput,
            minus = view.findViewById(R.id.months_minus_button),
            plus = view.findViewById(R.id.months_plus_button),
            maxValue = 120,
            initial = monthsBetween.coerceIn(0, 120)
        ) { monthsBetween = it }

        bindStepper(
            input = yearsInput,
            minus = view.findViewById(R.id.years_minus_button),
            plus = view.findViewById(R.id.years_plus_button),
            maxValue = 10,
            initial = yearsBetween.coerceIn(0, 10)
        ) { yearsBetween = it }

        scheduleModeGroup.setOnCheckedChangeListener { _, checkedId ->
            applyModeUi(checkedId)
        }

        birthControlGroup.setOnCheckedChangeListener { _, checkedId ->
            if (scheduleModeGroup.checkedRadioButtonId == R.id.mode_birth_control_radio) {
                birthControlSchedule = checkedId
            }
        }

        // Select initial mode matching existing schedule state.
        if (daysOfWeekMask != 0) {
            scheduleModeGroup.check(R.id.mode_weekdays_radio)
            applyModeUi(R.id.mode_weekdays_radio)
        } else {
            scheduleModeGroup.check(R.id.mode_interval_radio)
            applyModeUi(R.id.mode_interval_radio)
        }

        val hostContext = requireContext()
        val locale = AppLanguageHelper.resolveSystemTargetLocale()
        val isSystem24Hour = DateFormat.is24HourFormat(hostContext)
        val timeFormat = if (isSystem24Hour) getString(R.string.time_24) else getString(R.string.time_12)
        val dateFormat = getString(R.string.date_format)

        if (hour >= 0 && minute >= 0) {
            timePickerButton.text = Medication.formatTimeOnly(hour, minute, timeFormat, locale)
        } else {
            timePickerButton.text = getString(R.string.select_a_time)
        }

        if (startDay >= 0 && startMonth >= 0 && startYear >= 0) {
            startDateButton.text = Medication.formatDateOnly(startYear, startMonth, startDay, dateFormat, locale)
        } else {
            // Default start date to today for faster setup when user chooses weekdays or time first.
            val today = Calendar.getInstance()
            startYear = today.get(Calendar.YEAR)
            startMonth = today.get(Calendar.MONTH)
            startDay = today.get(Calendar.DAY_OF_MONTH)
            startDateButton.text = Medication.formatDateOnly(startYear, startMonth, startDay, dateFormat, locale)
        }

        confirmListener?.let { confirmButton?.setOnClickListener(it) }

        timePickerButton.setOnClickListener { openTimePicker(it) }
        startDateButton.setOnClickListener { openDatePicker(it) }
        cancelButton.setOnClickListener { dismiss() }

        return view
    }

    private fun applyModeUi(checkedId: Int) {
        when (checkedId) {
            R.id.mode_weekdays_radio -> {
                timeBetweenPickers.visibility = View.GONE
                weekdaysPanel.visibility = View.VISIBLE
                birthControlGroup.visibility = View.GONE
                birthControlSchedule = null
                // Sync bitmask from checked chips.
                var mask = 0
                weekdayChips.forEach { (chip, bit) ->
                    if (chip.isChecked) mask = mask or bit
                }
                daysOfWeekMask = mask
            }
            R.id.mode_birth_control_radio -> {
                timeBetweenPickers.visibility = View.GONE
                weekdaysPanel.visibility = View.GONE
                birthControlGroup.visibility = View.VISIBLE
                daysOfWeekMask = 0
                birthControlSchedule = birthControlGroup.checkedRadioButtonId
            }
            else -> {
                timeBetweenPickers.visibility = View.VISIBLE
                weekdaysPanel.visibility = View.GONE
                birthControlGroup.visibility = View.GONE
                daysOfWeekMask = 0
                birthControlSchedule = null
            }
        }
    }

    private fun bindStepper(
        input: EditText,
        minus: MaterialButton,
        plus: MaterialButton,
        maxValue: Int,
        initial: Int,
        onValueChanged: (Int) -> Unit
    ) {
        input.setText(initial.toString())
        onValueChanged(initial)

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val parsed = s?.toString()?.toIntOrNull()?.coerceIn(0, maxValue) ?: 0
                onValueChanged(parsed)
            }
        })

        minus.setOnClickListener {
            val current = input.text?.toString()?.toIntOrNull() ?: 0
            val next = (current - 1).coerceIn(0, maxValue)
            input.setText(next.toString())
            input.setSelection(input.text.length)
            onValueChanged(next)
        }

        plus.setOnClickListener {
            val current = input.text?.toString()?.toIntOrNull() ?: 0
            val next = (current + 1).coerceIn(0, maxValue)
            input.setText(next.toString())
            input.setSelection(input.text.length)
            onValueChanged(next)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setWidthPercent(92)
    }

    companion object {
        @JvmStatic
        fun newInstance(@Suppress("UNUSED_PARAMETER") context: Context) = RepeatScheduleDialog()
    }

    fun addDismissListener(listener: DialogInterface.OnDismissListener) {
        dismissListener = listener
    }

    fun addConfirmListener(listener: View.OnClickListener) {
        confirmListener = listener
        confirmButton?.setOnClickListener(listener)
    }

    private fun openTimePicker(view: View) {
        if (pickerIsOpen) return
        pickerIsOpen = true

        val hostContext = requireContext()
        val calendar = Calendar.getInstance()
        val initialHour = if (hour >= 0 && minute >= 0) hour else calendar.get(Calendar.HOUR_OF_DAY)
        val initialMinute = if (hour >= 0 && minute >= 0) minute else calendar.get(Calendar.MINUTE)

        val isSystem24Hour = DateFormat.is24HourFormat(hostContext)
        val clockFormat = if (isSystem24Hour) TimeFormat.CLOCK_24H else TimeFormat.CLOCK_12H
        val timePicker = MaterialTimePicker.Builder()
            .setTimeFormat(clockFormat)
            .setHour(initialHour)
            .setMinute(initialMinute)
            .setTitleText(getString(R.string.select_a_time))
            .build()

        timePicker.addOnPositiveButtonClickListener {
            hour = timePicker.hour
            minute = timePicker.minute
            val timeFormat = if (isSystem24Hour) getString(R.string.time_24) else getString(R.string.time_12)
            (view as TextView).text = Medication.formatTimeOnly(
                hour,
                minute,
                timeFormat,
                AppLanguageHelper.resolveSystemTargetLocale()
            )
        }
        timePicker.addOnDismissListener { pickerIsOpen = false }
        timePicker.show(parentFragmentManager, getString(R.string.time_picker_tag))
    }

    private fun openDatePicker(view: View) {
        if (pickerIsOpen) return
        pickerIsOpen = true

        val utcCalendar = Calendar.getInstance(TimeZone.getTimeZone(getString(R.string.utc)))
        val initialSelection = if (startDay >= 0 && startMonth >= 0 && startYear >= 0) {
            utcCalendar.clear()
            utcCalendar.set(startYear, startMonth, startDay, 0, 0, 0)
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
            startYear = utcCalendar.get(Calendar.YEAR)
            startMonth = utcCalendar.get(Calendar.MONTH)
            startDay = utcCalendar.get(Calendar.DAY_OF_MONTH)
            (view as TextView).text = Medication.formatDateOnly(
                startYear,
                startMonth,
                startDay,
                getString(R.string.date_format),
                AppLanguageHelper.resolveSystemTargetLocale()
            )
        }
        datePicker.addOnDismissListener { pickerIsOpen = false }
        datePicker.show(parentFragmentManager, getString(R.string.date_picker_tag))
    }

    override fun onDismiss(dialog: DialogInterface) {
        pickerIsOpen = false
        dismissListener?.onDismiss(dialog)
        super.onDismiss(dialog)
    }

    private fun setWidthPercent(percentage: Int) {
        val percent = percentage.toFloat() / 100f
        val dm = Resources.getSystem().displayMetrics
        val percentWidth = (dm.widthPixels * percent).toInt()
        dialog?.window?.setLayout(percentWidth, WRAP_CONTENT)
    }

    fun isWeekdayModeSelected(): Boolean {
        return this::scheduleModeGroup.isInitialized &&
            scheduleModeGroup.checkedRadioButtonId == R.id.mode_weekdays_radio
    }

    fun scheduleIsValid(): Boolean {
        val startTimeIsValid = hour >= 0 && minute >= 0 && startDay >= 0 && startMonth >= 0 && startYear >= 0
        if (!startTimeIsValid) return false
        return when {
            isWeekdayModeSelected() -> daysOfWeekMask != 0
            birthControlSchedule != null -> true
            else -> daysBetween > 0 || weeksBetween > 0 || monthsBetween > 0 || yearsBetween > 0
        }
    }
}
