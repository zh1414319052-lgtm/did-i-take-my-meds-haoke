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

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import dev.corruptedark.diditakemymeds.databinding.SimpleSingleMedWidgetConfigureBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SimpleSingleMedWidgetConfigureActivity : BaseLocalizedActivity() {

    private lateinit var toolbar: MaterialToolbar
    private lateinit var medListView: RecyclerView
    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private lateinit var binding: SimpleSingleMedWidgetConfigureBinding

    public override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)

        binding = SimpleSingleMedWidgetConfigureBinding.inflate(layoutInflater)
        setContentView(binding.root)

        toolbar = binding.toolbar
        setSupportActionBar(toolbar)
        supportActionBar?.title = getString(R.string.choose_a_medication)

        medListView = binding.medListView
        medListView.layoutManager = LinearLayoutManager(this)
        applyEdgeToEdgeInsets(toolbar, medListView)

        val extras = intent.extras
        if (extras != null) {
            appWidgetId = extras.getInt(
                AppWidgetManager.EXTRA_APPWIDGET_ID,
                AppWidgetManager.INVALID_APPWIDGET_ID
            )
        }
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        val adapter = MedListAdapter(this, onItemClick = { selectedMed ->
            saveMedIdPref(this, appWidgetId, selectedMed.id)
            val appWidgetManager = AppWidgetManager.getInstance(this)
            updateAppWidget(this, appWidgetManager, appWidgetId)

            val resultValue = Intent().apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            }
            setResult(RESULT_OK, resultValue)
            finish()
        })
        medListView.adapter = adapter

        lifecycleScope.launch {
            val models = withContext(Dispatchers.IO) {
                val meds = medicationDao(this@SimpleSingleMedWidgetConfigureActivity).getAllRaw()
                val types = medicationTypeDao(this@SimpleSingleMedWidgetConfigureActivity)
                    .getAllRaw()
                    .associateBy { it.id }
                val now = System.currentTimeMillis()
                meds.forEach { it.updateStartsToFuture(now) }
                meds.sortWith(Medication::compareByName)
                meds.map { med ->
                    val typeObj = types[med.typeId]
                    val isDefaultType = med.typeId == Medication.DEFAULT_ID || typeObj == null
                    val typeName = if (isDefaultType) {
                        getString(R.string.undefined)
                    } else {
                        typeObj!!.name
                    }
                    val isInterval = med.isIntervalFromLastDose()
                    MedListItemModel(
                        medication = med,
                        typeDisplayName = typeName,
                        showType = !isDefaultType && typeName.isNotBlank(),
                        showProfileBadge = med.profileName.isNotBlank(),
                        closestDoseTimeMillis = if (med.isAsNeeded() || isInterval) -1L else med.calculateClosestDose(now).timeInMillis,
                        closestTaken = !med.isAsNeeded() && med.closestDoseAlreadyTaken(now),
                        isLowSupply = med.isLowSupply(),
                        remainingDoses = med.remainingDoses,
                        isIntervalMode = isInterval,
                        cooldownRemainingMillis = if (isInterval) med.remainingCooldownMillis(now) else 0L,
                        elderMode = AppPreferences.isElderMode(this@SimpleSingleMedWidgetConfigureActivity)
                    )
                }
            }
            adapter.submitList(models)
        }
    }
}

private const val PREFS_NAME = "dev.corruptedark.diditakemymeds.SimpleSingleMedWidget"
private const val PREF_PREFIX_KEY = "appwidget_"

internal fun saveMedIdPref(context: Context, appWidgetId: Int, medId: Long) {
    val prefs = context.getSharedPreferences(PREFS_NAME, 0).edit()
    prefs.putLong(PREF_PREFIX_KEY + appWidgetId + context.applicationContext.getString(R.string.med_id_key), medId)
    prefs.apply()
}

internal fun loadMedIdPref(context: Context, appWidgetId: Int): Long {
    val prefs = context.getSharedPreferences(PREFS_NAME, 0)
    return prefs.getLong(
        PREF_PREFIX_KEY + appWidgetId + context.applicationContext.getString(R.string.med_id_key),
        Medication.INVALID_MED_ID
    )
}

internal fun deleteMedIdPref(context: Context, appWidgetId: Int) {
    val prefs = context.getSharedPreferences(PREFS_NAME, 0).edit()
    prefs.remove(PREF_PREFIX_KEY + appWidgetId + context.applicationContext.getString(R.string.med_id_key))
    prefs.apply()
}
