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

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object ZipFileManager {

    const val ZIP_FILE_EXTENSION = ".zip"

    private const val BUFFER_SIZE = 8192

    private fun zipRecursively(outStream: ZipOutputStream, inFile: File, parentDir: String) {
        val buffer = ByteArray(BUFFER_SIZE)

        inFile.listFiles()?.forEach { file ->
            val relativePath = if (parentDir.isEmpty()) file.name else "$parentDir/${file.name}"
            if (file.isDirectory) {
                val entry = ZipEntry("$relativePath/")
                entry.time = file.lastModified()
                outStream.putNextEntry(entry)
                outStream.closeEntry()
                zipRecursively(outStream, file, relativePath)
            } else if (!file.name.endsWith(ZIP_FILE_EXTENSION, ignoreCase = true)) {
                file.inputStream().buffered(BUFFER_SIZE).use { bufferedStream ->
                    val entry = ZipEntry(relativePath)
                    entry.time = file.lastModified()
                    entry.size = file.length()
                    outStream.putNextEntry(entry)
                    var byteCount = bufferedStream.read(buffer)
                    while (byteCount != -1) {
                        outStream.write(buffer, 0, byteCount)
                        byteCount = bufferedStream.read(buffer)
                    }
                    outStream.closeEntry()
                }
            }
        }
    }

    fun streamFolderToZip(folder: File, zipAsStream: OutputStream) {
        ZipOutputStream(zipAsStream.buffered(BUFFER_SIZE)).use { outStream ->
            zipRecursively(outStream, folder, "")
        }
    }

    fun streamZipToFolder(zipAsStream: InputStream, folder: File) {
        if (!folder.exists()) {
            folder.mkdirs()
        }
        val canonicalDestDir = folder.canonicalFile
        val canonicalDestPrefix = canonicalDestDir.path + File.separator
        val buffer = ByteArray(BUFFER_SIZE)

        ZipInputStream(zipAsStream.buffered(BUFFER_SIZE)).use { inStream ->
            var entry: ZipEntry? = inStream.nextEntry
            while (entry != null) {
                // Legacy upstream backups wrote leading "/" on top-level entries (e.g. "/medications").
                val sanitizedName = entry.name
                    .replace('\\', '/')
                    .trimStart('/')

                if (sanitizedName.isNotEmpty()) {
                    val targetFile = File(canonicalDestDir, sanitizedName).canonicalFile
                    val isInsideTarget =
                        targetFile.path == canonicalDestDir.path ||
                            targetFile.path.startsWith(canonicalDestPrefix)
                    if (!isInsideTarget) {
                        throw SecurityException("Zip entry outside destination directory: ${entry.name}")
                    }

                    if (entry.isDirectory) {
                        if (!targetFile.exists()) {
                            targetFile.mkdirs()
                        }
                    } else {
                        targetFile.parentFile?.let { parent ->
                            if (!parent.exists()) {
                                parent.mkdirs()
                            }
                        }
                        targetFile.outputStream().buffered(BUFFER_SIZE).use { out ->
                            var byteCount = inStream.read(buffer)
                            while (byteCount != -1) {
                                out.write(buffer, 0, byteCount)
                                byteCount = inStream.read(buffer)
                            }
                        }
                    }
                }

                inStream.closeEntry()
                entry = inStream.nextEntry
            }
        }
    }
}
