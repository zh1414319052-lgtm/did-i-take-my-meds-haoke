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

class MedTypeListAdapter(
    private val context: Context,
    private val medicationTypes: List<MedicationType>
) : BaseAdapter(), Filterable {

    private var filteredTypes: List<MedicationType> = medicationTypes

    fun displayNameFor(type: MedicationType): String {
        return if (type.id == Medication.DEFAULT_ID) {
            context.getString(R.string.undefined)
        } else {
            type.name
        }
    }

    override fun getCount(): Int = filteredTypes.size

    override fun getItem(position: Int): MedicationType = filteredTypes[position]

    override fun getItemId(position: Int): Long = filteredTypes[position].id

    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        val view = convertView
            ?: LayoutInflater.from(context).inflate(R.layout.med_type_list_item, parent, false)
        val nameLabel = view.findViewById<MaterialTextView>(R.id.type_name_label)
        nameLabel.text = displayNameFor(getItem(position))
        return view
    }

    override fun getFilter(): Filter {
        return object : Filter() {
            override fun performFiltering(constraint: CharSequence?): FilterResults {
                val query = constraint?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                val results = FilterResults()
                results.values = if (query.isEmpty()) {
                    medicationTypes
                } else {
                    medicationTypes.filter { type ->
                        query in displayNameFor(type).lowercase(Locale.ROOT)
                    }
                }
                return results
            }

            override fun publishResults(constraint: CharSequence?, results: FilterResults?) {
                @Suppress("UNCHECKED_CAST")
                filteredTypes = (results?.values as? List<MedicationType>) ?: medicationTypes
                notifyDataSetChanged()
            }
        }
    }
}
