package com.example.auth

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.Credential
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.example.data.UnauthorizedAccountException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.Firebase
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private const val TAG = "Auth"

internal fun resolveValidatedWebClientId(context: Context): String? {
  val clientId = runCatching { context.getString(R.string.default_web_client_id).trim() }.getOrNull()
  if (clientId.isNullOrBlank() || !clientId.endsWith(".apps.googleusercontent.com")) {
    return null
  }
  return clientId
}

internal fun mapGoogleAuthError(throwable: Throwable): String {
  if (throwable is UnauthorizedAccountException) {
    return throwable.message ?: "Account not authorised."
  }

  val chain = generateSequence(throwable) { it.cause }.toList()
  val combinedMessages = chain.mapNotNull { it.message }.joinToString(" | ")
  val lower = combinedMessages.lowercase()

  if (chain.any { it is GetCredentialCancellationException } ||
    lower.contains("cancelled") ||
    lower.contains("canceled")
  ) {
    return "Sign-in was cancelled. Tap Continue with Google to try again."
  }

  if (chain.any { it is FirebaseNetworkException || it is IOException } ||
    lower.contains("network") ||
    lower.contains("timeout") ||
    lower.contains("unable to resolve host") ||
    lower.contains("7:")
  ) {
    return "Network failure: Unable to reach Google authentication services. Check your connection and try again."
  }

  if (chain.any { it is GetCredentialProviderConfigurationException } ||
    lower.contains("28444") ||
    lower.contains("developer console is not set up correctly") ||
    lower.contains("developer_error") ||
    lower.contains("sha-1") ||
    lower.contains("10:")
  ) {
    return "Missing SHA-1 or OAuth client setup [28444]: Register the signing SHA-1 for package com.aistudio.funscholar.tmvkqr in Firebase project task-manager-516610 and update google-services.json."
  }

  val firebaseAuthEx = chain.filterIsInstance<FirebaseAuthException>().firstOrNull()
  if (firebaseAuthEx != null) {
    return when (firebaseAuthEx.errorCode) {
      "ERROR_OPERATION_NOT_ALLOWED" ->
        "OAuth configuration failure: Google Sign-In provider is disabled in Firebase Authentication."
      "ERROR_USER_DISABLED" ->
        "Account not authorised: This Google account has been disabled by an administrator."
      "ERROR_INVALID_CREDENTIAL" ->
        "Firebase authentication failure: Google ID token was rejected. Verify default_web_client_id matches Firebase Web OAuth Client ID."
      "ERROR_NETWORK_REQUEST_FAILED" ->
        "Network failure: Could not verify credentials with Firebase Authentication."
      else ->
        "Firebase authentication failure (${firebaseAuthEx.errorCode}): ${firebaseAuthEx.localizedMessage ?: "Please try again."}"
    }
  }

  if (chain.any { it is GoogleIdTokenParsingException } ||
    lower.contains("client_id") ||
    lower.contains("invalid_audience") ||
    lower.contains("oauth") ||
    lower.contains("default_web_client_id")
  ) {
    return "OAuth configuration failure: Verify the Web OAuth Client ID (default_web_client_id) in google-services.json and Google Cloud Console."
  }

  if (chain.any { it is NoCredentialException }) {
    return "No Google account available on this device. Add a Google account in device Settings or verify SHA-1 registration in Firebase."
  }

  if (chain.any { it is GetCredentialException }) {
    return "Google Sign-In error: ${throwable.localizedMessage ?: "Unable to complete Google authentication."}"
  }

  return throwable.localizedMessage ?: "Authentication failed. Please try again."
}

private suspend fun signInWithGoogleCredential(credential: Credential) {
  if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
    val googleCred = GoogleIdTokenCredential.createFrom(credential.data)
    val token = googleCred.idToken
    if (token.isBlank()) {
      throw IllegalStateException("OAuth configuration failure: Empty Google ID token returned.")
    }
    val firebaseCred = GoogleAuthProvider.getCredential(token, null)
    val authResult = Firebase.auth.signInWithCredential(firebaseCred).await()
    val user = authResult.user ?: Firebase.auth.currentUser
      ?: throw IllegalStateException("Firebase authentication failure: No authenticated user returned.")
    if (user.email.isNullOrBlank()) {
      Firebase.auth.signOut()
      throw UnauthorizedAccountException("Account not authorised: Google account email is missing.")
    }
  } else {
    throw IllegalStateException("OAuth configuration failure: Unexpected credential type returned.")
  }
}

fun attemptAutoSignIn(
  context: Context,
  credentialManager: CredentialManager,
  onAuthSuccess: () -> Unit,
  onUnauthenticated: () -> Unit,
  scope: CoroutineScope,
) {
  if (Firebase.auth.currentUser != null) {
    onAuthSuccess()
    return
  }
  val clientId = resolveValidatedWebClientId(context)
  if (clientId == null) {
    Log.w(TAG, "Auto sign-in skipped: default_web_client_id missing or invalid")
    onUnauthenticated()
    return
  }
  val googleIdOption = GetGoogleIdOption.Builder()
    .setFilterByAuthorizedAccounts(true)
    .setServerClientId(clientId)
    .setAutoSelectEnabled(true)
    .build()
  val request = GetCredentialRequest.Builder()
    .addCredentialOption(googleIdOption)
    .build()
  scope.launch {
    try {
      val cred = credentialManager.getCredential(context, request).credential
      signInWithGoogleCredential(cred)
      onAuthSuccess()
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Log.i(TAG, "Silent auto sign-in unavailable: ${e.message}")
      onUnauthenticated()
    }
  }
}

@Composable
fun GoogleSignInButton(
  onAuthSuccess: () -> Unit,
  onAuthError: (String) -> Unit,
  onAuthStart: () -> Unit = {},
  onAuthCancelled: (String) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val credentialManager = remember(context) { CredentialManager.create(context) }
  var isLoading by remember { mutableStateOf(false) }

  Button(
    onClick = {
      if (!isLoading) {
        isLoading = true
        onAuthStart()
        onGoogleSignInClicked(
          context = context,
          credentialManager = credentialManager,
          onAuthSuccess = {
            isLoading = false
            onAuthSuccess()
          },
          onAuthError = { msg ->
            isLoading = false
            onAuthError(msg)
          },
          scope = scope,
          onAuthCancelled = { msg ->
            isLoading = false
            onAuthCancelled(msg)
          },
        )
      }
    },
    enabled = !isLoading,
    shape = RoundedCornerShape(14.dp),
    colors = ButtonDefaults.buttonColors(
      containerColor = MaterialTheme.colorScheme.primary,
      contentColor = MaterialTheme.colorScheme.onPrimary,
      disabledContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
      disabledContentColor = MaterialTheme.colorScheme.onPrimary,
    ),
    elevation = ButtonDefaults.buttonElevation(
      defaultElevation = 1.dp,
      pressedElevation = 0.dp,
      disabledElevation = 0.dp,
    ),
    modifier = modifier
      .fillMaxWidth()
      .height(52.dp)
      .testTag("google_sign_in_button"),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.Center,
    ) {
      if (isLoading) {
        CircularProgressIndicator(
          modifier = Modifier.size(20.dp),
          color = MaterialTheme.colorScheme.onPrimary,
          strokeWidth = 2.dp,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
          text = "Signing in...",
          style = MaterialTheme.typography.labelLarge,
        )
      } else {
        Box(
          contentAlignment = Alignment.Center,
          modifier = Modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(Color.White),
        ) {
          Text(
            text = "G",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
          )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
          text = stringResource(R.string.sign_in_google),
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
        )
      }
    }
  }
}

fun onGoogleSignInClicked(
  context: Context,
  credentialManager: CredentialManager,
  onAuthSuccess: () -> Unit,
  onAuthError: (String) -> Unit,
  scope: CoroutineScope,
  onAuthCancelled: (String) -> Unit = {},
) {
  val clientId = resolveValidatedWebClientId(context)
  if (clientId == null) {
    onAuthError(
      "OAuth configuration failure: Web OAuth Client ID (default_web_client_id) is missing or invalid in google-services.json."
    )
    return
  }
  val activity = context as? Activity
  if (activity == null) {
    onAuthError("OAuth configuration failure: Unable to resolve Activity context for Google Sign-In.")
    return
  }

  val signInWithGoogleOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
  val primaryRequest = GetCredentialRequest.Builder()
    .addCredentialOption(signInWithGoogleOption)
    .build()

  scope.launch {
    try {
      val credential = try {
        credentialManager.getCredential(activity, primaryRequest).credential
      } catch (_: NoCredentialException) {
        // Sequential single-option fallback via GetGoogleIdOption (one option per GetCredentialRequest for API 36 safety).
        val googleIdOption = GetGoogleIdOption.Builder()
          .setFilterByAuthorizedAccounts(false)
          .setServerClientId(clientId)
          .setAutoSelectEnabled(false)
          .build()
        val fallbackRequest = GetCredentialRequest.Builder()
          .addCredentialOption(googleIdOption)
          .build()
        credentialManager.getCredential(activity, fallbackRequest).credential
      }

      signInWithGoogleCredential(credential)
      onAuthSuccess()
    } catch (e: CancellationException) {
      throw e
    } catch (e: GetCredentialCancellationException) {
      Log.w(TAG, "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
      onAuthCancelled("Sign-in was cancelled. Tap Continue with Google to try again.")
    } catch (e: Exception) {
      Log.e(TAG, "Google Sign-In failed", e)
      onAuthError(mapGoogleAuthError(e))
    }
  }
}

fun signOut(
  credentialManager: CredentialManager,
  scope: CoroutineScope,
  onSignOutComplete: () -> Unit = {},
) {
  scope.launch {
    withContext(NonCancellable) {
      try {
        credentialManager.clearCredentialState(ClearCredentialStateRequest())
      } catch (e: Exception) {
        Log.w(TAG, "Failed to clear credential state: ${e.message}")
      } finally {
        Firebase.auth.signOut()
        onSignOutComplete()
      }
    }
  }
}
