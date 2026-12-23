package com.Two.assistant.memory

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.Two.assistant.autoreply.AutoReplyDao
import com.Two.assistant.autoreply.AutoReplyMessageEntity
import com.Two.assistant.autoreply.AutoReplyRuleEntity
import com.Two.assistant.call.CallMemoryDao
import com.Two.assistant.call.CallNoteEntity
import com.Two.assistant.call.CallSessionEntity
import com.Two.assistant.call.CallSessionFts
import com.Two.assistant.call.CallTurnEntity

@Database(
    entities = [
        MessageEntity::class,
        SessionEntity::class,
        FactEntity::class,
        PersonEntity::class,
        AliasEntity::class,
        TaskHistoryEntity::class,
        CallSessionEntity::class,
        CallSessionFts::class,
        CallTurnEntity::class,
        CallNoteEntity::class,
        AutoReplyRuleEntity::class,
        AutoReplyMessageEntity::class,
        EmotionalMemoryEntity::class
    ],
    version = 6,
    exportSchema = false
)
abstract class TwoDatabase : RoomDatabase() {
    abstract fun memoryDao(): MemoryDao
    abstract fun callMemoryDao(): CallMemoryDao
    abstract fun autoReplyDao(): AutoReplyDao
    abstract fun emotionalMemoryDao(): EmotionalMemoryDao

    companion object {
        @Volatile
        private var INSTANCE: TwoDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `call_sessions` (
                        `id` TEXT NOT NULL,
                        `direction` TEXT NOT NULL,
                        `number` TEXT NOT NULL,
                        `contactName` TEXT,
                        `startedAt` INTEGER NOT NULL,
                        `endedAt` INTEGER,
                        `handledBy` TEXT NOT NULL,
                        `urgency` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `spamScore` INTEGER NOT NULL,
                        `spamReason` TEXT,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_sessions_startedAt` ON `call_sessions` (`startedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_sessions_number` ON `call_sessions` (`number`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_sessions_handledBy` ON `call_sessions` (`handledBy`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_sessions_urgency` ON `call_sessions` (`urgency`)")

                db.execSQL(
                    """
                    CREATE VIRTUAL TABLE IF NOT EXISTS `call_sessions_fts` USING FTS4(
                        `number` TEXT NOT NULL,
                        `contactName` TEXT,
                        `summary` TEXT NOT NULL,
                        content=`call_sessions`
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TRIGGER IF NOT EXISTS `room_fts_content_sync_call_sessions_fts_BEFORE_UPDATE`
                    BEFORE UPDATE ON `call_sessions` BEGIN
                        DELETE FROM `call_sessions_fts` WHERE `docid`=OLD.`rowid`;
                    END
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TRIGGER IF NOT EXISTS `room_fts_content_sync_call_sessions_fts_BEFORE_DELETE`
                    BEFORE DELETE ON `call_sessions` BEGIN
                        DELETE FROM `call_sessions_fts` WHERE `docid`=OLD.`rowid`;
                    END
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TRIGGER IF NOT EXISTS `room_fts_content_sync_call_sessions_fts_AFTER_UPDATE`
                    AFTER UPDATE ON `call_sessions` BEGIN
                        INSERT INTO `call_sessions_fts`(`docid`, `number`, `contactName`, `summary`)
                        VALUES (NEW.`rowid`, NEW.`number`, NEW.`contactName`, NEW.`summary`);
                    END
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TRIGGER IF NOT EXISTS `room_fts_content_sync_call_sessions_fts_AFTER_INSERT`
                    AFTER INSERT ON `call_sessions` BEGIN
                        INSERT INTO `call_sessions_fts`(`docid`, `number`, `contactName`, `summary`)
                        VALUES (NEW.`rowid`, NEW.`number`, NEW.`contactName`, NEW.`summary`);
                    END
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `call_turns` (
                        `id` TEXT NOT NULL,
                        `sessionId` TEXT NOT NULL,
                        `ts` INTEGER NOT NULL,
                        `speaker` TEXT NOT NULL,
                        `text` TEXT NOT NULL,
                        `mood` TEXT NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`sessionId`) REFERENCES `call_sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_turns_sessionId` ON `call_turns` (`sessionId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_turns_ts` ON `call_turns` (`ts`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `call_notes` (
                        `id` TEXT NOT NULL,
                        `sessionId` TEXT NOT NULL,
                        `text` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `isRead` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`sessionId`) REFERENCES `call_sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_notes_sessionId` ON `call_notes` (`sessionId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_notes_isRead` ON `call_notes` (`isRead`)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `creator_posts` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `tagsCsv` TEXT NOT NULL,
                        `hookLine` TEXT NOT NULL,
                        `scriptBody` TEXT NOT NULL,
                        `pinnedCommentCta` TEXT NOT NULL,
                        `format` TEXT NOT NULL,
                        `featureFocus` TEXT NOT NULL,
                        `videoUri` TEXT,
                        `thumbnailUri` TEXT,
                        `scheduledAt` INTEGER NOT NULL,
                        `privacyStatus` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `youtubeVideoId` TEXT,
                        `lastError` TEXT,
                        `contentHash` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_creator_posts_status` ON `creator_posts` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_creator_posts_scheduledAt` ON `creator_posts` (`scheduledAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_creator_posts_contentHash` ON `creator_posts` (`contentHash`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `creator_analytics` (
                        `id` TEXT NOT NULL,
                        `capturedAt` INTEGER NOT NULL,
                        `subscriberCount` INTEGER NOT NULL,
                        `totalViews` INTEGER NOT NULL,
                        `viewsLast28d` INTEGER NOT NULL,
                        `watchMinutes28d` INTEGER NOT NULL,
                        `avgViewDurationSec` INTEGER NOT NULL,
                        `topTopic` TEXT NOT NULL,
                        `bestUploadHourLocal` INTEGER NOT NULL,
                        `aiStrategySummary` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_creator_analytics_capturedAt` ON `creator_analytics` (`capturedAt`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `creator_comments` (
                        `commentId` TEXT NOT NULL,
                        `videoId` TEXT NOT NULL,
                        `videoTitle` TEXT NOT NULL,
                        `authorName` TEXT NOT NULL,
                        `commentText` TEXT NOT NULL,
                        `publishedAt` TEXT NOT NULL,
                        `aiSuggestedReply` TEXT NOT NULL,
                        `isSpamFlag` INTEGER NOT NULL,
                        `replyStatus` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`commentId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_creator_comments_videoId` ON `creator_comments` (`videoId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_creator_comments_replyStatus` ON `creator_comments` (`replyStatus`)")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `creator_posts`")
                db.execSQL("DROP TABLE IF EXISTS `creator_analytics`")
                db.execSQL("DROP TABLE IF EXISTS `creator_comments`")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `auto_reply_rules` (
                        `id` TEXT NOT NULL,
                        `platform` TEXT NOT NULL,
                        `contactFilter` TEXT NOT NULL,
                        `instruction` TEXT NOT NULL,
                        `tone` TEXT NOT NULL,
                        `enabled` INTEGER NOT NULL,
                        `allowGroups` INTEGER NOT NULL,
                        `maxTurnsPerChat` INTEGER NOT NULL,
                        `cooldownSec` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_auto_reply_rules_platform` ON `auto_reply_rules` (`platform`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_auto_reply_rules_enabled` ON `auto_reply_rules` (`enabled`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `auto_reply_messages` (
                        `id` TEXT NOT NULL,
                        `platform` TEXT NOT NULL,
                        `senderKey` TEXT NOT NULL,
                        `senderName` TEXT NOT NULL,
                        `direction` TEXT NOT NULL,
                        `text` TEXT NOT NULL,
                        `ruleId` TEXT,
                        `status` TEXT NOT NULL,
                        `timestamp` INTEGER NOT NULL,
                        `isRead` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_auto_reply_messages_platform` ON `auto_reply_messages` (`platform`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_auto_reply_messages_senderKey` ON `auto_reply_messages` (`senderKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_auto_reply_messages_timestamp` ON `auto_reply_messages` (`timestamp`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_auto_reply_messages_isRead` ON `auto_reply_messages` (`isRead`)")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `emotional_memories` (
                        `id` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `mood` TEXT NOT NULL,
                        `intensity` REAL NOT NULL,
                        `peopleTag` TEXT NOT NULL,
                        `followUpPrompt` TEXT NOT NULL,
                        `followUpDueAt` INTEGER,
                        `followUpDone` INTEGER NOT NULL,
                        `importance` INTEGER NOT NULL,
                        `sourceChannel` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `lastReferencedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_emotional_memories_mood` ON `emotional_memories` (`mood`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_emotional_memories_category` ON `emotional_memories` (`category`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_emotional_memories_importance` ON `emotional_memories` (`importance`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_emotional_memories_followUpDone` ON `emotional_memories` (`followUpDone`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_emotional_memories_followUpDueAt` ON `emotional_memories` (`followUpDueAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_emotional_memories_createdAt` ON `emotional_memories` (`createdAt`)")
            }
        }

        fun getInstance(context: Context): TwoDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    TwoDatabase::class.java,
                    "two_encrypted_memory.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
