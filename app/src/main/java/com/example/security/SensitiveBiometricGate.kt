/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.security

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat

data class DeviceCredentialCapability(
    val biometricPromptSupported: Boolean,
    val deviceLockScreenSecure: Boolean
) {
    val canAuthenticateWithDevice: Boolean
        get() = biometricPromptSupported || deviceLockScreenSecure
}

/**
 * Security helper enforcing strict separation between Voice Identification and Authorization.
 * Uses Android's native BiometricPrompt (API 28+) and KeyguardManager device credential confirmation
 * with zero third-party dependency overhead.
 */
object SensitiveBiometricGate {

    fun inspectCapability(context: Context): DeviceCredentialCapability {
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val lockSecure = runCatching { keyguard?.isDeviceSecure ?: false }.getOrDefault(false)

        val biometricReady = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val bm = context.getSystemService(BiometricManager::class.java)
                val status = bm?.canAuthenticate(
                    BiometricManager.Authenticators.BIOMETRIC_STRONG or
                        BiometricManager.Authenticators.BIOMETRIC_WEAK or
                        BiometricManager.Authenticators.DEVICE_CREDENTIAL
                )
                status == BiometricManager.BIOMETRIC_SUCCESS
            }.getOrDefault(false)
        } else {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && lockSecure
        }

        return DeviceCredentialCapability(
            biometricPromptSupported = biometricReady,
            deviceLockScreenSecure = lockSecure
        )
    }

    fun createConfirmDeviceCredentialIntent(
        context: Context,
        title: String,
        description: String
    ): Intent? {
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return null
        return runCatching {
            @Suppress("DEPRECATION")
            keyguard.createConfirmDeviceCredentialIntent(title, description)
        }.getOrNull()
    }

    fun authenticateWithBiometricOrCredential(
        context: Context,
        title: String,
        subtitle: String,
        description: String,
        onSuccess: () -> Unit,
        onFallbackToKeyguardIntent: (Intent) -> Unit,
        onError: (String) -> Unit
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val executor = ContextCompat.getMainExecutor(context)
            val cancellationSignal = CancellationSignal()
            val promptResult = runCatching {
                val builder = BiometricPrompt.Builder(context)
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setDescription(description)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    builder.setAllowedAuthenticators(
                        BiometricManager.Authenticators.BIOMETRIC_STRONG or
                            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                            BiometricManager.Authenticators.DEVICE_CREDENTIAL
                    )
                } else if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
                    @Suppress("DEPRECATION")
                    builder.setDeviceCredentialAllowed(true)
                } else {
                    builder.setNegativeButton("Cancel", executor) { _, _ ->
                        onError("Biometric confirmation cancelled.")
                    }
                }

                val prompt = builder.build()
                prompt.authenticate(
                    cancellationSignal,
                    executor,
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                            onSuccess()
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                            val fallbackIntent = createConfirmDeviceCredentialIntent(context, title, description)
                            if (fallbackIntent != null &&
                                (errorCode == BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS ||
                                    errorCode == BiometricPrompt.BIOMETRIC_ERROR_HW_NOT_PRESENT ||
                                    errorCode == BiometricPrompt.BIOMETRIC_ERROR_HW_UNAVAILABLE)
                            ) {
                                onFallbackToKeyguardIntent(fallbackIntent)
                            } else {
                                onError(errString?.toString()?.takeIf { it.isNotBlank() } ?: "Verification cancelled.")
                            }
                        }

                        override fun onAuthenticationFailed() {
                            onError("Biometric did not match. Try again or use Security PIN.")
                        }
                    }
                )
            }
            if (promptResult.isSuccess) return
        }

        val keyguardIntent = createConfirmDeviceCredentialIntent(context, title, description)
        if (keyguardIntent != null) {
            onFallbackToKeyguardIntent(keyguardIntent)
        } else {
            onError("No device lock screen or biometric enrolled. Use your App Security PIN.")
        }
    }

    tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
