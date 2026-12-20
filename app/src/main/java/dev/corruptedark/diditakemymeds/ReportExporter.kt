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
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

data class AdherenceSummary(
    val rate7dPercent: Int?,
    val rate30dPercent: Int?,
    val totalDoses30d: Int
)

object ReportExporter {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 36f
    private const val CONTENT_WIDTH = (PAGE_WIDTH - 72)

    fun computeAdherence(medications: List<Medication>, nowMillis: Long = System.currentTimeMillis()): AdherenceSummary {
        val rate7 = computeWindowRate(medications, 7, nowMillis)
        val rate30 = computeWindowRate(medications, 30, nowMillis)

        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DATE, -29)
        }
        val cutoff30 = cal.timeInMillis
        val total30 = medications.sumOf { med ->
            med.doseRecord.count { it.doseTime in cutoff30..nowMillis }
        }
        return AdherenceSummary(rate7, rate30, total30)
    }

    private fun computeWindowRate(medications: List<Medication>, days: Int, nowMillis: Long): Int? {
        var totalExpected = 0
        var totalTaken = 0
        val dayCal = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        for (i in 0 until days) {
            val y = dayCal.get(Calendar.YEAR)
            val m = dayCal.get(Calendar.MONTH)
            val d = dayCal.get(Calendar.DAY_OF_MONTH)
            val start = dayCal.timeInMillis
            val end = start + 86_400_000L

            medications.forEach { med ->
                val expected = med.expectedDosesOnDate(y, m, d, nowMillis)
                if (expected > 0) {
                    totalExpected += expected
                    val takenOnDay = med.doseRecord.count { it.doseTime in start until end }
                    totalTaken += takenOnDay.coerceAtMost(expected)
                }
            }
            dayCal.add(Calendar.DATE, -1)
        }

        if (totalExpected <= 0) return null
        return ((totalTaken * 100.0) / totalExpected).roundToInt().coerceIn(0, 100)
    }

    fun exportCsv(context: Context, medications: List<Medication>, outputStream: OutputStream) {
        val localized = AppLanguageHelper.wrap(context)
        val isChinese = AppLanguageHelper.isTargetChinese()
        val locale = AppLanguageHelper.resolveSystemTargetLocale()
        val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm", locale)
        val selfLabel = localized.getString(R.string.profile_self)

        // Write UTF-8 BOM for clean spreadsheet compatibility (Excel / WPS / Numbers).
        outputStream.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
        OutputStreamWriter(outputStream, Charsets.UTF_8).use { writer ->
            val header = if (isChinese) {
                "药品名称,所属成员,实际服用时间,计划服药时间,备注"
            } else {
                "Medication,Profile,Time Taken,Scheduled Dose,Note"
            }
            writer.appendLine(header)

            val entries = medications.flatMap { med ->
                val profile = med.profileName.ifBlank { selfLabel }
                med.doseRecord.map { dose -> Triple(med.name, profile, dose) }
            }.sortedByDescending { it.third.doseTime }

            entries.forEach { (medName, profile, dose) ->
                val takenStr = formatter.format(Date(dose.doseTime))
                val scheduledStr = if (dose.isAsNeeded()) "" else formatter.format(Date(dose.closestDose))
                val noteStr = dose.displayNote()
                writer.appendLine(
                    listOf(medName, profile, takenStr, scheduledStr, noteStr)
                        .joinToString(",") { escapeCsv(it) }
                )
            }
            writer.flush()
        }
    }

    private fun escapeCsv(raw: String): String {
        val needsQuotes = raw.contains(',') || raw.contains('"') || raw.contains('\n') || raw.contains('\r')
        if (!needsQuotes) return raw
        return "\"${raw.replace("\"", "\"\"")}\""
    }

    fun exportPdf(context: Context, medications: List<Medication>, outputStream: OutputStream) {
        val localized = AppLanguageHelper.wrap(context)
        val isChinese = AppLanguageHelper.isTargetChinese()
        val locale = AppLanguageHelper.resolveSystemTargetLocale()
        val nowMillis = System.currentTimeMillis()
        val dateTimeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", locale)
        val selfLabel = localized.getString(R.string.profile_self)
        val adherence = computeAdherence(medications, nowMillis)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#5B21B6")
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val sectionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1C1926")
            textSize = 13f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1C1926")
            textSize = 10.5f
        }
        val mutedPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#5B556B")
            textSize = 9.5f
        }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D8D2E8")
            strokeWidth = 1f
        }

        val pdf = PdfDocument()
        var pageNumber = 1
        var currentPage = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
        var canvas = currentPage.canvas
        var y = MARGIN

        fun drawPageFooter(targetCanvas: Canvas, number: Int) {
            val footer = if (isChinese) "第 $number 页" else "Page $number"
            val w = mutedPaint.measureText(footer)
            targetCanvas.drawText(footer, PAGE_WIDTH - MARGIN - w, PAGE_HEIGHT - 18f, mutedPaint)
        }

        fun ensureSpace(neededHeight: Float) {
            if (y + neededHeight > PAGE_HEIGHT - MARGIN - 16f) {
                drawPageFooter(canvas, pageNumber)
                pdf.finishPage(currentPage)
                pageNumber++
                currentPage = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
                canvas = currentPage.canvas
                y = MARGIN
            }
        }

        fun drawWrapped(text: String, paint: TextPaint, spacingAfter: Float = 4f) {
            val layout = buildStaticLayout(text, paint, CONTENT_WIDTH)
            ensureSpace(layout.height + spacingAfter)
            canvas.save()
            canvas.translate(MARGIN, y)
            layout.draw(canvas)
            canvas.restore()
            y += layout.height + spacingAfter
        }

        fun drawDivider() {
            ensureSpace(12f)
            y += 4f
            canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, linePaint)
            y += 10f
        }

        // Report Header
        drawWrapped(localized.getString(R.string.report_title), titlePaint, 6f)
        drawWrapped(
            localized.getString(R.string.report_generated_at, dateTimeFmt.format(Date(nowMillis))),
            mutedPaint,
            4f
        )

        val rate7Text = adherence.rate7dPercent?.let { "$it%" } ?: localized.getString(R.string.adherence_no_schedule)
        val rate30Text = adherence.rate30dPercent?.let { "$it%" } ?: localized.getString(R.string.adherence_no_schedule)
        val statsLine = "${localized.getString(R.string.adherence_7d_label)}: $rate7Text   |   " +
            "${localized.getString(R.string.adherence_30d_label)}: $rate30Text   |   " +
            "${localized.getString(R.string.total_doses_30d_label)}: ${adherence.totalDoses30d}"
        drawWrapped(statsLine, bodyPaint, 6f)
        drawDivider()

        // Section 1: Medication Summary
        drawWrapped(localized.getString(R.string.report_med_summary_header), sectionPaint, 6f)
        if (medications.isEmpty()) {
            drawWrapped(localized.getString(R.string.previous_doses_empty), mutedPaint, 6f)
        } else {
            medications.sortedWith(Medication::compareByName).forEach { med ->
                val profile = med.profileName.ifBlank { selfLabel }
                val remPart = if (med.remainingDoses != Medication.UNDEFINED_REMAINING) {
                    " · ${localized.getString(R.string.remaining_doses_label_format, med.remainingDoses)}"
                } else {
                    ""
                }
                val statusPart = if (med.active) "" else " [${localized.getString(R.string.inactive)}]"
                val countPart = localized.getString(R.string.history_count_format, med.doseRecord.size)
                drawWrapped("• ${med.name} ($profile)$statusPart$remPart · $countPart", bodyPaint, 4f)
            }
        }

        drawDivider()

        // Section 2: Dose History
        drawWrapped(localized.getString(R.string.report_log_header), sectionPaint, 6f)
        val allDoses = medications.flatMap { med ->
            val profile = med.profileName.ifBlank { selfLabel }
            med.doseRecord.map { dose -> Triple(med.name, profile, dose) }
        }.sortedByDescending { it.third.doseTime }

        if (allDoses.isEmpty()) {
            drawWrapped(localized.getString(R.string.previous_doses_empty), mutedPaint, 6f)
        } else {
            allDoses.forEach { (medName, profile, dose) ->
                val takenStr = dateTimeFmt.format(Date(dose.doseTime))
                val note = dose.displayNote()
                val line = if (note.isNotEmpty()) {
                    "$takenStr  |  $medName ($profile)  —  $note"
                } else {
                    "$takenStr  |  $medName ($profile)"
                }
                drawWrapped(line, bodyPaint, 3f)
            }
        }

        drawPageFooter(canvas, pageNumber)
        pdf.finishPage(currentPage)
        try {
            pdf.writeTo(outputStream)
            outputStream.flush()
        } finally {
            pdf.close()
        }
    }

    @Suppress("DEPRECATION")
    private fun buildStaticLayout(text: String, paint: TextPaint, width: Int): StaticLayout {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(2f, 1.0f)
                .setIncludePad(false)
                .build()
        } else {
            StaticLayout(text, paint, width, Layout.Alignment.ALIGN_NORMAL, 1.0f, 2f, false)
        }
    }
}
