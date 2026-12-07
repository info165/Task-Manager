package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.example.data.BackendPreferencesStore
import com.example.data.LocalBackendPreferences
import com.example.ui.navigation.AppContent
import com.example.ui.theme.FunscholarTheme

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      val prefsStore = remember { BackendPreferencesStore(applicationContext) }
      val prefs by prefsStore.configFlow.collectAsState(initial = LocalBackendPreferences())
      FunscholarTheme(darkTheme = prefs.darkModeEnabled) {
        AppContent()
      }
    }
  }
}
