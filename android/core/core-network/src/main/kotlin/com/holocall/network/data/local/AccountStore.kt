package com.holocall.network.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

private val Context.accountsDataStore: DataStore<Preferences> by preferencesDataStore(name = "holocall_accounts")

/**
 * Multi-account support (the "switch account" behaviour people know from
 * Facebook/Messenger).
 *
 * Each entry keeps ONLY the refresh token of that account. Access tokens are
 * short-lived and are never stored per account; switching exchanges the
 * refresh token for a fresh pair through `POST /auth/refresh`. Removing an
 * account here does not revoke it on the server — Settings > Connected Devices
 * is the place that really kills a session.
 */
@Singleton
class AccountStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    data class StoredAccount(
        val userId: String,
        val label: String,
        val handle: String,
        val refreshToken: String,
    )

    companion object {
        private val ACCOUNTS_KEY = stringPreferencesKey("accounts_json")
        private val ACTIVE_KEY = stringPreferencesKey("active_account_id")
        private const val MAX_ACCOUNTS = 5
    }

    suspend fun accounts(): List<StoredAccount> {
        val raw = context.accountsDataStore.data.first()[ACCOUNTS_KEY] ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val obj = array.optJSONObject(index) ?: return@mapNotNull null
                val id = obj.optString("userId").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val token = obj.optString("refreshToken").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                StoredAccount(
                    userId = id,
                    label = obj.optString("label").ifBlank { "حساب" },
                    handle = obj.optString("handle"),
                    refreshToken = token,
                )
            }
        }.getOrDefault(emptyList())
    }

    suspend fun activeId(): String? = context.accountsDataStore.data.first()[ACTIVE_KEY]

    suspend fun setActive(userId: String) {
        context.accountsDataStore.edit { prefs -> prefs[ACTIVE_KEY] = userId }
    }

    /** Insert or update by userId; the newest refresh token always wins. */
    suspend fun upsert(account: StoredAccount) {
        val current = accounts().filterNot { it.userId == account.userId }
        val merged = (listOf(account) + current).take(MAX_ACCOUNTS)
        context.accountsDataStore.edit { prefs ->
            prefs[ACCOUNTS_KEY] = encode(merged)
            prefs[ACTIVE_KEY] = account.userId
        }
    }

    suspend fun remove(userId: String) {
        val remaining = accounts().filterNot { it.userId == userId }
        context.accountsDataStore.edit { prefs ->
            prefs[ACCOUNTS_KEY] = encode(remaining)
            if (prefs[ACTIVE_KEY] == userId) {
                prefs.remove(ACTIVE_KEY)
            }
        }
    }

    suspend fun clear() {
        context.accountsDataStore.edit { prefs ->
            prefs.remove(ACCOUNTS_KEY)
            prefs.remove(ACTIVE_KEY)
        }
    }

    private fun encode(accounts: List<StoredAccount>): String {
        val array = JSONArray()
        accounts.forEach { account ->
            array.put(
                JSONObject()
                    .put("userId", account.userId)
                    .put("label", account.label)
                    .put("handle", account.handle)
                    .put("refreshToken", account.refreshToken),
            )
        }
        return array.toString()
    }
}
