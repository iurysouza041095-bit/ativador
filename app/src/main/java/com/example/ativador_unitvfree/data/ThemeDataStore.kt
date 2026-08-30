package com.example.ativador_unitvfree.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// Cria uma instância do DataStore para o app
private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class ThemeDataStore(context: Context) {

    private val dataStore = context.dataStore

    // Define a chave para salvar a preferência do tema escuro
    private val isDarkThemeKey = booleanPreferencesKey("is_dark_theme")

    // Expõe um Flow para observar a preferência do tema
    val isDarkTheme: Flow<Boolean?> = dataStore.data.map {
        it[isDarkThemeKey]
    }

    // Salva a preferência do tema
    suspend fun saveThemePreference(isDarkTheme: Boolean) {
        dataStore.edit {
            it[isDarkThemeKey] = isDarkTheme
        }
    }
}
