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

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

object AppLockManager {

    private const val LOCK_TIMEOUT_MS = 30_000L

    private var startedActivityCount = 0
    private var unlockedForSession = false
    private var lastBackgroundElapsedMs = 0L
    private var suppressNextLock = false

    fun canUseAppLock(context: Context): Boolean {
        val biometricManager = BiometricManager.from(context)
        val authenticators = allowedAuthenticators()
        if (biometricManager.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS) {
            return true
        }
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            keyguard?.isDeviceSecure == true
        } else {
            keyguard?.isKeyguardSecure == true
        }
    }

    fun onActivityStarted() {
        startedActivityCount++
    }

    fun onActivityStopped() {
        startedActivityCount = (startedActivityCount - 1).coerceAtLeast(0)
        if (startedActivityCount == 0) {
            if (suppressNextLock) {
                suppressNextLock = false
            } else {
                lastBackgroundElapsedMs = SystemClock.elapsedRealtime()
            }
        }
    }

    fun suppressNextBackgroundLock() {
        suppressNextLock = true
    }

    fun markUnlockedForSession() {
        unlockedForSession = true
        lastBackgroundElapsedMs = 0L
    }

    fun needsUnlock(context: Context): Boolean {
        if (!AppPreferences.isAppLockEnabled(context)) return false
        if (!canUseAppLock(context)) {
            unlockedForSession = true
            return false
        }
        if (!unlockedForSession) return true
        if (lastBackgroundElapsedMs > 0L) {
            val elapsed = SystemClock.elapsedRealtime() - lastBackgroundElapsedMs
            if (elapsed >= LOCK_TIMEOUT_MS) {
                unlockedForSession = false
                return true
            }
            lastBackgroundElapsedMs = 0L
        }
        return false
    }

    fun promptUnlock(
        activity: FragmentActivity,
        onUnlocked: () -> Unit,
        onCancelled: () -> Unit
    ) {
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    markUnlockedForSession()
                    onUnlocked()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onCancelled()
                }

                override fun onAuthenticationFailed() {
                    // System UI keeps prompting until user succeeds or cancels.
                }
            }
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(activity.getString(R.string.app_lock_prompt_title))
            .setSubtitle(activity.getString(R.string.app_lock_prompt_subtitle))
            .setAllowedAuthenticators(allowedAuthenticators())
            .build()

        runCatching {
            prompt.authenticate(promptInfo)
        }.onFailure {
            onCancelled()
        }
    }

    private fun allowedAuthenticators(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        }
    }
}
