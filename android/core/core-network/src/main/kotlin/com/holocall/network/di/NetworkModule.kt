package com.holocall.network.di

import android.content.Context
import com.holocall.network.data.local.TokenManager
import com.holocall.network.data.remote.AuthInterceptor
import com.holocall.network.data.remote.HolocallApiClient
import com.holocall.network.data.remote.TokenAuthenticator
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideTokenManager(@ApplicationContext context: Context): TokenManager {
        return TokenManager(context)
    }

    @Provides
    @Singleton
    fun provideUserCache(@ApplicationContext context: Context): com.holocall.network.data.local.UserCache {
        return com.holocall.network.data.local.UserCache(context)
    }

    @Provides
    @Singleton
    fun provideAuthInterceptor(tokenManager: TokenManager): AuthInterceptor {
        return AuthInterceptor(tokenManager)
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(
        authInterceptor: AuthInterceptor,
        tokenAuthenticator: TokenAuthenticator,
    ): OkHttpClient {
        val loggingInterceptor = HttpLoggingInterceptor().apply {
            // Never log passwords or access/refresh tokens.
            level = HttpLoggingInterceptor.Level.BASIC
        }

        return OkHttpClient.Builder()
            .authenticator(tokenAuthenticator)
            .addInterceptor(authInterceptor)
            .addInterceptor(com.holocall.network.data.remote.ApiEnvelopeInterceptor())
            .addInterceptor(loggingInterceptor)
            // Free-hosting cold starts can exceed a minute; a short read
            // timeout produced "Failed to load" on Home/Profile.
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(75, TimeUnit.SECONDS)
            .writeTimeout(90, TimeUnit.SECONDS)
            .build()
    }

    @Provides
    @Singleton
    fun provideRetrofit(okHttpClient: OkHttpClient): Retrofit {
        return Retrofit.Builder()
            // Both builds use the deployed Vercel REST API.
            .baseUrl(com.holocall.network.BuildConfig.API_BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
    }

    @Provides
    @Singleton
    fun provideHolocallApiClient(retrofit: Retrofit): HolocallApiClient {
        return retrofit.create(HolocallApiClient::class.java)
    }
}
