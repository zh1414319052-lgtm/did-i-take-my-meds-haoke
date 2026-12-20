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

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.textview.MaterialTextView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date

class StatsAndCalendarActivity : BaseLocalizedActivity() {

    private lateinit var toolbar: MaterialToolbar
    private lateinit var statsScroll: ScrollView
    private lateinit var adherence7dValue: MaterialTextView
    private lateinit var adherence30dValue: MaterialTextView
    private lateinit var totalDoses30dValue: MaterialTextView
    private lateinit var exportCsvButton: MaterialButton
    private lateinit var exportPdfButton: MaterialButton
    private lateinit var prevMonthButton: MaterialButton
    private lateinit var nextMonthButton: MaterialButton
    private lateinit var monthTitleText: MaterialTextView
    private lateinit var calendarGrid: RecyclerView
    private lateinit var selectedDayHeader: MaterialTextView
    private lateinit var selectedDayDosesContainer: LinearLayout

    private lateinit var calendarAdapter: CalendarDayAdapter
    private var scopedMedId: Long = Medication.INVALID_MED_ID
    private var medications: List<Medication> = emptyList()

    private var displayedYear: Int = 2026
    private var displayedMonth: Int = 0
    private var selectedYear: Int = 2026
    private var selectedMonth: Int = 0
    private var selectedDay: Int = 1

    private val csvExportLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val uri: Uri? = result.data?.data
            if (result.resultCode == Activity.RESULT_OK && uri != null) {
                exportReport(uri, isPdf = false)
            }
        }

    private val pdfExportLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val uri: Uri? = result.data?.data
            if (result.resultCode == Activity.RESULT_OK && uri != null) {
                exportReport(uri, isPdf = true)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_stats_calendar)

        scopedMedId = intent.getLongExtra(getString(R.string.med_id_key), Medication.INVALID_MED_ID)

        toolbar = findViewById(R.id.toolbar)
        statsScroll = findViewById(R.id.stats_scroll)
        adherence7dValue = findViewById(R.id.adherence_7d_value)
        adherence30dValue = findViewById(R.id.adherence_30d_value)
        totalDoses30dValue = findViewById(R.id.total_doses_30d_value)
        exportCsvButton = findViewById(R.id.export_csv_button)
        exportPdfButton = findViewById(R.id.export_pdf_button)
        prevMonthButton = findViewById(R.id.prev_month_button)
        nextMonthButton = findViewById(R.id.next_month_button)
        monthTitleText = findViewById(R.id.month_title_text)
        calendarGrid = findViewById(R.id.calendar_grid)
        selectedDayHeader = findViewById(R.id.selected_day_header)
        selectedDayDosesContainer = findViewById(R.id.selected_day_doses_container)

        setSupportActionBar(toolbar)
        supportActionBar?.title = getString(R.string.stats_and_calendar)
        supportActionBar?.setDisplayShowHomeEnabled(true)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
        applyEdgeToEdgeInsets(toolbar, statsScroll)

        val today = Calendar.getInstance()
        displayedYear = today.get(Calendar.YEAR)
        displayedMonth = today.get(Calendar.MONTH)
        selectedYear = displayedYear
        selectedMonth = displayedMonth
        selectedDay = today.get(Calendar.DAY_OF_MONTH)

        calendarAdapter = CalendarDayAdapter(this) { cell ->
            selectedYear = cell.year
            selectedMonth = cell.month
            selectedDay = cell.dayOfMonth
            renderCalendarAndDayDoses()
        }
        calendarGrid.layoutManager = GridLayoutManager(this, 7)
        calendarGrid.adapter = calendarAdapter
        calendarGrid.itemAnimator = null

        prevMonthButton.setOnClickListener {
            val cal = Calendar.getInstance().apply {
                clear()
                set(displayedYear, displayedMonth, 1)
                add(Calendar.MONTH, -1)
            }
            displayedYear = cal.get(Calendar.YEAR)
            displayedMonth = cal.get(Calendar.MONTH)
            renderCalendarAndDayDoses()
        }

        nextMonthButton.setOnClickListener {
            val cal = Calendar.getInstance().apply {
                clear()
                set(displayedYear, displayedMonth, 1)
                add(Calendar.MONTH, 1)
            }
            displayedYear = cal.get(Calendar.YEAR)
            displayedMonth = cal.get(Calendar.MONTH)
            renderCalendarAndDayDoses()
        }

        exportCsvButton.setOnClickListener { launchExport(isPdf = false) }
        exportPdfButton.setOnClickListener { launchExport(isPdf = true) }
    }

    override fun onResume() {
        super.onResume()
        loadData()
    }

    private fun loadData() {
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val dao = medicationDao(applicationContext)
                if (scopedMedId != Medication.INVALID_MED_ID) {
                    listOfNotNull(dao.get(scopedMedId))
                } else {
                    val all = dao.getAllRaw()
                    val selectedProfile = AppPreferences.getSelectedProfile(applicationContext)
                    when (selectedProfile) {
                        AppPreferences.PROFILE_ALL -> all
                        AppPreferences.PROFILE_SELF -> all.filter { it.profileName.isBlank() }
                        else -> all.filter { it.profileName.trim() == selectedProfile }
                    }
                }
            }
            medications = loaded
            if (scopedMedId != Medication.INVALID_MED_ID && loaded.size == 1) {
                supportActionBar?.title = "${loaded[0].name} · ${getString(R.string.stats_and_calendar)}"
            }
            renderSummary()
            renderCalendarAndDayDoses()
        }
    }

    private fun renderSummary() {
        val summary = ReportExporter.computeAdherence(medications)
        adherence7dValue.text = summary.rate7dPercent?.let { "$it%" } ?: getString(R.string.adherence_no_schedule)
        adherence30dValue.text = summary.rate30dPercent?.let { "$it%" } ?: getString(R.string.adherence_no_schedule)
        totalDoses30dValue.text = summary.totalDoses30d.toString()
    }

    private fun renderCalendarAndDayDoses() {
        val locale = AppLanguageHelper.resolveSystemTargetLocale()
        val isChinese = AppLanguageHelper.isTargetChinese()

        val monthCal = Calendar.getInstance().apply {
            clear()
            set(displayedYear, displayedMonth, 1, 0, 0, 0)
        }
        val monthFmt = SimpleDateFormat(if (isChinese) "yyyy年M月" else "MMMM yyyy", locale)
        monthTitleText.text = monthFmt.format(monthCal.time)

        val todayCal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val todayStartMillis = todayCal.timeInMillis
        val todayYear = todayCal.get(Calendar.YEAR)
        val todayMonth = todayCal.get(Calendar.MONTH)
        val todayDay = todayCal.get(Calendar.DAY_OF_MONTH)

        val firstDayOfWeek = monthCal.get(Calendar.DAY_OF_WEEK)
        // Monday-first offset: Mon=0, Tue=1, ..., Sun=6
        val leadingPads = (firstDayOfWeek - Calendar.MONDAY + 7) % 7
        val daysInMonth = monthCal.getActualMaximum(Calendar.DAY_OF_MONTH)

        val cells = ArrayList<CalendarDayCell>(leadingPads + daysInMonth)
        repeat(leadingPads) {
            cells.add(CalendarDayCell(0, 0, 0, DayStatus.EMPTY_PAD, isSelected = false, isToday = false))
        }

        val probeCal = Calendar.getInstance()
        for (day in 1..daysInMonth) {
            probeCal.clear()
            probeCal.set(displayedYear, displayedMonth, day, 0, 0, 0)
            val startMillis = probeCal.timeInMillis
            val endMillis = startMillis + 86_400_000L
            val isPastDay = startMillis < todayStartMillis

            var expected = 0
            var takenScheduled = 0
            var takenAll = 0
            medications.forEach { med ->
                val dayCount = med.doseRecord.count { it.doseTime in startMillis until endMillis }
                takenAll += dayCount
                val exp = med.expectedDosesOnDate(displayedYear, displayedMonth, day)
                if (exp > 0) {
                    expected += exp
                    takenScheduled += dayCount.coerceAtMost(exp)
                }
            }

            val status = when {
                expected > 0 && takenScheduled >= expected -> DayStatus.ALL_TAKEN
                expected > 0 && takenScheduled > 0 -> DayStatus.PARTIAL
                expected == 0 && takenAll > 0 -> DayStatus.PARTIAL
                expected > 0 && takenScheduled == 0 && isPastDay -> DayStatus.MISSED
                else -> DayStatus.NEUTRAL
            }

            val isSelected = displayedYear == selectedYear && displayedMonth == selectedMonth && day == selectedDay
            val isToday = displayedYear == todayYear && displayedMonth == todayMonth && day == todayDay
            cells.add(CalendarDayCell(displayedYear, displayedMonth, day, status, isSelected, isToday))
        }

        calendarAdapter.submitCells(cells)
        renderSelectedDayDoses()
    }

    private fun renderSelectedDayDoses() {
        val locale = AppLanguageHelper.resolveSystemTargetLocale()
        val dateFormat = getString(R.string.date_format)
        val timeFormat = if (DateFormat.is24HourFormat(this)) {
            getString(R.string.time_24)
        } else {
            getString(R.string.time_12)
        }

        val dayCal = Calendar.getInstance().apply {
            clear()
            set(selectedYear, selectedMonth, selectedDay, 0, 0, 0)
        }
        val startMillis = dayCal.timeInMillis
        val endMillis = startMillis + 86_400_000L

        val dayRecords = medications.flatMap { med ->
            med.doseRecord
                .filter { it.doseTime in startMillis until endMillis }
                .map { dose -> med to dose }
        }.sortedByDescending { it.second.doseTime }

        val dateLabel = Medication.formatDateOnly(selectedYear, selectedMonth, selectedDay, dateFormat, locale)
        selectedDayHeader.text = getString(R.string.day_doses_header_format, dateLabel, dayRecords.size)

        selectedDayDosesContainer.removeAllViews()
        if (dayRecords.isEmpty()) {
            val emptyView = LayoutInflater.from(this)
                .inflate(R.layout.med_detail_empty_history, selectedDayDosesContainer, false)
            emptyView.findViewById<MaterialTextView?>(R.id.empty_history_label)?.text =
                getString(R.string.day_doses_empty)
            selectedDayDosesContainer.addView(emptyView)
            return
        }

        val timeFormatter = SimpleDateFormat(timeFormat, locale)
        dayRecords.forEach { (med, record) ->
            val card = LayoutInflater.from(this)
                .inflate(R.layout.dose_list_item, selectedDayDosesContainer, false)
            val titleView = card.findViewById<MaterialTextView>(R.id.dose_taken_time_label)
            val subView = card.findViewById<MaterialTextView>(R.id.closest_dose_time_label)
            val noteView = card.findViewById<MaterialTextView>(R.id.dose_note_preview)

            val profileSuffix = if (med.profileName.isNotBlank()) " (${med.profileName})" else ""
            titleView.text = "${med.name}$profileSuffix"
            subView.visibility = View.VISIBLE
            subView.text = getString(R.string.time_taken, timeFormatter.format(Date(record.doseTime)))

            val note = record.displayNote()
            if (note.isNotEmpty()) {
                noteView.visibility = View.VISIBLE
                noteView.text = note
            } else {
                noteView.visibility = View.GONE
            }

            card.setOnClickListener {
                val detailIntent = Intent(this, DoseDetailActivity::class.java).apply {
                    putExtra(getString(R.string.med_id_key), med.id)
                    putExtra(getString(R.string.dose_time_key), record.doseTime)
                    putExtra(getString(R.string.time_taken_key), record.closestDose)
                }
                startActivity(detailIntent)
            }
            selectedDayDosesContainer.addView(card)
        }
    }

    private fun launchExport(isPdf: Boolean) {
        AppLockManager.suppressNextBackgroundLock()
        val stamp = SimpleDateFormat("yyyyMMdd", AppLanguageHelper.resolveSystemTargetLocale()).format(Date())
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (isPdf) "application/pdf" else "text/csv"
            putExtra(
                Intent.EXTRA_TITLE,
                if (isPdf) "medication_report_$stamp.pdf" else "medication_history_$stamp.csv"
            )
        }
        if (isPdf) {
            pdfExportLauncher.launch(intent)
        } else {
            csvExportLauncher.launch(intent)
        }
    }

    private fun exportReport(uri: Uri, isPdf: Boolean) {
        val snapshot = medications
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        if (isPdf) {
                            ReportExporter.exportPdf(applicationContext, snapshot, out)
                        } else {
                            ReportExporter.exportCsv(applicationContext, snapshot, out)
                        }
                    } ?: throw IllegalStateException("Cannot open export destination")
                }.isSuccess
            }
            Toast.makeText(
                this@StatsAndCalendarActivity,
                getString(if (ok) R.string.export_success else R.string.export_failed),
                Toast.LENGTH_SHORT
            ).show()
        }
    }
}
