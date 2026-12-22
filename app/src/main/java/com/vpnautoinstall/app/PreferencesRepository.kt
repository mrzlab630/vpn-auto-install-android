package com.vpnautoinstall.app

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.vpnautoinstall.core.model.VaultSettings
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.policy by preferencesDataStore(name = "vault_policy")

class PreferencesRepository(context: Context) {
    private val store = context.applicationContext.policy
    private val secure = booleanPreferencesKey("secure_screen")
    private val timeout = intPreferencesKey("auto_lock_seconds")

    val settings: Flow<VaultSettings> = store.data.map { preferences ->
        VaultSettings(
            secureScreen = preferences[secure] ?: true,
            autoLockSeconds = preferences[timeout]?.takeIf { it in VaultSettings.timeouts } ?: 0,
        )
    }.catch { error ->
        if (error !is IOException) throw error
        emit(VaultSettings())
    }

    suspend fun setSecureScreen(enabled: Boolean) {
        store.edit { it[secure] = enabled }
    }

    suspend fun setAutoLock(seconds: Int) {
        require(seconds in VaultSettings.timeouts)
        store.edit { it[timeout] = seconds }
    }
}
