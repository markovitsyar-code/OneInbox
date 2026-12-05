package com.oneinbox.app.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.store by preferencesDataStore("oneinbox")

class SettingsStore(private val context: Context) {
    /** Called after the user changes settings or lists (stamped for Google Drive sync). */
    var onUserChange: (String) -> Unit = {}
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val kSettings = stringPreferencesKey("settings")
    private val kUser = stringPreferencesKey("user")

    val settings: Flow<Settings> = context.store.data.map { p ->
        p[kSettings]?.let { runCatching { json.decodeFromString<Settings>(it) }.getOrNull() } ?: Settings()
    }
    val user: Flow<UserData> = context.store.data.map { p ->
        p[kUser]?.let { runCatching { json.decodeFromString<UserData>(it) }.getOrNull() } ?: UserData()
    }

    suspend fun current() = settings.first()
    suspend fun currentUser() = user.first()

    suspend fun update(f: (Settings) -> Settings) { updateQuietly(f); onUserChange(com.oneinbox.app.cloud.SyncStamps.SETTINGS) }
    suspend fun updateUser(f: (UserData) -> UserData) { updateUserQuietly(f); onUserChange(com.oneinbox.app.cloud.SyncStamps.USER) }

    /** A change from sync (not stamped again). */
    suspend fun updateQuietly(f: (Settings) -> Settings) {
        context.store.edit { p ->
            val cur = p[kSettings]?.let { runCatching { json.decodeFromString<Settings>(it) }.getOrNull() } ?: Settings()
            p[kSettings] = json.encodeToString(f(cur))
        }
    }

    suspend fun updateUserQuietly(f: (UserData) -> UserData) {
        context.store.edit { p ->
            val cur = p[kUser]?.let { runCatching { json.decodeFromString<UserData>(it) }.getOrNull() } ?: UserData()
            p[kUser] = json.encodeToString(f(cur))
        }
    }

    suspend fun exportJson(): String = json.encodeToString(mapOf("settings" to json.encodeToString(current()), "user" to json.encodeToString(currentUser())))
}
