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
import com.google.android.material.card.MaterialCardView
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.textview.MaterialTextView

data class MedDetailHeaderState(
    val medId: Long,
    val name: String,
    val profileName: String,
    val isAsNeeded: Boolean,
    val isIntervalMode: Boolean,
    val isCooldownActive: Boolean,
    val active: Boolean,
    val notify: Boolean,
    val scheduleSummaryText: String?,
    val nextDoseText: String?,
    val closestDoseText: String?,
    val timeSinceText: String?,
    val closestDoseAlreadyTaken: Boolean,
    val isLowSupply: Boolean,
    val remainingDoses: Int,
    val doseAmountText: String?,
    val remainingDosesText: String?,
    val takeWithFood: Boolean,
    val typeText: String?,
    val rxNumberText: String?,
    val pharmacyText: String?,
    val description: String,
    val historyCount: Int,
    val elderMode: Boolean
)

sealed class MedDetailRow {
    data class Header(val state: MedDetailHeaderState) : MedDetailRow()
    object EmptyHistory : MedDetailRow()
    data class DoseItem(val record: DoseRecord, val indexInMedication: Int) : MedDetailRow()
}

class MedDetailAdapter(
    private val context: Context,
    private val onJustTookItClick: () -> Unit,
    private val onRefillClick: () -> Unit,
    private val onLogPastDoseClick: () -> Unit,
    private val onActiveToggled: (Boolean) -> Unit,
    private val onNotifyToggled: (Boolean) -> Unit,
    private val onDoseClick: (DoseRecord) -> Unit,
    private val onDoseLongClick: (DoseRecord) -> Unit
) : ListAdapter<MedDetailRow, RecyclerView.ViewHolder>(DIFF_CALLBACK) {

    companion object {
        private const val VIEW_TYPE_HEADER = 0
        private const val VIEW_TYPE_EMPTY = 1
        private const val VIEW_TYPE_DOSE = 2

        private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<MedDetailRow>() {
            override fun areItemsTheSame(oldItem: MedDetailRow, newItem: MedDetailRow): Boolean {
                return when {
                    oldItem is MedDetailRow.Header && newItem is MedDetailRow.Header ->
                        oldItem.state.medId == newItem.state.medId
                    oldItem is MedDetailRow.EmptyHistory && newItem is MedDetailRow.EmptyHistory -> true
                    oldItem is MedDetailRow.DoseItem && newItem is MedDetailRow.DoseItem ->
                        oldItem.record.doseTime == newItem.record.doseTime
                    else -> false
                }
            }

            override fun areContentsTheSame(oldItem: MedDetailRow, newItem: MedDetailRow): Boolean {
                return oldItem == newItem
            }
        }
    }

    init {
        setHasStableIds(true)
    }

    override fun getItemViewType(position: Int): Int {
        return when (getItem(position)) {
            is MedDetailRow.Header -> VIEW_TYPE_HEADER
            is MedDetailRow.EmptyHistory -> VIEW_TYPE_EMPTY
            is MedDetailRow.DoseItem -> VIEW_TYPE_DOSE
        }
    }

    override fun getItemId(position: Int): Long {
        return when (val item = getItem(position)) {
            is MedDetailRow.Header -> -1L
            is MedDetailRow.EmptyHistory -> -2L
            is MedDetailRow.DoseItem -> item.record.doseTime
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            VIEW_TYPE_HEADER -> HeaderViewHolder(inflater.inflate(R.layout.med_detail_header, parent, false))
            VIEW_TYPE_EMPTY -> EmptyViewHolder(inflater.inflate(R.layout.med_detail_empty_history, parent, false))
            else -> DoseViewHolder(inflater.inflate(R.layout.dose_list_item, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is MedDetailRow.Header -> bindHeader(holder as HeaderViewHolder, item.state)
            is MedDetailRow.EmptyHistory -> Unit
            is MedDetailRow.DoseItem -> bindDose(holder as DoseViewHolder, item.record)
        }
    }

    private fun bindHeader(holder: HeaderViewHolder, state: MedDetailHeaderState) {
        val dp = context.resources.displayMetrics.density
        holder.nameLabel.text = state.name
        holder.nameLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (state.elderMode) 26f else 22f)
        holder.timeLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (state.elderMode) 20f else 16f)
        holder.justTookItButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (state.elderMode) 20f else 16f)
        holder.justTookItButton.minHeight = ((if (state.elderMode) 64 else 52) * dp).toInt()

        val stripeColorRes = when {
            !state.active || state.isAsNeeded -> R.color.stripe_neutral
            state.isIntervalMode -> if (state.isCooldownActive) R.color.stripe_taken else R.color.stripe_pending
            state.closestDoseAlreadyTaken -> R.color.stripe_taken
            else -> R.color.stripe_pending
        }
        holder.statusStripe.setBackgroundColor(ContextCompat.getColor(context, stripeColorRes))

        var anyBadge = false
        if (state.profileName.isNotBlank()) {
            anyBadge = true
            holder.profileBadge.visibility = View.VISIBLE
            holder.profileBadge.text = state.profileName
        } else {
            holder.profileBadge.visibility = View.GONE
        }
        if (state.isLowSupply) {
            anyBadge = true
            holder.lowSupplyBadge.visibility = View.VISIBLE
            holder.lowSupplyBadge.text = context.getString(R.string.low_supply_badge_format, state.remainingDoses)
        } else {
            holder.lowSupplyBadge.visibility = View.GONE
        }
        holder.badgesRow.visibility = if (anyBadge) View.VISIBLE else View.GONE

        if (!state.scheduleSummaryText.isNullOrBlank()) {
            holder.scheduleSummaryLabel.visibility = View.VISIBLE
            holder.scheduleSummaryLabel.text = state.scheduleSummaryText
        } else {
            holder.scheduleSummaryLabel.visibility = View.GONE
        }

        if (state.isAsNeeded) {
            holder.timeLabel.visibility = View.GONE
            holder.closestDoseLabel.visibility = View.GONE
            holder.notificationSwitch.visibility = View.GONE
        } else {
            if (!state.nextDoseText.isNullOrBlank()) {
                holder.timeLabel.visibility = View.VISIBLE
                holder.timeLabel.text = state.nextDoseText
            } else {
                holder.timeLabel.visibility = View.GONE
            }
            if (!state.closestDoseText.isNullOrBlank()) {
                holder.closestDoseLabel.visibility = View.VISIBLE
                holder.closestDoseLabel.text = state.closestDoseText
            } else {
                holder.closestDoseLabel.visibility = View.GONE
            }
            holder.notificationSwitch.visibility = View.VISIBLE
        }

        if (!state.timeSinceText.isNullOrEmpty()) {
            holder.timeSinceDoseLabel.visibility = View.VISIBLE
            holder.timeSinceDoseLabel.text = state.timeSinceText
        } else {
            holder.timeSinceDoseLabel.visibility = View.GONE
        }

        val showMutedButton = when {
            !state.active -> true
            state.isIntervalMode -> state.isCooldownActive
            !state.isAsNeeded -> state.closestDoseAlreadyTaken
            else -> false
        }
        holder.justTookItButton.text = if (!state.isAsNeeded && !state.isIntervalMode && state.closestDoseAlreadyTaken) {
            context.getString(R.string.took_this_already)
        } else {
            context.getString(R.string.i_just_took_it)
        }
        val buttonBg = if (showMutedButton) R.color.status_muted_bg else R.color.purple_700
        val buttonFg = if (showMutedButton) R.color.status_muted_text else R.color.text_on_primary
        holder.justTookItButton.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(context, buttonBg))
        holder.justTookItButton.setTextColor(ContextCompat.getColor(context, buttonFg))
        holder.justTookItButton.isEnabled = state.active
        holder.justTookItButton.setOnClickListener { btn ->
            if (BaseLocalizedActivity.areAnimationsEnabled(context)) {
                btn.animate().scaleX(0.97f).scaleY(0.97f).setDuration(80L).withEndAction {
                    btn.animate().scaleX(1f).scaleY(1f).setDuration(110L).start()
                }.start()
            }
            onJustTookItClick()
        }

        holder.refillButton.setOnClickListener { onRefillClick() }
        holder.logPastDoseButton.setOnClickListener { onLogPastDoseClick() }

        holder.activeSwitch.setOnCheckedChangeListener(null)
        holder.activeSwitch.isChecked = state.active
        holder.activeSwitch.setOnCheckedChangeListener { _, isChecked ->
            onActiveToggled(isChecked)
        }

        holder.notificationSwitch.setOnCheckedChangeListener(null)
        holder.notificationSwitch.isChecked = state.notify
        holder.notificationSwitch.setOnCheckedChangeListener { _, isChecked ->
            onNotifyToggled(isChecked)
        }

        var visibleMetaCount = 0
        fun bindOptional(view: MaterialTextView, value: String?) {
            if (!value.isNullOrBlank()) {
                view.visibility = View.VISIBLE
                view.text = value
                visibleMetaCount++
            } else {
                view.visibility = View.GONE
            }
        }

        bindOptional(holder.doseAmountLabel, state.doseAmountText)
        bindOptional(holder.remainingDosesLabel, state.remainingDosesText)
        if (state.takeWithFood) {
            holder.takeWithFoodLabel.visibility = View.VISIBLE
            visibleMetaCount++
        } else {
            holder.takeWithFoodLabel.visibility = View.GONE
        }
        if (state.elderMode) {
            holder.typeLabel.visibility = View.GONE
            holder.rxNumberLabel.visibility = View.GONE
            holder.pharmacyLabel.visibility = View.GONE
        } else {
            bindOptional(holder.typeLabel, state.typeText)
            bindOptional(holder.rxNumberLabel, state.rxNumberText)
            bindOptional(holder.pharmacyLabel, state.pharmacyText)
        }
        bindOptional(holder.detailLabel, state.description.ifBlank { null })

        holder.metadataCard.visibility = if (visibleMetaCount > 0) View.VISIBLE else View.GONE

        holder.previousDosesLabel.text = context.getString(R.string.history_count_format, state.historyCount)
        holder.recordHintsLabel.visibility = if (state.historyCount > 0) View.VISIBLE else View.GONE
    }

    private fun bindDose(holder: DoseViewHolder, record: DoseRecord) {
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

        val noteText = record.displayNote()
        if (noteText.isNotEmpty()) {
            holder.doseNotePreview.visibility = View.VISIBLE
            holder.doseNotePreview.text = noteText
        } else {
            holder.doseNotePreview.visibility = View.GONE
        }

        holder.itemView.setOnClickListener { onDoseClick(record) }
        holder.itemView.setOnLongClickListener {
            onDoseLongClick(record)
            true
        }
    }

    class HeaderViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val statusStripe: View = itemView.findViewById(R.id.detail_status_stripe)
        val nameLabel: MaterialTextView = itemView.findViewById(R.id.name_label)
        val badgesRow: LinearLayout = itemView.findViewById(R.id.detail_badges_row)
        val profileBadge: MaterialTextView = itemView.findViewById(R.id.detail_profile_badge)
        val lowSupplyBadge: MaterialTextView = itemView.findViewById(R.id.detail_low_supply_badge)
        val scheduleSummaryLabel: MaterialTextView = itemView.findViewById(R.id.schedule_summary_label)
        val timeLabel: MaterialTextView = itemView.findViewById(R.id.time_label)
        val closestDoseLabel: MaterialTextView = itemView.findViewById(R.id.closest_dose_label)
        val timeSinceDoseLabel: MaterialTextView = itemView.findViewById(R.id.time_since_dose_label)
        val justTookItButton: MaterialButton = itemView.findViewById(R.id.just_took_it_button)
        val refillButton: MaterialButton = itemView.findViewById(R.id.refill_button)
        val logPastDoseButton: MaterialButton = itemView.findViewById(R.id.log_past_dose_button)
        val activeSwitch: SwitchMaterial = itemView.findViewById(R.id.active_switch)
        val notificationSwitch: SwitchMaterial = itemView.findViewById(R.id.notification_switch)
        val metadataCard: MaterialCardView = itemView.findViewById(R.id.metadata_card)
        val doseAmountLabel: MaterialTextView = itemView.findViewById(R.id.dose_amount_label)
        val remainingDosesLabel: MaterialTextView = itemView.findViewById(R.id.remaining_doses_label)
        val takeWithFoodLabel: MaterialTextView = itemView.findViewById(R.id.take_with_food_label)
        val typeLabel: MaterialTextView = itemView.findViewById(R.id.type_label)
        val rxNumberLabel: MaterialTextView = itemView.findViewById(R.id.rx_number_label)
        val pharmacyLabel: MaterialTextView = itemView.findViewById(R.id.pharmacy_label)
        val detailLabel: MaterialTextView = itemView.findViewById(R.id.detail_label)
        val previousDosesLabel: MaterialTextView = itemView.findViewById(R.id.previous_doses_label)
        val recordHintsLabel: MaterialTextView = itemView.findViewById(R.id.record_hints_label)
    }

    class EmptyViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView)

    class DoseViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val doseTakenTimeLabel: MaterialTextView = itemView.findViewById(R.id.dose_taken_time_label)
        val closestTimeLabel: MaterialTextView = itemView.findViewById(R.id.closest_dose_time_label)
        val doseNotePreview: MaterialTextView = itemView.findViewById(R.id.dose_note_preview)
    }
}
