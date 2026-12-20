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
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import com.google.android.material.textview.MaterialTextView

enum class DayStatus {
    EMPTY_PAD,
    NEUTRAL,
    ALL_TAKEN,
    PARTIAL,
    MISSED
}

data class CalendarDayCell(
    val year: Int,
    val month: Int,
    val dayOfMonth: Int,
    val status: DayStatus,
    val isSelected: Boolean,
    val isToday: Boolean
)

class CalendarDayAdapter(
    private val context: Context,
    private val onDayClick: (CalendarDayCell) -> Unit
) : RecyclerView.Adapter<CalendarDayAdapter.DayViewHolder>() {

    private var cells: List<CalendarDayCell> = emptyList()

    fun submitCells(newCells: List<CalendarDayCell>) {
        cells = newCells
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DayViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.calendar_day_cell, parent, false)
        return DayViewHolder(view)
    }

    override fun getItemCount(): Int = cells.size

    override fun onBindViewHolder(holder: DayViewHolder, position: Int) {
        val cell = cells[position]
        val dp = context.resources.displayMetrics.density

        if (cell.status == DayStatus.EMPTY_PAD) {
            holder.dayCard.visibility = View.INVISIBLE
            holder.dayCard.setOnClickListener(null)
            return
        }

        holder.dayCard.visibility = View.VISIBLE
        holder.dayNumber.text = cell.dayOfMonth.toString()

        val (bgColor, textColor) = when (cell.status) {
            DayStatus.ALL_TAKEN ->
                ContextCompat.getColor(context, R.color.status_taken_bg) to
                    ContextCompat.getColor(context, R.color.status_taken_text)
            DayStatus.PARTIAL ->
                ContextCompat.getColor(context, R.color.status_pending_bg) to
                    ContextCompat.getColor(context, R.color.status_pending_text)
            DayStatus.MISSED ->
                ContextCompat.getColor(context, R.color.status_missed_bg) to
                    ContextCompat.getColor(context, R.color.status_missed_text)
            else ->
                Color.TRANSPARENT to ContextCompat.getColor(context, R.color.text_primary)
        }

        holder.dayCard.setCardBackgroundColor(bgColor)
        holder.dayNumber.setTextColor(textColor)

        when {
            cell.isSelected -> {
                holder.dayCard.strokeWidth = (2 * dp).toInt()
                holder.dayCard.strokeColor = ContextCompat.getColor(context, R.color.purple_500)
            }
            cell.isToday -> {
                holder.dayCard.strokeWidth = (1 * dp).toInt()
                holder.dayCard.strokeColor = ContextCompat.getColor(context, R.color.purple_200)
            }
            else -> {
                holder.dayCard.strokeWidth = 0
            }
        }

        holder.dayCard.setOnClickListener { onDayClick(cell) }
    }

    class DayViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val dayCard: MaterialCardView = itemView.findViewById(R.id.day_cell_card)
        val dayNumber: MaterialTextView = itemView.findViewById(R.id.day_number_text)
    }
}
