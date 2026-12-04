package com.example.auth

import com.example.data.UnauthorizedAccountException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseUser
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

enum class AuthProviderMethod {
  EMAIL_PASSWORD,
  GOOGLE_CREDENTIAL_MANAGER,
  PHONE_OTP,
}

object AuthFeatureFlags {
  /**
   * Google Sign-In implementation in CredentialAuthHelper remains preserved in the codebase
   * and can be re-enabled once Firebase SHA-1 / OAuth client registration is resolved.
   */
  const val ENABLE_GOOGLE_SIGN_IN: Boolean = false

  /**
   * Reserved flag for future Firebase Phone Auth SMS OTP login.
   */
  const val ENABLE_PHONE_OTP: Boolean = false
}

sealed interface EmailAuthResult {
  data class Success(val user: FirebaseUser) : EmailAuthResult
  data class Failure(val message: String) : EmailAuthResult
}

sealed interface PasswordResetResult {
  data class Sent(val email: String) : PasswordResetResult
  data class Failure(val message: String) : PasswordResetResult
}

interface EmailPasswordAuthenticator {
  suspend fun signIn(email: String, password: String): EmailAuthResult
  suspend fun sendPasswordReset(email: String): PasswordResetResult
}

/**
 * Reserved contract for future Firebase Phone Authentication (SMS OTP) support.
 * Intentionally inactive until SMS OTP is enabled.
 */
interface PhoneOtpAuthenticator {
  val isEnabled: Boolean
  suspend fun startPhoneVerification(phoneE164: String): Result<String>
  suspend fun verifyOtpCode(verificationId: String, smsCode: String): Result<FirebaseUser>
}

class PhoneOtpPlaceholderAuthenticator : PhoneOtpAuthenticator {
  override val isEnabled: Boolean = AuthFeatureFlags.ENABLE_PHONE_OTP

  override suspend fun startPhoneVerification(phoneE164: String): Result<String> {
    return Result.failure(
      IllegalStateException("Mobile OTP sign-in is not yet activated.")
    )
  }

  override suspend fun verifyOtpCode(verificationId: String, smsCode: String): Result<FirebaseUser> {
    return Result.failure(
      IllegalStateException("Mobile OTP verification is not yet activated.")
    )
  }
}

class FirebaseEmailPasswordAuthenticator(
  private val firebaseAuth: FirebaseAuth = FirebaseAuth.getInstance(),
) : EmailPasswordAuthenticator {

  override suspend fun signIn(email: String, password: String): EmailAuthResult {
    val cleanEmail = email.trim()
    if (cleanEmail.isEmpty() || !cleanEmail.contains("@")) {
      return EmailAuthResult.Failure("Enter a valid company email address.")
    }
    if (password.isEmpty()) {
      return EmailAuthResult.Failure("Enter your password to continue.")
    }

    return try {
      val result = firebaseAuth.signInWithEmailAndPassword(cleanEmail, password).await()
      val user = result.user ?: firebaseAuth.currentUser
      if (user == null) {
        EmailAuthResult.Failure("Authentication failed. Please try again.")
      } else if (user.email.isNullOrBlank()) {
        firebaseAuth.signOut()
        EmailAuthResult.Failure("Account not authorised: Email address is missing.")
      } else {
        EmailAuthResult.Success(user)
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      EmailAuthResult.Failure(mapEmailAuthError(e))
    }
  }

  override suspend fun sendPasswordReset(email: String): PasswordResetResult {
    val cleanEmail = email.trim()
    if (cleanEmail.isEmpty() || !cleanEmail.contains("@")) {
      return PasswordResetResult.Failure("Enter your company email address first.")
    }
    return try {
      firebaseAuth.sendPasswordResetEmail(cleanEmail).await()
      PasswordResetResult.Sent(cleanEmail)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      PasswordResetResult.Failure(mapEmailAuthError(e))
    }
  }
}

internal fun mapEmailAuthError(throwable: Throwable): String {
  if (throwable is UnauthorizedAccountException) {
    return throwable.message ?: "Account not authorised."
  }

  val chain = generateSequence(throwable) { it.cause }.toList()
  val combinedLower = chain.mapNotNull { it.message }.joinToString(" | ").lowercase()

  if (chain.any { it is FirebaseNetworkException || it is IOException } ||
    combinedLower.contains("network error") ||
    combinedLower.contains("network_request_failed") ||
    combinedLower.contains("timeout") ||
    combinedLower.contains("unable to resolve host")
  ) {
    return "Network error: Unable to reach Firebase Authentication. Check your internet connection and try again."
  }

  val authEx = chain.filterIsInstance<FirebaseAuthException>().firstOrNull()
  if (authEx != null) {
    return when (authEx.errorCode) {
      "ERROR_USER_DISABLED" ->
        "Account disabled: This employee account has been disabled. Contact your administrator."
      "ERROR_INVALID_CREDENTIAL",
      "ERROR_WRONG_PASSWORD",
      "ERROR_USER_NOT_FOUND",
      "ERROR_INVALID_EMAIL",
      -> "Invalid email or password. Check your company credentials and try again."
      "ERROR_TOO_MANY_REQUESTS" ->
        "Too many failed sign-in attempts. Wait a moment and try again."
      "ERROR_OPERATION_NOT_ALLOWED" ->
        "Email/Password sign-in is not enabled in Firebase Authentication yet."
      "ERROR_NETWORK_REQUEST_FAILED" ->
        "Network error: Unable to connect to Firebase Authentication."
      else ->
        authEx.localizedMessage ?: "Authentication failed (${authEx.errorCode})."
    }
  }

  if (chain.any { it is FirebaseAuthInvalidUserException }) {
    return if (combinedLower.contains("disabled")) {
      "Account disabled: This employee account has been disabled. Contact your administrator."
    } else {
      "Invalid email or password. Check your company credentials and try again."
    }
  }

  if (chain.any { it is FirebaseAuthInvalidCredentialsException }) {
    return "Invalid email or password. Check your company credentials and try again."
  }

  return throwable.localizedMessage ?: "Authentication failed. Please try again."
}
