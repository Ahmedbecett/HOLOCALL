package com.holocall.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.holocall.database.dao.*
import com.holocall.database.entity.*

/**
 * HOLOCALL Room Database
 * Stores cached data for offline access and performance.
 */
@Database(
    entities = [
        UserEntity::class,
        ContactEntity::class,
        ConversationEntity::class,
        MessageEntity::class,
        CallHistoryEntity::class,
        AvatarEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class HolocallDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun contactDao(): ContactDao
    abstract fun conversationDao(): ConversationDao
    abstract fun messageDao(): MessageDao
    abstract fun callHistoryDao(): CallHistoryDao
    abstract fun avatarDao(): AvatarDao
}
