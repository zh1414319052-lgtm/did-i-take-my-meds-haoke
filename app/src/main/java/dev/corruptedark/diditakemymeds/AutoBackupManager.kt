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
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

object AutoBackupManager {

    private const val AUTO_BACKUP_FILENAME = "did_i_take_my_meds_auto_backup.zip"
    private const val AUTO_BACKUP_TMP_DIR = "auto_backup_tmp"
    private val backupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val backupMutex = Mutex()

    fun triggerIfEnabled(context: Context) {
        val appContext = context.applicationContext
        if (!AppPreferences.isAutoBackupEnabled(appContext)) return
        if (AppPreferences.getAutoBackupTreeUri(appContext).isNullOrBlank()) return
        backupScope.launch {
            runBackupNow(appContext)
        }
    }

    suspend fun runBackupNow(context: Context): Boolean {
        val appContext = context.applicationContext
        val treeUriString = AppPreferences.getAutoBackupTreeUri(appContext) ?: return false
        return backupMutex.withLock {
            val stagingDir = File(appContext.cacheDir, AUTO_BACKUP_TMP_DIR)
            try {
                val treeUri = Uri.parse(treeUriString)
                val treeDir = DocumentFile.fromTreeUri(appContext, treeUri) ?: return@withLock false
                if (!treeDir.canWrite()) return@withLock false

                if (stagingDir.exists()) {
                    stagingDir.deleteRecursively()
                }
                stagingDir.mkdirs()

                MedicationDB.checkpointWal(appContext)
                val dbFile = appContext.getDatabasePath(MedicationDB.DATABASE_NAME)
                if (!dbFile.exists()) return@withLock false
                dbFile.copyTo(File(stagingDir, dbFile.name), overwrite = true)

                val imageDir = File(appContext.filesDir, appContext.getString(R.string.image_path))
                if (imageDir.exists() && imageDir.isDirectory) {
                    val destImages = File(stagingDir, imageDir.name)
                    destImages.mkdirs()
                    imageDir.listFiles()?.forEach { file ->
                        if (file.isFile) {
                            file.copyTo(File(destImages, file.name), overwrite = true)
                        }
                    }
                }

                // Overwrite or create target zip cleanly inside the user-selected SAF folder.
                val existing = treeDir.findFile(AUTO_BACKUP_FILENAME)
                val targetFile = existing ?: treeDir.createFile("application/zip", AUTO_BACKUP_FILENAME)
                    ?: return@withLock false

                appContext.contentResolver.openOutputStream(targetFile.uri, "wt")?.use { out ->
                    ZipFileManager.streamFolderToZip(stagingDir, out)
                } ?: return@withLock false

                AppPreferences.setLastAutoBackupMillis(appContext, System.currentTimeMillis())
                true
            } catch (e: Exception) {
                e.printStackTrace()
                false
            } finally {
                if (stagingDir.exists()) {
                    stagingDir.deleteRecursively()
                }
            }
        }
    }
}
