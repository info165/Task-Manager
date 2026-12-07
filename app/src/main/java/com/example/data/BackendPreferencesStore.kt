package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.backendPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
  name = "funscholar_backend_prefs",
)

data class LocalBackendPreferences(
  val storedBackendServiceUrl: String? = null,
  val webhookEndpoint: String = "",
  val businessPhoneNumber: String = "",
  val autoSendOnTaskAssign: Boolean? = null,
  val darkModeEnabled: Boolean = false,
) {
  val effectiveBackendServiceUrl: String
    get() = (storedBackendServiceUrl ?: BackendPreferencesStore.DEFAULT_CLOUD_RUN_BACKEND_URL)
      .trim()
      .trimEnd('/')
}

/**
 * Persists non-secret Cloud Run endpoint settings and UI theme locally using Jetpack DataStore.
 * Never stores Meta access tokens, app secrets, verify tokens, or API keys.
 */
class BackendPreferencesStore(
  context: Context,
) {
  private val dataStore = context.applicationContext.backendPrefsDataStore

  val configFlow: Flow<LocalBackendPreferences> = dataStore.data.map { prefs ->
    LocalBackendPreferences(
      storedBackendServiceUrl = prefs[KEY_BACKEND_URL]?.trim()?.trimEnd('/'),
      webhookEndpoint = prefs[KEY_WEBHOOK_ENDPOINT].orEmpty().trim(),
      businessPhoneNumber = prefs[KEY_BUSINESS_PHONE].orEmpty().trim(),
      autoSendOnTaskAssign = prefs[KEY_AUTO_SEND_WHATSAPP],
      darkModeEnabled = prefs[KEY_DARK_MODE_ENABLED] ?: false,
    )
  }

  suspend fun getPreferences(): LocalBackendPreferences = configFlow.first()

  suspend fun setDarkModeEnabled(enabled: Boolean) {
    dataStore.edit { prefs ->
      prefs[KEY_DARK_MODE_ENABLED] = enabled
    }
  }

  suspend fun saveSettings(
    backendServiceUrl: String,
    webhookEndpoint: String,
    businessPhoneNumber: String,
    autoSendOnTaskAssign: Boolean,
  ) {
    dataStore.edit { prefs ->
      prefs[KEY_BACKEND_URL] = backendServiceUrl.trim().trimEnd('/')
      prefs[KEY_WEBHOOK_ENDPOINT] = webhookEndpoint.trim()
      prefs[KEY_BUSINESS_PHONE] = businessPhoneNumber.trim()
      prefs[KEY_AUTO_SEND_WHATSAPP] = autoSendOnTaskAssign
    }
  }

  companion object {
    const val DEFAULT_CLOUD_RUN_BACKEND_URL =
      "https://funscholar-whatsapp-backend-yrxihegqaa-el.a.run.app"

    private val KEY_BACKEND_URL = stringPreferencesKey("backend_service_url")
    private val KEY_WEBHOOK_ENDPOINT = stringPreferencesKey("webhook_endpoint")
    private val KEY_BUSINESS_PHONE = stringPreferencesKey("business_phone_number")
    private val KEY_AUTO_SEND_WHATSAPP = booleanPreferencesKey("auto_send_on_task_assign")
    private val KEY_DARK_MODE_ENABLED = booleanPreferencesKey("dark_mode_enabled")
  }
}
