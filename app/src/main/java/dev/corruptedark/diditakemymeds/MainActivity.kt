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

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatTextView
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textview.MaterialTextView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

class MainActivity : BaseLocalizedActivity() {

    private lateinit var mainRoot: CoordinatorLayout
    private lateinit var toolbar: MaterialToolbar
    private lateinit var medListView: RecyclerView
    private lateinit var listEmptyLabel: AppCompatTextView
    private lateinit var addMedButton: FloatingActionButton
    private lateinit var permissionBanner: MaterialCardView
    private lateinit var permissionBannerText: MaterialTextView
    private lateinit var permissionBannerButton: MaterialButton
    private lateinit var tabTodayButton: MaterialTextView
    private lateinit var tabAllButton: MaterialTextView
    private lateinit var profileScrollView: HorizontalScrollView
    private lateinit var profileChipGroup: ChipGroup
    private lateinit var todayProgressCard: MaterialCardView
    private lateinit var todayProgressText: MaterialTextView
    private lateinit var todayProgressPercent: MaterialTextView
    private lateinit var todayProgressSegments: LinearLayout
    private lateinit var todayProgressBar: LinearProgressIndicator

    private lateinit var medicationListAdapter: MedListAdapter
    private var sortType: String = TIME_SORT
    private var homeTab: Int = AppPreferences.HOME_TAB_TODAY
    private var selectedProfile: String = AppPreferences.PROFILE_ALL
    private var currentMedications: List<Medication> = emptyList()
    private var currentTypes: Map<Long, MedicationType> = emptyMap()
    private var lastRenderedProfiles: List<String> = emptyList()

    private var observedLiveData: LiveData<MutableList<Medication>>? = null
    private val dbObserver = Observer<MutableList<Medication>> { medicationList ->
        lifecycleScope.launch {
            refreshFromList(medicationList)
        }
    }

    private var refreshJob: Job? = null
    private var ioOperationJob: Job? = null
    private lateinit var imageDir: File
    private lateinit var tempDir: File

    companion object {
        private const val TIME_SORT = "time"
        private const val NAME_SORT = "name"
        private const val TYPE_SORT = "type"
        private const val MAXIMUM_DELAY = 60_000L
        private const val MINIMUM_DELAY = 1_000L
        private const val MIME_TYPES = "*/*"
        private const val ZIP_MIME_TYPE = "application/zip"
    }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
            updatePermissionBanner()
        }

    private val restoreResultStarter =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val restoreUri: Uri? = result.data?.data
            if (result.resultCode == Activity.RESULT_OK && restoreUri != null) {
                performRestore(restoreUri)
            }
        }

    private val backUpResultStarter =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val backupUri: Uri? = result.data?.data
            if (result.resultCode == Activity.RESULT_OK && backupUri != null) {
                performBackup(backupUri)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AlarmIntentManager.ensureNotificationChannels(this)
        setContentView(R.layout.activity_main)

        tempDir = File(filesDir, getString(R.string.temp_dir))
        imageDir = File(filesDir, getString(R.string.image_path))
        if (!imageDir.exists()) {
            imageDir.mkdirs()
        }

        val sharedPref = getPreferences(Context.MODE_PRIVATE)
        sortType = sharedPref.getString(getString(R.string.sort_key), TIME_SORT) ?: TIME_SORT
        homeTab = AppPreferences.getHomeTab(this)
        selectedProfile = AppPreferences.getSelectedProfile(this)

        mainRoot = findViewById(R.id.main_root)
        toolbar = findViewById(R.id.toolbar)
        medListView = findViewById(R.id.med_list_view)
        listEmptyLabel = findViewById(R.id.list_empty_label)
        addMedButton = findViewById(R.id.add_med_button)
        permissionBanner = findViewById(R.id.permission_banner)
        permissionBannerText = findViewById(R.id.permission_banner_text)
        permissionBannerButton = findViewById(R.id.permission_banner_button)
        tabTodayButton = findViewById(R.id.tab_today_button)
        tabAllButton = findViewById(R.id.tab_all_button)
        profileScrollView = findViewById(R.id.profile_scroll_view)
        profileChipGroup = findViewById(R.id.profile_chip_group)
        todayProgressCard = findViewById(R.id.today_progress_card)
        todayProgressText = findViewById(R.id.today_progress_text)
        todayProgressPercent = findViewById(R.id.today_progress_percent)
        todayProgressSegments = findViewById(R.id.today_progress_segments)
        todayProgressBar = findViewById(R.id.today_progress_bar)

        setSupportActionBar(toolbar)
        supportActionBar?.title = getString(R.string.app_name)

        renderSegmentedTabs()
        tabTodayButton.setOnClickListener { selectHomeTab(AppPreferences.HOME_TAB_TODAY) }
        tabAllButton.setOnClickListener { selectHomeTab(AppPreferences.HOME_TAB_ALL) }

        medicationListAdapter = MedListAdapter(
            context = this,
            onItemClick = { medication -> openMedDetailActivity(medication.id, false) },
            onQuickTakeClick = { medication -> handleQuickTake(medication) }
        )
        medListView.layoutManager = LinearLayoutManager(this)
        medListView.adapter = medicationListAdapter
        medListView.itemAnimator = null

        applyEdgeToEdgeInsets(toolbar, medListView, addMedButton)

        addMedButton.setOnClickListener {
            startActivity(Intent(this, AddMedActivity::class.java))
        }

        attachDatabaseObserver()
        syncAlarmsOnVersionUpgradeAndHandleDeepLink(savedInstanceState == null)
    }

    private fun selectHomeTab(nextTab: Int) {
        if (nextTab == homeTab) return
        homeTab = nextTab
        AppPreferences.setHomeTab(this, homeTab)
        renderSegmentedTabs()
        lifecycleScope.launch {
            submitSortedModels(currentMedications, currentTypes)
        }
    }

    private fun renderSegmentedTabs() {
        val isToday = homeTab == AppPreferences.HOME_TAB_TODAY
        if (isToday) {
            tabTodayButton.setBackgroundResource(R.drawable.bg_segmented_active)
            tabTodayButton.setTextColor(ContextCompat.getColor(this, R.color.text_on_primary))
            tabAllButton.background = null
            tabAllButton.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
        } else {
            tabAllButton.setBackgroundResource(R.drawable.bg_segmented_active)
            tabAllButton.setTextColor(ContextCompat.getColor(this, R.color.text_on_primary))
            tabTodayButton.background = null
            tabTodayButton.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
        }
    }

    private fun attachDatabaseObserver() {
        observedLiveData?.removeObserver(dbObserver)
        val liveData = medicationDao(applicationContext).getAll()
        observedLiveData = liveData
        liveData.observe(this, dbObserver)
    }

    private fun syncAlarmsOnVersionUpgradeAndHandleDeepLink(isFreshLaunch: Boolean) {
        lifecycleScope.launch {
            val sharedPref = getPreferences(Context.MODE_PRIVATE)
            val lastVersion = sharedPref.getInt(getString(R.string.last_version_used_key), 0)
            if (BuildConfig.VERSION_CODE > lastVersion) {
                withContext(Dispatchers.IO) {
                    AlarmIntentManager.rescheduleAllAlarms(applicationContext)
                }
                sharedPref.edit()
                    .putInt(getString(R.string.last_version_used_key), BuildConfig.VERSION_CODE)
                    .apply()
            }

            if (isFreshLaunch) {
                handleLaunchDeepLink(intent)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        lifecycleScope.launch {
            handleLaunchDeepLink(intent)
        }
    }

    private suspend fun handleLaunchDeepLink(launchIntent: Intent?) {
        val targetIntent = launchIntent ?: return
        val medIdKey = getString(R.string.med_id_key)
        val takeMedKey = getString(R.string.take_med_key)
        val medId = targetIntent.getLongExtra(medIdKey, Medication.INVALID_MED_ID)
        if (medId == Medication.INVALID_MED_ID) return
        val takeMed = targetIntent.getBooleanExtra(takeMedKey, false)

        targetIntent.removeExtra(medIdKey)
        targetIntent.removeExtra(takeMedKey)

        val exists = withContext(Dispatchers.IO) {
            medicationDao(applicationContext).medicationExists(medId)
        }
        if (exists) {
            openMedDetailActivity(medId, takeMed)
        }
    }

    private fun openMedDetailActivity(medId: Long, takeMed: Boolean) {
        val detailIntent = Intent(this, MedDetailActivity::class.java).apply {
            putExtra(getString(R.string.med_id_key), medId)
            putExtra(getString(R.string.take_med_key), takeMed)
        }
        startActivity(detailIntent)
    }

    override fun onResume() {
        super.onResume()
        AlarmIntentManager.ensureNotificationChannels(this)
        selectedProfile = AppPreferences.getSelectedProfile(this)
        applyElderTypographyToChrome()
        updateProfileChips(forceRebuild = true)
        updatePermissionBanner()
        lifecycleScope.launch {
            if (currentMedications.isNotEmpty() || currentTypes.isNotEmpty()) {
                submitSortedModels(currentMedications, currentTypes)
            }
        }
        startRefresherLoop()
        HaokeUpdateManager.checkQuietlyInForeground(this)
    }

    override fun onPause() {
        refreshJob?.cancel()
        refreshJob = null
        HaokeUpdateManager.cancelForegroundWork()
        super.onPause()
    }

    private fun applyElderTypographyToChrome() {
        val elder = AppPreferences.isElderMode(this)
        val tabTextSp = if (elder) 18f else 15f
        tabTodayButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, tabTextSp)
        tabAllButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, tabTextSp)
        todayProgressText.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (elder) 18f else 15f)
        todayProgressPercent.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (elder) 19f else 16f)
    }

    private fun updateProfileChips(forceRebuild: Boolean = false) {
        val allNames = linkedSetOf<String>()
        allNames.addAll(AppPreferences.getCustomProfiles(this))
        currentMedications.forEach { med ->
            val p = med.profileName.trim()
            if (p.isNotEmpty()) allNames.add(p)
        }
        val sortedProfiles = allNames.sorted()

        if (sortedProfiles.isEmpty()) {
            profileScrollView.visibility = View.GONE
            if (selectedProfile != AppPreferences.PROFILE_ALL) {
                selectedProfile = AppPreferences.PROFILE_ALL
                AppPreferences.setSelectedProfile(this, selectedProfile)
            }
            lastRenderedProfiles = emptyList()
            return
        }

        if (selectedProfile != AppPreferences.PROFILE_ALL &&
            selectedProfile != AppPreferences.PROFILE_SELF &&
            selectedProfile !in sortedProfiles
        ) {
            selectedProfile = AppPreferences.PROFILE_ALL
            AppPreferences.setSelectedProfile(this, selectedProfile)
        }

        profileScrollView.visibility = View.VISIBLE
        if (!forceRebuild && sortedProfiles == lastRenderedProfiles && profileChipGroup.childCount > 0) {
            return
        }
        lastRenderedProfiles = sortedProfiles

        profileChipGroup.setOnCheckedStateChangeListener(null)
        profileChipGroup.removeAllViews()

        val entries = mutableListOf<Pair<String, String>>()
        entries.add(AppPreferences.PROFILE_ALL to getString(R.string.profile_all))
        entries.add(AppPreferences.PROFILE_SELF to getString(R.string.profile_self))
        sortedProfiles.forEach { name -> entries.add(name to name) }

        val dp = resources.displayMetrics.density
        var checkedChipId = View.NO_ID
        entries.forEach { (key, label) ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                text = label
                tag = key
                isCheckable = true
                isClickable = true
                isCheckedIconVisible = false
                chipBackgroundColor = ContextCompat.getColorStateList(this@MainActivity, R.color.chip_bg_selector)
                setTextColor(ContextCompat.getColorStateList(this@MainActivity, R.color.chip_text_selector))
                chipStrokeColor = ContextCompat.getColorStateList(this@MainActivity, R.color.chip_stroke_selector)
                chipStrokeWidth = 1.5f * dp
                chipCornerRadius = 20f * dp
                chipMinHeight = 34f * dp
                paint.isFakeBoldText = true
            }
            if (key == selectedProfile) {
                checkedChipId = chip.id
            }
            profileChipGroup.addView(chip)
        }

        if (checkedChipId != View.NO_ID) {
            profileChipGroup.check(checkedChipId)
        }

        profileChipGroup.setOnCheckedStateChangeListener { group, checkedIds ->
            val id = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            val chip = group.findViewById<Chip>(id) ?: return@setOnCheckedStateChangeListener
            val key = chip.tag as? String ?: AppPreferences.PROFILE_ALL
            if (key != selectedProfile) {
                selectedProfile = key
                AppPreferences.setSelectedProfile(this, selectedProfile)
                lifecycleScope.launch {
                    submitSortedModels(currentMedications, currentTypes)
                }
            }
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)
        updateSortIcon(menu.findItem(R.id.sortType))
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        updateSortIcon(menu.findItem(R.id.sortType))
        return super.onPrepareOptionsMenu(menu)
    }

    private fun updateSortIcon(item: MenuItem?) {
        item ?: return
        val iconRes = when (sortType) {
            NAME_SORT -> R.drawable.ic_sort_by_alpha
            TYPE_SORT -> R.drawable.ic_sort_by_type
            else -> R.drawable.ic_sort_by_time
        }
        item.icon = AppCompatResources.getDrawable(this, iconRes)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.stats_calendar -> {
                startActivity(Intent(this, StatsAndCalendarActivity::class.java))
                true
            }
            R.id.settings -> {
                startActivity(Intent(this, SettingsActivity::class.java))
                true
            }
            R.id.info -> {
                startActivity(Intent(this, AboutActivity::class.java))
                true
            }
            R.id.sortType -> {
                cycleSortOrder(item)
                true
            }
            R.id.reschedule_reminders -> {
                lifecycleScope.launch {
                    val count = withContext(Dispatchers.IO) {
                        AlarmIntentManager.rescheduleAllAlarms(applicationContext)
                    }
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.reminders_rescheduled, count),
                        Toast.LENGTH_SHORT
                    ).show()
                    updatePermissionBanner()
                }
                true
            }
            R.id.back_up_database -> {
                backUpDatabase()
                true
            }
            R.id.restore_database -> {
                restoreDatabase()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun cycleSortOrder(item: MenuItem) {
        val nextSort = when (sortType) {
            TIME_SORT -> NAME_SORT
            NAME_SORT -> TYPE_SORT
            else -> TIME_SORT
        }
        sortType = nextSort
        getPreferences(Context.MODE_PRIVATE).edit()
            .putString(getString(R.string.sort_key), sortType)
            .apply()
        updateSortIcon(item)

        val toastRes = when (sortType) {
            NAME_SORT -> R.string.sort_by_name_toast
            TYPE_SORT -> R.string.sort_by_type_toast
            else -> R.string.sort_by_time_toast
        }
        Toast.makeText(this, getString(toastRes), Toast.LENGTH_SHORT).show()

        lifecycleScope.launch {
            submitSortedModels(currentMedications, currentTypes)
        }
    }

    private fun handleQuickTake(medication: Medication) {
        if (!medication.active) return
        val now = System.currentTimeMillis()
        medication.updateStartsToFuture(now)

        when {
            medication.requirePhotoProof -> {
                openMedDetailActivity(medication.id, takeMed = true)
            }
            !medication.hasDoseRemaining() -> {
                Toast.makeText(this, getString(R.string.no_remaining_doses_message), Toast.LENGTH_LONG).show()
            }
            medication.isIntervalFromLastDose() && medication.isCooldownActive(now) -> {
                val remMillis = medication.remainingCooldownMillis(now)
                val totalMin = ((remMillis + 59_999L) / 60_000L).coerceAtLeast(1L)
                val hours = totalMin / 60L
                val minutes = totalMin % 60L
                MaterialAlertDialogBuilder(this)
                    .setTitle(getString(R.string.interval_cooldown_warning_title))
                    .setMessage(getString(R.string.interval_cooldown_warning_message, hours, minutes))
                    .setNegativeButton(getString(R.string.cancel), null)
                    .setPositiveButton(getString(R.string.confirm)) { _, _ ->
                        executeQuickTake(medication.id)
                    }
                    .show()
            }
            !medication.isAsNeeded() && !medication.isIntervalFromLastDose() && medication.closestDoseAlreadyTaken(now) -> {
                Toast.makeText(this, getString(R.string.already_took_dose), Toast.LENGTH_SHORT).show()
            }
            else -> {
                executeQuickTake(medication.id)
            }
        }
    }

    private fun executeQuickTake(medId: Long) {
        lifecycleScope.launch {
            val undoState = withContext(Dispatchers.IO) {
                val dao = medicationDao(applicationContext)
                val latest = dao.get(medId) ?: return@withContext null
                if (!latest.active || !latest.hasDoseRemaining()) return@withContext null
                val now = System.currentTimeMillis()
                latest.updateStartsToFuture(now)
                val previousRemaining = latest.remainingDoses
                val newDose = if (latest.isAsNeeded() || latest.isIntervalFromLastDose()) {
                    DoseRecord(now)
                } else {
                    DoseRecord(now, latest.calculateClosestDose(now).timeInMillis)
                }
                latest.addNewTakenDose(newDose)
                dao.updateMedications(latest)
                NotificationManagerCompat.from(applicationContext).cancel(latest.id.toInt())
                AlarmIntentManager.cancelRepeatAlarm(applicationContext, latest.id)
                if (latest.isIntervalFromLastDose()) {
                    AlarmIntentManager.syncMedicationAlarm(applicationContext, latest)
                }
                AutoBackupManager.triggerIfEnabled(applicationContext)
                WidgetRefreshHelper.notifyAllWidgets(applicationContext)
                Triple(latest.id, newDose, previousRemaining)
            } ?: return@launch

            val (savedMedId, savedDose, prevRemaining) = undoState
            Snackbar.make(mainRoot, getString(R.string.dose_recorded), Snackbar.LENGTH_LONG)
                .setAnchorView(addMedButton)
                .setAction(getString(R.string.undo)) {
                    undoQuickTake(savedMedId, savedDose, prevRemaining)
                }
                .show()
        }
    }

    private fun undoQuickTake(medId: Long, dose: DoseRecord, previousRemaining: Int) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                val dao = medicationDao(applicationContext)
                val latest = dao.get(medId) ?: return@withContext
                latest.doseRecord.remove(dose)
                latest.remainingDoses = previousRemaining
                dao.updateMedications(latest)
                AlarmIntentManager.syncMedicationAlarm(applicationContext, latest)
                AutoBackupManager.triggerIfEnabled(applicationContext)
                WidgetRefreshHelper.notifyAllWidgets(applicationContext)
            }
            Toast.makeText(this@MainActivity, getString(R.string.dose_undone), Toast.LENGTH_SHORT).show()
        }
    }

    private suspend fun refreshFromList(localMedications: List<Medication>) {
        val typesMap = withContext(Dispatchers.IO) {
            medicationTypeDao(applicationContext).getAllRaw().associateBy { it.id }
        }
        currentMedications = localMedications
        currentTypes = typesMap
        updateProfileChips()
        submitSortedModels(localMedications, typesMap)
        updatePermissionBanner()
    }

    private fun renderProgressSegments(taken: Int, total: Int) {
        val percent = if (total > 0) ((taken * 100.0) / total).roundToInt().coerceIn(0, 100) else 0
        todayProgressPercent.text = "$percent%"

        if (total in 1..10) {
            todayProgressBar.visibility = View.GONE
            todayProgressSegments.visibility = View.VISIBLE
            todayProgressSegments.removeAllViews()
            val gapPx = (5 * resources.displayMetrics.density).toInt()
            for (i in 0 until total) {
                val seg = View(this).apply {
                    setBackgroundResource(
                        if (i < taken) R.drawable.bg_progress_block_filled
                        else R.drawable.bg_progress_block_empty
                    )
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                        if (i > 0) marginStart = gapPx
                    }
                }
                todayProgressSegments.addView(seg)
            }
        } else {
            todayProgressSegments.visibility = View.GONE
            todayProgressBar.visibility = View.VISIBLE
            todayProgressBar.max = total.coerceAtLeast(1)
            todayProgressBar.progress = taken
        }
    }

    private suspend fun submitSortedModels(
        localMedications: List<Medication>,
        typesMap: Map<Long, MedicationType>
    ) {
        val elderMode = AppPreferences.isElderMode(this)
        val activeTab = homeTab
        val activeProfile = selectedProfile

        val computed = withContext(Dispatchers.Default) {
            val now = System.currentTimeMillis()
            val prepared = localMedications.map { med ->
                med.updateStartsToFuture(now)
                med
            }

            val profileFiltered = when (activeProfile) {
                AppPreferences.PROFILE_ALL -> prepared
                AppPreferences.PROFILE_SELF -> prepared.filter { it.profileName.isBlank() }
                else -> prepared.filter { it.profileName.trim() == activeProfile }
            }

            val visibleList = if (activeTab == AppPreferences.HOME_TAB_TODAY) {
                profileFiltered.filter { it.isRelevantForToday(now) }.toMutableList()
            } else {
                profileFiltered.toMutableList()
            }

            val baseComparator = Comparator<Medication> { a, b ->
                when (sortType) {
                    NAME_SORT -> Medication.compareByName(a, b)
                    TYPE_SORT -> Medication.compareByType(a, b)
                    else -> Medication.compareByTime(a, b)
                }
            }

            if (activeTab == AppPreferences.HOME_TAB_TODAY) {
                visibleList.sortWith { a, b ->
                    val aDone = a.closestDoseAlreadyTaken(now)
                    val bDone = b.closestDoseAlreadyTaken(now)
                    if (aDone != bDone) {
                        if (aDone) 1 else -1
                    } else {
                        baseComparator.compare(a, b)
                    }
                }
            } else {
                visibleList.sortWith(baseComparator)
            }

            val totalToday = if (activeTab == AppPreferences.HOME_TAB_TODAY) visibleList.size else 0
            val takenToday = if (activeTab == AppPreferences.HOME_TAB_TODAY) {
                visibleList.count { it.closestDoseAlreadyTaken(now) }
            } else {
                0
            }

            val models = visibleList.map { med ->
                val typeObj = typesMap[med.typeId]
                val isDefaultType = med.typeId == Medication.DEFAULT_ID || typeObj == null
                val typeName = if (isDefaultType) {
                    getString(R.string.undefined)
                } else {
                    typeObj!!.name
                }
                val isInterval = med.isIntervalFromLastDose()
                val closestMillis = if (med.isAsNeeded() || isInterval) {
                    -1L
                } else {
                    med.calculateClosestDose(now).timeInMillis
                }
                MedListItemModel(
                    medication = med,
                    typeDisplayName = typeName,
                    showType = !isDefaultType && typeName.isNotBlank(),
                    showProfileBadge = activeProfile == AppPreferences.PROFILE_ALL && med.profileName.isNotBlank(),
                    closestDoseTimeMillis = closestMillis,
                    closestTaken = !med.isAsNeeded() && med.closestDoseAlreadyTaken(now),
                    isLowSupply = med.isLowSupply(),
                    remainingDoses = med.remainingDoses,
                    isIntervalMode = isInterval,
                    cooldownRemainingMillis = if (isInterval) med.remainingCooldownMillis(now) else 0L,
                    elderMode = elderMode
                )
            }

            Triple(models, takenToday, totalToday)
        }

        val (models, takenToday, totalToday) = computed
        medicationListAdapter.submitList(models)

        if (activeTab == AppPreferences.HOME_TAB_TODAY && totalToday > 0) {
            todayProgressCard.visibility = View.VISIBLE
            todayProgressText.text = if (takenToday >= totalToday) {
                getString(R.string.today_all_done)
            } else {
                getString(R.string.today_progress_format, takenToday, totalToday)
            }
            renderProgressSegments(takenToday, totalToday)
        } else {
            todayProgressCard.visibility = View.GONE
        }

        if (models.isEmpty()) {
            listEmptyLabel.visibility = View.VISIBLE
            listEmptyLabel.text = if (activeTab == AppPreferences.HOME_TAB_TODAY && localMedications.isNotEmpty()) {
                getString(R.string.today_empty_hint)
            } else {
                getString(R.string.add_medications)
            }
        } else {
            listEmptyLabel.visibility = View.GONE
        }
    }

    private fun updatePermissionBanner() {
        val hasScheduledReminders = currentMedications.any {
            it.active && it.notify && !it.isAsNeeded()
        }
        if (!hasScheduledReminders) {
            permissionBanner.visibility = View.GONE
            return
        }

        val needsPostNotif = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        val notifChannelDisabled = !NotificationManagerCompat.from(this).areNotificationsEnabled()
        val needsExactAlarm = !AlarmIntentManager.canScheduleExactAlarms(this)

        when {
            needsPostNotif || notifChannelDisabled -> {
                permissionBanner.visibility = View.VISIBLE
                permissionBannerText.text = getString(R.string.permission_banner_notifications)
                permissionBannerButton.setOnClickListener {
                    if (needsPostNotif && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        openAppNotificationSettings()
                    }
                }
            }
            needsExactAlarm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                permissionBanner.visibility = View.VISIBLE
                permissionBannerText.text = getString(R.string.permission_banner_exact_alarm)
                permissionBannerButton.setOnClickListener {
                    AppLockManager.suppressNextBackgroundLock()
                    val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                        data = Uri.parse("package:$packageName")
                    }
                    runCatching { startActivity(intent) }
                }
            }
            else -> {
                permissionBanner.visibility = View.GONE
            }
        }
    }

    private fun openAppNotificationSettings() {
        AppLockManager.suppressNextBackgroundLock()
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$packageName")
            }
        }
        runCatching { startActivity(intent) }
    }

    private fun restoreDatabase() {
        AppLockManager.suppressNextBackgroundLock()
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = MIME_TYPES
        }
        restoreResultStarter.launch(intent)
    }

    private fun backUpDatabase() {
        AppLockManager.suppressNextBackgroundLock()
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = ZIP_MIME_TYPE
            putExtra(
                Intent.EXTRA_TITLE,
                MedicationDB.DATABASE_NAME + ZipFileManager.ZIP_FILE_EXTENSION
            )
        }
        backUpResultStarter.launch(intent)
    }

    private fun performBackup(backupUri: Uri) {
        if (ioOperationJob?.isActive == true) return
        ioOperationJob = lifecycleScope.launch {
            refreshJob?.cancel()
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    MedicationDB.checkpointWal(applicationContext)
                    MedicationDB.wipeInstance()

                    if (tempDir.exists()) {
                        tempDir.deleteRecursively()
                    }
                    tempDir.mkdirs()

                    val databaseFile = getDatabasePath(MedicationDB.DATABASE_NAME)
                    if (!databaseFile.exists()) {
                        throw IllegalStateException("Database file missing")
                    }
                    databaseFile.copyTo(File(tempDir, databaseFile.name), overwrite = true)

                    if (imageDir.exists() && imageDir.isDirectory) {
                        val destImages = File(tempDir, imageDir.name)
                        destImages.mkdirs()
                        imageDir.listFiles()?.forEach { file ->
                            if (file.isFile) {
                                file.copyTo(File(destImages, file.name), overwrite = true)
                            }
                        }
                    }

                    contentResolver.openOutputStream(backupUri)?.use { outputStream ->
                        ZipFileManager.streamFolderToZip(tempDir, outputStream)
                    } ?: throw IllegalStateException("Unable to open backup destination")
                }.also {
                    tempDir.deleteRecursively()
                }
            }

            attachDatabaseObserver()
            startRefresherLoop()

            val messageRes = if (result.isSuccess) {
                R.string.back_up_successful
            } else {
                result.exceptionOrNull()?.printStackTrace()
                R.string.back_up_failed
            }
            Toast.makeText(this@MainActivity, getString(messageRes), Toast.LENGTH_SHORT).show()
        }
    }

    private fun performRestore(restoreUri: Uri) {
        if (ioOperationJob?.isActive == true) return
        ioOperationJob = lifecycleScope.launch {
            refreshJob?.cancel()
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val targetDbFile = applicationContext.getDatabasePath(MedicationDB.DATABASE_NAME)
                    targetDbFile.parentFile?.mkdirs()

                    if (MedicationDB.isSqliteUri(applicationContext, restoreUri)) {
                        if (!MedicationDB.databaseFileIsValid(applicationContext, restoreUri)) {
                            throw IllegalArgumentException("Invalid SQLite backup file")
                        }
                        MedicationDB.wipeInstance()
                        MedicationDB.deleteDatabaseSidecars(targetDbFile)
                        contentResolver.openInputStream(restoreUri)?.use { inputStream ->
                            targetDbFile.outputStream().use { outputStream ->
                                inputStream.copyTo(outputStream)
                            }
                        } ?: throw IllegalStateException("Unable to open backup stream")
                    } else {
                        if (tempDir.exists()) {
                            tempDir.deleteRecursively()
                        }
                        tempDir.mkdirs()

                        contentResolver.openInputStream(restoreUri)?.use { inputStream ->
                            ZipFileManager.streamZipToFolder(inputStream, tempDir)
                        } ?: throw IllegalStateException("Unable to open backup zip")

                        val databaseFile = findFileByName(tempDir, MedicationDB.DATABASE_NAME)
                            ?: throw IllegalArgumentException("Backup archive missing database file")

                        if (!MedicationDB.databaseFileIsValid(applicationContext, databaseFile)) {
                            throw IllegalArgumentException("Database inside backup archive is invalid")
                        }

                        MedicationDB.wipeInstance()
                        MedicationDB.deleteDatabaseSidecars(targetDbFile)
                        databaseFile.inputStream().use { inputStream ->
                            targetDbFile.outputStream().use { outputStream ->
                                inputStream.copyTo(outputStream)
                            }
                        }

                        val tempImageFolder = findDirectoryByName(tempDir, imageDir.name)
                        if (imageDir.exists()) {
                            imageDir.listFiles()?.forEach { it.deleteRecursively() }
                        } else {
                            imageDir.mkdirs()
                        }
                        if (tempImageFolder != null && tempImageFolder.exists()) {
                            tempImageFolder.copyRecursively(imageDir, overwrite = true)
                        }
                    }

                    AlarmIntentManager.rescheduleAllAlarms(applicationContext)
                    WidgetRefreshHelper.notifyAllWidgets(applicationContext)
                }.also {
                    if (tempDir.exists()) {
                        tempDir.deleteRecursively()
                    }
                }
            }

            attachDatabaseObserver()
            startRefresherLoop()

            val messageRes = if (result.isSuccess) {
                R.string.database_restored_with_reminders
            } else {
                result.exceptionOrNull()?.printStackTrace()
                R.string.database_is_invalid
            }
            Toast.makeText(this@MainActivity, getString(messageRes), Toast.LENGTH_SHORT).show()
        }
    }

    private fun findFileByName(root: File, name: String): File? {
        val direct = File(root, name)
        if (direct.exists() && direct.isFile) return direct
        return root.walkTopDown().firstOrNull { it.isFile && it.name == name }
    }

    private fun findDirectoryByName(root: File, name: String): File? {
        val direct = File(root, name)
        if (direct.exists() && direct.isDirectory) return direct
        return root.walkTopDown().firstOrNull { it.isDirectory && it.name == name }
    }

    private fun startRefresherLoop() {
        refreshJob?.cancel()
        refreshJob = lifecycleScope.launch {
            while (isActive) {
                val delayDuration = withContext(Dispatchers.Default) {
                    val activeScheduled = currentMedications.filter { it.active && !it.isAsNeeded() }
                    if (activeScheduled.isEmpty()) {
                        MAXIMUM_DELAY
                    } else {
                        val now = System.currentTimeMillis()
                        val hasActiveCooldown = activeScheduled.any { it.isIntervalFromLastDose() && it.isCooldownActive(now) }
                        if (hasActiveCooldown) {
                            MAXIMUM_DELAY
                        } else {
                            val soonest = activeScheduled.minOfOrNull { it.closestDoseTransitionTime(now) }
                                ?: (now + MAXIMUM_DELAY)
                            (soonest - now).coerceIn(MINIMUM_DELAY, MAXIMUM_DELAY)
                        }
                    }
                }
                delay(delayDuration)
                if (currentMedications.isNotEmpty()) {
                    submitSortedModels(currentMedications, currentTypes)
                }
            }
        }
    }
}
