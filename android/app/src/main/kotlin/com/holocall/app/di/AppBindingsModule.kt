package com.holocall.app.di

import com.holocall.app.signaling.ChatTypingBridgeImpl
import com.holocall.messages.presentation.ChatTypingBridge
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** App-level bindings: real typing bridge over the authenticated socket. */
@Module
@InstallIn(SingletonComponent::class)
abstract class AppBindingsModule {
    @Binds
    @Singleton
    abstract fun bindChatTypingBridge(impl: ChatTypingBridgeImpl): ChatTypingBridge
}
