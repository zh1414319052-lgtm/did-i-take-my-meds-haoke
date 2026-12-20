/*
 * Did I Take My Meds? is a FOSS app to keep track of medications
 * GPL-3.0-or-later
 */

package dev.corruptedark.diditakemymeds

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

/**
 * Manages quiet foreground and manual Haoke signed version update checks.
 * Enforces single-flight execution, 1-minute foreground debounce, bounded retries (1m, 5m),
 * synchronous presentation-boundary acknowledgement, 24h Later snooze, per-version Ignore,
 * lifecycle safety (never interrupts non-resumed screens), and external-browser version-page open.
 */
object HaokeUpdateManager {

    const val SOFTWARE_ID = "0f31822f9a05d427"
    const val KEY_ID = "haoke-updates-000ef7a45a5a58d5"
    const val PUBLIC_KEY_BASE64 = "+8cSV1C+t+6GipgPi3a2zjZ4T3W/Z+tZDKzzO4tQXOY="

    private const val PREFS_NAME = "haoke_client_updates_v1"
    private const val CONNECT_TIMEOUT_MS = 12_000
    private const val READ_TIMEOUT_MS = 12_000
    private const val DEBOUNCE_MILLIS = 60_000L
    private const val SNOOZE_MILLIS = 24L * 60L * 60L * 1000L
    private val RETRY_DELAYS_MS = longArrayOf(60_000L, 300_000L)

    @Volatile
    private var inFlightJob: Job? = null
    @Volatile
    private var retryJob: Job? = null
    private var foregroundRetriesUsed = 0
    private var activeDialogRef: WeakReference<AlertDialog>? = null

    fun channelName(): String {
        return if (BuildConfig.APPLICATION_ID.endsWith(".qa")) "qa" else "stable"
    }

    fun feedUrl(): String {
        return "https://www.haoke.org/api/client-updates/v1/${BuildConfig.APPLICATION_ID}/${channelName()}"
    }

    fun cancelForegroundWork() {
        retryJob?.cancel()
        retryJob = null
        activeDialogRef?.get()?.let { dialog ->
            if (dialog.isShowing) runCatching { dialog.dismiss() }
        }
        activeDialogRef = null
    }

    fun checkQuietlyInForeground(activity: AppCompatActivity) {
        if (isDialogShowing() || inFlightJob?.isActive == true) return
        val appContext = activity.applicationContext
        val certSha = readInstalledCertSha256(appContext) ?: return
        val scopeKey = buildScopeKey(BuildConfig.APPLICATION_ID, channelName(), certSha)
        val now = System.currentTimeMillis()
        val lastAuto = getPrefs(appContext).getLong("${scopeKey}_last_auto", 0L)
        if (now - lastAuto in 0 until DEBOUNCE_MILLIS) return

        val weakAct = WeakReference(activity)
        inFlightJob = activity.lifecycleScope.launch {
            getPrefs(appContext).edit().putLong("${scopeKey}_last_auto", System.currentTimeMillis()).apply()
            val outcome = fetchAndVerify(appContext, certSha, scopeKey)
            val act = weakAct.get() ?: return@launch
            if (!isSafeToPresent(act)) return@launch

            when (outcome) {
                is FetchOutcome.Verified -> {
                    foregroundRetriesUsed = 0
                    when (val res = outcome.result) {
                        is UpdateVerifyResult.UpdateAvailable -> {
                            saveCheckpoint(appContext, scopeKey, res.checkpoint)
                            if (shouldPromptAutomatically(appContext, scopeKey, res.offer.versionCode)) {
                                presentOfferDialog(act, scopeKey, res.offer)
                            }
                        }
                        is UpdateVerifyResult.UpToDate -> {
                            saveCheckpoint(appContext, scopeKey, res.checkpoint)
                        }
                        is UpdateVerifyResult.Incompatible -> {
                            saveCheckpoint(appContext, scopeKey, res.checkpoint)
                        }
                        is UpdateVerifyResult.Rejected -> {
                            // Never retry invalid/tampered payloads quietly.
                        }
                    }
                }
                is FetchOutcome.NetworkFailed -> {
                    scheduleBoundedRetry(weakAct)
                }
            }
        }
    }

    fun checkManually(activity: AppCompatActivity, onFinished: (() -> Unit)? = null) {
        if (inFlightJob?.isActive == true) {
            onFinished?.invoke()
            return
        }
        val appContext = activity.applicationContext
        val certSha = readInstalledCertSha256(appContext)
        if (certSha == null) {
            Toast.makeText(activity, activity.getString(R.string.update_check_failed), Toast.LENGTH_SHORT).show()
            onFinished?.invoke()
            return
        }
        val scopeKey = buildScopeKey(BuildConfig.APPLICATION_ID, channelName(), certSha)
        val weakAct = WeakReference(activity)

        inFlightJob = activity.lifecycleScope.launch {
            val outcome = fetchAndVerify(appContext, certSha, scopeKey)
            onFinished?.invoke()
            val act = weakAct.get() ?: return@launch
            if (!isSafeToPresent(act)) return@launch

            when (outcome) {
                is FetchOutcome.Verified -> {
                    when (val res = outcome.result) {
                        is UpdateVerifyResult.UpdateAvailable -> {
                            saveCheckpoint(appContext, scopeKey, res.checkpoint)
                            presentOfferDialog(act, scopeKey, res.offer)
                        }
                        is UpdateVerifyResult.UpToDate -> {
                            saveCheckpoint(appContext, scopeKey, res.checkpoint)
                            Toast.makeText(act, act.getString(R.string.update_up_to_date), Toast.LENGTH_SHORT).show()
                        }
                        is UpdateVerifyResult.Incompatible -> {
                            saveCheckpoint(appContext, scopeKey, res.checkpoint)
                            Toast.makeText(act, act.getString(R.string.update_up_to_date), Toast.LENGTH_SHORT).show()
                        }
                        is UpdateVerifyResult.Rejected -> {
                            Toast.makeText(act, act.getString(R.string.update_check_failed), Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                is FetchOutcome.NetworkFailed -> {
                    Toast.makeText(act, act.getString(R.string.update_check_failed), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun isSafeToPresent(activity: AppCompatActivity): Boolean {
        return !activity.isFinishing &&
            !activity.isDestroyed &&
            activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
    }

    private fun isDialogShowing(): Boolean {
        return activeDialogRef?.get()?.isShowing == true
    }

    private fun scheduleBoundedRetry(weakAct: WeakReference<AppCompatActivity>) {
        if (foregroundRetriesUsed >= RETRY_DELAYS_MS.size) return
        val act = weakAct.get() ?: return
        if (!isSafeToPresent(act)) return
        val delayMs = RETRY_DELAYS_MS[foregroundRetriesUsed]
        foregroundRetriesUsed++
        retryJob?.cancel()
        retryJob = act.lifecycleScope.launch {
            delay(delayMs)
            val liveAct = weakAct.get()
            if (liveAct != null && isSafeToPresent(liveAct)) {
                checkQuietlyInForeground(liveAct)
            }
        }
    }

    private fun shouldPromptAutomatically(context: Context, scopeKey: String, versionCode: Int): Boolean {
        val prefs = getPrefs(context)
        val ignoredVersion = prefs.getInt("${scopeKey}_ignored", -1)
        if (ignoredVersion == versionCode) return false
        val snoozedVersion = prefs.getInt("${scopeKey}_snoozed_ver", -1)
        val snoozedUntil = prefs.getLong("${scopeKey}_snoozed_until", 0L)
        if (snoozedVersion == versionCode) {
            return System.currentTimeMillis() >= snoozedUntil
        }
        val ackedVersion = prefs.getInt("${scopeKey}_acked", -1)
        return ackedVersion < versionCode
    }

    private fun presentOfferDialog(
        activity: AppCompatActivity,
        scopeKey: String,
        offer: HaokeReleaseOffer
    ) {
        if (isDialogShowing() || !isSafeToPresent(activity)) return
        val appContext = activity.applicationContext
        // Persist acknowledgement at the synchronous presentation boundary (fail closed if storage fails).
        val persisted = runCatching {
            getPrefs(appContext).edit()
                .putInt("${scopeKey}_acked", offer.versionCode)
                .commit()
        }.getOrDefault(false)
        if (!persisted || !isSafeToPresent(activity)) return

        val notes = if (AppLanguageHelper.isTargetChinese()) {
            offer.releaseNotesZh
        } else {
            offer.releaseNotesEn
        }
        val message = buildString {
            append(activity.getString(R.string.update_dialog_version_line, offer.versionName))
            if (notes.isNotBlank()) {
                append("\n\n")
                append(notes)
            }
        }

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.update_available_title))
            .setMessage(message)
            .setPositiveButton(activity.getString(R.string.update_open_download_page)) { _, _ ->
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(offer.releasePageUrl))
                if (runCatching { activity.startActivity(intent) }.isFailure) {
                    Toast.makeText(activity, activity.getString(R.string.no_browser_found), Toast.LENGTH_SHORT).show()
                }
            }
            .setNeutralButton(activity.getString(R.string.update_later)) { _, _ ->
                getPrefs(appContext).edit()
                    .putInt("${scopeKey}_snoozed_ver", offer.versionCode)
                    .putLong("${scopeKey}_snoozed_until", System.currentTimeMillis() + SNOOZE_MILLIS)
                    .apply()
            }
            .setNegativeButton(activity.getString(R.string.update_ignore_version)) { _, _ ->
                getPrefs(appContext).edit()
                    .putInt("${scopeKey}_ignored", offer.versionCode)
                    .apply()
            }
            .setOnDismissListener {
                activeDialogRef = null
            }
            .show()
        activeDialogRef = WeakReference(dialog)
    }

    private sealed class FetchOutcome {
        data class Verified(val result: UpdateVerifyResult) : FetchOutcome()
        object NetworkFailed : FetchOutcome()
    }

    private suspend fun fetchAndVerify(
        appContext: Context,
        certSha: String,
        scopeKey: String
    ): FetchOutcome = withContext(Dispatchers.IO) {
        val bytes = fetchRawEnvelopeBytes(feedUrl()) ?: return@withContext FetchOutcome.NetworkFailed
        val config = UpdateClientConfig(
            softwareId = SOFTWARE_ID,
            applicationId = BuildConfig.APPLICATION_ID,
            channel = channelName(),
            installedVersionCode = BuildConfig.VERSION_CODE,
            installedCertSha256 = certSha,
            deviceSdkInt = Build.VERSION.SDK_INT,
            deviceAbis = Build.SUPPORTED_ABIS?.toList().orEmpty(),
            pinnedPublicKeys = mapOf(KEY_ID to PUBLIC_KEY_BASE64)
        )
        val checkpoint = loadCheckpoint(appContext, scopeKey)
        val result = HaokeUpdateVerifier.verifyEnvelope(bytes, config, checkpoint)
        FetchOutcome.Verified(result)
    }

    private fun fetchRawEnvelopeBytes(urlString: String): ByteArray? {
        if (!urlString.startsWith("https://")) return null
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                useCaches = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(4096)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > HaokeUpdateVerifier.MAX_ENVELOPE_BYTES) return null
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    @Suppress("DEPRECATION")
    private fun readInstalledCertSha256(context: Context): String? {
        return runCatching {
            val pm = context.packageManager
            val certBytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                val signingInfo = info.signingInfo
                val sigs = if (signingInfo?.hasMultipleSigners() == true) {
                    signingInfo.apkContentsSigners
                } else {
                    signingInfo?.signingCertificateHistory
                }
                sigs?.firstOrNull()?.toByteArray()
            } else {
                val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
                info.signatures?.firstOrNull()?.toByteArray()
            }
            certBytes?.let { bytes ->
                val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
                digest.joinToString("") { b -> String.format(Locale.ROOT, "%02x", b.toInt() and 0xFF) }
            }
        }.getOrNull()
    }

    private fun buildScopeKey(appId: String, channel: String, certSha: String): String {
        return "${appId}_${channel}_${certSha.take(12)}"
    }

    private fun getPrefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private fun loadCheckpoint(context: Context, scopeKey: String): UpdateCheckpoint? {
        val prefs = getPrefs(context)
        val rev = prefs.getLong("${scopeKey}_rev", -1L)
        val hash = prefs.getString("${scopeKey}_hash", null)
        return if (rev >= 0L && !hash.isNullOrBlank()) UpdateCheckpoint(rev, hash) else null
    }

    private fun saveCheckpoint(context: Context, scopeKey: String, cp: UpdateCheckpoint) {
        getPrefs(context).edit()
            .putLong("${scopeKey}_rev", cp.revision)
            .putString("${scopeKey}_hash", cp.payloadSha256)
            .apply()
    }
}
