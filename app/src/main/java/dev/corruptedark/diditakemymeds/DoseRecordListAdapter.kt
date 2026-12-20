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
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import com.google.android.material.textview.MaterialTextView

class DoseRecordListAdapter(
    private val context: Context,
    private val doseRecordList: MutableList<DoseRecord>
) : BaseAdapter() {

    private class ViewHolder(
        val doseTakenTimeLabel: MaterialTextView,
        val closestTimeLabel: MaterialTextView
    )

    override fun getCount(): Int = doseRecordList.size

    override fun getItem(position: Int): DoseRecord = doseRecordList[position]

    override fun getItemId(position: Int): Long = doseRecordList[position].doseTime

    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        val view: View
        val holder: ViewHolder
        if (convertView == null) {
            view = LayoutInflater.from(context).inflate(R.layout.dose_list_item, parent, false)
            holder = ViewHolder(
                view.findViewById(R.id.dose_taken_time_label),
                view.findViewById(R.id.closest_dose_time_label)
            )
            view.tag = holder
        } else {
            view = convertView
            holder = view.tag as ViewHolder
        }

        val record = doseRecordList[position]
        val yesterdayString = context.getString(R.string.yesterday)
        val todayString = context.getString(R.string.today)
        val tomorrowString = context.getString(R.string.tomorrow)
        val dateFormat = context.getString(R.string.date_format)
        val timeFormat = if (DateFormat.is24HourFormat(context)) {
            context.getString(R.string.time_24)
        } else {
            context.getString(R.string.time_12)
        }
        val locale = AppLanguageHelper.resolveSystemTargetLocale()

        val doseTimeString = Medication.doseString(
            yesterdayString,
            todayString,
            tomorrowString,
            record.doseTime,
            dateFormat,
            timeFormat,
            locale
        )
        holder.doseTakenTimeLabel.text = context.getString(R.string.time_taken, doseTimeString)

        if (record.isAsNeeded()) {
            holder.closestTimeLabel.visibility = View.GONE
        } else {
            holder.closestTimeLabel.visibility = View.VISIBLE
            holder.closestTimeLabel.text = context.getString(
                R.string.closest_dose_label,
                Medication.doseString(
                    yesterdayString,
                    todayString,
                    tomorrowString,
                    record.closestDose,
                    dateFormat,
                    timeFormat,
                    locale
                )
            )
        }

        return view
    }
}
