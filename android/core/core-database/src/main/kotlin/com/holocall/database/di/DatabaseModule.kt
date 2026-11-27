package com.holocall.database.di

import android.content.Context
import androidx.room.Room
import com.holocall.database.HolocallDatabase
import com.holocall.database.dao.*
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): HolocallDatabase {
        return Room.databaseBuilder(
            context,
            HolocallDatabase::class.java,
            "holocall.db",
        )
            .fallbackToDestructiveMigration()
            .build()
    }

    @Provides
    fun provideUserDao(database: HolocallDatabase): UserDao = database.userDao()

    @Provides
    fun provideContactDao(database: HolocallDatabase): ContactDao = database.contactDao()

    @Provides
    fun provideConversationDao(database: HolocallDatabase): ConversationDao = database.conversationDao()

    @Provides
    fun provideMessageDao(database: HolocallDatabase): MessageDao = database.messageDao()

    @Provides
    fun provideCallHistoryDao(database: HolocallDatabase): CallHistoryDao = database.callHistoryDao()

    @Provides
    fun provideAvatarDao(database: HolocallDatabase): AvatarDao = database.avatarDao()
}
