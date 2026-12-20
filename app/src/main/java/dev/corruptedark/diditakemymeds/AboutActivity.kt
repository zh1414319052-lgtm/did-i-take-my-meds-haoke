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
import android.widget.ScrollView
import android.widget.Toast
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textview.MaterialTextView

class AboutActivity : BaseLocalizedActivity() {

    private lateinit var toolbar: MaterialToolbar
    private lateinit var aboutScroll: ScrollView
    private lateinit var aboutVersionBadge: MaterialTextView
    private lateinit var checkUpdateButton: MaterialButton
    private lateinit var haokeToolsButton: MaterialButton
    private lateinit var haokeSourceButton: MaterialButton
    private lateinit var githubButton: MaterialButton
    private lateinit var supportButton: MaterialButton
    private lateinit var appDescriptionView: MaterialTextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_about)

        toolbar = findViewById(R.id.toolbar)
        aboutScroll = findViewById(R.id.about_scroll)
        aboutVersionBadge = findViewById(R.id.about_version_badge)
        checkUpdateButton = findViewById(R.id.check_haoke_update_button)
        haokeToolsButton = findViewById(R.id.haoke_tools_button)
        haokeSourceButton = findViewById(R.id.view_haoke_source_button)
        githubButton = findViewById(R.id.view_github_button)
        supportButton = findViewById(R.id.support_button)
        appDescriptionView = findViewById(R.id.app_description_view)

        setSupportActionBar(toolbar)
        supportActionBar?.title = getString(R.string.about)
        supportActionBar?.setDisplayShowHomeEnabled(true)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
        applyEdgeToEdgeInsets(toolbar, aboutScroll)

        aboutVersionBadge.text = "v${BuildConfig.VERSION_NAME}"

        checkUpdateButton.setOnClickListener {
            checkUpdateButton.isEnabled = false
            checkUpdateButton.text = getString(R.string.checking_haoke_updates)
            HaokeUpdateManager.checkManually(this) {
                checkUpdateButton.isEnabled = true
                checkUpdateButton.text = getString(R.string.check_haoke_updates)
            }
        }

        haokeToolsButton.setOnClickListener {
            openExternalUrl(getString(R.string.haoke_url))
        }

        haokeSourceButton.setOnClickListener {
            openExternalUrl(getString(R.string.haoke_source_github_url))
        }

        githubButton.setOnClickListener {
            openExternalUrl(getString(R.string.github_link))
        }

        supportButton.setOnClickListener {
            if (BuildConfig.BUILD_TYPE == getString(R.string.play_release)) {
                MaterialAlertDialogBuilder(this)
                    .setTitle(getString(R.string.sorry))
                    .setMessage(getString(R.string.cannot_donate_explanation))
                    .setNeutralButton(getString(R.string.okay)) { dialog, _ ->
                        dialog.dismiss()
                    }
                    .show()
            } else {
                openExternalUrl(getString(R.string.liberapay_link))
            }
        }

        appDescriptionView.text = getString(R.string.app_description, BuildConfig.VERSION_NAME)
    }

    private fun openExternalUrl(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        val opened = runCatching { startActivity(intent) }.isSuccess
        if (!opened) {
            Toast.makeText(this, getString(R.string.no_browser_found), Toast.LENGTH_SHORT).show()
        }
    }
}
