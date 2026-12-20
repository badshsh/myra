/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.authentication

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MarkEmailRead
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.R
import com.example.firebase.attemptAutoSignIn
import com.example.firebase.onGoogleSignInClicked
import com.example.firebase.registerWithEmailPassword
import com.example.firebase.sendPasswordReset
import com.example.firebase.signInWithEmailPassword
import com.example.presentation.components.MyraBackdrop
import com.example.presentation.components.MyraFloatingButton
import com.example.presentation.components.MyraFloatingCircleButton
import com.example.presentation.components.MyraFloatingOutlinedButton
import com.example.presentation.components.MyraGlassCard
import com.example.presentation.components.MyraLogoBadge
import com.example.presentation.components.MyraPrimaryButton
import com.example.presentation.components.StatusBadgePill
import com.example.ui.theme.myraColors
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

enum class AuthSubScreen {
    WELCOME,
    LOGIN,
    CREATE_ACCOUNT,
    FORGOT_PASSWORD,
    EMAIL_VERIFICATION
}

@Composable
fun AuthFlowHost(
    onAuthSuccess: () -> Unit,
    onGuestSignIn: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var subScreen by remember { mutableStateOf(AuthSubScreen.WELCOME) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var successMessage by remember { mutableStateOf<String?>(null) }
    var manualActionStarted by remember { mutableStateOf(false) }
    var autoSignInJob by remember { mutableStateOf<Job?>(null) }

    BackHandler(enabled = subScreen != AuthSubScreen.WELCOME && !isLoading) {
        errorMessage = null
        successMessage = null
        subScreen = when (subScreen) {
            AuthSubScreen.LOGIN -> AuthSubScreen.WELCOME
            AuthSubScreen.CREATE_ACCOUNT,
            AuthSubScreen.FORGOT_PASSWORD,
            AuthSubScreen.EMAIL_VERIFICATION -> AuthSubScreen.LOGIN
            AuthSubScreen.WELCOME -> AuthSubScreen.WELCOME
        }
    }

    LaunchedEffect(Unit) {
        autoSignInJob = attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = {
                if (!manualActionStarted) {
                    onAuthSuccess()
                }
            },
            onUnauthenticated = {},
            scope = scope
        )
    }

    fun triggerGoogleSignIn() {
        if (isLoading) return
        autoSignInJob?.cancel()
        autoSignInJob = null
        manualActionStarted = true
        errorMessage = null
        successMessage = null
        isLoading = true
        onGoogleSignInClicked(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = {
                isLoading = false
                onAuthSuccess()
            },
            onAuthError = { msg ->
                isLoading = false
                errorMessage = msg
            },
            scope = scope,
            onAuthCancelled = {
                isLoading = false
                errorMessage = "Google Sign-In was cancelled or no Google account responded. Select a Google account, or use Email / Guest Mode."
            }
        )
    }

    fun triggerEmailSignIn(email: String, password: String) {
        if (isLoading) return
        manualActionStarted = true
        errorMessage = null
        successMessage = null
        isLoading = true
        scope.launch {
            signInWithEmailPassword(Firebase.auth, email, password).fold(
                onSuccess = {
                    isLoading = false
                    onAuthSuccess()
                },
                onFailure = { err ->
                    isLoading = false
                    errorMessage = err.message ?: "Sign in failed."
                }
            )
        }
    }

    fun triggerEmailSignUp(fullName: String, email: String, password: String, confirmPassword: String) {
        if (isLoading) return
        if (password != confirmPassword) {
            errorMessage = "Passwords do not match."
            return
        }
        manualActionStarted = true
        errorMessage = null
        successMessage = null
        isLoading = true
        scope.launch {
            registerWithEmailPassword(Firebase.auth, fullName, email, password).fold(
                onSuccess = {
                    isLoading = false
                    onAuthSuccess()
                },
                onFailure = { err ->
                    isLoading = false
                    errorMessage = err.message ?: "Registration failed."
                }
            )
        }
    }

    fun triggerPasswordReset(email: String) {
        if (isLoading) return
        errorMessage = null
        successMessage = null
        isLoading = true
        scope.launch {
            sendPasswordReset(Firebase.auth, email).fold(
                onSuccess = {
                    isLoading = false
                    successMessage = "Password reset link sent to ${email.trim()}. Check your email inbox."
                },
                onFailure = { err ->
                    isLoading = false
                    errorMessage = err.message ?: "Failed to send password reset email."
                }
            )
        }
    }

    fun triggerGuestSignIn() {
        if (isLoading) return
        manualActionStarted = true
        errorMessage = null
        successMessage = null
        onGuestSignIn()
    }

    MyraBackdrop {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
            contentAlignment = Alignment.Center
        ) {
            AnimatedContent(
                targetState = subScreen,
                label = "authSubScreen",
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 560.dp)
            ) { screen ->
                when (screen) {
                    AuthSubScreen.WELCOME -> WelcomeAuthScreen(
                        onGetStarted = {
                            errorMessage = null
                            successMessage = null
                            subScreen = AuthSubScreen.LOGIN
                        },
                        onDirectGoogleSignIn = ::triggerGoogleSignIn,
                        onGuestSignIn = ::triggerGuestSignIn,
                        isLoading = isLoading,
                        errorMessage = errorMessage
                    )
                    AuthSubScreen.LOGIN -> LoginScreen(
                        isLoading = isLoading,
                        errorMessage = errorMessage,
                        onBack = {
                            errorMessage = null
                            successMessage = null
                            subScreen = AuthSubScreen.WELCOME
                        },
                        onEmailSignIn = ::triggerEmailSignIn,
                        onGoogleSignIn = ::triggerGoogleSignIn,
                        onGuestSignIn = ::triggerGuestSignIn,
                        onCreateAccount = {
                            errorMessage = null
                            successMessage = null
                            subScreen = AuthSubScreen.CREATE_ACCOUNT
                        },
                        onForgotPassword = {
                            errorMessage = null
                            successMessage = null
                            subScreen = AuthSubScreen.FORGOT_PASSWORD
                        },
                        onEmailVerificationInfo = {
                            errorMessage = null
                            successMessage = null
                            subScreen = AuthSubScreen.EMAIL_VERIFICATION
                        }
                    )
                    AuthSubScreen.CREATE_ACCOUNT -> CreateAccountScreen(
                        isLoading = isLoading,
                        errorMessage = errorMessage,
                        onBack = {
                            errorMessage = null
                            subScreen = AuthSubScreen.LOGIN
                        },
                        onCreateEmailAccount = ::triggerEmailSignUp,
                        onGoogleSignIn = ::triggerGoogleSignIn,
                        onGuestSignIn = ::triggerGuestSignIn
                    )
                    AuthSubScreen.FORGOT_PASSWORD -> ForgotPasswordScreen(
                        isLoading = isLoading,
                        errorMessage = errorMessage,
                        successMessage = successMessage,
                        onBack = {
                            errorMessage = null
                            successMessage = null
                            subScreen = AuthSubScreen.LOGIN
                        },
                        onSendReset = ::triggerPasswordReset,
                        onGoogleSignIn = ::triggerGoogleSignIn
                    )
                    AuthSubScreen.EMAIL_VERIFICATION -> ProviderGuidanceScreen(
                        title = "Verified Identity & Security",
                        subtitle = "Firebase Authentication & App Check protection",
                        icon = Icons.Rounded.MarkEmailRead,
                        body = "Google Sign-In verifies your email automatically. If you register with Email & Password, you can send or check verification anytime from your Profile screen.",
                        secondaryNote = "Every account stores its profile and chat history under your isolated Firebase UID.",
                        primaryActionText = "Sign In with Google",
                        isLoading = isLoading,
                        errorMessage = errorMessage,
                        onBack = {
                            errorMessage = null
                            subScreen = AuthSubScreen.LOGIN
                        },
                        onPrimaryAction = ::triggerGoogleSignIn,
                        onGuestSignIn = ::triggerGuestSignIn
                    )
                }
            }
        }
    }
}

@Composable
private fun WelcomeAuthScreen(
    onGetStarted: () -> Unit,
    onDirectGoogleSignIn: () -> Unit,
    onGuestSignIn: () -> Unit,
    isLoading: Boolean,
    errorMessage: String?
) {
    val myra = MaterialTheme.myraColors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(26.dp))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_myra_nebula),
                    contentDescription = "MYRA neural nebula illustration",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Transparent,
                                    MaterialTheme.colorScheme.background.copy(alpha = 0.85f)
                                )
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 12.dp)
                ) {
                    StatusBadgePill(
                        label = "MYRA 3.1 FLASH-LITE + LIVE AUDIO",
                        accentColor = Color(0xFF38BDF8)
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            MyraLogoBadge(size = 64.dp, pulse = true)
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Meet MYRA",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Your futuristic AI companion for ultra-low-latency text, code, vision, and real-time MYRA Live voice.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(20.dp))

            MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                FeatureHighlightRow(
                    icon = Icons.Rounded.Bolt,
                    title = "Low-Latency Text & Vision",
                    subtitle = "Streaming Markdown, code blocks, and camera vision analysis with MYRA 3.1 Flash-Lite",
                    tint = myra.accentSecondary
                )
                Spacer(modifier = Modifier.height(14.dp))
                FeatureHighlightRow(
                    icon = Icons.Rounded.GraphicEq,
                    title = "MYRA Live Voice Orb",
                    subtitle = "Bidirectional real-time audio with instant interruption & voice presets",
                    tint = myra.accentPrimary
                )
                Spacer(modifier = Modifier.height(14.dp))
                FeatureHighlightRow(
                    icon = Icons.Rounded.Security,
                    title = "Zero-Trust Cloud & Profile Sync",
                    subtitle = "Private Firebase Authentication, Storage avatar sync, and isolated Firestore profiles",
                    tint = myra.success
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!errorMessage.isNullOrBlank()) {
                AuthErrorBanner(errorMessage)
            }

            MyraPrimaryButton(
                text = if (isLoading) "Signing in..." else "Continue with Google",
                onClick = onDirectGoogleSignIn,
                enabled = !isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("welcome_google_sign_in_button")
            )

            MyraFloatingOutlinedButton(
                text = "Sign In with Email or Create Account",
                onClick = onGetStarted,
                enabled = !isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("welcome_more_options_button")
            )

            MyraFloatingOutlinedButton(
                text = "Continue as Guest",
                onClick = onGuestSignIn,
                enabled = !isLoading,
                accentColor = myra.accentSecondary,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("welcome_guest_sign_in_button")
            )
        }
    }
}

@Composable
private fun LoginScreen(
    isLoading: Boolean,
    errorMessage: String?,
    onBack: () -> Unit,
    onEmailSignIn: (String, String) -> Unit,
    onGoogleSignIn: () -> Unit,
    onGuestSignIn: () -> Unit,
    onCreateAccount: () -> Unit,
    onForgotPassword: () -> Unit,
    onEmailVerificationInfo: () -> Unit
) {
    val myra = MaterialTheme.myraColors
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
    ) {
        MyraFloatingCircleButton(
            onClick = onBack,
            icon = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = "Back to welcome",
            size = 48.dp,
            restingElevation = if (myra.isDark) 4.dp else 6.dp,
            modifier = Modifier.testTag("login_back_button")
        )

        Spacer(modifier = Modifier.height(10.dp))
        MyraLogoBadge(size = 60.dp, pulse = false)
        Spacer(modifier = Modifier.height(14.dp))

        Text(
            text = "Sign in to MYRA",
            style = MaterialTheme.typography.headlineLarge
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Access your synced profile, conversations, AI models, and MYRA Live voice workspace.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(20.dp))

        MyraGlassCard(
            modifier = Modifier.fillMaxWidth(),
            highlighted = true
        ) {
            if (!errorMessage.isNullOrBlank()) {
                AuthErrorBanner(errorMessage)
                Spacer(modifier = Modifier.height(12.dp))
            }

            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Email address") },
                leadingIcon = { Icon(Icons.Rounded.Email, contentDescription = null) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("login_email_input")
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password") },
                leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (showPassword) "Hide password" else "Show password"
                        )
                    }
                },
                singleLine = true,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("login_password_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = onForgotPassword,
                    modifier = Modifier.testTag("forgot_password_info_button")
                ) {
                    Text("Forgot Password?", color = myra.accentPrimary)
                }
            }

            MyraPrimaryButton(
                text = if (isLoading) "Signing in..." else "Sign In",
                onClick = { onEmailSignIn(email, password) },
                enabled = !isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("email_sign_in_button")
            )

            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HorizontalDivider(modifier = Modifier.weight(1f))
                Text(
                    text = "  or  ",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider(modifier = Modifier.weight(1f))
            }
            Spacer(modifier = Modifier.height(14.dp))

            MyraFloatingButton(
                text = if (isLoading) "Authenticating..." else "Continue with Google",
                onClick = onGoogleSignIn,
                enabled = !isLoading,
                isLoading = isLoading,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("google_sign_in_button")
            )

            Spacer(modifier = Modifier.height(10.dp))
            MyraFloatingOutlinedButton(
                text = "Continue as Guest",
                onClick = onGuestSignIn,
                enabled = !isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("login_guest_sign_in_button")
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "New to MYRA?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = onCreateAccount,
                    modifier = Modifier.testTag("create_account_info_button")
                ) {
                    Text("Create Account", fontWeight = FontWeight.Bold, color = myra.accentPrimary)
                }
            }
            TextButton(
                onClick = onEmailVerificationInfo,
                modifier = Modifier.testTag("email_verification_info_button")
            ) {
                Text("Email Verification & Identity Info")
            }
        }
    }
}

@Composable
private fun CreateAccountScreen(
    isLoading: Boolean,
    errorMessage: String?,
    onBack: () -> Unit,
    onCreateEmailAccount: (String, String, String, String) -> Unit,
    onGoogleSignIn: () -> Unit,
    onGuestSignIn: () -> Unit
) {
    var fullName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
    ) {
        MyraFloatingCircleButton(
            onClick = onBack,
            icon = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = "Back to sign in",
            size = 48.dp
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text("Create MYRA Account", style = MaterialTheme.typography.headlineMedium)
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Your cloud user profile will be created automatically in Firestore.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(18.dp))

        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
            if (!errorMessage.isNullOrBlank()) {
                AuthErrorBanner(errorMessage)
                Spacer(modifier = Modifier.height(12.dp))
            }

            OutlinedTextField(
                value = fullName,
                onValueChange = { fullName = it },
                label = { Text("Full Name") },
                leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("signup_full_name_input")
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Email address") },
                leadingIcon = { Icon(Icons.Rounded.Email, contentDescription = null) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("signup_email_input")
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password (min 6 chars)") },
                leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = "Toggle password"
                        )
                    }
                },
                singleLine = true,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("signup_password_input")
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = confirmPassword,
                onValueChange = { confirmPassword = it },
                label = { Text("Confirm Password") },
                leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                singleLine = true,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("signup_confirm_password_input")
            )
            Spacer(modifier = Modifier.height(16.dp))

            MyraPrimaryButton(
                text = if (isLoading) "Creating Account..." else "Create Account",
                onClick = { onCreateEmailAccount(fullName, email, password, confirmPassword) },
                enabled = !isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("signup_submit_button")
            )
            Spacer(modifier = Modifier.height(10.dp))
            MyraFloatingOutlinedButton(
                text = "Or Sign Up with Google",
                onClick = onGoogleSignIn,
                enabled = !isLoading,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            MyraFloatingOutlinedButton(
                text = "Continue as Guest",
                onClick = onGuestSignIn,
                enabled = !isLoading,
                accentColor = MaterialTheme.myraColors.accentSecondary,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun ForgotPasswordScreen(
    isLoading: Boolean,
    errorMessage: String?,
    successMessage: String?,
    onBack: () -> Unit,
    onSendReset: (String) -> Unit,
    onGoogleSignIn: () -> Unit
) {
    val myra = MaterialTheme.myraColors
    var email by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
    ) {
        MyraFloatingCircleButton(
            onClick = onBack,
            icon = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = "Back",
            size = 48.dp
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text("Reset Password", style = MaterialTheme.typography.headlineMedium)
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Enter the email associated with your MYRA account to receive a password reset link.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(18.dp))

        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
            if (!errorMessage.isNullOrBlank()) {
                AuthErrorBanner(errorMessage)
                Spacer(modifier = Modifier.height(12.dp))
            }
            if (!successMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = myra.success.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, myra.success.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = successMessage,
                        color = myra.success,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(12.dp)
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Account Email") },
                leadingIcon = { Icon(Icons.Rounded.Email, contentDescription = null) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("reset_password_email_input")
            )
            Spacer(modifier = Modifier.height(14.dp))
            MyraPrimaryButton(
                text = if (isLoading) "Sending..." else "Send Password Reset Email",
                onClick = { onSendReset(email) },
                enabled = !isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("reset_password_submit_button")
            )
            Spacer(modifier = Modifier.height(10.dp))
            MyraFloatingOutlinedButton(
                text = "Signed up with Google? Sign in directly",
                onClick = onGoogleSignIn,
                enabled = !isLoading,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun ProviderGuidanceScreen(
    title: String,
    subtitle: String,
    icon: ImageVector,
    body: String,
    secondaryNote: String,
    primaryActionText: String,
    isLoading: Boolean,
    errorMessage: String?,
    onBack: () -> Unit,
    onPrimaryAction: () -> Unit,
    onGuestSignIn: () -> Unit
) {
    val myra = MaterialTheme.myraColors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
    ) {
        MyraFloatingCircleButton(
            onClick = onBack,
            icon = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = "Back",
            size = 48.dp
        )

        Spacer(modifier = Modifier.height(16.dp))
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(56.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(text = title, style = MaterialTheme.typography.headlineMedium)
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyLarge,
            color = myra.accentSecondary
        )
        Spacer(modifier = Modifier.height(20.dp))

        MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
            Text(text = body, style = MaterialTheme.typography.bodyLarge)
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = secondaryNote,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
        if (!errorMessage.isNullOrBlank()) {
            AuthErrorBanner(errorMessage)
            Spacer(modifier = Modifier.height(12.dp))
        }

        MyraPrimaryButton(
            text = if (isLoading) "Connecting..." else primaryActionText,
            onClick = onPrimaryAction,
            enabled = !isLoading,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))
        MyraFloatingOutlinedButton(
            text = "Continue as Guest",
            onClick = onGuestSignIn,
            enabled = !isLoading,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun FeatureHighlightRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tint: Color
) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = tint.copy(alpha = 0.14f),
            modifier = Modifier.size(40.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun AuthErrorBanner(message: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f))
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(12.dp)
        )
    }
}
