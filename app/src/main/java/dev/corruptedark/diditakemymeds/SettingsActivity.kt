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

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.google.android.material.textview.MaterialTextView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date

class SettingsActivity : BaseLocalizedActivity() {

    private lateinit var toolbar: MaterialToolbar
    private lateinit var settingsScroll: ScrollView
    private lateinit var elderModeSwitch: SwitchMaterial
    private lateinit var privacyHideMedNameSwitch: SwitchMaterial
    private lateinit var appLockSwitch: SwitchMaterial
    private lateinit var autoBackupSwitch: SwitchMaterial
    private lateinit var autoBackupStatusLabel: MaterialTextView
    private lateinit var chooseBackupFolderButton: MaterialButton
    private lateinit var runAutoBackupNowButton: MaterialButton
    private lateinit var manageProfilesChipGroup: ChipGroup
    private lateinit var addProfileButton: MaterialButton

    private val folderPickerLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
            if (uri == null) return@registerForActivityResult
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching {
                contentResolver.takePersistableUriPermission(uri, flags)
            }
            AppPreferences.setAutoBackupTreeUri(this, uri.toString())
            AppPreferences.setAutoBackupEnabled(this, true)
            autoBackupSwitch.isChecked = true
            updateAutoBackupUi()
            Toast.makeText(this, getString(R.string.auto_backup_folder_selected), Toast.LENGTH_SHORT).show()
            runManualAutoBackup()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        toolbar = findViewById(R.id.toolbar)
        settingsScroll = findViewById(R.id.settings_scroll)
        elderModeSwitch = findViewById(R.id.elder_mode_switch)
        privacyHideMedNameSwitch = findViewById(R.id.privacy_hide_med_name_switch)
        appLockSwitch = findViewById(R.id.app_lock_switch)
        autoBackupSwitch = findViewById(R.id.auto_backup_switch)
        autoBackupStatusLabel = findViewById(R.id.auto_backup_status_label)
        chooseBackupFolderButton = findViewById(R.id.choose_backup_folder_button)
        runAutoBackupNowButton = findViewById(R.id.run_auto_backup_now_button)
        manageProfilesChipGroup = findViewById(R.id.manage_profiles_chip_group)
        addProfileButton = findViewById(R.id.add_profile_button)

        setSupportActionBar(toolbar)
        supportActionBar?.title = getString(R.string.settings)
        supportActionBar?.setDisplayShowHomeEnabled(true)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
        applyEdgeToEdgeInsets(toolbar, settingsScroll)

        elderModeSwitch.isChecked = AppPreferences.isElderMode(this)
        elderModeSwitch.setOnCheckedChangeListener { _, isChecked ->
            AppPreferences.setElderMode(this, isChecked)
        }

        privacyHideMedNameSwitch.isChecked = AppPreferences.isPrivacyHideMedName(this)
        privacyHideMedNameSwitch.setOnCheckedChangeListener { _, isChecked ->
            AppPreferences.setPrivacyHideMedName(this, isChecked)
        }

        appLockSwitch.isChecked = AppPreferences.isAppLockEnabled(this)
        appLockSwitch.setOnCheckedChangeListener { buttonView, isChecked ->
            if (isChecked && !AppLockManager.canUseAppLock(this)) {
                buttonView.isChecked = false
                Toast.makeText(this, getString(R.string.app_lock_unavailable), Toast.LENGTH_LONG).show()
                return@setOnCheckedChangeListener
            }
            AppPreferences.setAppLockEnabled(this, isChecked)
            if (isChecked) {
                AppLockManager.markUnlockedForSession()
            }
            updateWindowPrivacyFlag()
        }

        autoBackupSwitch.isChecked = AppPreferences.isAutoBackupEnabled(this)
        autoBackupSwitch.setOnCheckedChangeListener { buttonView, isChecked ->
            if (isChecked && AppPreferences.getAutoBackupTreeUri(this).isNullOrBlank()) {
                buttonView.isChecked = false
                openBackupFolderPicker()
                return@setOnCheckedChangeListener
            }
            AppPreferences.setAutoBackupEnabled(this, isChecked)
            updateAutoBackupUi()
        }

        chooseBackupFolderButton.setOnClickListener { openBackupFolderPicker() }
        runAutoBackupNowButton.setOnClickListener {
            if (AppPreferences.getAutoBackupTreeUri(this).isNullOrBlank()) {
                openBackupFolderPicker()
            } else {
                runManualAutoBackup()
            }
        }

        addProfileButton.setOnClickListener { showAddProfileDialog() }

        updateAutoBackupUi()
        refreshProfilesUi()
    }

    private fun openBackupFolderPicker() {
        AppLockManager.suppressNextBackgroundLock()
        folderPickerLauncher.launch(null)
    }

    private fun runManualAutoBackup() {
        runAutoBackupNowButton.isEnabled = false
        lifecycleScope.launch {
            val ok = AutoBackupManager.runBackupNow(applicationContext)
            runAutoBackupNowButton.isEnabled = true
            updateAutoBackupUi()
            Toast.makeText(
                this@SettingsActivity,
                getString(if (ok) R.string.back_up_successful else R.string.back_up_failed),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun updateAutoBackupUi() {
        val hasFolder = !AppPreferences.getAutoBackupTreeUri(this).isNullOrBlank()
        runAutoBackupNowButton.isEnabled = hasFolder
        val lastMillis = AppPreferences.getLastAutoBackupMillis(this)
        autoBackupStatusLabel.text = when {
            !hasFolder -> getString(R.string.auto_backup_summary_unset)
            lastMillis > 0L -> {
                val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", AppLanguageHelper.resolveSystemTargetLocale())
                getString(R.string.auto_backup_last_format, fmt.format(Date(lastMillis)))
            }
            else -> getString(R.string.auto_backup_never)
        }
    }

    private fun refreshProfilesUi() {
        lifecycleScope.launch {
            val allNames = withContext(Dispatchers.IO) {
                val combined = linkedSetOf<String>()
                combined.addAll(AppPreferences.getCustomProfiles(applicationContext))
                medicationDao(applicationContext).getAllRaw().forEach { med ->
                    val p = med.profileName.trim()
                    if (p.isNotEmpty()) combined.add(p)
                }
                combined.sorted()
            }

            manageProfilesChipGroup.removeAllViews()
            val selfChip = Chip(this@SettingsActivity).apply {
                text = getString(R.string.profile_self)
                isClickable = false
                isCloseIconVisible = false
            }
            manageProfilesChipGroup.addView(selfChip)

            allNames.forEach { name ->
                val chip = Chip(this@SettingsActivity).apply {
                    text = name
                    isCloseIconVisible = true
                    setOnCloseIconClickListener {
                        confirmDeleteProfile(name)
                    }
                }
                manageProfilesChipGroup.addView(chip)
            }
        }
    }

    private fun showAddProfileDialog() {
        val dp = resources.displayMetrics.density
        val pad = (20 * dp).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (12 * dp).toInt(), pad, 0)
        }
        val inputLayout = TextInputLayout(this).apply {
            hint = getString(R.string.add_profile_hint)
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
        }
        val input = TextInputEditText(this).apply {
            isSingleLine = true
        }
        inputLayout.addView(input)
        container.addView(inputLayout)

        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.add_profile_button))
            .setView(container)
            .setNegativeButton(getString(R.string.cancel), null)
            .setPositiveButton(getString(R.string.add)) { _, _ ->
                val name = input.text?.toString()?.trim().orEmpty()
                if (name.isNotEmpty() && name != getString(R.string.profile_self) && name != getString(R.string.profile_all)) {
                    AppPreferences.addCustomProfile(this, name)
                    refreshProfilesUi()
                }
            }
            .show()
    }

    private fun confirmDeleteProfile(profileName: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.are_you_sure))
            .setMessage(getString(R.string.delete_profile_confirm, profileName))
            .setNegativeButton(getString(R.string.cancel), null)
            .setPositiveButton(getString(R.string.confirm)) { _, _ ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        val dao = medicationDao(applicationContext)
                        val affected = dao.getAllRaw().filter { it.profileName.trim() == profileName }
                        affected.forEach { it.profileName = Medication.UNDEFINED }
                        if (affected.isNotEmpty()) {
                            dao.updateMedications(*affected.toTypedArray())
                        }
                        AppPreferences.removeCustomProfile(applicationContext, profileName)
                        AutoBackupManager.triggerIfEnabled(applicationContext)
                        WidgetRefreshHelper.notifyAllWidgets(applicationContext)
                    }
                    refreshProfilesUi()
                }
            }
            .show()
    }
}
