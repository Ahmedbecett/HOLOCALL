package com.holocall.network.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.callPrefs: DataStore<Preferences> by preferencesDataStore(name = "holocall_call_prefs")

/**
 * Call-scoped user preferences (Holographic Presence consent).
 *
 * `shareDeviceInfo` is the explicit, persistent CONSENT switch that governs
 * whether THIS user's device info (battery / manufacturer / model) is sent
 * to the remote peer during calls. Default = OFF (privacy-first): nothing
 * is ever transmitted until the user opts in from Settings.
 */
@Singleton
class CallPreferences @Inject constructor(@ApplicationContext private val context: Context) {

    private val shareKey = booleanPreferencesKey("share_device_info")

    val shareDeviceInfo: Flow<Boolean> = context.callPrefs.data.map { prefs ->
        prefs[shareKey] ?: false
    }

    suspend fun setShareDeviceInfo(enabled: Boolean) {
        context.callPrefs.edit { prefs -> prefs[shareKey] = enabled }
    }

    suspend fun shareDeviceInfoOnce(): Boolean = shareDeviceInfo.first()
}
