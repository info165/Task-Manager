package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.auth.AuthFeatureFlags
import com.example.auth.EmailAuthResult
import com.example.auth.EmailPasswordAuthenticator
import com.example.auth.FirebaseEmailPasswordAuthenticator
import com.example.auth.GoogleSignInButton
import com.example.auth.PasswordResetResult
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusSuccessContainer
import kotlinx.coroutines.launch

@Composable
fun LoginScreen(
  onAuthSuccess: () -> Unit,
  initialError: String? = null,
  onClearExternalError: () -> Unit = {},
  authenticator: EmailPasswordAuthenticator = remember { FirebaseEmailPasswordAuthenticator() },
  modifier: Modifier = Modifier,
) {
  val scope = rememberCoroutineScope()
  val focusManager = LocalFocusManager.current
  val keyboardController = LocalSoftwareKeyboardController.current

  var email by remember { mutableStateOf("") }
  var password by remember { mutableStateOf("") }
  var passwordVisible by remember { mutableStateOf(false) }
  var isSubmitting by remember { mutableStateOf(false) }
  var errorMessage by remember { mutableStateOf(initialError) }
  var infoMessage by remember { mutableStateOf<String?>(null) }

  var showResetDialog by remember { mutableStateOf(false) }
  var resetEmail by remember { mutableStateOf("") }
  var resetBusy by remember { mutableStateOf(false) }
  var resetError by remember { mutableStateOf<String?>(null) }

  LaunchedEffect(initialError) {
    if (initialError != null) {
      errorMessage = initialError
      infoMessage = null
    }
  }

  fun submitSignIn() {
    if (isSubmitting) return
    keyboardController?.hide()
    errorMessage = null
    infoMessage = null
    onClearExternalError()
    isSubmitting = true
    scope.launch {
      when (val res = authenticator.signIn(email, password)) {
        is EmailAuthResult.Success -> {
          isSubmitting = false
          onAuthSuccess()
        }
        is EmailAuthResult.Failure -> {
          isSubmitting = false
          errorMessage = res.message
        }
      }
    }
  }

  BoxWithConstraints(
    modifier = modifier
      .fillMaxSize()
      .background(MaterialTheme.colorScheme.background)
      .safeDrawingPadding()
      .imePadding(),
  ) {
    val viewportHeight = maxHeight
    val compactHeight = viewportHeight < 640.dp

    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier
        .fillMaxWidth()
        .defaultMinSize(minHeight = viewportHeight)
        .verticalScroll(rememberScrollState())
        .padding(
          horizontal = 24.dp,
          vertical = if (compactHeight) 8.dp else 28.dp,
        ),
    ) {
      // Top minimalist product identity
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier.padding(top = if (compactHeight) 0.dp else 8.dp),
      ) {
        Box(
          contentAlignment = Alignment.Center,
          modifier = Modifier
            .size(if (compactHeight) 28.dp else 34.dp)
            .clip(RoundedCornerShape(if (compactHeight) 8.dp else 10.dp))
            .background(MaterialTheme.colorScheme.primaryContainer),
        ) {
          Icon(
            imageVector = Icons.Rounded.TaskAlt,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(if (compactHeight) 16.dp else 20.dp),
          )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
          text = stringResource(R.string.app_name),
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.onBackground,
        )
      }

      if (!compactHeight) {
        Spacer(modifier = Modifier.weight(1f, fill = true))
        Spacer(modifier = Modifier.height(24.dp))
      } else {
        Spacer(modifier = Modifier.height(6.dp))
      }

      // Balanced central workspace column for phones and tablets
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
          .widthIn(max = 420.dp)
          .fillMaxWidth(),
      ) {
        Text(
          text = "Welcome back.",
          style = if (compactHeight) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.displaySmall,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.onBackground,
          textAlign = TextAlign.Center,
        )

        if (!compactHeight) {
          Spacer(modifier = Modifier.height(10.dp))
          Text(
            text = stringResource(R.string.app_subtitle),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
          )
          Spacer(modifier = Modifier.height(28.dp))
        } else {
          Spacer(modifier = Modifier.height(2.dp))
          Text(
            text = stringResource(R.string.app_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
          )
          Spacer(modifier = Modifier.height(8.dp))
        }

        Surface(
          shape = RoundedCornerShape(if (compactHeight) 18.dp else 24.dp),
          color = MaterialTheme.colorScheme.surface,
          tonalElevation = 0.dp,
          shadowElevation = 2.dp,
          border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
          ),
          modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(),
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(
                horizontal = if (compactHeight) 16.dp else 24.dp,
                vertical = if (compactHeight) 12.dp else 26.dp,
              ),
          ) {
            if (!compactHeight) {
              Text(
                text = "Sign in",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
              )

              Spacer(modifier = Modifier.height(4.dp))

              Text(
                text = "Use your company account credentials to continue.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }

            AnimatedVisibility(
              visible = errorMessage != null,
              enter = fadeIn(),
              exit = fadeOut(),
            ) {
              Column {
                Spacer(modifier = Modifier.height(if (compactHeight) 8.dp else 16.dp))
                LoginStatusNotice(
                  message = errorMessage.orEmpty(),
                  isError = true,
                  onDismiss = {
                    errorMessage = null
                    onClearExternalError()
                  },
                )
              }
            }

            AnimatedVisibility(
              visible = infoMessage != null,
              enter = fadeIn(),
              exit = fadeOut(),
            ) {
              Column {
                Spacer(modifier = Modifier.height(if (compactHeight) 8.dp else 16.dp))
                LoginStatusNotice(
                  message = infoMessage.orEmpty(),
                  isError = false,
                  onDismiss = { infoMessage = null },
                )
              }
            }

            Spacer(modifier = Modifier.height(if (compactHeight) 4.dp else 20.dp))

            OutlinedTextField(
              value = email,
              onValueChange = {
                email = it
                if (errorMessage != null) {
                  errorMessage = null
                  onClearExternalError()
                }
              },
              label = { Text("Company email") },
              leadingIcon = {
                Icon(
                  imageVector = Icons.Outlined.Email,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              },
              singleLine = true,
              enabled = !isSubmitting,
              keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Email,
                imeAction = ImeAction.Next,
              ),
              keyboardActions = KeyboardActions(
                onNext = { focusManager.moveFocus(FocusDirection.Down) },
              ),
              shape = RoundedCornerShape(14.dp),
              modifier = Modifier
                .fillMaxWidth()
                .testTag("email_input"),
            )

            Spacer(modifier = Modifier.height(if (compactHeight) 8.dp else 14.dp))

            OutlinedTextField(
              value = password,
              onValueChange = {
                password = it
                if (errorMessage != null) {
                  errorMessage = null
                  onClearExternalError()
                }
              },
              label = { Text("Password") },
              leadingIcon = {
                Icon(
                  imageVector = Icons.Outlined.Lock,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              },
              trailingIcon = {
                IconButton(
                  onClick = { passwordVisible = !passwordVisible },
                  enabled = !isSubmitting,
                ) {
                  Icon(
                    imageVector = if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = if (passwordVisible) "Hide password" else "Show password",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              },
              visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
              singleLine = true,
              enabled = !isSubmitting,
              keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
              ),
              keyboardActions = KeyboardActions(
                onDone = { submitSignIn() },
              ),
              shape = RoundedCornerShape(14.dp),
              modifier = Modifier
                .fillMaxWidth()
                .testTag("password_input"),
            )

            Row(
              horizontalArrangement = Arrangement.End,
              modifier = Modifier
                .fillMaxWidth()
                .padding(top = if (compactHeight) 0.dp else 4.dp),
            ) {
              TextButton(
                onClick = {
                  resetEmail = email.trim()
                  resetError = null
                  showResetDialog = true
                },
                enabled = !isSubmitting,
                modifier = Modifier.testTag("forgot_password_button"),
              ) {
                Text(
                  text = "Forgot password?",
                  style = MaterialTheme.typography.labelLarge,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
            }

            Spacer(modifier = Modifier.height(if (compactHeight) 2.dp else 10.dp))

            Button(
              onClick = { submitSignIn() },
              enabled = !isSubmitting,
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
              modifier = Modifier
                .fillMaxWidth()
                .height(if (compactHeight) 48.dp else 52.dp)
                .testTag("email_sign_in_button"),
            ) {
              if (isSubmitting) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.Center,
                ) {
                  CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                    strokeWidth = 2.dp,
                  )
                  Spacer(modifier = Modifier.width(12.dp))
                  Text(
                    text = "Signing in...",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                  )
                }
              } else {
                Text(
                  text = stringResource(R.string.sign_in_primary),
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.SemiBold,
                )
              }
            }

            // Google Sign-In code preserved and hidden behind AuthFeatureFlags.ENABLE_GOOGLE_SIGN_IN
            if (AuthFeatureFlags.ENABLE_GOOGLE_SIGN_IN) {
              Spacer(modifier = Modifier.height(16.dp))
              HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
              Spacer(modifier = Modifier.height(16.dp))
              GoogleSignInButton(
                onAuthStart = {
                  errorMessage = null
                  infoMessage = null
                  onClearExternalError()
                },
                onAuthSuccess = {
                  errorMessage = null
                  onClearExternalError()
                  onAuthSuccess()
                },
                onAuthError = { msg -> errorMessage = msg },
                onAuthCancelled = { msg -> errorMessage = msg },
              )
            }

            if (!compactHeight) {
              Spacer(modifier = Modifier.height(16.dp))
              Text(
                text = "Authorised employees only.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
              )
            }
          }
        }
      }

      if (!compactHeight) {
        Spacer(modifier = Modifier.height(24.dp))
        Spacer(modifier = Modifier.weight(1f, fill = true))
      } else {
        Spacer(modifier = Modifier.height(6.dp))
      }

      Text(
        text = "© Funscholar",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(bottom = if (compactHeight) 2.dp else 8.dp),
      )
    }
  }

  if (showResetDialog) {
    AlertDialog(
      onDismissRequest = { if (!resetBusy) showResetDialog = false },
      title = {
        Text(
          text = "Reset password",
          style = MaterialTheme.typography.titleLarge,
        )
      },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Text(
            text = "Enter your authorised company email address to receive a password reset link.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          OutlinedTextField(
            value = resetEmail,
            onValueChange = {
              resetEmail = it
              resetError = null
            },
            label = { Text("Company email") },
            singleLine = true,
            enabled = !resetBusy,
            keyboardOptions = KeyboardOptions(
              keyboardType = KeyboardType.Email,
              imeAction = ImeAction.Done,
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("reset_password_email_input"),
          )
          if (resetError != null) {
            Text(
              text = resetError!!,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.error,
            )
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            if (resetBusy) return@Button
            resetError = null
            resetBusy = true
            scope.launch {
              when (val res = authenticator.sendPasswordReset(resetEmail)) {
                is PasswordResetResult.Sent -> {
                  resetBusy = false
                  showResetDialog = false
                  errorMessage = null
                  infoMessage = "Password reset link sent to ${res.email}."
                }
                is PasswordResetResult.Failure -> {
                  resetBusy = false
                  resetError = res.message
                }
              }
            }
          },
          enabled = !resetBusy,
          modifier = Modifier.testTag("send_reset_email_button"),
        ) {
          Text(if (resetBusy) "Sending..." else "Send reset link")
        }
      },
      dismissButton = {
        TextButton(
          onClick = { showResetDialog = false },
          enabled = !resetBusy,
        ) {
          Text("Cancel")
        }
      },
    )
  }
}

@Composable
private fun LoginStatusNotice(
  message: String,
  isError: Boolean,
  onDismiss: () -> Unit,
) {
  val containerColor = if (isError) MaterialTheme.colorScheme.errorContainer else StatusSuccessContainer
  val contentColor = if (isError) MaterialTheme.colorScheme.onErrorContainer else StatusSuccess
  val borderColor = if (isError) {
    MaterialTheme.colorScheme.error.copy(alpha = 0.25f)
  } else {
    StatusSuccess.copy(alpha = 0.25f)
  }

  Surface(
    shape = RoundedCornerShape(14.dp),
    color = containerColor,
    border = BorderStroke(width = 1.dp, color = borderColor),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      verticalAlignment = Alignment.Top,
      modifier = Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
    ) {
      Icon(
        imageVector = if (isError) Icons.Outlined.ErrorOutline else Icons.Outlined.CheckCircle,
        contentDescription = if (isError) "Authentication error" else "Authentication notice",
        tint = if (isError) MaterialTheme.colorScheme.error else StatusSuccess,
        modifier = Modifier
          .padding(top = 1.dp)
          .size(18.dp),
      )
      Spacer(modifier = Modifier.width(10.dp))
      Text(
        text = message,
        style = MaterialTheme.typography.bodySmall,
        color = contentColor,
        modifier = Modifier.weight(1f),
      )
      IconButton(
        onClick = onDismiss,
        modifier = Modifier.size(32.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.Close,
          contentDescription = "Dismiss message",
          tint = contentColor,
          modifier = Modifier.size(16.dp),
        )
      }
    }
  }
}
