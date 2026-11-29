package com.holocall.network.data.local

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import javax.inject.Inject

private val Context.userDataStore by preferencesDataStore(name = "holocall_user_cache")

/**
 * Instant local cache of the authenticated user profile (getMe JSON).
 *
 * The free Render instance sleeps and can take up to ~60s to wake, so
 * Home/Profile show the CACHED user immediately while the network refresh
 * happens in the background — no more "Failed to load" blank screens.
 */
class UserCache @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val key = stringPreferencesKey("last_me_json")

    suspend fun saveUser(json: String) {
        try {
            context.userDataStore.edit { it[key] = json }
        } catch (_: Throwable) {
        }
    }

    suspend fun readUser(): String? = try {
        context.userDataStore.data.first()[key]
    } catch (_: Throwable) {
        null
    }

    suspend fun clear() {
        try {
            context.userDataStore.edit { it.remove(key) }
        } catch (_: Throwable) {
        }
    }
}
