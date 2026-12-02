package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ExtractionBatchEntity::class,
        ExtractedRecordEntity::class,
        PairedDmPartnerEntity::class,
        ExtractionQueueEntity::class,
        MonitoredHashtagEntity::class,
        HashtagPostEntity::class,
    ],
    version = 5,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun extractionDao(): ExtractionDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE extraction_batches ADD COLUMN postMetadataJson TEXT NOT NULL DEFAULT ''",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS paired_dm_partners (
                        userId TEXT NOT NULL PRIMARY KEY,
                        username TEXT NOT NULL,
                        fullName TEXT NOT NULL,
                        profilePicUrl TEXT NOT NULL,
                        pairingCode TEXT NOT NULL,
                        isVerified INTEGER NOT NULL,
                        dmSent INTEGER NOT NULL,
                        threadId TEXT NOT NULL,
                        lastSeenItemId TEXT NOT NULL,
                        createdAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS extraction_queue (
                        queueId TEXT NOT NULL PRIMARY KEY,
                        postUrl TEXT NOT NULL,
                        postType TEXT NOT NULL,
                        shortcode TEXT NOT NULL,
                        sourceUsername TEXT NOT NULL,
                        dmItemId TEXT NOT NULL,
                        extractionTypeName TEXT NOT NULL,
                        statusName TEXT NOT NULL,
                        resultBatchId TEXT,
                        errorMessage TEXT,
                        createdAtMillis INTEGER NOT NULL,
                        completedAtMillis INTEGER
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_extraction_queue_dmItemId_shortcode ON extraction_queue (dmItemId, shortcode)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS monitored_hashtags (
                        tagName TEXT NOT NULL PRIMARY KEY,
                        isActive INTEGER NOT NULL,
                        lastCheckedMillis INTEGER NOT NULL,
                        totalPostsFound INTEGER NOT NULL,
                        createdAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS hashtag_posts (
                        id TEXT NOT NULL PRIMARY KEY,
                        tagName TEXT NOT NULL,
                        mediaId TEXT NOT NULL,
                        shortcode TEXT NOT NULL,
                        postUrl TEXT NOT NULL,
                        ownerUsername TEXT NOT NULL,
                        ownerFullName TEXT NOT NULL,
                        caption TEXT NOT NULL,
                        thumbnailUrl TEXT NOT NULL,
                        takenAtUtc INTEGER NOT NULL,
                        likeCount INTEGER NOT NULL,
                        commentCount INTEGER NOT NULL,
                        discoveredAtMillis INTEGER NOT NULL,
                        isNew INTEGER NOT NULL,
                        sentToTelegram INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_hashtag_posts_tagName ON hashtag_posts (tagName)",
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE paired_dm_partners ADD COLUMN lastMessageText TEXT NOT NULL DEFAULT ''",
                )
                db.execSQL(
                    "ALTER TABLE paired_dm_partners ADD COLUMN lastMessageAtMillis INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE monitored_hashtags ADD COLUMN hashtagMediaCount INTEGER NOT NULL DEFAULT 0",
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE paired_dm_partners ADD COLUMN verifiedAtMillis INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE paired_dm_partners ADD COLUMN baselinePostKeys TEXT NOT NULL DEFAULT ''",
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE paired_dm_partners ADD COLUMN welcomeDmSent INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE paired_dm_partners ADD COLUMN dmDeliveryError TEXT NOT NULL DEFAULT ''",
                )
                db.execSQL(
                    "ALTER TABLE extraction_queue ADD COLUMN sourceThreadId TEXT NOT NULL DEFAULT ''",
                )
                db.execSQL(
                    "ALTER TABLE extraction_queue ADD COLUMN dmReplySent INTEGER NOT NULL DEFAULT 0",
                )
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "instacomment_db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
