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
import android.content.res.ColorStateList
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.textview.MaterialTextView

data class MedListItemModel(
    val medication: Medication,
    val typeDisplayName: String,
    val showType: Boolean,
    val showProfileBadge: Boolean,
    val closestDoseTimeMillis: Long,
    val closestTaken: Boolean,
    val isLowSupply: Boolean,
    val remainingDoses: Int,
    val isIntervalMode: Boolean,
    val cooldownRemainingMillis: Long,
    val elderMode: Boolean
)

class MedListAdapter(
    private val context: Context,
    private val onItemClick: (Medication) -> Unit,
    private val onQuickTakeClick: ((Medication) -> Unit)? = null
) : ListAdapter<MedListItemModel, MedListAdapter.MedViewHolder>(DIFF_CALLBACK) {

    init {
        setHasStableIds(true)
    }

    companion object {
        private const val INACTIVE_VIEW_ALPHA = 0.68F
        private const val ACTIVE_VIEW_ALPHA = 1.0F

        private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<MedListItemModel>() {
            override fun areItemsTheSame(oldItem: MedListItemModel, newItem: MedListItemModel): Boolean {
                return oldItem.medication.id == newItem.medication.id
            }

            override fun areContentsTheSame(oldItem: MedListItemModel, newItem: MedListItemModel): Boolean {
                return oldItem.medication.name == newItem.medication.name &&
                    oldItem.medication.active == newItem.medication.active &&
                    oldItem.medication.profileName == newItem.medication.profileName &&
                    oldItem.medication.isAsNeeded() == newItem.medication.isAsNeeded() &&
                    oldItem.typeDisplayName == newItem.typeDisplayName &&
                    oldItem.showType == newItem.showType &&
                    oldItem.showProfileBadge == newItem.showProfileBadge &&
                    oldItem.closestDoseTimeMillis == newItem.closestDoseTimeMillis &&
                    oldItem.closestTaken == newItem.closestTaken &&
                    oldItem.isLowSupply == newItem.isLowSupply &&
                    oldItem.remainingDoses == newItem.remainingDoses &&
                    oldItem.isIntervalMode == newItem.isIntervalMode &&
                    (oldItem.cooldownRemainingMillis / 60_000L) == (newItem.cooldownRemainingMillis / 60_000L) &&
                    oldItem.elderMode == newItem.elderMode
            }
        }
    }

    override fun getItemId(position: Int): Long = getItem(position).medication.id

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MedViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.med_list_item, parent, false)
        return MedViewHolder(view)
    }

    override fun onBindViewHolder(holder: MedViewHolder, position: Int) {
        val item = getItem(position)
        val med = item.medication
        val locale = AppLanguageHelper.resolveSystemTargetLocale()
        val is24Hour = DateFormat.is24HourFormat(context)
        val timeFormat = if (is24Hour) {
            context.getString(R.string.time_24)
        } else {
            context.getString(R.string.time_12)
        }
        val dateFormat = context.getString(R.string.date_format)
        val dp = context.resources.displayMetrics.density

        holder.nameLabel.text = med.name
        holder.nameLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (item.elderMode) 23f else 18f)
        holder.timeLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (item.elderMode) 19f else 16f)
        holder.quickTakeButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (item.elderMode) 18f else 14f)
        holder.quickTakeButton.minHeight = ((if (item.elderMode) 50 else 38) * dp).toInt()

        var anyBadge = false
        if (item.showProfileBadge && med.profileName.isNotBlank()) {
            anyBadge = true
            holder.profileBadge.visibility = View.VISIBLE
            holder.profileBadge.text = med.profileName
        } else {
            holder.profileBadge.visibility = View.GONE
        }

        if (item.isLowSupply) {
            anyBadge = true
            holder.lowSupplyBadge.visibility = View.VISIBLE
            holder.lowSupplyBadge.text = context.getString(R.string.low_supply_badge_format, item.remainingDoses)
        } else {
            holder.lowSupplyBadge.visibility = View.GONE
        }
        holder.badgesRow.visibility = if (anyBadge) View.VISIBLE else View.GONE

        if (item.showType && !item.elderMode) {
            holder.typeLabel.visibility = View.VISIBLE
            holder.typeLabel.text = context.getString(R.string.type_label_format, item.typeDisplayName)
        } else {
            holder.typeLabel.visibility = View.GONE
        }

        if (med.active) {
            holder.itemView.alpha = ACTIVE_VIEW_ALPHA
            when {
                item.isIntervalMode -> {
                    if (item.cooldownRemainingMillis > 0L) {
                        val totalMinutes = ((item.cooldownRemainingMillis + 59_999L) / 60_000L).coerceAtLeast(1L)
                        val hours = totalMinutes / 60L
                        val minutes = totalMinutes % 60L
                        holder.statusStripe.setBackgroundColor(ContextCompat.getColor(context, R.color.stripe_taken))
                        holder.timeLabel.text = context.getString(R.string.interval_cooldown_format, hours, minutes)
                        holder.timeLabel.setTextColor(ContextCompat.getColor(context, R.color.cooldown_text))
                        bindStatusPill(holder.takenLabel, context.getString(R.string.quick_taken_badge), R.drawable.bg_pill_taken, R.color.status_taken_text)
                        styleQuickButton(holder.quickTakeButton, outlined = true)
                    } else {
                        holder.statusStripe.setBackgroundColor(ContextCompat.getColor(context, R.color.stripe_pending))
                        holder.timeLabel.text = context.getString(R.string.interval_ready_now)
                        holder.timeLabel.setTextColor(ContextCompat.getColor(context, R.color.purple_700))
                        bindStatusPill(holder.takenLabel, context.getString(R.string.not_taken), R.drawable.bg_pill_pending, R.color.status_pending_text)
                        styleQuickButton(holder.quickTakeButton, outlined = false)
                    }
                    holder.quickTakeButton.visibility = View.VISIBLE
                }
                med.isAsNeeded() -> {
                    holder.statusStripe.setBackgroundColor(ContextCompat.getColor(context, R.color.stripe_neutral))
                    holder.timeLabel.text = context.getString(R.string.taken_as_needed)
                    holder.timeLabel.setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                    bindStatusPill(holder.takenLabel, context.getString(R.string.taken_as_needed), R.drawable.bg_pill_muted, R.color.status_muted_text)
                    styleQuickButton(holder.quickTakeButton, outlined = false)
                    holder.quickTakeButton.visibility = View.VISIBLE
                }
                else -> {
                    holder.timeLabel.text = Medication.doseString(
                        context.getString(R.string.yesterday),
                        context.getString(R.string.today),
                        context.getString(R.string.tomorrow),
                        item.closestDoseTimeMillis,
                        dateFormat,
                        timeFormat,
                        locale
                    )
                    if (item.closestTaken) {
                        holder.statusStripe.setBackgroundColor(ContextCompat.getColor(context, R.color.stripe_taken))
                        holder.timeLabel.setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                        bindStatusPill(holder.takenLabel, context.getString(R.string.taken), R.drawable.bg_pill_taken, R.color.status_taken_text)
                        holder.quickTakeButton.visibility = View.GONE
                    } else {
                        holder.statusStripe.setBackgroundColor(ContextCompat.getColor(context, R.color.stripe_pending))
                        holder.timeLabel.setTextColor(ContextCompat.getColor(context, R.color.purple_700))
                        bindStatusPill(holder.takenLabel, context.getString(R.string.not_taken), R.drawable.bg_pill_pending, R.color.status_pending_text)
                        styleQuickButton(holder.quickTakeButton, outlined = false)
                        holder.quickTakeButton.visibility = View.VISIBLE
                    }
                }
            }
        } else {
            holder.itemView.alpha = INACTIVE_VIEW_ALPHA
            holder.statusStripe.setBackgroundColor(ContextCompat.getColor(context, R.color.stripe_neutral))
            holder.timeLabel.text = context.getString(R.string.inactive)
            holder.timeLabel.setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            bindStatusPill(holder.takenLabel, context.getString(R.string.inactive), R.drawable.bg_pill_muted, R.color.status_muted_text)
            holder.quickTakeButton.visibility = View.GONE
        }

        if (onQuickTakeClick == null) {
            holder.quickTakeButton.visibility = View.GONE
        }

        holder.itemView.setOnClickListener {
            onItemClick(med)
        }
        holder.quickTakeButton.setOnClickListener { btn ->
            if (BaseLocalizedActivity.areAnimationsEnabled(context)) {
                btn.animate().scaleX(0.95f).scaleY(0.95f).setDuration(80L).withEndAction {
                    btn.animate().scaleX(1f).scaleY(1f).setDuration(110L).start()
                }.start()
            }
            onQuickTakeClick?.invoke(med)
        }
    }

    private fun styleQuickButton(button: MaterialButton, outlined: Boolean) {
        val dp = context.resources.displayMetrics.density
        if (outlined) {
            button.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.item_background))
            button.setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            button.strokeWidth = (1.5f * dp).toInt()
            button.strokeColor = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.status_muted_stroke))
        } else {
            button.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.purple_700))
            button.setTextColor(ContextCompat.getColor(context, R.color.text_on_primary))
            button.strokeWidth = 0
        }
    }

    private fun bindStatusPill(badge: MaterialTextView, text: String, bgDrawableRes: Int, textColorRes: Int) {
        badge.visibility = View.VISIBLE
        badge.text = text
        badge.setBackgroundResource(bgDrawableRes)
        badge.setTextColor(ContextCompat.getColor(context, textColorRes))
    }

    class MedViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val statusStripe: View = itemView.findViewById(R.id.status_stripe)
        val nameLabel: MaterialTextView = itemView.findViewById(R.id.name_label)
        val badgesRow: LinearLayout = itemView.findViewById(R.id.badges_row)
        val profileBadge: MaterialTextView = itemView.findViewById(R.id.profile_badge)
        val lowSupplyBadge: MaterialTextView = itemView.findViewById(R.id.low_supply_badge)
        val typeLabel: MaterialTextView = itemView.findViewById(R.id.type_label)
        val timeLabel: MaterialTextView = itemView.findViewById(R.id.time_label)
        val takenLabel: MaterialTextView = itemView.findViewById(R.id.taken_label)
        val quickTakeButton: MaterialButton = itemView.findViewById(R.id.quick_take_button)
    }
}
