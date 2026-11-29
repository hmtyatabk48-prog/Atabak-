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

private val Context.sessionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "instacomment_session_prefs",
)

class SessionRepository(private val context: Context) {

    private object Keys {
        val USER_ID = stringPreferencesKey("ig_user_id")
        val USERNAME = stringPreferencesKey("ig_username")
        val FULL_NAME = stringPreferencesKey("ig_full_name")
        val PROFILE_PIC = stringPreferencesKey("ig_profile_pic")
        val ENCRYPTED_COOKIE = stringPreferencesKey("ig_enc_cookie")
        val ENCRYPTED_CSRF = stringPreferencesKey("ig_enc_csrf")
        val CONNECTED_AT = longPreferencesKey("ig_connected_at")
    }

    val accountFlow: Flow<InstagramAccount?> = context.sessionDataStore.data.map { prefs ->
        val userId = prefs[Keys.USER_ID].orEmpty()
        val username = prefs[Keys.USERNAME].orEmpty()
        val encCookie = prefs[Keys.ENCRYPTED_COOKIE].orEmpty()
        val encCsrf = prefs[Keys.ENCRYPTED_CSRF].orEmpty()
        val cookie = SessionCrypto.decrypt(encCookie)
        val csrf = SessionCrypto.decrypt(encCsrf)

        if (userId.isBlank() || username.isBlank() || cookie.isBlank()) {
            null
        } else {
            InstagramAccount(
                userId = userId,
                username = username,
                fullName = prefs[Keys.FULL_NAME].orEmpty(),
                profilePicUrl = prefs[Keys.PROFILE_PIC].orEmpty(),
                sessionCookie = cookie,
                csrfToken = csrf,
                connectedAtMillis = prefs[Keys.CONNECTED_AT] ?: 0L,
            )
        }
    }

    suspend fun saveAccount(account: InstagramAccount) {
        val encCookie = SessionCrypto.encrypt(account.sessionCookie)
        val encCsrf = SessionCrypto.encrypt(account.csrfToken)
        if (encCookie.isBlank()) {
            throw IllegalStateException("خطا در رمزنگاری امن نشست کاربری")
        }
        context.sessionDataStore.edit { prefs ->
            prefs[Keys.USER_ID] = account.userId
            prefs[Keys.USERNAME] = account.username
            prefs[Keys.FULL_NAME] = account.fullName
            prefs[Keys.PROFILE_PIC] = account.profilePicUrl
            prefs[Keys.ENCRYPTED_COOKIE] = encCookie
            prefs[Keys.ENCRYPTED_CSRF] = encCsrf
            prefs[Keys.CONNECTED_AT] = account.connectedAtMillis
        }
    }

    suspend fun clearAccount() {
        context.sessionDataStore.edit { it.clear() }
    }
}
