package com.example.mutqan.data.local

import com.example.mutqan.data.local.entity.ExerciseResultEntity
import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.mutqan.data.local.dao.ReciteDao
import com.example.mutqan.data.local.dao.StudyDao
import com.example.mutqan.data.local.dao.TimeDao
import com.example.mutqan.data.local.entity.HifzCoverageEntity
import com.example.mutqan.data.local.entity.PageStrengthEntity
import com.example.mutqan.data.local.entity.RecitationEntity
import com.example.mutqan.data.local.entity.ReciteMistakeEntity
import com.example.mutqan.data.local.entity.RevisionLogEntity
import com.example.mutqan.data.local.entity.RevisionPlanEntity
import com.example.mutqan.data.local.entity.SavedPassageEntity
import com.example.mutqan.data.local.entity.SimilarityGroupEntity
import com.example.mutqan.data.local.entity.SimilarityMemberEntity
import com.example.mutqan.data.local.entity.TimeSpentEntity
import com.example.mutqan.data.local.entity.UserSubjectEntity
import com.example.mutqan.data.local.entity.VaultFolderEntity
import com.example.mutqan.data.local.entity.VerseListEntity
import com.example.mutqan.data.local.entity.VerseListItemEntity
import com.example.mutqan.domain.HifzCoverage
import com.example.mutqan.domain.RecallOutcome
import com.example.mutqan.quran.QuranRepository

/**
 * The user's own data only. Quran text, pages, juz and hizb quarters live in the `:quran`
 * module; this database refers to them by ayah id.
 */
@Database(
    entities = [
        RevisionLogEntity::class,
        SimilarityGroupEntity::class,
        SimilarityMemberEntity::class,
        VaultFolderEntity::class,
        UserSubjectEntity::class,
        HifzCoverageEntity::class,
        SavedPassageEntity::class,
        RevisionPlanEntity::class,
        ExerciseResultEntity::class,
        PageStrengthEntity::class,
        VerseListEntity::class,
        VerseListItemEntity::class,
        TimeSpentEntity::class,
        RecitationEntity::class,
        ReciteMistakeEntity::class
    ],
    version = 26,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun studyDao(): StudyDao

    abstract fun timeDao(): TimeDao

    abstract fun reciteDao(): ReciteDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        /**
         * Quran text moved to the `:quran` module: drops `verses`, its FTS index and
         * `structure_units`, and rebuilds the two tables that had foreign keys into them.
         * Group members keep their ayah ids; a subject now belongs to the hizb quarter that
         * contains its start ayah, so `unit_id` is gone.
         */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `verses_fts`")
                db.execSQL("DROP TABLE IF EXISTS `verses`")

                db.execSQL(
                    "CREATE TABLE `similarity_members_new` (`group_id` INTEGER NOT NULL, `verse_id` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`group_id`, `verse_id`), " +
                        "FOREIGN KEY(`group_id`) REFERENCES `similarity_groups`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL("INSERT INTO `similarity_members_new` SELECT `group_id`, `verse_id` FROM `similarity_members`")
                db.execSQL("DROP TABLE `similarity_members`")
                db.execSQL("ALTER TABLE `similarity_members_new` RENAME TO `similarity_members`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_similarity_members_group_id` ON `similarity_members` (`group_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_similarity_members_verse_id` ON `similarity_members` (`verse_id`)")

                db.execSQL(
                    "CREATE TABLE `user_subjects_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`subject_text` TEXT NOT NULL, `start_ayah_id` INTEGER NOT NULL, `order_index` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "INSERT INTO `user_subjects_new` (`id`, `subject_text`, `start_ayah_id`, `order_index`) " +
                        "SELECT `id`, `subject_text`, `start_ayah_id`, `order_index` FROM `user_subjects`"
                )
                db.execSQL("DROP TABLE `user_subjects`")
                db.execSQL("ALTER TABLE `user_subjects_new` RENAME TO `user_subjects`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_subjects_start_ayah_id` ON `user_subjects` (`start_ayah_id`)")

                db.execSQL("DROP TABLE IF EXISTS `structure_units`")
            }
        }

        /**
         * Revision logs move from page numbers to ayah ranges. A log of pages p1..p2 becomes the
         * ayahs that begin on those pages (every page has one, so the pages come back exactly).
         * Rows whose pages match no ayah are dropped.
         */
        fun migration14to15(context: Context) = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val quran = QuranRepository.getInstance(context)
                db.execSQL(
                    "CREATE TABLE `revision_logs_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`start_ayah_id` INTEGER NOT NULL, `end_ayah_id` INTEGER NOT NULL, `timestamp` INTEGER NOT NULL, " +
                        "`date_millis` INTEGER NOT NULL DEFAULT 0, `manual_stability` REAL NOT NULL)"
                )
                db.query("SELECT `id`, `start_page`, `end_page`, `timestamp`, `date_millis`, `manual_stability` FROM `revision_logs`").use { c ->
                    while (c.moveToNext()) {
                        val start = c.getInt(1).coerceIn(1, 604)
                        val end = c.getInt(2).coerceIn(start, 604)
                        val range = quran.ayahIdRangeOfPages(start, end) ?: continue
                        db.execSQL(
                            "INSERT INTO `revision_logs_new` (`id`, `start_ayah_id`, `end_ayah_id`, `timestamp`, `date_millis`, `manual_stability`) " +
                                "VALUES (?, ?, ?, ?, ?, ?)",
                            arrayOf<Any>(c.getInt(0), range.first, range.last, c.getLong(3), c.getLong(4), if (c.isNull(5)) 0.5f else c.getFloat(5))
                        )
                    }
                }
                db.execSQL("DROP TABLE `revision_logs`")
                db.execSQL("ALTER TABLE `revision_logs_new` RENAME TO `revision_logs`")
            }
        }

        /**
         * Recall outcomes and the memorised-coverage table. Each old log gets the outcome closest
         * to its slider value (see [RecallOutcome.fromQuality]); the coverage starts as the
         * ayahs the user has already revised, so nothing they track disappears from the heatmap.
         */
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `revision_logs` ADD COLUMN `outcome` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `revision_logs` ADD COLUMN `mistake_tags` INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "UPDATE `revision_logs` SET `outcome` = CASE " +
                        "WHEN `manual_stability` >= 0.89 THEN ${RecallOutcome.INDEPENDENT.code} " +
                        "WHEN `manual_stability` >= 0.69 THEN ${RecallOutcome.SELF_CORRECTED.code} " +
                        "WHEN `manual_stability` >= 0.39 THEN ${RecallOutcome.HINTED.code} " +
                        "ELSE ${RecallOutcome.UNABLE.code} END"
                )

                db.execSQL(
                    "CREATE TABLE `hifz_coverage` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`start_ayah_id` INTEGER NOT NULL, `end_ayah_id` INTEGER NOT NULL)"
                )
                val revised = ArrayList<IntRange>()
                db.query("SELECT `start_ayah_id`, `end_ayah_id` FROM `revision_logs`").use { c ->
                    while (c.moveToNext()) revised.add(c.getInt(0)..c.getInt(1))
                }
                for (range in HifzCoverage.merge(revised)) {
                    db.execSQL(
                        "INSERT INTO `hifz_coverage` (`start_ayah_id`, `end_ayah_id`) VALUES (?, ?)",
                        arrayOf<Any>(range.first, range.last)
                    )
                }
            }
        }

        /** Revision plans. */
        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE `revision_plans` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, `unit` INTEGER NOT NULL, `amount_per_day` INTEGER NOT NULL, " +
                        "`rest_days` INTEGER NOT NULL DEFAULT 0, `plan_order` INTEGER NOT NULL DEFAULT 0, " +
                        "`paused` INTEGER NOT NULL DEFAULT 0, `created_at` INTEGER NOT NULL)"
                )
            }
        }

        /**
         * A verse starts at most one subject: where several began at one verse, the newest stays, then the index on the
         * start verse becomes unique.
         */
        val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DELETE FROM `user_subjects` WHERE `id` NOT IN (SELECT MAX(`id`) FROM `user_subjects` GROUP BY `start_ayah_id`)")
                db.execSQL("DROP INDEX IF EXISTS `index_user_subjects_start_ayah_id`")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_user_subjects_start_ayah_id` ON `user_subjects` (`start_ayah_id`)")
            }
        }

        /** The user's own lists of verses. */
        val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `verse_lists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, `note` TEXT NOT NULL DEFAULT '', `created_at` INTEGER NOT NULL, " +
                        "`updated_at` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `verse_list_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`list_id` INTEGER NOT NULL, `start_ayah_id` INTEGER NOT NULL, `end_ayah_id` INTEGER NOT NULL, " +
                        "`note` TEXT NOT NULL DEFAULT '', `created_at` INTEGER NOT NULL, " +
                        "FOREIGN KEY(`list_id`) REFERENCES `verse_lists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_verse_list_items_list_id` ON `verse_list_items` (`list_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_verse_list_items_start_ayah_id` ON `verse_list_items` (`start_ayah_id`)")
            }
        }

        /** The time spent in the Mushaf and in practice, a day at a time (this device only). */
        val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `time_spent` (`day` INTEGER NOT NULL, `kind` TEXT NOT NULL, " +
                        "`millis` INTEGER NOT NULL, PRIMARY KEY(`day`, `kind`))"
                )
            }
        }

        /** Recitations from memory the app listened to, and the mistakes kept from them. */
        val MIGRATION_25_26 = object : Migration(25, 26) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `recitations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`started_at` INTEGER NOT NULL, `millis` INTEGER NOT NULL, `words` INTEGER NOT NULL, " +
                        "`passages` TEXT NOT NULL, `places` TEXT NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recitations_started_at` ON `recitations` (`started_at`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `recite_mistakes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`kind` INTEGER NOT NULL, `first_word_id` INTEGER NOT NULL, `last_word_id` INTEGER NOT NULL, " +
                        "`times` INTEGER NOT NULL DEFAULT 1, `first_at` INTEGER NOT NULL, `last_at` INTEGER NOT NULL, " +
                        "`corrected_at` INTEGER NOT NULL DEFAULT 0)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recite_mistakes_first_word_id` ON `recite_mistakes` (`first_word_id`)")
            }
        }

        /** Strength plans are set in pages a day per tier instead of days per tier. */
        /** How well the user says they know each page, as a starting point for the plan. */
        val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `page_strength` (`page` INTEGER NOT NULL, `level` INTEGER NOT NULL, PRIMARY KEY(`page`))")
            }
        }

        val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE `revision_plans_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, `unit` INTEGER NOT NULL, `amount_per_day` INTEGER NOT NULL, " +
                        "`rest_days` INTEGER NOT NULL DEFAULT 0, `plan_order` INTEGER NOT NULL DEFAULT 0, " +
                        "`paused` INTEGER NOT NULL DEFAULT 0, `created_at` INTEGER NOT NULL, " +
                        "`strong_pages` INTEGER NOT NULL DEFAULT 4, `fair_pages` INTEGER NOT NULL DEFAULT 6, " +
                        "`weak_pages` INTEGER NOT NULL DEFAULT 10)"
                )
                db.execSQL(
                    "INSERT INTO `revision_plans_new` (`id`, `name`, `unit`, `amount_per_day`, `rest_days`, `plan_order`, `paused`, `created_at`) " +
                        "SELECT `id`, `name`, `unit`, `amount_per_day`, `rest_days`, `plan_order`, `paused`, `created_at` FROM `revision_plans`"
                )
                db.execSQL("DROP TABLE `revision_plans`")
                db.execSQL("ALTER TABLE `revision_plans_new` RENAME TO `revision_plans`")
            }
        }

        /** Results of practice exercises. */
        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE `exercise_results` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`type` INTEGER NOT NULL, `start_page` INTEGER NOT NULL, `end_page` INTEGER NOT NULL, " +
                        "`outcome` INTEGER NOT NULL, `timestamp` INTEGER NOT NULL)"
                )
            }
        }

        /** Strength-based revision plans: the days one pass over each tier takes. */
        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `revision_plans` ADD COLUMN `strong_days` INTEGER NOT NULL DEFAULT 40")
                db.execSQL("ALTER TABLE `revision_plans` ADD COLUMN `fair_days` INTEGER NOT NULL DEFAULT 20")
                db.execSQL("ALTER TABLE `revision_plans` ADD COLUMN `weak_days` INTEGER NOT NULL DEFAULT 8")
            }
        }

        /** Bookmarks and weak passages. */
        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE `saved_passages` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`kind` INTEGER NOT NULL, `start_ayah_id` INTEGER NOT NULL, `end_ayah_id` INTEGER NOT NULL, " +
                        "`word_id` INTEGER NOT NULL DEFAULT 0, `tags` INTEGER NOT NULL DEFAULT 0, " +
                        "`priority` INTEGER NOT NULL DEFAULT 2, `note` TEXT NOT NULL DEFAULT '', " +
                        "`created_at` INTEGER NOT NULL, `resolved_at` INTEGER NOT NULL DEFAULT 0)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_passages_start_ayah_id` ON `saved_passages` (`start_ayah_id`)")
            }
        }

        fun getInstance(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: create(context, "mutqan.db").also { INSTANCE = it }
            }

        /** A database file of the given name with the app's migrations; tests use their own name. */
        internal fun create(context: Context, name: String): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, name)
                .addCallback(ForeignKeysCallback())
                .addMigrations(MIGRATION_13_14, migration14to15(context.applicationContext), MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21, MIGRATION_21_22, MIGRATION_22_23, MIGRATION_23_24, MIGRATION_24_25, MIGRATION_25_26)
                // Versions 1..12 never had a migration path (see git history); start them fresh.
                .fallbackToDestructiveMigrationFrom(true, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12)
                .build()
    }

    private class ForeignKeysCallback : Callback() {
        override fun onOpen(db: SupportSQLiteDatabase) {
            super.onOpen(db)
            db.execSQL("PRAGMA foreign_keys = ON")
        }

        override fun onCreate(db: SupportSQLiteDatabase) {
            super.onCreate(db)
            db.execSQL("PRAGMA foreign_keys = ON")
        }
    }
}
