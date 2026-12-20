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
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File
import java.io.InputStream
import java.util.Calendar

@TypeConverters(Converters::class)
@Database(
    entities = [Medication::class, ProofImage::class, MedicationType::class, DoseUnit::class],
    version = 10
)
abstract class MedicationDB : RoomDatabase() {
    abstract fun medicationDao(): MedicationDao
    abstract fun proofImageDao(): ProofImageDao
    abstract fun medicationTypeDao(): MedicationTypeDao
    abstract fun doseUnitDao(): DoseUnitDao

    companion object {
        const val DATABASE_NAME = "medications"
        const val TEST_DATABASE_NAME = "test_restore_validation"
        const val MED_TABLE = "medication"
        const val IMAGE_TABLE = "proofImage"
        const val MED_TYPE_TABLE = "medicationType"
        const val DOSE_UNIT_TABLE = "doseUnit"
        const val DATABASE_FILE_EXTENSION = ".db"
        private val SQLITE_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

        @Volatile
        private var instance: MedicationDB? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN notify INTEGER DEFAULT 0 NOT NULL")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val cal = Calendar.getInstance()
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN startDay INTEGER DEFAULT ${cal.get(Calendar.DAY_OF_MONTH)} NOT NULL")
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN startMonth INTEGER DEFAULT ${cal.get(Calendar.MONTH)} NOT NULL")
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN startYear INTEGER DEFAULT ${cal.get(Calendar.YEAR)} NOT NULL")
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN daysBetween INTEGER DEFAULT 1 NOT NULL")
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN weeksBetween INTEGER DEFAULT 0 NOT NULL")
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN monthsBetween INTEGER DEFAULT 0 NOT NULL")
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN yearsBetween INTEGER DEFAULT 0 NOT NULL")
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN moreDosesPerDay TEXT DEFAULT '[]' NOT NULL")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN requirePhotoProof INTEGER DEFAULT 0 NOT NULL")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS $IMAGE_TABLE (medId INTEGER NOT NULL, doseTime INTEGER NOT NULL, filePath TEXT NOT NULL, PRIMARY KEY(medId, doseTime))")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN active INTEGER DEFAULT 1 NOT NULL")
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN typeId INTEGER DEFAULT 0 NOT NULL")
                db.execSQL("CREATE TABLE IF NOT EXISTS $MED_TYPE_TABLE (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL)")
            }
        }

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN rxNumber TEXT DEFAULT '' NOT NULL")
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN pharmacy TEXT DEFAULT '' NOT NULL")
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN doseUnitId INTEGER DEFAULT ${Medication.DEFAULT_ID} NOT NULL")
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN amountPerDose DOUBLE DEFAULT ${Medication.UNDEFINED_AMOUNT} NOT NULL")
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN remainingDoses INTEGER DEFAULT ${Medication.UNDEFINED_REMAINING} NOT NULL")
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN takeWithFood INTEGER DEFAULT 0 NOT NULL")
                db.execSQL("CREATE TABLE IF NOT EXISTS $DOSE_UNIT_TABLE (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, unit TEXT NOT NULL)")
            }
        }

        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN daysOfWeekMask INTEGER DEFAULT 0 NOT NULL")
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN intervalFromLastDoseMinutes INTEGER DEFAULT 0 NOT NULL")
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN lowSupplyThreshold INTEGER DEFAULT ${Medication.UNDEFINED_LOW_SUPPLY} NOT NULL")
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN profileName TEXT DEFAULT '' NOT NULL")
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN stickyNotification INTEGER DEFAULT 0 NOT NULL")
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN repeatRemindMinutes INTEGER DEFAULT 0 NOT NULL")
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN repeatRemindMaxCount INTEGER DEFAULT 0 NOT NULL")
                db.execSQL("ALTER TABLE $MED_TABLE ADD COLUMN snoozeMinutes INTEGER DEFAULT ${Medication.DEFAULT_SNOOZE_MINUTES} NOT NULL")
            }
        }

        private val MIGRATIONS = arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7,
            MIGRATION_7_8,
            MIGRATION_8_9,
            MIGRATION_9_10
        )

        @Synchronized
        fun getInstance(context: Context): MedicationDB {
            return instance ?: synchronized(this) {
                instance ?: buildDatabase(context.applicationContext).also {
                    instance = it
                }
            }
        }

        private fun buildDatabase(context: Context): MedicationDB {
            return Room.databaseBuilder(context, MedicationDB::class.java, DATABASE_NAME)
                .addMigrations(*MIGRATIONS)
                .addCallback(
                    object : Callback() {
                        override fun onOpen(db: SupportSQLiteDatabase) {
                            super.onOpen(db)
                            val localizedContext = AppLanguageHelper.wrap(context)
                            val undefinedLabel = localizedContext.getString(R.string.undefined)

                            val defaultTypeExists = db.query("SELECT id FROM $MED_TYPE_TABLE WHERE id = 0").use {
                                it.count > 0
                            }
                            if (!defaultTypeExists) {
                                val undefinedType = MedicationType(undefinedLabel).apply { id = 0 }
                                db.insert(
                                    MED_TYPE_TABLE,
                                    SQLiteDatabase.CONFLICT_IGNORE,
                                    undefinedType.toContentValues()
                                )
                            }

                            val defaultUnitExists = db.query("SELECT id FROM $DOSE_UNIT_TABLE WHERE id = 0").use {
                                it.count > 0
                            }
                            if (!defaultUnitExists) {
                                val undefinedUnit = DoseUnit(undefinedLabel).apply { id = 0 }
                                db.insert(
                                    DOSE_UNIT_TABLE,
                                    SQLiteDatabase.CONFLICT_IGNORE,
                                    undefinedUnit.toContentValues()
                                )
                            }
                        }
                    }
                )
                .build()
        }

        @Synchronized
        fun checkpointWal(context: Context) {
            runCatching {
                val db = getInstance(context).openHelper.writableDatabase
                db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
            }
        }

        fun deleteDatabaseFiles(dbFile: File) {
            listOf(
                dbFile,
                File(dbFile.path + "-wal"),
                File(dbFile.path + "-shm"),
                File(dbFile.path + "-journal")
            ).forEach { file ->
                if (file.exists()) {
                    file.delete()
                }
            }
        }

        fun deleteDatabaseSidecars(dbFile: File) {
            listOf(
                File(dbFile.path + "-wal"),
                File(dbFile.path + "-shm"),
                File(dbFile.path + "-journal")
            ).forEach { file ->
                if (file.exists()) {
                    file.delete()
                }
            }
        }

        fun isSqliteStream(inputStream: InputStream): Boolean {
            val header = ByteArray(SQLITE_HEADER.size)
            var totalRead = 0
            while (totalRead < header.size) {
                val read = inputStream.read(header, totalRead, header.size - totalRead)
                if (read <= 0) break
                totalRead += read
            }
            return totalRead == SQLITE_HEADER.size && header.contentEquals(SQLITE_HEADER)
        }

        fun isSqliteUri(context: Context, uri: Uri?): Boolean {
            if (uri == null) return false
            return runCatching {
                context.contentResolver.openInputStream(uri)?.use { isSqliteStream(it) } ?: false
            }.getOrDefault(false)
        }

        fun databaseFileIsValid(context: Context, databaseFile: File): Boolean {
            if (!databaseFile.exists() || !databaseFile.isFile || databaseFile.length() < SQLITE_HEADER.size) {
                return false
            }
            val headerOk = runCatching {
                databaseFile.inputStream().use { isSqliteStream(it) }
            }.getOrDefault(false)
            if (!headerOk) return false

            val testDbFile = context.getDatabasePath(TEST_DATABASE_NAME)
            testDbFile.parentFile?.mkdirs()
            deleteDatabaseFiles(testDbFile)

            var testDatabase: MedicationDB? = null
            return try {
                databaseFile.inputStream().use { input ->
                    testDbFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                testDatabase = Room.databaseBuilder(
                    context.applicationContext,
                    MedicationDB::class.java,
                    TEST_DATABASE_NAME
                ).addMigrations(*MIGRATIONS).build()
                testDatabase.medicationDao().count() >= 0
            } catch (exception: Exception) {
                exception.printStackTrace()
                false
            } finally {
                runCatching { testDatabase?.close() }
                deleteDatabaseFiles(testDbFile)
            }
        }

        fun databaseFileIsValid(context: Context, databaseUri: Uri?): Boolean {
            if (databaseUri == null || !isSqliteUri(context, databaseUri)) {
                return false
            }
            val testDbFile = context.getDatabasePath(TEST_DATABASE_NAME)
            testDbFile.parentFile?.mkdirs()
            deleteDatabaseFiles(testDbFile)

            var testDatabase: MedicationDB? = null
            return try {
                context.contentResolver.openInputStream(databaseUri)?.use { input ->
                    testDbFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                } ?: return false
                testDatabase = Room.databaseBuilder(
                    context.applicationContext,
                    MedicationDB::class.java,
                    TEST_DATABASE_NAME
                ).addMigrations(*MIGRATIONS).build()
                testDatabase.medicationDao().count() >= 0
            } catch (exception: Exception) {
                exception.printStackTrace()
                false
            } finally {
                runCatching { testDatabase?.close() }
                deleteDatabaseFiles(testDbFile)
            }
        }

        @Synchronized
        fun wipeInstance() {
            runCatching { instance?.close() }
            instance = null
        }
    }
}
