/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.firebase

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.util.Log
import android.util.Patterns
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.example.core.toFriendlyMessage
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import com.google.firebase.auth.userProfileChangeRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

object PendingRegistrationName {
    @Volatile
    private var pendingName: String? = null

    fun set(name: String) {
        pendingName = name.trim().takeIf { it.isNotEmpty() }?.take(80)
    }

    fun consume(): String? {
        val value = pendingName
        pendingName = null
        return value
    }
}

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

fun FirebaseUser.hasPasswordProvider(): Boolean =
    providerData.any { it.providerId == EmailAuthProvider.PROVIDER_ID }

fun FirebaseUser.hasGoogleProvider(): Boolean =
    providerData.any { it.providerId == GoogleAuthProvider.PROVIDER_ID }

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
): Job? {
    if (Firebase.auth.currentUser != null) {
        onAuthSuccess()
        return null
    }
    val activityContext = context.findActivity()
    if (activityContext == null) {
        onUnauthenticated()
        return null
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onUnauthenticated()
        return null
    }
    if (clientId.isBlank()) {
        onUnauthenticated()
        return null
    }
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()

    return scope.launch {
        try {
            val cred = credentialManager.getCredential(activityContext, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(
                    GoogleAuthProvider.getCredential(token, null)
                ).await()
                onAuthSuccess()
            } else {
                onUnauthenticated()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            onUnauthenticated()
        }
    }
}

internal suspend fun requestGoogleIdTokenCredential(
    activityContext: Activity,
    credentialManager: CredentialManager,
    clientId: String
): GoogleIdTokenCredential {
    val primaryRequest = GetCredentialRequest.Builder()
        .addCredentialOption(
            GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        )
        .build()

    val cred = try {
        credentialManager.getCredential(activityContext, primaryRequest).credential
    } catch (e: CancellationException) {
        throw e
    } catch (e: GetCredentialCancellationException) {
        throw e
    } catch (primaryError: GetCredentialException) {
        Log.w(
            "Auth",
            "Primary Sign-In with Google option failed (${primaryError.type}: ${primaryError.errorMessage}); trying general Google ID fallback.",
            primaryError
        )
        val fallbackRequest = GetCredentialRequest.Builder()
            .addCredentialOption(
                GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setServerClientId(clientId)
                    .setAutoSelectEnabled(false)
                    .build()
            )
            .build()
        credentialManager.getCredential(activityContext, fallbackRequest).credential
    }

    if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
        return GoogleIdTokenCredential.createFrom(cred.data)
    }
    throw IllegalStateException("Google returned an unexpected sign-in response (${cred.type}). Please try again.")
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {}
) {
    val activityContext = context.findActivity()
    if (activityContext == null) {
        onAuthError("Unable to start Google Sign-In from this screen context.")
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onAuthError("Google Sign-In configuration is unavailable right now. Please try Guest Mode.")
        return
    }
    if (clientId.isBlank()) {
        onAuthError("Google Sign-In configuration is incomplete. Please try Guest Mode.")
        return
    }

    scope.launch {
        try {
            val googleCred = requestGoogleIdTokenCredential(
                activityContext = activityContext,
                credentialManager = credentialManager,
                clientId = clientId
            )
            Firebase.auth.signInWithCredential(
                GoogleAuthProvider.getCredential(googleCred.idToken, null)
            ).await()
            onAuthSuccess()
        } catch (e: CancellationException) {
            throw e
        } catch (e: GetCredentialCancellationException) {
            val detail = e.errorMessage?.toString().orEmpty()
            Log.w("Auth", "Google Sign-In flow cancelled/rejected ($detail): ${e.message}", e)
            val looksLikeConfigOrServiceError = detail.contains("16:", true) ||
                detail.contains("developer", true) ||
                detail.contains("caller", true) ||
                detail.contains("unauthorized", true) ||
                detail.contains("token", true) ||
                detail.contains("account", true) ||
                detail.contains("284", true) ||
                detail.contains("reauth", true)
            if (looksLikeConfigOrServiceError) {
                onAuthError("Google Sign-In could not verify the account on this device ($detail). Ensure a Google account is signed into Android Settings or try Email / Guest Mode.")
            } else {
                onAuthCancelled()
            }
        } catch (e: NoCredentialException) {
            Log.w("Auth", "No Google account available for Credential Manager", e)
            onAuthError("No Google account was found on this device. Add a Google account in Android Settings or sign in with Email / Guest Mode.")
        } catch (e: GetCredentialUnsupportedException) {
            Log.w("Auth", "Credential Manager unsupported on this device", e)
            onAuthError("Google Sign-In service is unavailable on this device. Use Email Sign-In or Guest Mode.")
        } catch (e: Exception) {
            Log.e("Auth", "Google Sign-In failed", e)
            onAuthError(e.toFriendlyMessage("Google Sign-In failed. Please check your internet connection or use Email/Guest Mode."))
        }
    }
}

suspend fun reauthenticateWithGoogle(
    context: Context,
    credentialManager: CredentialManager,
    user: FirebaseUser
): Result<Unit> {
    return try {
        val activityContext = context.findActivity()
            ?: return Result.failure(IllegalStateException("Activity context required for re-authentication."))
        val clientId = context.getString(R.string.default_web_client_id)
        val googleCred = requestGoogleIdTokenCredential(
            activityContext = activityContext,
            credentialManager = credentialManager,
            clientId = clientId
        )
        user.reauthenticate(GoogleAuthProvider.getCredential(googleCred.idToken, null)).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: GetCredentialCancellationException) {
        Result.failure(IllegalStateException("Google verification was cancelled."))
    } catch (e: Exception) {
        Result.failure(IllegalStateException(mapFirebaseAuthError(e)))
    }
}

suspend fun signInWithEmailPassword(
    auth: FirebaseAuth,
    email: String,
    password: String
): Result<FirebaseUser> {
    val cleanEmail = email.trim()
    if (!Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
        return Result.failure(IllegalArgumentException("Enter a valid email address."))
    }
    if (password.length < 6) {
        return Result.failure(IllegalArgumentException("Password must be at least 6 characters."))
    }
    return try {
        val result = auth.signInWithEmailAndPassword(cleanEmail, password).await()
        val user = result.user
            ?: return Result.failure(IllegalStateException("Authentication succeeded but user record is empty."))
        Result.success(user)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(IllegalStateException(mapFirebaseAuthError(e)))
    }
}

suspend fun registerWithEmailPassword(
    auth: FirebaseAuth,
    fullName: String,
    email: String,
    password: String
): Result<FirebaseUser> {
    val cleanName = fullName.trim()
    val cleanEmail = email.trim()
    if (cleanName.length < 2) {
        return Result.failure(IllegalArgumentException("Enter your full name (at least 2 characters)."))
    }
    if (!Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
        return Result.failure(IllegalArgumentException("Enter a valid email address."))
    }
    if (password.length < 6) {
        return Result.failure(IllegalArgumentException("Password must be at least 6 characters."))
    }
    return try {
        PendingRegistrationName.set(cleanName)
        val result = auth.createUserWithEmailAndPassword(cleanEmail, password).await()
        val user = result.user
            ?: return Result.failure(IllegalStateException("Account created but user session is empty."))
        val profileUpdates = userProfileChangeRequest {
            displayName = cleanName.take(80)
        }
        runCatching { user.updateProfile(profileUpdates).await() }
        Result.success(user)
    } catch (e: CancellationException) {
        PendingRegistrationName.consume()
        throw e
    } catch (e: Exception) {
        PendingRegistrationName.consume()
        Result.failure(IllegalStateException(mapFirebaseAuthError(e)))
    }
}

suspend fun sendPasswordReset(
    auth: FirebaseAuth,
    email: String
): Result<Unit> {
    val cleanEmail = email.trim()
    if (!Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
        return Result.failure(IllegalArgumentException("Enter a valid email address to reset your password."))
    }
    return try {
        auth.sendPasswordResetEmail(cleanEmail).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(IllegalStateException(mapFirebaseAuthError(e)))
    }
}

suspend fun reauthenticateWithPassword(
    user: FirebaseUser,
    currentPassword: String
): Result<Unit> {
    val email = user.email.orEmpty()
    if (email.isBlank()) {
        return Result.failure(IllegalStateException("No email address associated with this account."))
    }
    if (currentPassword.isBlank()) {
        return Result.failure(IllegalArgumentException("Enter your current password to verify your identity."))
    }
    return try {
        val credential = EmailAuthProvider.getCredential(email, currentPassword)
        user.reauthenticate(credential).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(IllegalStateException(mapFirebaseAuthError(e)))
    }
}

suspend fun changeUserPassword(
    user: FirebaseUser,
    currentPassword: String,
    newPassword: String
): Result<Unit> {
    if (newPassword.length < 6) {
        return Result.failure(IllegalArgumentException("New password must be at least 6 characters."))
    }
    if (currentPassword == newPassword) {
        return Result.failure(IllegalArgumentException("New password must be different from your current password."))
    }
    reauthenticateWithPassword(user, currentPassword).getOrElse { return Result.failure(it) }
    return try {
        user.updatePassword(newPassword).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(IllegalStateException(mapFirebaseAuthError(e)))
    }
}

suspend fun syncFirebaseAuthProfile(
    user: FirebaseUser,
    fullName: String?,
    photoUrl: String?
) {
    runCatching {
        val request = userProfileChangeRequest {
            if (!fullName.isNullOrBlank()) displayName = fullName.trim().take(80)
            if (photoUrl != null) {
                photoUri = if (photoUrl.isBlank()) null else Uri.parse(photoUrl)
            }
        }
        user.updateProfile(request).await()
    }
}

fun signOut(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w("Auth", "Failed to clear credential state: ${e.message}")
            } finally {
                Firebase.auth.signOut()
                onSignOutComplete()
            }
        }
    }
}

fun mapFirebaseAuthError(error: Throwable): String {
    if (error is FirebaseAuthRecentLoginRequiredException) {
        return "For security reasons, please re-authenticate before completing this action."
    }
    if (error is FirebaseAuthException) {
        return when (error.errorCode) {
            "ERROR_INVALID_EMAIL" -> "Please enter a valid email address."
            "ERROR_WRONG_PASSWORD", "ERROR_INVALID_CREDENTIAL" ->
                "Incorrect email or password. Please verify and try again."
            "ERROR_USER_NOT_FOUND" -> "No account was found with that email address."
            "ERROR_USER_DISABLED" -> "This account has been disabled."
            "ERROR_EMAIL_ALREADY_IN_USE" -> "An account with this email already exists. Try signing in instead."
            "ERROR_WEAK_PASSWORD" -> "Password is too weak. Use at least 6 characters."
            "ERROR_OPERATION_NOT_ALLOWED" ->
                "Email/Password sign-in is not yet enabled in Firebase Console Authentication settings."
            "ERROR_TOO_MANY_REQUESTS" -> "Too many attempts. Please wait a moment and try again."
            "ERROR_NETWORK_REQUEST_FAILED" -> "Network error. Check your internet connection and try again."
            else -> error.localizedMessage ?: "Authentication error. Please try again."
        }
    }
    return error.toFriendlyMessage("Authentication request failed. Please try again.")
}
