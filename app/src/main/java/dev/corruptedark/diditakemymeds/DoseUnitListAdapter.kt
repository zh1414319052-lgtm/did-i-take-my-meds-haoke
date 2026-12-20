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
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Filter
import android.widget.Filterable
import com.google.android.material.textview.MaterialTextView
import java.util.Locale

class DoseUnitListAdapter(
    private val context: Context,
    private val doseUnits: List<DoseUnit>
) : BaseAdapter(), Filterable {

    private var filteredUnits: List<DoseUnit> = doseUnits

    fun displayUnitFor(doseUnit: DoseUnit): String {
        return if (doseUnit.id == Medication.DEFAULT_ID) {
            context.getString(R.string.undefined)
        } else {
            doseUnit.unit
        }
    }

    override fun getCount(): Int = filteredUnits.size

    override fun getItem(position: Int): DoseUnit = filteredUnits[position]

    override fun getItemId(position: Int): Long = filteredUnits[position].id

    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        val view = convertView
            ?: LayoutInflater.from(context).inflate(R.layout.dose_unit_list_item, parent, false)
        val unitNameLabel = view.findViewById<MaterialTextView>(R.id.unit_name_label)
        unitNameLabel.text = displayUnitFor(getItem(position))
        return view
    }

    override fun getFilter(): Filter {
        return object : Filter() {
            override fun performFiltering(constraint: CharSequence?): FilterResults {
                val query = constraint?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                val results = FilterResults()
                results.values = if (query.isEmpty()) {
                    doseUnits
                } else {
                    doseUnits.filter { doseUnit ->
                        query in displayUnitFor(doseUnit).lowercase(Locale.ROOT)
                    }
                }
                return results
            }

            override fun publishResults(constraint: CharSequence?, results: FilterResults?) {
                @Suppress("UNCHECKED_CAST")
                filteredUnits = (results?.values as? List<DoseUnit>) ?: doseUnits
                notifyDataSetChanged()
            }
        }
    }
}
