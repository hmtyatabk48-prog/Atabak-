package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.InstagramAccount
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.sessionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "instacomment_session_prefs",
)

data class AccountsStoreState(
    val accounts: List<InstagramAccount> = emptyList(),
    val activeAccount: InstagramAccount? = null,
)

class SessionRepository(private val context: Context) {

    private object Keys {
        // Legacy single-account keys (preserved for seamless migration on app update)
        val USER_ID = stringPreferencesKey("ig_user_id")
        val USERNAME = stringPreferencesKey("ig_username")
        val FULL_NAME = stringPreferencesKey("ig_full_name")
        val PROFILE_PIC = stringPreferencesKey("ig_profile_pic")
        val ENCRYPTED_COOKIE = stringPreferencesKey("ig_enc_cookie")
        val ENCRYPTED_CSRF = stringPreferencesKey("ig_enc_csrf")
        val CONNECTED_AT = longPreferencesKey("ig_connected_at")

        // Multi-account encrypted store
        val ENCRYPTED_ACCOUNTS_JSON = stringPreferencesKey("ig_enc_accounts_json")
        val ACTIVE_USER_ID = stringPreferencesKey("ig_active_user_id")
    }

    val accountsStateFlow: Flow<AccountsStoreState> = context.sessionDataStore.data.map { prefs ->
        val accounts = readAccountsFromPrefs(prefs)
        val activeId = prefs[Keys.ACTIVE_USER_ID].orEmpty()
        val active = accounts.firstOrNull { it.userId == activeId } ?: accounts.firstOrNull()
        AccountsStoreState(
            accounts = accounts,
            activeAccount = active,
        )
    }

    val accountFlow: Flow<InstagramAccount?> = accountsStateFlow.map { it.activeAccount }

    suspend fun saveAccount(account: InstagramAccount, setAsActive: Boolean = true) {
        saveOrUpdateAccount(account = account, replaceUserId = null, setAsActive = setAsActive)
    }

    suspend fun saveOrUpdateAccount(
        account: InstagramAccount,
        replaceUserId: String? = null,
        setAsActive: Boolean = true,
    ) {
        context.sessionDataStore.edit { prefs ->
            val current = readAccountsFromPrefs(prefs).toMutableList()
            val matchIndex = current.indexOfFirst { existing ->
                (replaceUserId != null && existing.userId == replaceUserId) ||
                    existing.userId == account.userId ||
                    existing.username.equals(account.username, ignoreCase = true)
            }
            if (matchIndex >= 0) {
                current[matchIndex] = account
            } else {
                current.add(0, account)
            }

            writeAccountsToPrefs(prefs, current)
            if (setAsActive || prefs[Keys.ACTIVE_USER_ID].isNullOrBlank()) {
                prefs[Keys.ACTIVE_USER_ID] = account.userId
            }
            clearLegacyKeys(prefs)
        }
    }

    suspend fun setActiveAccount(userId: String) {
        context.sessionDataStore.edit { prefs ->
            val current = readAccountsFromPrefs(prefs)
            if (current.any { it.userId == userId }) {
                prefs[Keys.ACTIVE_USER_ID] = userId
            }
        }
    }

    suspend fun deleteAccount(userId: String) {
        context.sessionDataStore.edit { prefs ->
            val current = readAccountsFromPrefs(prefs).filterNot { it.userId == userId }
            writeAccountsToPrefs(prefs, current)
            val currentActive = prefs[Keys.ACTIVE_USER_ID]
            if (currentActive == userId || currentActive.isNullOrBlank()) {
                val nextId = current.firstOrNull()?.userId
                if (nextId != null) {
                    prefs[Keys.ACTIVE_USER_ID] = nextId
                } else {
                    prefs.remove(Keys.ACTIVE_USER_ID)
                }
            }
            clearLegacyKeys(prefs)
        }
    }

    suspend fun clearAccount() {
        context.sessionDataStore.edit { prefs ->
            val current = readAccountsFromPrefs(prefs)
            val activeId = prefs[Keys.ACTIVE_USER_ID] ?: current.firstOrNull()?.userId
            val remaining = if (activeId != null) {
                current.filterNot { it.userId == activeId }
            } else {
                emptyList()
            }
            writeAccountsToPrefs(prefs, remaining)
            val nextId = remaining.firstOrNull()?.userId
            if (nextId != null) {
                prefs[Keys.ACTIVE_USER_ID] = nextId
            } else {
                prefs.remove(Keys.ACTIVE_USER_ID)
            }
            clearLegacyKeys(prefs)
        }
    }

    private fun readAccountsFromPrefs(prefs: Preferences): List<InstagramAccount> {
        val encJson = prefs[Keys.ENCRYPTED_ACCOUNTS_JSON].orEmpty()
        if (encJson.isNotBlank()) {
            val decrypted = SessionCrypto.decrypt(encJson)
            if (decrypted.isNotBlank()) {
                return deserializeAccounts(decrypted)
            }
        }

        // Legacy single-account migration fallback
        val userId = prefs[Keys.USER_ID].orEmpty()
        val username = prefs[Keys.USERNAME].orEmpty()
        val encCookie = prefs[Keys.ENCRYPTED_COOKIE].orEmpty()
        val encCsrf = prefs[Keys.ENCRYPTED_CSRF].orEmpty()
        val cookie = SessionCrypto.decrypt(encCookie)
        val csrf = SessionCrypto.decrypt(encCsrf)
        if (userId.isNotBlank() && username.isNotBlank() && cookie.isNotBlank()) {
            return listOf(
                InstagramAccount(
                    userId = userId,
                    username = username,
                    fullName = prefs[Keys.FULL_NAME].orEmpty(),
                    profilePicUrl = prefs[Keys.PROFILE_PIC].orEmpty(),
                    sessionCookie = cookie,
                    csrfToken = csrf,
                    connectedAtMillis = prefs[Keys.CONNECTED_AT] ?: 0L,
                ),
            )
        }
        return emptyList()
    }

    private fun writeAccountsToPrefs(
        prefs: androidx.datastore.preferences.core.MutablePreferences,
        accounts: List<InstagramAccount>,
    ) {
        if (accounts.isEmpty()) {
            prefs.remove(Keys.ENCRYPTED_ACCOUNTS_JSON)
            return
        }
        val json = serializeAccounts(accounts)
        val encrypted = SessionCrypto.encrypt(json)
        if (encrypted.isBlank()) {
            throw IllegalStateException("خطا در رمزنگاری امن نشست کاربری")
        }
        prefs[Keys.ENCRYPTED_ACCOUNTS_JSON] = encrypted
    }

    private fun clearLegacyKeys(prefs: androidx.datastore.preferences.core.MutablePreferences) {
        prefs.remove(Keys.USER_ID)
        prefs.remove(Keys.USERNAME)
        prefs.remove(Keys.FULL_NAME)
        prefs.remove(Keys.PROFILE_PIC)
        prefs.remove(Keys.ENCRYPTED_COOKIE)
        prefs.remove(Keys.ENCRYPTED_CSRF)
        prefs.remove(Keys.CONNECTED_AT)
    }

    private fun serializeAccounts(accounts: List<InstagramAccount>): String {
        val arr = JSONArray()
        accounts.forEach { acc ->
            arr.put(
                JSONObject().apply {
                    put("userId", acc.userId)
                    put("username", acc.username)
                    put("fullName", acc.fullName)
                    put("profilePicUrl", acc.profilePicUrl)
                    put("sessionCookie", acc.sessionCookie)
                    put("csrfToken", acc.csrfToken)
                    put("connectedAtMillis", acc.connectedAtMillis)
                    put("userAgent", acc.userAgent)
                    put("wwwClaim", acc.wwwClaim)
                },
            )
        }
        return arr.toString()
    }

    private fun deserializeAccounts(jsonStr: String): List<InstagramAccount> {
        return runCatching {
            val arr = JSONArray(jsonStr)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val userId = obj.optString("userId")
                    val username = obj.optString("username")
                    val cookie = obj.optString("sessionCookie")
                    if (userId.isNotBlank() && username.isNotBlank() && cookie.isNotBlank()) {
                        add(
                            InstagramAccount(
                                userId = userId,
                                username = username,
                                fullName = obj.optString("fullName"),
                                profilePicUrl = obj.optString("profilePicUrl"),
                                sessionCookie = cookie,
                                csrfToken = obj.optString("csrfToken"),
                                connectedAtMillis = obj.optLong("connectedAtMillis", 0L),
                                userAgent = obj.optString("userAgent"),
                                wwwClaim = obj.optString("wwwClaim", "0").ifBlank { "0" },
                            ),
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }
}
