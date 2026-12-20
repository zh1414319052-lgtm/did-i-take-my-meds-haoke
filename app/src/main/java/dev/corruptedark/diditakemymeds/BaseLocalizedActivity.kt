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
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import com.google.android.material.button.MaterialButton
import com.google.android.material.textview.MaterialTextView

/**
 * Shared base activity providing:
 * 1. Strict system primary-language localization (zh* -> Simplified Chinese, else -> English)
 *    with automatic recreation when the primary system language changes.
 * 2. Clean Android 11–16 edge-to-edge WindowInsets helpers with DayNight system bar polarity.
 * 3. Optional Biometric / PIN app lock with secure-window protection.
 */
abstract class BaseLocalizedActivity : AppCompatActivity() {

    private var appliedLanguageTag: String? = null
    private var lockOverlayView: View? = null
    private var authPromptInFlight = false

    companion object {
        fun areAnimationsEnabled(context: Context): Boolean {
            val scale = runCatching {
                Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            }.getOrDefault(1f)
            return scale > 0f
        }
    }

    override fun attachBaseContext(newBase: Context) {
        AppLanguageHelper.applyDefaultLocale()
        super.attachBaseContext(AppLanguageHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        appliedLanguageTag = AppLanguageHelper.resolveSystemTargetLanguageTag()
        AppLanguageHelper.applyDefaultLocale()
        val isNight = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        enableEdgeToEdge(
            statusBarStyle = if (isNight) {
                SystemBarStyle.dark(Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            },
            navigationBarStyle = if (isNight) {
                SystemBarStyle.dark(Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            }
        )
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !isNight
        controller.isAppearanceLightNavigationBars = !isNight
    }

    override fun onStart() {
        super.onStart()
        AppLockManager.onActivityStarted()
    }

    override fun onStop() {
        super.onStop()
        AppLockManager.onActivityStopped()
    }

    override fun onResume() {
        super.onResume()
        val currentTag = AppLanguageHelper.resolveSystemTargetLanguageTag()
        if (appliedLanguageTag != null && appliedLanguageTag != currentTag) {
            appliedLanguageTag = currentTag
            AppLanguageHelper.applyDefaultLocale()
            recreate()
            return
        }
        updateWindowPrivacyFlag()
        enforceAppLockIfNeeded()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val currentTag = AppLanguageHelper.resolveSystemTargetLanguageTag()
        if (appliedLanguageTag != null && appliedLanguageTag != currentTag) {
            appliedLanguageTag = currentTag
            AppLanguageHelper.applyDefaultLocale()
            recreate()
        }
    }

    protected fun updateWindowPrivacyFlag() {
        if (AppPreferences.isAppLockEnabled(this)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    private fun enforceAppLockIfNeeded() {
        if (AppLockManager.needsUnlock(this)) {
            showLockOverlay()
            if (!authPromptInFlight) {
                triggerAppLockPrompt()
            }
        } else {
            hideLockOverlay()
        }
    }

    private fun triggerAppLockPrompt() {
        authPromptInFlight = true
        AppLockManager.promptUnlock(
            activity = this,
            onUnlocked = {
                authPromptInFlight = false
                hideLockOverlay()
            },
            onCancelled = {
                authPromptInFlight = false
            }
        )
    }

    private fun showLockOverlay() {
        if (lockOverlayView != null) return
        val contentRoot = findViewById<ViewGroup>(android.R.id.content) ?: return
        val dp = resources.displayMetrics.density

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(ContextCompat.getColor(this@BaseLocalizedActivity, R.color.background))
            isClickable = true
            isFocusable = true
            val pad = (32 * dp).toInt()
            setPadding(pad, pad, pad, pad)
        }

        val title = MaterialTextView(this).apply {
            text = getString(R.string.app_lock_prompt_title)
            setTextColor(ContextCompat.getColor(this@BaseLocalizedActivity, R.color.text_primary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            gravity = Gravity.CENTER
            paint.isFakeBoldText = true
        }

        val subtitle = MaterialTextView(this).apply {
            text = getString(R.string.app_lock_prompt_subtitle)
            setTextColor(ContextCompat.getColor(this@BaseLocalizedActivity, R.color.text_secondary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (10 * dp).toInt()
                bottomMargin = (24 * dp).toInt()
            }
        }

        val unlockButton = MaterialButton(this).apply {
            text = getString(R.string.app_lock_retry)
            minHeight = (50 * dp).toInt()
            setOnClickListener {
                if (!authPromptInFlight) {
                    triggerAppLockPrompt()
                }
            }
        }

        container.addView(title)
        container.addView(subtitle)
        container.addView(unlockButton)

        contentRoot.addView(
            container,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        lockOverlayView = container
    }

    private fun hideLockOverlay() {
        val overlay = lockOverlayView ?: return
        (overlay.parent as? ViewGroup)?.removeView(overlay)
        lockOverlayView = null
    }

    protected fun applyEdgeToEdgeInsets(
        toolbarView: View,
        scrollOrListView: View? = null,
        floatingActionView: View? = null
    ) {
        val toolbarInitialTop = toolbarView.paddingTop
        val toolbarInitialLeft = toolbarView.paddingLeft
        val toolbarInitialRight = toolbarView.paddingRight

        val scrollInitialBottom = scrollOrListView?.paddingBottom ?: 0
        val scrollInitialLeft = scrollOrListView?.paddingLeft ?: 0
        val scrollInitialRight = scrollOrListView?.paddingRight ?: 0

        val fabInitialBottomMargin =
            (floatingActionView?.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin ?: 0
        val fabInitialRightMargin =
            (floatingActionView?.layoutParams as? ViewGroup.MarginLayoutParams)?.rightMargin ?: 0

        ViewCompat.setOnApplyWindowInsetsListener(window.decorView.rootView) { _, insets ->
            val systemBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val imeInsets = insets.getInsets(WindowInsetsCompat.Type.ime())
            val bottomInset = maxOf(systemBars.bottom, imeInsets.bottom)

            toolbarView.updatePadding(
                top = toolbarInitialTop + systemBars.top,
                left = toolbarInitialLeft + systemBars.left,
                right = toolbarInitialRight + systemBars.right
            )

            scrollOrListView?.updatePadding(
                left = scrollInitialLeft + systemBars.left,
                right = scrollInitialRight + systemBars.right,
                bottom = scrollInitialBottom + bottomInset
            )

            floatingActionView?.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                bottomMargin = fabInitialBottomMargin + systemBars.bottom
                rightMargin = fabInitialRightMargin + systemBars.right
            }

            insets
        }
    }
}
